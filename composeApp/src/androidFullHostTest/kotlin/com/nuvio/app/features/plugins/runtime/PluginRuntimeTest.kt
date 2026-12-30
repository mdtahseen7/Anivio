package com.nuvio.app.features.plugins.runtime

import com.nuvio.app.features.addons.AddonHttpClientProvider
import com.nuvio.app.features.plugins.PluginRuntimeResult
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import okhttp3.Dns
import okhttp3.OkHttpClient
import okhttp3.mockwebserver.Dispatcher
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okhttp3.mockwebserver.RecordedRequest
import okhttp3.mockwebserver.SocketPolicy
import okio.Buffer
import org.junit.After
import org.junit.Before
import java.io.File
import java.net.InetAddress
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger
import kotlin.system.measureTimeMillis
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

/** Runs real JavaScript in the real engine. */
class PluginRuntimeTest {
    private val server = MockWebServer()
    private val base get() = server.url("").toString().removeSuffix("/")

    @Before
    fun start() = server.start()

    @After
    fun stop() = server.shutdown()

    // region Isolation and concurrency

    @Test
    fun `plugins running side by side never see each other's globals`() = runBlocking {
        val code = """
            var before = typeof globalThis.leaked + typeof Array.prototype.leaked;
            globalThis.leaked = SCRAPER_ID;
            Array.prototype.leaked = SCRAPER_ID;
            module.exports.getStreams = async function() {
                await new Promise(function(resolve) { setTimeout(resolve, 20); });
                return [{ url: 'u', title: [before, SCRAPER_ID, globalThis.leaked].join() }];
            };
        """
        val count = MAX_CONCURRENT_PLUGINS * 5
        val titles = List(count) { index -> async(Dispatchers.Default) { run(code, "plugin-$index").single().title } }.awaitAll()

        assertEquals(List(count) { "undefinedundefined,plugin-$it,plugin-$it" }, titles)
    }

    @Test
    fun `requests from one plugin run in parallel`() = runBlocking {
        repeat(4) { server.enqueue(MockResponse().setBody("ok").setHeadersDelay(400, TimeUnit.MILLISECONDS)) }

        val elapsed = measureTimeMillis {
            assertEquals("ok,ok,ok,ok", title("""
                var urls = [1, 2, 3, 4].map(function(n) { return '$base/' + n; });
                var pages = await Promise.all(urls.map(function(url) { return fetch(url).then(function(r) { return r.text(); }); }));
                return pages.join();
            """))
        }

        assertTrue(elapsed < 1_200, "took $elapsed ms")
    }

    @Test
    fun `plugins waiting on the network don't hold up other coroutines`() = runBlocking {
        repeat(MAX_CONCURRENT_PLUGINS) { server.enqueue(MockResponse().setSocketPolicy(SocketPolicy.NO_RESPONSE)) }
        val waiting = List(MAX_CONCURRENT_PLUGINS) { launch(Dispatchers.Default) { title("await fetch('$base'); return 'x';") } }
        repeat(MAX_CONCURRENT_PLUGINS) { assertNotNull(server.takeRequest(5, TimeUnit.SECONDS)) }

        val elapsed = measureTimeMillis { async(Dispatchers.Default) { delay(1) }.await() }

        assertTrue(elapsed < 500, "took $elapsed ms")
        waiting.forEach { it.cancelAndJoin() }
        // Every slot was given back.
        assertEquals("free", title("return 'free';"))
    }

    // endregion
    // region Calls and results

