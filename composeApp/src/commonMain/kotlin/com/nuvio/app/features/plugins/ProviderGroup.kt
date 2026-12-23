package com.nuvio.app.features.plugins

/** How providers are sorted wherever the user picks them. Manga providers are listed on their own. */
internal enum class ProviderGroup(val title: String) {
    Anime("Anime"),
    Torrents("Torrents"),
    Hentai("Hentai"),
}

private val adultProviderLabel = Regex("""adult|hentai|nsfw|18\+""", RegexOption.IGNORE_CASE)

/** Manifests have no field for adult providers, so they are told by what they say about themselves. */
internal fun isAdultProvider(id: String, name: String, description: String?): Boolean =
    listOf(id, name, description.orEmpty()).any(adultProviderLabel::containsMatchIn)

internal val PluginScraper.group: ProviderGroup
    get() = when {
        // The stored id starts with the repository's address, which says nothing about the provider.
        isAdultProvider(id.removePrefix("${repositoryUrl.lowercase()}:"), name, description) -> ProviderGroup.Hentai
        formats.orEmpty().any { it.equals("torrent", ignoreCase = true) } -> ProviderGroup.Torrents
        else -> ProviderGroup.Anime
    }

/** Groups in display order, with the providers of each in the order they came in. */
internal fun List<PluginScraper>.inGroups(): List<Pair<ProviderGroup, List<PluginScraper>>> {
    val byGroup = groupBy { it.group }
    return ProviderGroup.entries.mapNotNull { group -> byGroup[group]?.let { group to it } }
}
