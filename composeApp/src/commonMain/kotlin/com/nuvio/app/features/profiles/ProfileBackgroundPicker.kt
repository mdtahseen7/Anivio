package com.nuvio.app.features.profiles

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import coil3.compose.AsyncImage
import coil3.compose.LocalPlatformContext
import coil3.request.CachePolicy
import coil3.request.ImageRequest
import coil3.request.crossfade
import com.nuvio.app.core.ui.OpenPagePadding
import com.nuvio.app.core.ui.nuvio
import com.nuvio.app.core.ui.openPageFrosted
import com.nuvio.app.features.membership.ProfileBackgroundCatalogItem
import nuvio.composeapp.generated.resources.Res
import nuvio.composeapp.generated.resources.profile_background_custom
import nuvio.composeapp.generated.resources.profile_background_normal
import nuvio.composeapp.generated.resources.profile_banner_selected
import nuvio.composeapp.generated.resources.profile_edit_no_banner
import org.jetbrains.compose.resources.stringResource

@Composable
internal fun ProfileBackgroundPicker(
    backgrounds: List<ProfileBackgroundCatalogItem>,
    selectedBackgroundId: String?,
    selectedBackgroundUrl: String?,
    customBackgroundUrl: String?,
    standardBackgroundColor: Color,
    onSelectionChange: (String?, String?) -> Unit,
    modifier: Modifier = Modifier,
) {
    LazyRow(
        modifier = modifier.fillMaxWidth(),
        contentPadding = PaddingValues(horizontal = OpenPagePadding),
        horizontalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        item(key = "normal") {
            ProfileBackgroundItem(
                label = stringResource(Res.string.profile_background_normal),
                isSelected = selectedBackgroundId == null && selectedBackgroundUrl == null,
                onClick = { onSelectionChange(null, null) },
            ) {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .background(
                            Brush.verticalGradient(
                                listOf(
                                    lerp(MaterialTheme.colorScheme.surface, standardBackgroundColor, 0.3f),
                                    lerp(MaterialTheme.colorScheme.background, standardBackgroundColor, 0.14f),
                                    MaterialTheme.colorScheme.background,
                                ),
                            ),
                        ),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        stringResource(Res.string.profile_edit_no_banner),
                        style = MaterialTheme.typography.labelLarge,
                        fontWeight = FontWeight.SemiBold,
                        color = MaterialTheme.nuvio.colors.textPrimary,
                    )
                }
            }
        }
        val customImageUrl = customBackgroundUrl?.trim()?.takeIf { it.isNotBlank() }
        if (customImageUrl != null && backgrounds.none { it.landscapeImageUrl == customImageUrl }) {
            item(key = "custom") {
                ProfileBackgroundItem(
                    label = stringResource(
                        if (selectedBackgroundUrl == customImageUrl) Res.string.profile_banner_selected
                        else Res.string.profile_background_custom,
                    ),
                    isSelected = selectedBackgroundId == null && selectedBackgroundUrl == customImageUrl,
                    onClick = { onSelectionChange(null, customImageUrl) },
                ) {
                    val context = LocalPlatformContext.current
                    AsyncImage(
                        model = ImageRequest.Builder(context)
                            .data(customImageUrl)
                            .memoryCacheKey("custom-profile-background-$customImageUrl")
                            .diskCacheKey("custom-profile-background-$customImageUrl")
                            .diskCachePolicy(CachePolicy.ENABLED)
                            .crossfade(true)
                            .build(),
                        contentDescription = null,
                        modifier = Modifier.fillMaxSize(),
                        contentScale = ContentScale.Crop,
                    )
                }
            }
        }
        items(backgrounds, key = ProfileBackgroundCatalogItem::id) { background ->
            ProfileBackgroundItem(
                label = background.displayName,
                isSelected = if (selectedBackgroundUrl != null) {
                    selectedBackgroundUrl == background.landscapeImageUrl
                } else {
                    selectedBackgroundId == background.id
                },
                onClick = {
                    if (background.landscapeImageUrl != null) onSelectionChange(null, background.landscapeImageUrl)
                    else onSelectionChange(background.id, null)
                },
            ) {
                AsyncImage(
                    model = background.landscapeImageBytes ?: background.landscapeImageUrl,
                    contentDescription = null,
                    modifier = Modifier.fillMaxSize(),
                    contentScale = ContentScale.Crop,
                )
            }
        }
    }
}

@Composable
private fun ProfileBackgroundItem(
    label: String,
    isSelected: Boolean,
    onClick: () -> Unit,
    content: @Composable BoxScope.() -> Unit,
) {
    Box(
        Modifier.size(width = 140.dp, height = 82.dp)
            .then(if (isSelected) Modifier.border(3.5.dp, MaterialTheme.nuvio.colors.textPrimary, RoundedCornerShape(18.dp)) else Modifier)
            .padding(4.dp).clip(RoundedCornerShape(14.dp)).background(openPageFrosted)
            .selectable(selected = isSelected, role = Role.RadioButton, onClick = onClick)
            .semantics { contentDescription = label },
        content = content,
    )
}
