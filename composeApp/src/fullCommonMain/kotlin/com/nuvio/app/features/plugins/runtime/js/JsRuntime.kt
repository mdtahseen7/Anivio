package com.nuvio.app.features.plugins.runtime.js

import com.dokar.quickjs.QuickJs
import com.dokar.quickjs.quickJs
import com.nuvio.app.features.plugins.runtime.configurePluginRuntime
import com.nuvio.app.features.plugins.runtime.pluginDispatcher
import kotlin.concurrent.Volatile

internal object JsRuntime {
    // Two runs may compile at the same time the first time around. Both results are identical.
    @Volatile
    private var polyfillBytecode: ByteArray? = null

    @Volatile
    private var callBytecode: ByteArray? = null

    @Volatile
    private var pumpBytecode: ByteArray? = null

    suspend fun <T> use(block: suspend QuickJs.() -> T): T =
        quickJs(pluginDispatcher) {
            configurePluginRuntime()
            block()
        }

    suspend fun evaluatePolyfills(runtime: QuickJs) {
        val bytecode = polyfillBytecode
            ?: runtime.compile(JsBindings.staticPolyfillCode, "polyfill.js").also { polyfillBytecode = it }
        runtime.evaluate<Any?>(bytecode)
    }

    suspend fun evaluateCall(runtime: QuickJs) {
        val bytecode = callBytecode
            ?: runtime.compile(JsBindings.staticCallCode, "call.js").also { callBytecode = it }
        runtime.evaluate<Any?>(bytecode)
    }

    suspend fun evaluatePump(runtime: QuickJs) {
        val bytecode = pumpBytecode
            ?: runtime.compile(JsBindings.PUMP_CODE, "pump.js").also { pumpBytecode = it }
        runtime.evaluate<Any?>(bytecode)
    }
}
