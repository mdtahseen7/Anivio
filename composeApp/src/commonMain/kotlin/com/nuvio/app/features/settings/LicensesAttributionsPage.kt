package com.nuvio.app.features.settings

import androidx.compose.foundation.Image
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.OpenInNew
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.painter.Painter
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import coil3.compose.AsyncImage
import com.nuvio.app.core.ui.nuvio
import com.nuvio.app.core.ui.openPageDetailColor
import com.nuvio.app.features.cloud.PremiumizeCloudLibraryPosterUrl
import com.nuvio.app.features.cloud.TorboxCloudLibraryPosterUrl
import com.nuvio.app.features.cloud.cloudLibraryDisplayArtworkUrl
import com.nuvio.app.isIos
import nuvio.composeapp.generated.resources.*
import org.jetbrains.compose.resources.StringResource
import org.jetbrains.compose.resources.stringResource

private const val TmdbUrl = "https://www.themoviedb.org"
private const val AniListUrl = "https://anilist.co"
private const val AniZipUrl = "https://ani.zip"
private const val FribbAnimeListsUrl = "https://github.com/Fribb/anime-lists"
private const val KitsuUrl = "https://kitsu.app"
private const val FanartUrl = "https://fanart.tv"
private const val TvdbUrl = "https://thetvdb.com"
private const val MangaBakaUrl = "https://mangabaka.org"
private const val ImdbDatasetsUrl = "https://developer.imdb.com/non-commercial-datasets/"
private const val PremiumizeUrl = "https://www.premiumize.me"
private const val TorboxUrl = "https://torbox.app"
private const val MdbListUrl = "https://mdblist.com"
private const val IntroDbUrl = "https://introdb.app/"
private const val AniSkipDataUrl = "https://github.com/aniskip/sanitize-db-dump"
private const val MpvKitUrl = "https://github.com/mpvkit/MPVKit"
private const val ApacheLicenseUrl = "https://www.apache.org/licenses/LICENSE-2.0"
private const val DiscordUrl = "https://discord.com"

/**
 * Several data providers ship no logo we can bundle, so the icon is fetched from the favicon
 * service instead of adding hand-traced artwork that would misrepresent their brands.
 */
private fun faviconUrl(domain: String): String =
    "https://www.google.com/s2/favicons?domain=$domain&sz=128"

private data class AttributionItem(
    val titleRes: StringResource,
    val bodyRes: StringResource,
    val logo: IntegrationLogo?,
    val logoUrl: String? = null,
    val link: String,
)

private data class LicenseItem(
    val titleRes: StringResource,
    val bodyRes: StringResource,
    val licenseRes: StringResource? = null,
    val link: String? = null,
)

@Composable
fun LicensesAttributionsSettingsScreen(
    onBack: () -> Unit,
) {
    SettingsFullScreenPage(title = stringResource(Res.string.compose_settings_page_licenses_attributions), onBack = onBack) {
        licensesAttributionsContent(isTablet = false)
    }
}

internal fun LazyListScope.licensesAttributionsContent(
    isTablet: Boolean,
) {
    item {
        LicensesAttributionsBody(isTablet = isTablet)
    }
}

@Composable
private fun LicensesAttributionsBody(
    isTablet: Boolean,
) {
    Column(
        modifier = Modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        SettingsSection(
            title = stringResource(Res.string.settings_licenses_attributions_section_app),
            isTablet = isTablet,
        ) {
            appLicenseItems().forEach { item -> LicenseRow(item = item, isTablet = isTablet) }
        }

        SettingsSection(
            title = stringResource(Res.string.settings_licenses_attributions_section_data),
            isTablet = isTablet,
        ) {
            attributionItems().forEach { item -> AttributionRow(item = item, isTablet = isTablet) }
        }

        SettingsSection(
            title = stringResource(Res.string.settings_licenses_attributions_section_playback),
            isTablet = isTablet,
        ) {
            LicenseRow(
                item = platformLicenseItem(),
                isTablet = isTablet,
            )
            if (!isIos) {
                val creditItems = listOf(
                    LicenseItem(
                        titleRes = Res.string.libass_credit_title,
                        bodyRes = Res.string.libass_credit_body,
                        licenseRes = Res.string.libass_credit_license,
                        link = "https://github.com/NuvioMedia/nuvio-libass",
                    ),
                    LicenseItem(
                        titleRes = Res.string.enhancement_credit_anime4k_title,
                        bodyRes = Res.string.enhancement_credit_anime4k_body,
                        licenseRes = Res.string.enhancement_credit_anime4k_license,
                        link = "https://github.com/bloc97/Anime4K",
                    ),
                    LicenseItem(
                        titleRes = Res.string.enhancement_credit_fsrcnnx_title,
                        bodyRes = Res.string.enhancement_credit_fsrcnnx_body,
                        licenseRes = Res.string.enhancement_credit_fsrcnnx_license,
                        link = "https://github.com/igv/FSRCNN-TensorFlow/releases/tag/1.1",
                    ),
                )
                creditItems.forEach { item -> LicenseRow(item = item, isTablet = isTablet) }
            }
        }
    }
}

