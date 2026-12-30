package com.nuvio.app.features.plugins

// Some sources scrape more than the title, such as "Chapter 17 Last Read 2026-02-01T02:55:31.627614Z".
private val timestamp = Regex(
    """\s*(?:last\s+read\s*:?\s*)?\d{4}-\d{2}-\d{2}T\d{2}:\d{2}(?::\d{2}(?:\.\d+)?)?(?:Z|[+-]\d{2}:?\d{2})?""",
    RegexOption.IGNORE_CASE,
)
private val emptyLastRead = Regex("""\s+last\s+read\s*:?\s*$""", RegexOption.IGNORE_CASE)
private val chapterPrefix = Regex("""^(?:chapter|chap\.?|ch\.?)\s*(\d+(?:\.\d+)?)(?![\d.])\s*[:\-–—.]?\s*""", RegexOption.IGNORE_CASE)

/** The chapter's own name, or null when the source only repeats the number that is shown anyway. */
internal fun mangaChapterName(number: String, title: String?): String? {
    val cleaned = title.orEmpty().replace(timestamp, "").replace(emptyLastRead, "").trim()
    val prefix = chapterPrefix.find(cleaned)
    val name = if (prefix != null && prefix.groupValues[1].isSameChapterAs(number)) {
        cleaned.removeRange(prefix.range).trim()
    } else {
        cleaned
    }
    return name.takeUnless { it.isBlank() || it.isSameChapterAs(number) }
}

private fun String.isSameChapterAs(number: String): Boolean {
    val own = trim().toDoubleOrNull() ?: return equals(number.trim(), ignoreCase = true)
    return own == number.trim().toDoubleOrNull()
}

internal val MangaPluginChapter.name: String?
    get() = mangaChapterName(number, title)
