package com.nuvio.app.features.player.skip

import android.content.Context
import java.io.File

internal actual object SkipTimesStorage {
    private var file: File? = null

    fun initialize(context: Context) {
        file = context.noBackupFilesDir.resolve("skip_times.jsonl")
    }

    actual fun load(): String? = file?.takeIf { it.isFile }?.readText()

    actual fun save(text: String) {
        val target = file ?: return
        val temporary = target.resolveSibling("${target.name}.tmp")
        temporary.writeText(text)
        if (!temporary.renameTo(target)) {
            temporary.copyTo(target, overwrite = true)
            temporary.delete()
        }
    }
}