@Composable
private fun AttributionRow(
    item: AttributionItem,
    isTablet: Boolean,
) {
    val uriHandler = LocalUriHandler.current
    val title = stringResource(item.titleRes)
    CreditRow(
        title = title,
        body = stringResource(item.bodyRes),
        link = item.link,
        isTablet = isTablet,
        leading = when {
            item.logo != null -> item.logo.let { logo ->
                {
                    IntegrationLogoImage(
                        painter = integrationLogoPainter(logo),
                        contentDescription = title,
                        isTablet = isTablet,
                    )
                }
            }
            item.logoUrl != null -> item.logoUrl.let { logoUrl ->
                {
                    ProviderLogoImage(
                        url = logoUrl,
                        contentDescription = title,
                        isTablet = isTablet,
                    )
                }
            }
            else -> null
        },
        onOpen = { uriHandler.openUri(item.link) },
    )
}

@Composable
private fun LicenseRow(
    item: LicenseItem,
    isTablet: Boolean,
) {
    val uriHandler = LocalUriHandler.current
    val itemBody = stringResource(item.bodyRes)
    val itemLicense = item.licenseRes?.let { stringResource(it) }
    val body = buildString {
        append(itemBody)
        if (itemLicense != null) {
            append("\n")
            append(itemLicense)
        }
    }
    val title = stringResource(item.titleRes)
    val link = item.link
    CreditRow(
        title = title,
        body = body,
        link = link,
        isTablet = isTablet,
        onOpen = link?.let { { uriHandler.openUri(it) } },
    )
}

