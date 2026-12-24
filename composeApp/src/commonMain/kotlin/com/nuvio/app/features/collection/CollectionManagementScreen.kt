package com.nuvio.app.features.collection

import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.ContentPaste
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.Menu
import androidx.compose.material.icons.rounded.MoreHoriz
import androidx.compose.material.icons.rounded.PushPin
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Outline
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.Shadow
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil3.compose.AsyncImage
import com.nuvio.app.core.ui.NuvioModalBottomSheet
import com.nuvio.app.core.ui.NuvioStatusModal
import com.nuvio.app.core.ui.OpenPageHeader
import com.nuvio.app.core.ui.OpenPagePadding
import com.nuvio.app.core.ui.PlatformBackHandler
import com.nuvio.app.core.ui.dismissNuvioBottomSheet
import com.nuvio.app.core.ui.nuvio
import com.nuvio.app.core.ui.nuvioSafeBottomPadding
import com.nuvio.app.core.ui.openPageDetailColor
import com.nuvio.app.core.ui.withDuplicateSafeLazyKeys
import kotlinx.coroutines.launch
import nuvio.composeapp.generated.resources.*
import org.jetbrains.compose.resources.pluralStringResource
import org.jetbrains.compose.resources.stringResource
import sh.calvin.reorderable.ReorderableItem
import sh.calvin.reorderable.rememberReorderableLazyListState

@Composable
fun CollectionManagementScreen(
    onBack: () -> Unit,
    onNavigateToEditor: (String?) -> Unit,
) {
    val collections by CollectionRepository.collections.collectAsState()
    val clipboardManager = LocalClipboardManager.current
    var showImportDialog by remember { mutableStateOf(false) }
    var importText by remember { mutableStateOf("") }
    var importError by remember { mutableStateOf<String?>(null) }
    var showDeleteConfirm by remember { mutableStateOf<String?>(null) }
    var showCopyError by remember { mutableStateOf(false) }
    var actionsFor by remember { mutableStateOf<String?>(null) }
    var arranging by rememberSaveable { mutableStateOf(false) }
    PlatformBackHandler(enabled = arranging) { arranging = false }

    CollectionsPage(
        collections = collections,
        arranging = arranging && collections.isNotEmpty(),
        onBack = { if (arranging) arranging = false else onBack() },
        onDone = { arranging = false },
        onCopy = {
            showCopyError = runCatching {
                clipboardManager.setText(AnnotatedString(CollectionRepository.exportToJson()))
            }.isFailure
        },
        onImport = { showImportDialog = true },
        onNew = { onNavigateToEditor(null) },
        onOpen = { onNavigateToEditor(it) },
        onMore = { actionsFor = it },
        onMove = CollectionRepository::moveByIndex,
    )

    collections.firstOrNull { it.id == actionsFor }?.let { collection ->
        CollectionActionsSheet(
            collection = collection,
            canArrange = collections.size > 1,
            onEdit = { onNavigateToEditor(collection.id) },
            onPin = { CollectionRepository.updateCollection(collection.copy(pinToTop = !collection.pinToTop)) },
            onArrange = { arranging = true },
            onDelete = { showDeleteConfirm = collection.id },
            onDismiss = { actionsFor = null },
        )
    }

    if (showImportDialog) {
        ImportDialog(
            importText = importText,
            importError = importError,
            onTextChange = {
                importText = it
                importError = null
            },
            onConfirm = {
                val result = CollectionRepository.validateJson(importText)
                if (result.valid) {
                    CollectionRepository.importFromJson(importText)
                    showImportDialog = false
                    importText = ""
                    importError = null
                } else {
                    importError = result.error
                }
            },
            onDismiss = {
                showImportDialog = false
                importText = ""
                importError = null
            },
        )
    }

    NuvioStatusModal(
        title = stringResource(Res.string.collections_copy_json),
        message = stringResource(Res.string.collections_copy_json_error),
        isVisible = showCopyError,
        onConfirm = { showCopyError = false },
        onDismiss = { showCopyError = false },
    )

    val deleteId = showDeleteConfirm
    val deleteCollection = deleteId?.let { id -> collections.find { it.id == id } }
    NuvioStatusModal(
        title = stringResource(Res.string.collections_delete_title),
        message = stringResource(Res.string.collections_delete_message, deleteCollection?.title.orEmpty()),
        isVisible = deleteId != null,
        confirmText = stringResource(Res.string.action_delete),
        dismissText = stringResource(Res.string.action_cancel),
        onConfirm = {
            if (deleteId != null) {
                CollectionRepository.removeCollection(deleteId)
            }
            showDeleteConfirm = null
        },
        onDismiss = { showDeleteConfirm = null },
    )
}

