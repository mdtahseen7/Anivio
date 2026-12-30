package com.nuvio.app.features.downloads

import java.io.File
import java.nio.file.Files
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertTrue

class PublicDownloadFilesTest {
    private val root = Files.createTempDirectory("public-downloads").toFile()
    private val privateDirectory = File(root, "app/downloads").apply { mkdirs() }
    private val publicDirectory = File(root, "Download/Anivio")
    private val videoBytes = ByteArray(3 * 1024 * 1024 + 17) { (it * 31).toByte() }

    private val video = File(privateDirectory, "Frieren_abc.mkv").apply { writeBytes(videoBytes) }
    private val english = File(privateDirectory, "id_s1_e2.0.en.ass").apply { writeText("english") }
    private val secondEnglish = File(privateDirectory, "id_s1_e2.1.en.srt").apply { writeText("second") }

    private fun files(freeSpace: (File) -> Long = { Long.MAX_VALUE }) =
        PublicDownloadFiles(privateDirectory, publicDirectory, freeSpace)

    private fun request(source: File = video) = PublicCopyRequest(
        fileName = video.name,
        videoUri = source.toURI().toString(),
        subtitles = listOf(english, secondEnglish).map { DownloadedSubtitle(it.toURI().toString(), language = "en") },
        folderName = "Frieren",
        displayName = "Frieren - S01E02 - Es muss ja nicht Magie sein",
    )

    private val target = File(publicDirectory, "Frieren/Frieren - S01E02 - Es muss ja nicht Magie sein.mkv")

    @AfterTest
    fun cleanUp() {
        root.deleteRecursively()
    }

    @Test
    fun `a finished download moves with its subtitles under the same name`() {
        val copied = assertIs<PublicCopyResult.Copied>(files().copy(request()) { true })

        assertEquals(target.toURI().toString(), copied.videoUri)
        assertTrue(videoBytes.contentEquals(target.readBytes()))
        assertEquals(
            listOf("${target.nameWithoutExtension}.en.2.srt", "${target.nameWithoutExtension}.en.ass", target.name),
            publicFiles(),
        )
        assertEquals("english", copied.subtitleUris.getValue(english.toURI().toString()).toLocalFileOrNull()?.readText())
        assertTrue(video.exists(), "the original stays until the new address is saved")

        files().finishMove(video.name)

        assertEquals(emptyList(), privateFiles())
        assertEquals(3, publicFiles().size)
    }

    @Test
    fun `an interrupted copy is completed under the same names`() {
        // Closed while the second file was being written: the first is complete, the second is not.
        val interrupted = files()
        interrupted.copy(request()) { true }
        val targets = publicFiles()
        File(target.parentFile, targets[0]).delete()
        File(target.parentFile, ".${targets[0]}.saving").writeText("sec")
        val untouchedSince = target.apply { setLastModified(1_000_000L) }.lastModified()

        assertIs<PublicCopyResult.Copied>(files().copy(request()) { true })

        assertEquals(targets, publicFiles())
        assertEquals(untouchedSince, target.lastModified())
        files().finishMove(video.name)
        assertEquals(emptyList(), privateFiles())
    }

    @Test
    fun `stopping halfway leaves only the original`() {
        var reads = 0
        assertEquals(PublicCopyResult.Stopped, files().copy(request()) { ++reads < 3 })

        assertFalse(publicDirectory.resolve("Frieren").exists())
        assertEquals(listOf(video, english, secondEnglish).map(File::getName).sorted(), privateFiles())
        assertTrue(videoBytes.contentEquals(video.readBytes()))
    }

    @Test
    fun `too little storage is noticed before anything is copied`() {
        assertEquals(PublicCopyResult.StorageFull, files(freeSpace = { videoBytes.size.toLong() }).copy(request()) { true })

        assertFalse(publicDirectory.resolve("Frieren").exists())
        assertTrue(video.exists())
    }

    @Test
    fun `a folder that can't be written keeps the download in the app`() {
        publicDirectory.parentFile.mkdirs()
        publicDirectory.writeText("a file where the folder should be")

        assertEquals(PublicCopyResult.Failed, files().copy(request()) { true })

        assertTrue(videoBytes.contentEquals(video.readBytes()))
        assertEquals(3, privateFiles().size)
    }

    @Test
    fun `a file of the user with the same name is left alone`() {
        target.parentFile.mkdirs()
        target.writeText("mine")

        val copied = assertIs<PublicCopyResult.Copied>(files().copy(request()) { true })

        assertEquals("mine", target.readText())
        assertTrue(copied.videoUri.toLocalFileOrNull()!!.name.endsWith("sein (2).mkv"))
        files().finishMove(video.name)
        assertTrue(files().delete(copied.videoUri.toLocalFileOrNull()!!))
        assertEquals("mine", target.readText())
    }

    @Test
    fun `the original stays when the public copy disappeared before the clean-up`() {
        files().copy(request()) { true }
        target.delete()

        files().finishMove(video.name)

        assertTrue(videoBytes.contentEquals(video.readBytes()))
    }

    @Test
    fun `a move whose address was never saved can be taken back`() {
        files().copy(request()) { true }

        files().discard(video.name)

        assertFalse(publicDirectory.resolve("Frieren").exists())
        assertEquals(3, privateFiles().size)
    }

    @Test
    fun `deleting during a move leaves nothing in either folder`() {
        files().copy(request()) { true }

        files().deleteEverything(video.name)

        assertEquals(emptyList(), privateFiles())
        assertFalse(publicDirectory.resolve("Frieren").exists())
    }

    @Test
    fun `the show's folder goes with its last file and other files are never deleted`() {
        files().copy(request()) { true }
        files().finishMove(video.name)
        val outside = File(root, "Download/holiday.mkv").apply { writeText("mine") }

        assertFalse(files().delete(outside))
        assertFalse(files().delete(File(publicDirectory, "../holiday.mkv")))
        assertTrue(outside.exists())

        val names = publicFiles()
        names.dropLast(1).forEach { assertTrue(files().delete(File(target.parentFile, it))) }
        assertTrue(target.parentFile.exists())
        assertTrue(files().delete(File(target.parentFile, names.last())))
        assertFalse(target.parentFile.exists())
        assertTrue(publicDirectory.exists())
    }

    @Test
    fun `joined transport stream segments are not called mp4`() {
        fun nameFor(bytes: ByteArray): String {
            val file = File(privateDirectory, "Frieren_abc.mp4").apply { writeBytes(bytes) }
            val copied = assertIs<PublicCopyResult.Copied>(files().copy(request(file).copy(fileName = file.name)) { true })
            files().finishMove(file.name)
            return copied.videoUri.toLocalFileOrNull()!!.also { files().delete(it) }.extension
        }

        val transportStream = ByteArray(188 * 5) { if (it % 188 == 0) 0x47 else 1 }
        assertEquals("ts", nameFor(transportStream))
        assertEquals("mp4", nameFor("\u0000\u0000\u0000 ftypisom".encodeToByteArray() + ByteArray(1_000)))
        assertEquals("mp4", nameFor(byteArrayOf(0x47)))
    }

    private fun publicFiles() = target.parentFile.list().orEmpty().sorted()
    private fun privateFiles() = privateDirectory.list().orEmpty().sorted()
}
