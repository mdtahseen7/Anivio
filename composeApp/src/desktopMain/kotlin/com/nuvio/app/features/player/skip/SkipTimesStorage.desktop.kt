package com.nuvio.app.features.player.skip

import com.nuvio.app.core.storage.DesktopStorage
import java.nio.file.Files
import java.nio.file.StandardCopyOption

internal actual object SkipTimesStorage {
    private val file get() = DesktopStorage.cacheDir.resolve("skip_times.jsonl")

    actual fun load(): String? = runCatching { Files.readString(file) }.getOrNull()

    actual fun save(text: String) {
        val next = file.resolveSibling("skip_times.jsonl.tmp")
        Files.writeString(next, text)
        Files.move(next, file, StandardCopyOption.REPLACE_EXISTING)
    }
}
