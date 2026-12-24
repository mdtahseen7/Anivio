package com.nuvio.app.features.settings

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.ChevronRight
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import coil3.compose.AsyncImage
import com.nuvio.app.core.ui.OpenPage
import com.nuvio.app.core.ui.OpenPageHeader
import com.nuvio.app.core.ui.OpenPagePadding
import com.nuvio.app.core.ui.OpenPagePill
import com.nuvio.app.core.ui.OpenPageTabs
import com.nuvio.app.core.ui.nuvio
import com.nuvio.app.core.ui.nuvioTypeScale
import com.nuvio.app.core.ui.openPageDetailColor
import com.nuvio.app.core.ui.openPageFrosted
import com.nuvio.app.features.addons.httpRequestRaw
import kotlinx.coroutines.CancellationException
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import nuvio.composeapp.generated.resources.*
import org.jetbrains.compose.resources.stringResource

private const val CONTRIBUTORS_URL = "https://api.github.com/repos/mdtahseen7/Anivio/contributors?per_page=100"
private const val CONTRIBUTORS_TAB = 0
private const val SUPPORTERS_TAB = 1

/** The upstream history makes this a long list, so the rest waits behind a button above the credits. */
private const val CONTRIBUTORS_SHOWN = 10

/** Room for the search button that floats over the top corner of every tab on a phone. */
private val SearchButtonSpace = 76.dp

@Serializable
internal data class Contributor(
    val login: String,
    @SerialName("avatar_url") val avatar: String? = null,
    @SerialName("html_url") val url: String? = null,
    val contributions: Int = 0,
)

internal sealed interface ContributorsState {
    data object Loading : ContributorsState
    data object Failed : ContributorsState
    data class Loaded(val people: List<Contributor>) : ContributorsState
}

@Composable
internal fun SupportersContributorsPage(
    onBack: () -> Unit,
    isTablet: Boolean = false,
    /** Where the page starts on a tablet, below the floating tab bar. */
    topPadding: Dp? = null,
) {
    var state by remember { mutableStateOf<ContributorsState>(ContributorsState.Loading) }
    var attempt by remember { mutableIntStateOf(0) }
    LaunchedEffect(attempt) {
        state = ContributorsState.Loading
        state = try {
            val response = httpRequestRaw("GET", CONTRIBUTORS_URL, mapOf("Accept" to "application/vnd.github+json"), "")
            check(response.status in 200..299)
            ContributorsState.Loaded(Json { ignoreUnknownKeys = true }.decodeFromString(response.body))
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            ContributorsState.Failed
        }
    }
    SupportersContributorsContent(state, onRetry = { attempt++ }, onBack = onBack, isTablet = isTablet, topPadding = topPadding)
}