private val BandHeight = 152.dp
private val CompactBandHeight = 88.dp
private val BandGap = 5.dp
private val PageMaxWidth = 720.dp

/** Every collection as a band across the page, cut into one slice of artwork for each of its folders. */
@Composable
internal fun CollectionsPage(
    collections: List<Collection>,
    arranging: Boolean,
    onBack: () -> Unit,
    onDone: () -> Unit,
    onCopy: () -> Unit,
    onImport: () -> Unit,
    onNew: () -> Unit,
    onOpen: (String) -> Unit,
    onMore: (String) -> Unit,
    onMove: (Int, Int) -> Unit,
) {
    val colors = MaterialTheme.nuvio.colors
    Box(Modifier.fillMaxSize().background(colors.background)) {
        Column(Modifier.align(Alignment.TopCenter).widthIn(max = PageMaxWidth).fillMaxSize()) {
            if (arranging) {
                Box(contentAlignment = Alignment.CenterEnd) {
                    OpenPageHeader(title = stringResource(Res.string.collections_header), onBack = onBack, endPadding = 110.dp)
                    WhitePill(
                        stringResource(Res.string.action_done), onDone,
                        Modifier.statusBarsPadding().padding(end = OpenPagePadding),
                    )
                }
                Text(
                    stringResource(Res.string.collections_change_order_hint),
                    Modifier.padding(start = OpenPagePadding, end = OpenPagePadding, top = 4.dp, bottom = 14.dp),
                    style = MaterialTheme.typography.bodyMedium, color = openPageDetailColor,
                )
                ArrangeList(collections, onMove)
            } else {
                OpenPageHeader(title = stringResource(Res.string.collections_header), onBack = onBack) {
                    IconButton(onClick = onCopy) {
                        Icon(Icons.Rounded.ContentCopy, stringResource(Res.string.collections_copy_json), tint = colors.textPrimary)
                    }
                    IconButton(onClick = onImport) {
                        Icon(Icons.Rounded.ContentPaste, stringResource(Res.string.collections_import), tint = colors.textPrimary)
                    }
                }
                if (collections.isEmpty()) {
                    Column(
                        Modifier.fillMaxWidth().weight(1f).padding(horizontal = 32.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterVertically),
                    ) {
                        Text(
                            stringResource(Res.string.collections_empty_title), style = MaterialTheme.typography.titleLarge,
                            fontWeight = FontWeight.Bold, color = colors.textPrimary, textAlign = TextAlign.Center,
                        )
                        Text(
                            stringResource(Res.string.collections_empty_subtitle), style = MaterialTheme.typography.bodyLarge,
                            color = openPageDetailColor, textAlign = TextAlign.Center,
                        )
                    }
                } else {
                    val keyed = remember(collections) { collections.withDuplicateSafeLazyKeys { it.id } }
                    LazyColumn(
                        Modifier.fillMaxSize(),
                        contentPadding = PaddingValues(top = 8.dp, bottom = nuvioSafeBottomPadding(104.dp)),
                        verticalArrangement = Arrangement.spacedBy(BandGap),
                    ) {
                        itemsIndexed(keyed, key = { _, item -> item.lazyKey }) { index, item ->
                            CollectionBand(item.value, leansRight = index % 2 == 0, onOpen, onMore)
                        }
                    }
                }
            }
        }
        if (!arranging) {
            Box(
                Modifier.align(Alignment.BottomCenter).fillMaxWidth()
                    .background(Brush.verticalGradient(0f to Color.Transparent, 0.6f to colors.background.copy(alpha = 0.92f)))
                    .padding(top = 40.dp, bottom = nuvioSafeBottomPadding(20.dp)),
                contentAlignment = Alignment.Center,
            ) { WhitePill(stringResource(Res.string.collections_new), onNew, icon = Icons.Rounded.Add) }
        }
    }
}

