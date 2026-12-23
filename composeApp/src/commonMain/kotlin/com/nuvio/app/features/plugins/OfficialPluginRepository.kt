package com.nuvio.app.features.plugins

internal enum class OfficialPluginRepository(
    val displayName: String,
    repositoryName: String,
    val manga: Boolean,
) {
    Anime("Anivio Anime Providers", "Anivio-providers", false),
    Manga("Anivio Manga Providers", "Anivio-Manga-Providers", true);

    val githubUrl = "https://github.com/mdtahseen7/$repositoryName"
    val legacyManifestUrl = "https://raw.githubusercontent.com/mdtahseen7/$repositoryName/main/manifest.json"
    val manifestUrl = if (manga) legacyManifestUrl else "https://anivio.eu.cc/plugins/v2/manifest.json"
}

/** Adult anime providers are listed in a group of their own, behind an age check. Manga has no such group. */
internal fun PluginManifestScraper.isListedIn(repository: OfficialPluginRepository): Boolean =
    !repository.manga || !isAdultProvider(id, name, description)

internal fun officialPluginRepositoryFor(url: String): OfficialPluginRepository? {
    val trimmed = url.trim().substringBefore('#').substringBefore('?').trimEnd('/')
    val repositoryUrl = trimmed.removePrefix("https://").removePrefix("http://").removeSuffix(".git")
    return OfficialPluginRepository.entries.firstOrNull { entry ->
        trimmed.equals(entry.manifestUrl, ignoreCase = true) ||
            trimmed.equals(entry.legacyManifestUrl, ignoreCase = true) ||
            repositoryUrl.equals(entry.githubUrl.removePrefix("https://"), ignoreCase = true)
    }
}

internal fun canonicalOfficialAnimeManifest(url: String): String =
    if (officialPluginRepositoryFor(url) == OfficialPluginRepository.Anime) OfficialPluginRepository.Anime.manifestUrl else url

internal fun canonicalOfficialAnimeScraperId(
    id: String,
    repositoryUrl: String = OfficialPluginRepository.Anime.legacyManifestUrl,
): String {
    val canonical = canonicalOfficialAnimeManifest(repositoryUrl)
    if (canonical == repositoryUrl || !id.startsWith("$repositoryUrl:", ignoreCase = true)) return id
    return "$canonical:${id.substring(repositoryUrl.length + 1)}"
}