@Composable
internal fun SupportersContributorsContent(
    state: ContributorsState,
    onRetry: () -> Unit,
    onBack: () -> Unit,
    isTablet: Boolean = false,
    topPadding: Dp? = null,
) {
    var tab by rememberSaveable { mutableIntStateOf(CONTRIBUTORS_TAB) }
    var showEveryone by rememberSaveable { mutableStateOf(false) }
    val contributorsListState = rememberLazyListState()
    val supportersListState = rememberLazyListState()
    OpenPage(
        artwork = (state as? ContributorsState.Loaded)?.people?.firstOrNull()?.avatar,
        listState = if (tab == SUPPORTERS_TAB) supportersListState else contributorsListState,
        header = {
            OpenPageHeader(
                title = stringResource(Res.string.settings_community_title),
                onBack = onBack,
                titleMaxLines = 2,
                topPadding = topPadding,
                endPadding = if (isTablet) OpenPagePadding else SearchButtonSpace,
            )
            OpenPageTabs(
                labels = listOf("Contributors", "Supporters"),
                selectedIndex = tab,
                onSelected = { tab = it },
            )
        },
    ) {
        item(key = "intro") {
            Column(Modifier.padding(start = OpenPagePadding, end = OpenPagePadding, top = 10.dp, bottom = 20.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                CommunityText("Built by people who love anime", MaterialTheme.nuvioTypeScale.titleMd)
                CommunityDetail("Every contribution, bug report and thoughtful suggestion helps Anivio grow.")
            }
        }
        if (tab == SUPPORTERS_TAB) {
            item(key = "supporters") {
                Column(Modifier.padding(horizontal = OpenPagePadding), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    CommunityText("Thank you for supporting Anivio", MaterialTheme.typography.titleLarge)
                    CommunityDetail("Our community keeps this project moving through testing, sharing and feedback. No public supporter roster has been published yet.")
                }
            }
        } else {
            item(key = "ai") { AiContributions(Modifier.padding(horizontal = OpenPagePadding).padding(bottom = 16.dp)) }
            contributors(state, showEveryone, onShowEveryone = { showEveryone = true }, onRetry = onRetry)
        }
        credits()
    }
}

private fun LazyListScope.contributors(
    state: ContributorsState,
    showEveryone: Boolean,
    onShowEveryone: () -> Unit,
    onRetry: () -> Unit,
) {
    when (state) {
        ContributorsState.Loading -> item(key = "loading") {
            LinearProgressIndicator(
                Modifier.fillMaxWidth().padding(horizontal = OpenPagePadding, vertical = 24.dp).height(4.dp).clip(CircleShape),
                color = MaterialTheme.nuvio.colors.textPrimary, trackColor = openPageFrosted,
            )
        }
        ContributorsState.Failed -> item(key = "failed") {
            CommunityRow(title = "Couldn’t load contributors", detail = "Tap to retry", onClick = onRetry)
        }
        is ContributorsState.Loaded -> {
            val shown = if (showEveryone) state.people else state.people.take(CONTRIBUTORS_SHOWN)
            items(shown, key = { "person-${it.login}" }) { ContributorRow(it) }
            val hidden = state.people.size - shown.size
            if (hidden > 0) {
                item(key = "more") {
                    OpenPagePill(
                        label = stringResource(Res.string.downloads_show_more, hidden),
                        onClick = onShowEveryone,
                        modifier = Modifier.padding(horizontal = OpenPagePadding, vertical = 8.dp),
                    )
                }
            }
        }
    }
}

private fun LazyListScope.credits() {
    item(key = "video-credits") {
        CommunitySectionTitle(stringResource(Res.string.enhancement_credits_title), Modifier.padding(start = OpenPagePadding, end = OpenPagePadding, top = 12.dp))
    }
    item(key = "anime4k") {
        CommunityLink(
            title = stringResource(Res.string.enhancement_credit_anime4k_title),
            detail = stringResource(Res.string.enhancement_credit_anime4k_body),
            url = "https://github.com/bloc97/Anime4K",
        )
    }
    item(key = "fsrcnnx") {
        CommunityLink(
            title = stringResource(Res.string.enhancement_credit_fsrcnnx_title),
            detail = stringResource(Res.string.enhancement_credit_fsrcnnx_body),
            url = "https://github.com/igv/FSRCNN-TensorFlow/releases/tag/1.1",
        )
    }
    item(key = "github") {
        Spacer(Modifier.height(12.dp))
        CommunityLink(
            title = "Anivio on GitHub",
            detail = "Contribute, report an issue or follow development",
            url = "https://github.com/mdtahseen7/Anivio",
        )
    }
    item(key = "nuvio") {
        CommunityLink(
            title = "Built on Nuvio",
            detail = "Thanks to Nuvio’s creators and upstream contributors",
            url = "https://github.com/NuvioMedia/NuvioMobile",
        )
    }
}

@Composable
private fun ContributorRow(person: Contributor) {
    val uri = LocalUriHandler.current
    CommunityRow(
        title = person.login,
        detail = if (person.contributions == 1) "1 contribution" else "${person.contributions.grouped()} contributions",
        onClick = person.url?.let { url -> { uri.openUri(url) } },
        picture = {
            Box(Modifier.size(48.dp).clip(CircleShape).background(openPageFrosted), contentAlignment = Alignment.Center) {
                CommunityText(person.login.take(1).uppercase(), MaterialTheme.typography.titleMedium)
                AsyncImage(
                    model = person.avatar,
                    contentDescription = "${person.login} profile picture",
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.fillMaxSize(),
                )
            }
        },
    )
}

@Composable
private fun CommunityLink(title: String, detail: String, url: String) {
    val uri = LocalUriHandler.current
    CommunityRow(title = title, detail = detail, onClick = { uri.openUri(url) })
}

@Composable
private fun CommunityRow(
    title: String,
    detail: String,
    onClick: (() -> Unit)?,
    picture: (@Composable () -> Unit)? = null,
) {
    Row(
        Modifier.fillMaxWidth()
            .clickable(enabled = onClick != null) { onClick?.invoke() }
            .padding(horizontal = OpenPagePadding, vertical = 8.dp),
        horizontalArrangement = Arrangement.spacedBy(16.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        picture?.invoke()
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            CommunityText(title, MaterialTheme.typography.titleMedium)
            Text(detail, style = MaterialTheme.nuvioTypeScale.bodySm, color = openPageDetailColor)
        }
        if (onClick != null) Icon(Icons.Rounded.ChevronRight, null, Modifier.size(22.dp), tint = openPageDetailColor)
    }
}

@Composable
internal fun CommunitySectionTitle(text: String, modifier: Modifier = Modifier) {
    Box(modifier.heightIn(min = 44.dp), contentAlignment = Alignment.CenterStart) {
        Text(text, style = MaterialTheme.nuvioTypeScale.bodyMd, fontWeight = FontWeight.SemiBold, color = openPageDetailColor)
    }
}

/** Nothing on an open page sits on a surface, so every text has to bring its own colour. */
@Composable
internal fun CommunityText(text: String, style: TextStyle, modifier: Modifier = Modifier) =
    Text(text, modifier, style = style, color = MaterialTheme.nuvio.colors.textPrimary)

@Composable
internal fun CommunityDetail(text: String) =
    Text(text, style = MaterialTheme.typography.bodyMedium, color = openPageDetailColor)

internal fun Int.grouped(): String = toString().reversed().chunked(3).joinToString(",").reversed()