@Composable
private fun WhitePill(label: String, onClick: () -> Unit, modifier: Modifier = Modifier, icon: ImageVector? = null) {
    val colors = MaterialTheme.nuvio.colors
    Row(
        modifier.clip(CircleShape).background(colors.textPrimary).clickable(role = Role.Button, onClick = onClick)
            .heightIn(min = if (icon == null) 40.dp else 52.dp).padding(horizontal = if (icon == null) 18.dp else 26.dp),
        horizontalArrangement = Arrangement.spacedBy(10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (icon != null) Icon(icon, null, Modifier.size(22.dp), tint = colors.background)
        Text(
            label, style = if (icon == null) MaterialTheme.typography.labelLarge else MaterialTheme.typography.titleMedium,
            fontWeight = FontWeight.SemiBold, color = colors.background, maxLines = 1,
        )
    }
}

@Composable
private fun CollectionBand(collection: Collection, leansRight: Boolean, onOpen: (String) -> Unit, onMore: (String) -> Unit) {
    Box(
        Modifier.fillMaxWidth().height(BandHeight)
            .clickable(onClickLabel = stringResource(Res.string.action_edit)) { onOpen(collection.id) },
    ) {
        FolderSlices(collection, leansRight, BandHeight)
        Box(
            Modifier.fillMaxSize().background(
                Brush.verticalGradient(0.3f to Color.Transparent, 1f to Color.Black.copy(alpha = 0.78f)),
            ),
        )
        Row(
            Modifier.align(Alignment.BottomStart).fillMaxWidth().padding(start = OpenPagePadding, end = 12.dp, bottom = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(Modifier.weight(1f)) {
                BandTitle(collection, 25)
                Text(
                    collection.folders.joinToString(", ") { it.title }
                        .ifBlank { stringResource(Res.string.collections_editor_folder_empty_title) },
                    style = MaterialTheme.typography.bodyMedium.copy(shadow = BandTextShadow),
                    color = Color.White.copy(alpha = 0.86f), maxLines = 1, overflow = TextOverflow.Ellipsis,
                )
            }
            IconButton(onClick = { onMore(collection.id) }) {
                Box(
                    Modifier.size(38.dp).clip(CircleShape).background(Color.Black.copy(alpha = 0.42f)),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(
                        Icons.Rounded.MoreHoriz, stringResource(Res.string.collections_more, collection.title),
                        Modifier.size(22.dp), tint = Color.White,
                    )
                }
            }
        }
    }
}

private val BandTextShadow = Shadow(Color.Black.copy(alpha = 0.6f), blurRadius = 12f)

@Composable
private fun BandTitle(collection: Collection, size: Int, modifier: Modifier = Modifier) {
    Row(modifier, verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(
            collection.title, Modifier.weight(1f, fill = false),
            style = TextStyle(shadow = BandTextShadow).let {
                MaterialTheme.typography.headlineLarge.merge(it).copy(fontSize = size.sp, lineHeight = (size + 5).sp)
            },
            fontWeight = FontWeight.Bold, color = Color.White, maxLines = 1, overflow = TextOverflow.Ellipsis,
        )
        if (collection.pinToTop) {
            Icon(Icons.Rounded.PushPin, stringResource(Res.string.collections_pinned), Modifier.size(18.dp), tint = Color.White)
        }
    }
}

/** What one slice shows: a picture, else an emoji, else only its color. */
internal data class BandSlice(val imageUrl: String?, val emoji: String?, val seed: String)

private const val MAX_SLICES = 5

internal fun bandSlices(collection: Collection): List<BandSlice> {
    fun String?.orNone() = this?.takeIf { it.isNotBlank() }
    if (collection.folders.isEmpty()) return listOf(BandSlice(collection.backdropImageUrl.orNone(), null, collection.title))
    return collection.folders.take(MAX_SLICES).map { folder ->
        BandSlice(folder.coverImageUrl.orNone() ?: folder.heroBackdropUrl.orNone(), folder.coverEmoji.orNone(), folder.title)
    }
}

@Composable
private fun FolderSlices(collection: Collection, leansRight: Boolean, height: Dp) {
    val slices = remember(collection) { bandSlices(collection) }
    BoxWithConstraints(Modifier.fillMaxWidth().height(height).clipToBounds()) {
        val slant = height * 0.3f
        val step = maxWidth / slices.size
        slices.forEachIndexed { index, slice ->
            val first = index == 0
            val last = index == slices.lastIndex
            // Neighbors overlap by the slant, and each is cut along it.
            val start = if (first) 0.dp else step * index - slant / 2
            val end = if (last) maxWidth else step * (index + 1) + slant / 2
            Box(
                Modifier.offset(x = start).size(end - start, height)
                    .clip(SliceShape(slant, leansRight, cutStart = !first, cutEnd = !last))
                    .background(sliceColors(slice.seed)),
                contentAlignment = Alignment.Center,
            ) {
                if (slice.imageUrl != null) {
                    AsyncImage(slice.imageUrl, null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
                } else if (slice.emoji != null) {
                    Text(slice.emoji, Modifier.padding(bottom = height * 0.3f), fontSize = (height.value * 0.3f).sp, maxLines = 1)
                }
            }
        }
    }
}

/** A dark color of its own for a folder without a picture. */
private fun sliceColors(seed: String): Brush {
    val hue = seed.hashCode().mod(360).toFloat()
    return Brush.verticalGradient(listOf(Color.hsl(hue, 0.30f, 0.30f), Color.hsl((hue + 40f) % 360f, 0.34f, 0.12f)))
}

/** A slice with slanted cuts on the sides where it meets another one, half a gap away from it. */
private class SliceShape(
    private val slant: Dp,
    private val leansRight: Boolean,
    private val cutStart: Boolean,
    private val cutEnd: Boolean,
) : Shape {
    override fun createOutline(size: Size, layoutDirection: LayoutDirection, density: Density): Outline {
        val cut = with(density) { slant.toPx() }
        val gap = with(density) { 2.dp.toPx() }
        val startTop = if (!cutStart) 0f else gap + if (leansRight) cut else 0f
        val startBottom = if (!cutStart) 0f else gap + if (leansRight) 0f else cut
        val endTop = if (!cutEnd) size.width else size.width - gap - if (leansRight) 0f else cut
        val endBottom = if (!cutEnd) size.width else size.width - gap - if (leansRight) cut else 0f
        return Outline.Generic(
            Path().apply {
                moveTo(startTop, 0f)
                lineTo(endTop, 0f)
                lineTo(endBottom, size.height)
                lineTo(startBottom, size.height)
                close()
            },
        )
    }

    override fun equals(other: Any?): Boolean = other is SliceShape && slant == other.slant &&
        leansRight == other.leansRight && cutStart == other.cutStart && cutEnd == other.cutEnd

    override fun hashCode(): Int = listOf(slant, leansRight, cutStart, cutEnd).hashCode()
}

@Composable
private fun ArrangeList(collections: List<Collection>, onMove: (Int, Int) -> Unit) {
    val haptic = LocalHapticFeedback.current
    val listState = rememberLazyListState()
    val keyed = remember(collections) { collections.withDuplicateSafeLazyKeys { it.id } }
    // A band keeps its slant while it moves.
    val leans = remember { keyed.mapIndexed { index, item -> item.lazyKey to (index % 2 == 0) }.toMap() }
    val reorderState = rememberReorderableLazyListState(listState) { from, to ->
        onMove(from.index, to.index)
        haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
    }
    LazyColumn(
        Modifier.fillMaxSize(),
        state = listState,
        contentPadding = PaddingValues(bottom = nuvioSafeBottomPadding(24.dp)),
        verticalArrangement = Arrangement.spacedBy(BandGap),
    ) {
        itemsIndexed(keyed, key = { _, item -> item.lazyKey }) { _, item ->
            ReorderableItem(reorderState, key = item.lazyKey) { dragging ->
                val lift by animateFloatAsState(if (dragging) 1f else 0f, label = "collection_lift")
                val corner by animateDpAsState(if (dragging) 20.dp else 0.dp, label = "collection_corner")
                Box(
                    Modifier.fillMaxWidth().height(CompactBandHeight)
                        .graphicsLayer {
                            rotationZ = 1.6f * lift
                            scaleX = 1f - 0.05f * lift
                            scaleY = 1f - 0.05f * lift
                        }
                        .clip(RoundedCornerShape(corner)),
                    contentAlignment = Alignment.CenterStart,
                ) {
                    FolderSlices(item.value, leans[item.lazyKey] ?: true, CompactBandHeight)
                    Box(
                        Modifier.fillMaxSize().background(
                            Brush.horizontalGradient(
                                0f to Color.Black.copy(alpha = 0.55f), 0.5f to Color.Black.copy(alpha = 0.25f),
                                1f to Color.Black.copy(alpha = 0.6f),
                            ),
                        ),
                    )
                    Row(
                        Modifier.fillMaxWidth().padding(start = OpenPagePadding, end = 10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        BandTitle(item.value, 21, Modifier.weight(1f))
                        IconButton(
                            onClick = {},
                            modifier = Modifier.draggableHandle(
                                onDragStarted = { haptic.performHapticFeedback(HapticFeedbackType.LongPress) },
                                onDragStopped = { haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove) },
                            ),
                        ) { Icon(Icons.Rounded.Menu, stringResource(Res.string.action_reorder), tint = Color.White) }
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun CollectionActionsSheet(
    collection: Collection,
    canArrange: Boolean,
    onEdit: () -> Unit,
    onPin: () -> Unit,
    onArrange: () -> Unit,
    onDelete: () -> Unit,
    onDismiss: () -> Unit,
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val scope = rememberCoroutineScope()
    fun closeThen(action: () -> Unit) {
        scope.launch {
            dismissNuvioBottomSheet(sheetState = sheetState, onDismiss = onDismiss)
            action()
        }
    }
    NuvioModalBottomSheet(onDismissRequest = onDismiss, sheetState = sheetState) {
        CollectionActions(
            collection = collection,
            canArrange = canArrange,
            onEdit = { closeThen(onEdit) },
            onPin = { closeThen(onPin) },
            onArrange = { closeThen(onArrange) },
            onDelete = { closeThen(onDelete) },
        )
    }
}

@Composable
internal fun CollectionActions(
    collection: Collection,
    canArrange: Boolean,
    onEdit: () -> Unit,
    onPin: () -> Unit,
    onArrange: () -> Unit,
    onDelete: () -> Unit,
) {
    val colors = MaterialTheme.nuvio.colors
    Column(Modifier.fillMaxWidth().padding(top = 8.dp, bottom = nuvioSafeBottomPadding(16.dp))) {
        val folders = pluralStringResource(Res.plurals.collections_folders, collection.folders.size, collection.folders.size)
        Text(
            collection.title, Modifier.padding(horizontal = 24.dp), style = MaterialTheme.typography.titleLarge,
            fontWeight = FontWeight.Bold, color = colors.textPrimary, maxLines = 2, overflow = TextOverflow.Ellipsis,
        )
        Text(
            if (collection.pinToTop) stringResource(Res.string.collections_folders_pinned, folders) else folders,
            Modifier.padding(start = 24.dp, end = 24.dp, top = 2.dp, bottom = 12.dp),
            style = MaterialTheme.typography.bodyMedium, color = openPageDetailColor,
        )
        ActionRow(Icons.Rounded.Edit, stringResource(Res.string.action_edit), colors.textPrimary, onEdit)
        ActionRow(
            Icons.Rounded.PushPin,
            stringResource(if (collection.pinToTop) Res.string.collections_unpin else Res.string.collections_pin),
            colors.textPrimary, onPin,
        )
        if (canArrange) {
            ActionRow(Icons.Rounded.Menu, stringResource(Res.string.collections_change_order), colors.textPrimary, onArrange)
        }
        ActionRow(Icons.Rounded.Delete, stringResource(Res.string.action_delete), colors.danger, onDelete)
    }
}

@Composable
private fun ActionRow(icon: ImageVector, label: String, ink: Color, onClick: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().clickable(role = Role.Button, onClick = onClick).heightIn(min = 54.dp).padding(horizontal = 24.dp),
        horizontalArrangement = Arrangement.spacedBy(20.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(icon, null, Modifier.size(24.dp), tint = ink)
        Text(label, style = MaterialTheme.typography.bodyLarge, fontWeight = FontWeight.Medium, color = ink)
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun ImportDialog(
    importText: String,
    importError: String?,
    onTextChange: (String) -> Unit,
    onConfirm: () -> Unit,
    onDismiss: () -> Unit,
) {
    androidx.compose.material3.BasicAlertDialog(
        onDismissRequest = onDismiss,
    ) {
        Surface(
            modifier = Modifier.fillMaxWidth(),
            color = MaterialTheme.colorScheme.surface,
            shape = RoundedCornerShape(24.dp),
        ) {
            Column(modifier = Modifier.padding(20.dp)) {
                Text(
                    text = stringResource(Res.string.collections_import_header),
                    style = MaterialTheme.typography.titleLarge,
                    color = MaterialTheme.colorScheme.onSurface,
                )
                Spacer(modifier = Modifier.height(8.dp))
                Text(
                    text = stringResource(Res.string.collections_import_paste_description),
                    style = MaterialTheme.typography.bodyLarge,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Spacer(modifier = Modifier.height(12.dp))
                OutlinedTextField(
                    value = importText,
                    onValueChange = onTextChange,
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(160.dp),
                    placeholder = {
                        Text(
                            stringResource(Res.string.collections_import_json_placeholder),
                            style = MaterialTheme.typography.bodyLarge,
                        )
                    },
                    isError = importError != null,
                    supportingText = importError?.let {
                        { Text(it, color = MaterialTheme.colorScheme.error) }
                    },
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
                    keyboardActions = KeyboardActions(onDone = { onConfirm() }),
                    maxLines = 10,
                    shape = RoundedCornerShape(14.dp),
                    textStyle = MaterialTheme.typography.bodyLarge.copy(
                        color = MaterialTheme.colorScheme.onSurface,
                    ),
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedBorderColor = MaterialTheme.colorScheme.outline,
                        unfocusedBorderColor = MaterialTheme.colorScheme.outline,
                        focusedContainerColor = MaterialTheme.colorScheme.surfaceVariant,
                        unfocusedContainerColor = MaterialTheme.colorScheme.surfaceVariant,
                        cursorColor = MaterialTheme.colorScheme.primary,
                    ),
                )
                Spacer(modifier = Modifier.height(18.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.End,
                ) {
                    androidx.compose.material3.Button(
                        onClick = onDismiss,
                        shape = RoundedCornerShape(16.dp),
                        colors = androidx.compose.material3.ButtonDefaults.buttonColors(
                            containerColor = MaterialTheme.colorScheme.surfaceVariant,
                            contentColor = MaterialTheme.colorScheme.onSurface,
                        ),
                    ) {
                        Text(stringResource(Res.string.action_cancel))
                    }
                    Spacer(modifier = Modifier.width(10.dp))
                    androidx.compose.material3.Button(
                        onClick = onConfirm,
                        enabled = importText.isNotBlank(),
                        shape = RoundedCornerShape(16.dp),
                    ) {
                        Text(stringResource(Res.string.action_import))
                    }
                }
            }
        }
    }
}