    @Test
    fun `arguments arrive as given and missing ones are undefined`() = runBlocking {
        val code = """
            module.exports.getStreams = function(id, type, season, episode) {
                return [{ url: 'u', title: [id, type, String(season), String(episode), arguments.length].join('|') }];
            };
        """
        assertEquals("""a"b\|tv|1|2|4""", PluginRuntime.executePlugin(code, """a"b\""", "tv", 1, 2, "id").single().title)
        assertEquals("603|movie|undefined|undefined|4", PluginRuntime.executePlugin(code, "603", "movie", null, null, "id").single().title)
    }

    @Test
    fun `a result is parsed with its headers and subtitles`() = runBlocking {
        val stream = run("""
            globalThis.getStreams = async function() {
                return [{
                    url: { url: 'https://host/a.m3u8' }, name: 'N', quality: '1080p', seeders: 4,
                    headers: { Referer: 'https://host/' },
                    subtitles: [{ url: 'https://host/en.vtt', language: 'en' }],
                }, { title: 'no url' }];
            };
        """).single()

        assertEquals("https://host/a.m3u8", stream.url)
        assertEquals(mapOf("Referer" to "https://host/"), stream.headers)
        assertEquals("https://host/en.vtt", stream.subtitles?.single()?.url)
    }

    @Test
    fun `a plugin that throws or returns nothing gives no streams`() = runBlocking {
        assertEquals(emptyList(), run("module.exports.getStreams = async function() { throw new Error('x'); };"))
        assertEquals(emptyList(), run("module.exports.getStreams = function() {};"))
        assertEquals(emptyList(), run("var nothing = 1;"))
    }

    @Test
    fun `a plugin that can't load fails and leaves the next one unaffected`() = runBlocking {
        assertFailsWith<Exception> { run("this is not javascript") }
        assertFailsWith<Exception> { run("throw new Error('while loading');") }
        assertEquals("fine", title("return 'fine';"))
    }

    @Test
    fun `a promise that can never settle fails right away`() = runBlocking {
        val elapsed = measureTimeMillis {
            val error = assertFailsWith<Exception> { title("await new Promise(function() {});") }
            assertTrue("without returning a result" in error.message.orEmpty(), error.toString())
        }
        assertTrue(elapsed < 5_000, "took $elapsed ms")
    }

    @Test
    fun `a rejection that is handled later doesn't fail the plugin`() = runBlocking {
        assertEquals("1 caught", title("""
            async function after(ms, act) { await new Promise(function(r) { setTimeout(r, ms); }); return act(); }
            var slow = after(100, function() { return 1; });
            var failing = after(10, function() { throw new Error('x'); });
            var ignored = Promise.reject(new Error('nobody listens'));
            var first = await slow;
            try { await failing; } catch (e) { return first + ' caught'; }
        """))
    }

    @Test
    fun `requests made while loading finish before the call`() = runBlocking {
        server.enqueue(MockResponse().setBody("token").setHeadersDelay(100, TimeUnit.MILLISECONDS))
        assertEquals("token", run("""
            var token;
            (async function() { token = await (await fetch('$base')).text(); })();
            module.exports.getStreams = function() { return [{ url: 'u', title: String(token) }]; };
        """).single().title)
    }

    @Test
    fun `settings layouts and manga calls use the same runtime`() = runBlocking {
        val code = """
            module.exports.onSettings = async function() { return [{ key: 'a' }, SCRAPER_SETTINGS]; };
            module.exports.getChapters = async function(id, title) { return [{ id: id + '/1', number: 1.5, title: title }]; };
            module.exports.getChapterImages = async function(id, extra) {
                return [{ url: id + typeof extra, headers: { Referer: 'r' } }];
            };
        """
        assertEquals("""[{"key":"a"},{}]""", PluginRuntime.getPluginSettingsLayout(code, "id"))
        assertEquals("[]", PluginRuntime.getPluginSettingsLayout("var none = 1;", "id"))
        assertEquals(null, PluginRuntime.getPluginSettingsLayout("not javascript", "id"))
        val chapter = PluginRuntime.getMangaChapters(code, "id", "m", "T").single()
        assertEquals(listOf("m/1", "1.5", "T"), listOf(chapter.id, chapter.number, chapter.title))
        val page = PluginRuntime.getMangaChapterPages(code, "id", "c").single()
        assertEquals("cundefined" to mapOf("Referer" to "r"), page.url to page.headers)
    }

    // endregion
    // region Fetch

    @Test
    fun `binary bodies survive in both directions`() = runBlocking {
        val everyByte = ByteArray(256) { it.toByte() }
        for (size in listOf(0, 1, 2, 3, 4, 255, 256)) {
            val bytes = everyByte.copyOfRange(256 - size, 256)
            server.enqueue(MockResponse().setBody(Buffer().write(bytes)))
            server.enqueue(MockResponse())
            assertEquals("$size", title("""
                var received = await (await fetch('$base/get')).arrayBuffer();
                var padded = new Uint8Array(received.byteLength + 2);
                padded.set(new Uint8Array(received), 1);
                await fetch('$base/post', { method: 'POST', body: padded.subarray(1, received.byteLength + 1) });
                return String(received.byteLength);
            """))
            server.takeRequest()
            assertContentEquals(bytes, server.takeRequest().body.readByteArray(), "size $size")
        }
    }

    @Test
    fun `an ArrayBuffer body is sent and text bodies still work`() = runBlocking {
        repeat(3) { server.enqueue(MockResponse()) }
        title("""
            await fetch('$base', { method: 'POST', body: new Uint8Array([0, 200, 255]).buffer });
            await fetch('$base', { method: 'POST', body: 'a=é' });
            await fetch('$base', { method: 'POST' });
            return 'x';
        """)
        assertContentEquals(byteArrayOf(0, 200.toByte(), 255.toByte()), server.takeRequest().body.readByteArray())
        assertEquals("a=é", server.takeRequest().body.readUtf8())
        assertEquals(0, server.takeRequest().bodySize)
    }

    @Test
    fun `text and bytes of one response agree`() = runBlocking {
        server.enqueue(MockResponse().setBody("a\u0000é€😀"))
        server.enqueue(MockResponse().setHeader("Content-Type", "text/plain; charset=iso-8859-1").setBody(Buffer().writeByte(0xE9)))
        assertEquals("true 6100c3a9e282acf09f9880 true e9", title("""
            async function both(response, expected) {
                var bytes = new Uint8Array(await response.arrayBuffer());
                var hex = Array.prototype.map.call(bytes, function(b) { return b.toString(16).padStart(2, '0'); }).join('');
                return (await response.text() === expected) + ' ' + hex;
            }
            return await both(await fetch('$base'), 'a\u0000é€\ud83d\ude00') + ' ' + await both(await fetch('$base'), 'é');
        """))
    }

    @Test
    fun `a request that can't connect reports status 0`() = runBlocking {
        val closed = MockWebServer().apply { start() }
        val url = closed.url("/").toString()
        closed.shutdown()
        assertEquals("false 0", title("var r = await fetch('$url'); return r.ok + ' ' + r.status;"))
    }

    @Test
    fun `cancelling a plugin aborts its request`() = runBlocking {
        server.enqueue(MockResponse().setSocketPolicy(SocketPolicy.NO_RESPONSE))
        val call = launch(Dispatchers.Default) { title("await fetch('$base'); return 'x';") }
        assertNotNull(server.takeRequest(5, TimeUnit.SECONDS))

        val elapsed = measureTimeMillis { call.cancelAndJoin() }

        assertTrue(elapsed < 1_000, "took $elapsed ms")
        assertEventually("connection still open") { AddonHttpClientProvider.get().connectionPool.connectionCount() == idleConnections() }
    }

    // endregion
    // region Timers

    @Test
    fun `timers fire in order with their arguments and can be cleared`() = runBlocking {
        assertEquals("now,a1,tick,tick,b2", title("""
            var log = [];
            setTimeout(function(x) { log.push('b' + x); }, 200, 2);
            setTimeout(function(x) { log.push('a' + x); }, 10, 1);
            var cleared = setTimeout(function() { log.push('cleared'); }, 20);
            var ticks = 0;
            var interval = setInterval(function() {
                log.push('tick');
                if (++ticks === 2) clearInterval(interval);
            }, 50);
            clearTimeout(cleared);
            log.push('now');
            await new Promise(function(resolve) { setTimeout(resolve, 300); });
            return log.join();
        """))
        val inOrder = List(50) { it }.joinToString("")
        assertEquals(inOrder, title("""
            var log = '';
            for (var i = 0; i < 50; i++) setTimeout(function(n) { log += n; }, 0, i);
            await new Promise(function(resolve) { setTimeout(resolve, 0); });
            return log;
        """))
    }

    @Test
    fun `a throwing timer doesn't break the plugin`() = runBlocking {
        assertEquals("ok", title("""
            setTimeout(function() { throw new Error('x'); }, 1);
            await new Promise(function(resolve) { setTimeout(resolve, 50); });
            return 'ok';
        """))
    }

    @Test
    fun `leftover timers don't delay the result`() = runBlocking {
        server.enqueue(MockResponse().setBody("fast"))
        val elapsed = measureTimeMillis {
            assertEquals("fast", title("""
                setInterval(function() {}, 5);
                return await Promise.race([
                    fetch('$base').then(function(r) { return r.text(); }),
                    new Promise(function(_, reject) { setTimeout(function() { reject(new Error('slow')); }, 20000); }),
                ]);
            """))
        }
        assertTrue(elapsed < 5_000, "took $elapsed ms")
    }

    @Test
    fun `a timer can give up on a slow request`() = runBlocking {
        server.enqueue(MockResponse().setSocketPolicy(SocketPolicy.NO_RESPONSE))
        val elapsed = measureTimeMillis {
            assertEquals("gave up", title("""
                return await Promise.race([
                    fetch('$base').then(function() { return 'answered'; }),
                    new Promise(function(resolve) { setTimeout(resolve, 200, 'gave up'); }),
                ]);
            """))
        }
        assertTrue(elapsed < 5_000, "took $elapsed ms")
    }

    @Test
    fun `timers set while loading don't block the call`() = runBlocking {
        val elapsed = measureTimeMillis {
            assertEquals("true", run("""
                var ticks = 0;
                setInterval(function() { ticks++; }, 5);
                var never = setTimeout(function() { ticks = -1000; }, 5);
                clearTimeout(never);
                module.exports.getStreams = async function() {
                    await new Promise(function(resolve) { setTimeout(resolve, 100); });
                    return [{ url: 'u', title: String(ticks > 0) }];
                };
            """).single().title)
        }
        assertTrue(elapsed < 5_000, "took $elapsed ms")
    }

    @Test
    fun `nothing runs after a plugin finishes or is cancelled`() = runBlocking {
        val ping = "setInterval(function() { fetch('$base/late'); }, 100);"
        server.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest) = MockResponse()
        }
        assertEquals("done", title("$ping return 'done';"))
        val cancelled = launch(Dispatchers.Default) { title("$ping await new Promise(function(r) { setTimeout(r, 30000); });") }
        delay(350)
        cancelled.cancelAndJoin()
        delay(50)
        val soFar = server.requestCount

        delay(500)

        assertEquals(soFar, server.requestCount)
    }

    // endregion
    // region AniList

    @Test
    fun `AniList requests share the app's limit`() = runBlocking {
        val inFlight = AtomicInteger()
        val overlaps = AtomicInteger()
        val limited = CopyOnWriteArrayList<String>()
        server.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse {
                if (inFlight.incrementAndGet() > 1) overlaps.incrementAndGet()
                Thread.sleep(100)
                inFlight.decrementAndGet()
                limited += request.path.orEmpty()
                return if (request.path == "/limit") MockResponse().setResponseCode(429).setHeader("Retry-After", "1") else MockResponse()
            }
        }
        withLocalDns {
            val aniList = "http://graphql.anilist.co:${server.port}"
            assertEquals("200,200", title("""
                var both = await Promise.all([fetch('$aniList/a'), fetch('$aniList/b')]);
                return both.map(function(r) { return r.status; }).join();
            """))
            assertEquals(0, overlaps.get())

            // Once AniList says stop, the next request must not leave the device.
            assertEquals("429,429", title("return (await fetch('$aniList/limit')).status + ',' + (await fetch('$aniList/blocked')).status;"))
            assertEquals(setOf("/a", "/b", "/limit"), limited.toSet())
        }
        // Let the cooldown pass for tests that share this process.
        delay(1_100)
    }

    // endregion

    @Test
    fun `every plugin in the repository loads`() = runBlocking {
        val files = File("../plugins").listFiles { file -> file.extension == "js" }.orEmpty()
        assertTrue(files.isNotEmpty())
        for (file in files) {
            val layout = PluginRuntime.getPluginSettingsLayout(file.readText(), file.name)
            assertTrue(layout?.startsWith("[") == true, "${file.name}: $layout")
        }
    }

    private suspend fun run(code: String, id: String = "test"): List<PluginRuntimeResult> =
        PluginRuntime.executePlugin(code, "603", "tv", 1, 1, id)

    /** Runs [body] as `getStreams` and returns the string it produced. */
    private suspend fun title(body: String): String =
        run("module.exports.getStreams = async function() { return [{ url: 'u', title: await (async function() { $body })() }]; };")
            .single().title

    private fun idleConnections() = AddonHttpClientProvider.get().connectionPool.idleConnectionCount()

    private suspend fun assertEventually(message: String, condition: () -> Boolean) {
        repeat(40) {
            if (condition()) return
            delay(50)
        }
        assertTrue(condition(), message)
    }

    private suspend fun withLocalDns(block: suspend () -> Unit) {
        val field = AddonHttpClientProvider::class.java.getDeclaredField("client").apply { isAccessible = true }
        val original = field.get(AddonHttpClientProvider) as OkHttpClient
        val local = object : Dns {
            override fun lookup(hostname: String) = listOf(InetAddress.getByName("127.0.0.1"))
        }
        field.set(AddonHttpClientProvider, original.newBuilder().dns(local).build())
        try {
            block()
        } finally {
            field.set(AddonHttpClientProvider, original)
        }
    }
}