/** Without a [link] there is nothing to open, so the row is only text. */
@Composable
private fun CreditRow(
    title: String,
    body: String,
    link: String?,
    isTablet: Boolean,
    leading: (@Composable () -> Unit)? = null,
    onOpen: (() -> Unit)?,
) {
    val tokens = MaterialTheme.nuvio
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(tokens.shapes.compactCard)
            .then(if (onOpen != null) Modifier.clickable(onClick = onOpen) else Modifier)
            .padding(horizontal = settingsRowPadding(isTablet), vertical = SettingsRowSpace),
        verticalAlignment = Alignment.Top,
        horizontalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        leading?.invoke()
        Column(
            modifier = Modifier.weight(1f),
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            Text(
                text = title,
                style = MaterialTheme.typography.bodyLarge,
                color = tokens.colors.textPrimary,
                fontWeight = FontWeight.SemiBold,
            )
            Text(text = body, style = MaterialTheme.typography.bodyMedium, color = openPageDetailColor)
            if (link != null) {
                Text(
                    text = link,
                    style = MaterialTheme.typography.bodyMedium,
                    color = tokens.colors.textPrimary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
        if (link != null) {
            Icon(
                imageVector = Icons.AutoMirrored.Rounded.OpenInNew,
                contentDescription = null,
                modifier = Modifier.padding(top = 2.dp).size(18.dp),
                tint = openPageDetailColor,
            )
        }
    }
}

@Composable
private fun IntegrationLogoImage(
    painter: Painter,
    contentDescription: String,
    isTablet: Boolean,
) {
    Image(
        painter = painter,
        contentDescription = contentDescription,
        modifier = Modifier
            .padding(top = 2.dp)
            .size(if (isTablet) 46.dp else 40.dp),
        contentScale = ContentScale.Fit,
    )
}

@Composable
private fun ProviderLogoImage(
    url: String,
    contentDescription: String,
    isTablet: Boolean,
) {
    AsyncImage(
        model = url,
        contentDescription = contentDescription,
        modifier = Modifier
            .padding(top = 2.dp)
            .size(if (isTablet) 46.dp else 40.dp),
        contentScale = ContentScale.Fit,
    )
}

private fun attributionItems(): List<AttributionItem> = listOf(
    AttributionItem(
        titleRes = Res.string.settings_licenses_attributions_anilist_title,
        bodyRes = Res.string.settings_licenses_attributions_anilist_body,
        logo = null,
        logoUrl = faviconUrl("anilist.co"),
        link = AniListUrl,
    ),
    AttributionItem(
        titleRes = Res.string.settings_licenses_attributions_anizip_title,
        bodyRes = Res.string.settings_licenses_attributions_anizip_body,
        logo = null,
        logoUrl = faviconUrl("ani.zip"),
        link = AniZipUrl,
    ),
    AttributionItem(
        titleRes = Res.string.settings_licenses_attributions_fribb_title,
        bodyRes = Res.string.settings_licenses_attributions_fribb_body,
        logo = null,
        logoUrl = faviconUrl("github.com"),
        link = FribbAnimeListsUrl,
    ),
    AttributionItem(
        titleRes = Res.string.settings_licenses_attributions_kitsu_title,
        bodyRes = Res.string.settings_licenses_attributions_kitsu_body,
        logo = null,
        logoUrl = faviconUrl("kitsu.app"),
        link = KitsuUrl,
    ),
    AttributionItem(
        titleRes = Res.string.settings_licenses_attributions_tvdb_title,
        bodyRes = Res.string.settings_licenses_attributions_tvdb_body,
        logo = null,
        logoUrl = faviconUrl("thetvdb.com"),
        link = TvdbUrl,
    ),
    AttributionItem(
        titleRes = Res.string.settings_licenses_attributions_mangabaka_title,
        bodyRes = Res.string.settings_licenses_attributions_mangabaka_body,
        logo = null,
        logoUrl = faviconUrl("mangabaka.org"),
        link = MangaBakaUrl,
    ),
    AttributionItem(
        titleRes = Res.string.settings_licenses_attributions_fanart_title,
        bodyRes = Res.string.settings_licenses_attributions_fanart_body,
        logo = null,
        logoUrl = faviconUrl("fanart.tv"),
        link = FanartUrl,
    ),
    AttributionItem(
        titleRes = Res.string.settings_licenses_attributions_tmdb_title,
        bodyRes = Res.string.settings_licenses_attributions_tmdb_body,
        logo = IntegrationLogo.Tmdb,
        link = TmdbUrl,
    ),
    AttributionItem(
        titleRes = Res.string.settings_licenses_attributions_premiumize_title,
        bodyRes = Res.string.settings_licenses_attributions_premiumize_body,
        logo = null,
        logoUrl = PremiumizeCloudLibraryPosterUrl,
        link = PremiumizeUrl,
    ),
    AttributionItem(
        titleRes = Res.string.settings_licenses_attributions_torbox_title,
        bodyRes = Res.string.settings_licenses_attributions_torbox_body,
        logo = null,
        logoUrl = cloudLibraryDisplayArtworkUrl(TorboxCloudLibraryPosterUrl),
        link = TorboxUrl,
    ),
    AttributionItem(
        titleRes = Res.string.settings_licenses_attributions_mdblist_title,
        bodyRes = Res.string.settings_licenses_attributions_mdblist_body,
        logo = IntegrationLogo.MdbList,
        link = MdbListUrl,
    ),
    AttributionItem(
        titleRes = Res.string.settings_licenses_attributions_introdb_title,
        bodyRes = Res.string.settings_licenses_attributions_introdb_body,
        logo = IntegrationLogo.IntroDb,
        link = IntroDbUrl,
    ),
    AttributionItem(
        titleRes = Res.string.settings_licenses_attributions_aniskip_title,
        bodyRes = Res.string.settings_licenses_attributions_aniskip_body,
        logo = null,
        logoUrl = faviconUrl("aniskip.com"),
        link = AniSkipDataUrl,
    ),
    AttributionItem(
        titleRes = Res.string.settings_licenses_attributions_imdb_title,
        bodyRes = Res.string.settings_licenses_attributions_imdb_body,
        logo = IntegrationLogo.Imdb,
        link = ImdbDatasetsUrl,
    ),
    AttributionItem(
        titleRes = Res.string.settings_licenses_attributions_discord_title,
        bodyRes = Res.string.settings_licenses_attributions_discord_body,
        logo = IntegrationLogo.Discord,
        link = DiscordUrl,
    ),
)

private fun appLicenseItems(): List<LicenseItem> = listOf(
    LicenseItem(
        titleRes = Res.string.settings_licenses_attributions_anivio_title,
        bodyRes = Res.string.settings_licenses_attributions_anivio_body,
    ),
)

private fun platformLicenseItem(): LicenseItem =
    if (isIos) {
        LicenseItem(
            titleRes = Res.string.settings_licenses_attributions_mpvkit_title,
            bodyRes = Res.string.settings_licenses_attributions_mpvkit_body,
            licenseRes = Res.string.settings_licenses_attributions_mpvkit_license,
            link = MpvKitUrl,
        )
    } else {
        LicenseItem(
            titleRes = Res.string.settings_licenses_attributions_exoplayer_title,
            bodyRes = Res.string.settings_licenses_attributions_exoplayer_body,
            licenseRes = Res.string.settings_licenses_attributions_exoplayer_license,
            link = ApacheLicenseUrl,
        )
    }
