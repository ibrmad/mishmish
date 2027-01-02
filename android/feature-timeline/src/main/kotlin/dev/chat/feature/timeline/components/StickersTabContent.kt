package dev.chat.feature.timeline.components

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.itemsIndexed as gridItemsIndexed
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.input.TextFieldLineLimits
import androidx.compose.foundation.text.input.rememberTextFieldState
import androidx.compose.foundation.text.input.setTextAndPlaceCursorAtEnd
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil3.compose.AsyncImage
import com.adamglin.PhosphorIcons
import com.adamglin.phosphoricons.Bold
import com.adamglin.phosphoricons.Fill
import com.adamglin.phosphoricons.Regular
import com.adamglin.phosphoricons.bold.ArrowLeft
import com.adamglin.phosphoricons.bold.Plus
import com.adamglin.phosphoricons.bold.X
import com.adamglin.phosphoricons.fill.Clock
import com.adamglin.phosphoricons.fill.Star
import com.adamglin.phosphoricons.regular.Clock
import com.adamglin.phosphoricons.regular.MagnifyingGlass
import com.adamglin.phosphoricons.regular.Star
import dev.chat.core.design.components.ChatHaptics
import dev.chat.core.design.components.ChatMotion
import dev.chat.core.design.components.FocusLiftWell
import dev.chat.core.design.components.TactileFeedback
import dev.chat.core.design.components.chatMotionSpec
import dev.chat.core.design.components.mirrorInRtl
import dev.chat.core.design.components.rememberReducedMotion
import dev.chat.core.design.components.tactileClickable
import dev.chat.core.design.theme.LocalChatPalette
import dev.chat.core.rust.media.MatrixMediaRequest
import dev.chat.core.rust.model.StickerPackUi
import dev.chat.core.rust.model.StickerUi
import kotlinx.collections.immutable.ImmutableList

private const val RAIL_ID_RECENT = "__recent__"
private const val RAIL_ID_FAVORITES = "__favorites__"

@Immutable
private data class PackRailEntry(
    val id: String,
    val title: String,
    val emoji: String? = null,
    val avatarMxc: String? = null,
    val isRecent: Boolean = false,
    val isFavorites: Boolean = false,
    val pack: StickerPackUi? = null,
)

@Composable
internal fun StickersTabContent(
    packs: ImmutableList<StickerPackUi>,
    recentStickers: ImmutableList<StickerUi>,
    favoriteStickers: ImmutableList<StickerUi>,
    resolveLottieStickerJson: (suspend (MatrixMediaRequest) -> String?)?,
    bottomContentPadding: androidx.compose.ui.unit.Dp = 66.dp,
    onRequestExpand: () -> Unit,
    onSelectSticker: (StickerUi, String) -> Unit,
    onPreviewSticker: (ExpressionPreviewItem.Sticker) -> Unit,
    onLaunchStudioForPack: (packId: String, packName: String) -> Unit,
    modifier: Modifier = Modifier,
) {
    val palette = LocalChatPalette.current
    val reduced = rememberReducedMotion()
    var searchOpen by remember { mutableStateOf(false) }
    var searchQuery by remember { mutableStateOf("") }
    BackHandler(enabled = searchOpen) {
        searchQuery = ""
        searchOpen = false
    }
    val favoriteKeys = remember(favoriteStickers) { favoriteStickers.map { it.stableKey }.toSet() }

    val railEntries = remember(packs, recentStickers.isNotEmpty()) {
        buildList {
            if (recentStickers.isNotEmpty()) {
                add(PackRailEntry(id = RAIL_ID_RECENT, title = "Recent", isRecent = true))
            }
            add(PackRailEntry(id = RAIL_ID_FAVORITES, title = "Favorites", isFavorites = true))
            packs.forEach { pack ->
                add(
                    PackRailEntry(
                        id = "pack_${pack.packId}",
                        title = pack.displayName,
                        emoji = pack.iconEmoji,
                        avatarMxc = pack.avatarMxc,
                        pack = pack,
                    ),
                )
            }
        }
    }

    var selectedRailId by remember {
        mutableStateOf(
            when {
                recentStickers.isNotEmpty() -> RAIL_ID_RECENT
                packs.isNotEmpty() -> "pack_${packs.first().packId}"
                else -> RAIL_ID_FAVORITES
            },
        )
    }

    val activeEntry = remember(railEntries, selectedRailId) {
        railEntries.find { it.id == selectedRailId }
            ?: railEntries.firstOrNull { it.pack != null }
            ?: railEntries.firstOrNull()
    }

    val railListState = rememberLazyListState()
    LaunchedEffect(activeEntry?.id, railEntries.size) {
        val idx = railEntries.indexOfFirst { it.id == activeEntry?.id }
        if (idx >= 0) {
            val visible = railListState.layoutInfo.visibleItemsInfo
            val target = visible.find { it.index == idx }
            val fullyVisible = target != null &&
                target.offset >= railListState.layoutInfo.viewportStartOffset &&
                target.offset + target.size <= railListState.layoutInfo.viewportEndOffset
            if (!fullyVisible) {
                if (reduced) railListState.scrollToItem(idx) else railListState.animateScrollToItem(idx)
            }
        }
    }

    val searchMatches = remember(searchQuery, packs, favoriteStickers) {
        val q = searchQuery.trim().lowercase()
        if (q.isEmpty()) {
            emptyList()
        } else {
            val seen = HashSet<String>()
            buildList {
                favoriteStickers.forEach { st ->
                    if (st.matchesSearch(q) && seen.add(st.stableKey)) {
                        add(Triple(st, "Favorites", null as StickerPackUi?))
                    }
                }
                packs.forEach { pack ->
                    val packMatches = pack.displayName.lowercase().contains(q)
                    pack.stickers.forEach { st ->
                        if ((packMatches || st.matchesSearch(q)) && seen.add(st.stableKey)) {
                            add(Triple(st, pack.displayName, pack))
                        }
                    }
                }
            }
        }
    }

    Column(modifier = modifier.fillMaxSize()) {
        // Unified compact top bar: morphs smoothly between [Search | Pack Rail] and inline Search Field
        AnimatedContent(
            targetState = searchOpen,
            transitionSpec = {
                if (reduced) {
                    fadeIn(tween(1)) togetherWith fadeOut(tween(1))
                } else {
                    fadeIn(tween(140, easing = ChatMotion.EaseOutQuint))
                        .togetherWith(fadeOut(tween(90)))
                }
            },
            label = "sticker_topbar_mode",
        ) { isSearching ->
            if (isSearching) {
                TraySearchField(
                    query = searchQuery,
                    placeholder = "Search stickers or emoji",
                    onQueryChange = { searchQuery = it },
                    onFocused = onRequestExpand,
                    onBack = {
                        searchQuery = ""
                        searchOpen = false
                    },
                    autoFocus = true,
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 2.dp),
                )
            } else {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(start = 10.dp, end = 6.dp, top = 0.dp, bottom = 2.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Box(
                        modifier = Modifier
                            .size(48.dp)
                            .clip(CircleShape)
                            .tactileClickable(
                                onClick = {
                                    onRequestExpand()
                                    searchOpen = true
                                },
                                feedback = TactileFeedback.Tap,
                                pressedScale = 0.88f,
                            ),
                        contentAlignment = Alignment.Center,
                    ) {
                        Box(
                            modifier = Modifier
                                .size(36.dp)
                                .clip(CircleShape)
                                .background(palette.subtleSurface),
                            contentAlignment = Alignment.Center,
                        ) {
                            Icon(
                                imageVector = PhosphorIcons.Regular.MagnifyingGlass,
                                contentDescription = "Search stickers",
                                tint = palette.secondaryText,
                                modifier = Modifier.size(17.dp),
                            )
                        }
                    }

                    Box(
                        modifier = Modifier
                            .padding(horizontal = 4.dp)
                            .width(1.dp)
                            .height(20.dp)
                            .background(palette.divider),
                    )

                    LazyRow(
                        state = railListState,
                        contentPadding = PaddingValues(horizontal = 4.dp),
                        horizontalArrangement = Arrangement.spacedBy(2.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier
                            .weight(1f)
                            .selectableGroup(),
                    ) {
                        itemsIndexed(railEntries, key = { _, e -> e.id }) { _, entry ->
                            val selected = entry.id == activeEntry?.id
                            PackRailIconButton(
                                entry = entry,
                                selected = selected,
                                onClick = { selectedRailId = entry.id },
                            )
                        }
                    }
                }
            }
        }

        val gridStateKey = if (searchQuery.isNotBlank()) "search" else activeEntry?.id ?: "empty"
        AnimatedContent(
            targetState = gridStateKey,
            transitionSpec = {
                if (reduced) {
                    fadeIn(tween(1)) togetherWith fadeOut(tween(1))
                } else {
                    fadeIn(tween(140, easing = ChatMotion.EaseOutQuint))
                        .togetherWith(fadeOut(tween(90)))
                }
            },
            label = "sticker_grid_transition",
            modifier = Modifier.weight(1f),
        ) { targetKey ->
            if (targetKey == "search") {
                if (searchMatches.isEmpty()) {
                    TrayEmptyState(
                        title = "No stickers match \"${searchQuery.trim()}\"",
                        subtitle = "Try another word or emoji.",
                        actionLabel = "Clear search",
                        onAction = { searchQuery = "" },
                        bottomContentPadding = bottomContentPadding + 12.dp,
                    )
                } else {
                    LazyVerticalGrid(
                        columns = GridCells.Fixed(5),
                        contentPadding = PaddingValues(start = 10.dp, end = 10.dp, top = 2.dp, bottom = bottomContentPadding),
                        verticalArrangement = Arrangement.spacedBy(4.dp),
                        horizontalArrangement = Arrangement.spacedBy(4.dp),
                        modifier = Modifier.fillMaxSize(),
                    ) {
                        gridItemsIndexed(
                            items = searchMatches,
                            key = { idx, (st, _, _) -> "search_${idx}_${st.stableKey}" },
                            contentType = { _, _ -> "sticker_tile" },
                        ) { _, (sticker, packTitle, packRef) ->
                            StickerGridTile(
                                sticker = sticker,
                                resolveLottieStickerJson = resolveLottieStickerJson,
                                onTap = { onSelectSticker(sticker, packTitle) },
                                onLongPress = {
                                    onPreviewSticker(
                                        ExpressionPreviewItem.Sticker(
                                            sticker = sticker,
                                            packId = packRef?.packId,
                                            packName = packTitle,
                                            isCustomPack = packRef?.isCustom == true,
                                            isFavorite = sticker.stableKey in favoriteKeys,
                                        ),
                                    )
                                },
                            )
                        }
                    }
                }
            } else {
                val targetEntry = railEntries.find { it.id == targetKey }
                val displayedStickers: List<StickerUi> = when {
                    targetEntry?.isRecent == true -> recentStickers
                    targetEntry?.isFavorites == true -> favoriteStickers
                    else -> targetEntry?.pack?.stickers.orEmpty()
                }
                val activePack = targetEntry?.pack
                val sectionTitle = targetEntry?.title.orEmpty()

                if (displayedStickers.isEmpty() && activePack?.isCustom != true) {
                    TrayEmptyState(
                        title = if (targetEntry?.isFavorites == true) "No favorite stickers yet" else "No stickers here yet",
                        subtitle = if (targetEntry?.isFavorites == true) {
                            "Hold any sticker in chat or in a pack to save it here."
                        } else {
                            "Tap + to make a sticker from your photos."
                        },
                        actionLabel = if (targetEntry?.isFavorites == true) null else "Create sticker",
                        onAction = {
                            onLaunchStudioForPack("my_stickers", "My Stickers")
                        },
                        bottomContentPadding = bottomContentPadding + 12.dp,
                    )
                } else {
                    LazyVerticalGrid(
                        columns = GridCells.Fixed(5),
                        contentPadding = PaddingValues(start = 10.dp, end = 10.dp, top = 0.dp, bottom = bottomContentPadding),
                        verticalArrangement = Arrangement.spacedBy(4.dp),
                        horizontalArrangement = Arrangement.spacedBy(4.dp),
                        modifier = Modifier.fillMaxSize(),
                    ) {
                        if (sectionTitle.isNotEmpty()) {
                            item(key = "section_header_$targetKey", span = { GridItemSpan(maxLineSpan) }) {
                                Text(
                                    text = sectionTitle,
                                    style = MaterialTheme.typography.labelSmall,
                                    fontWeight = FontWeight.SemiBold,
                                    color = palette.secondaryText,
                                    modifier = Modifier.padding(start = 4.dp, top = 2.dp, bottom = 2.dp),
                                )
                            }
                        }

                        if (activePack?.isCustom == true) {
                            item(key = "add_custom_${activePack.packId}") {
                                Surface(
                                    shape = RoundedCornerShape(16.dp),
                                    color = palette.accentSoft,
                                    border = BorderStroke(1.dp, palette.accent.copy(alpha = 0.28f)),
                                    modifier = Modifier
                                        .aspectRatio(1f)
                                        .clip(RoundedCornerShape(16.dp))
                                        .tactileClickable(
                                            onClick = {
                                                onLaunchStudioForPack(activePack.packId, activePack.displayName)
                                            },
                                            feedback = TactileFeedback.Confirm,
                                            pressedScale = 0.88f,
                                        ),
                                ) {
                                    Box(
                                        modifier = Modifier.fillMaxSize(),
                                        contentAlignment = Alignment.Center,
                                    ) {
                                        Icon(
                                            imageVector = PhosphorIcons.Bold.Plus,
                                            contentDescription = "Add sticker",
                                            tint = palette.accentContent,
                                            modifier = Modifier.size(22.dp),
                                        )
                                    }
                                }
                            }
                        }

                        gridItemsIndexed(
                            items = displayedStickers,
                            key = { idx, st -> "${targetKey}_${idx}_${st.stableKey}" },
                            contentType = { _, _ -> "sticker_tile" },
                        ) { _, sticker ->
                            StickerGridTile(
                                sticker = sticker,
                                resolveLottieStickerJson = resolveLottieStickerJson,
                                onTap = { onSelectSticker(sticker, sectionTitle) },
                                onLongPress = {
                                    onPreviewSticker(
                                        ExpressionPreviewItem.Sticker(
                                            sticker = sticker,
                                            packId = activePack?.packId,
                                            packName = sectionTitle,
                                            isCustomPack = activePack?.isCustom == true,
                                            isFavorite = sticker.stableKey in favoriteKeys,
                                        ),
                                    )
                                },
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun PackRailIconButton(
    entry: PackRailEntry,
    selected: Boolean,
    onClick: () -> Unit,
) {
    val palette = LocalChatPalette.current
    val bgColor by animateColorAsState(
        targetValue = if (selected) palette.accentSoft else Color.Transparent,
        animationSpec = chatMotionSpec(ChatMotion.ease(160)),
        label = "pack_rail_bg",
    )
    val iconTint by animateColorAsState(
        targetValue = if (selected) palette.accentContent else palette.secondaryText,
        animationSpec = chatMotionSpec(ChatMotion.ease(160)),
        label = "pack_rail_tint",
    )
    val avatarReq = remember(entry.avatarMxc) {
        entry.avatarMxc?.takeIf { it.startsWith("mxc://") }?.let {
            MatrixMediaRequest(mxcUri = it, isThumbnail = true, widthPx = 96, heightPx = 96)
        }
    }

    val tabDescription = when {
        entry.isRecent -> "Recent stickers"
        entry.isFavorites -> "Favorite stickers"
        else -> entry.title
    }

    Box(
        modifier = Modifier
            .size(48.dp)
            .clip(CircleShape)
            .tactileClickable(
                onClick = onClick,
                role = Role.Tab,
                pressedScale = 0.88f,
            )
            .semantics(mergeDescendants = true) {
                this.selected = selected
                contentDescription = tabDescription
            },
        contentAlignment = Alignment.Center,
    ) {
        Box(
            modifier = Modifier
                .size(36.dp)
                .clip(CircleShape)
                .background(bgColor),
            contentAlignment = Alignment.Center,
        ) {
            when {
                entry.isRecent -> Icon(
                    imageVector = if (selected) PhosphorIcons.Fill.Clock else PhosphorIcons.Regular.Clock,
                    contentDescription = null,
                    tint = iconTint,
                    modifier = Modifier.size(18.dp),
                )

                entry.isFavorites -> Icon(
                    imageVector = if (selected) PhosphorIcons.Fill.Star else PhosphorIcons.Regular.Star,
                    contentDescription = null,
                    tint = iconTint,
                    modifier = Modifier.size(18.dp),
                )

                avatarReq != null -> AsyncImage(
                    model = avatarReq,
                    contentDescription = null,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier
                        .size(26.dp)
                        .clip(CircleShape),
                )

                else -> Text(
                    text = entry.emoji ?: "✨",
                    fontSize = 18.sp,
                    modifier = Modifier.clearAndSetSemantics {},
                )
            }
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun StickerGridTile(
    sticker: StickerUi,
    resolveLottieStickerJson: (suspend (MatrixMediaRequest) -> String?)?,
    onTap: () -> Unit,
    onLongPress: () -> Unit,
) {
    val reduced = rememberReducedMotion()
    val view = LocalView.current
    val interactionSource = remember { MutableInteractionSource() }
    val pressed by interactionSource.collectIsPressedAsState()
    val scale by animateFloatAsState(
        targetValue = if (pressed && !reduced) 0.84f else 1f,
        animationSpec = chatMotionSpec(ChatMotion.ease(120)),
        label = "sticker_press_scale",
    )

    val mediaReq = remember(sticker.mxcUri, sticker.encryptedFileJson) {
        if (sticker.mxcUri.startsWith("mxc://") && !sticker.mxcUri.startsWith("mxc://local/")) {
            MatrixMediaRequest(
                mxcUri = sticker.mxcUri,
                encryptedFileJson = sticker.encryptedFileJson,
                isThumbnail = false,
            )
        } else {
            null
        }
    }
    val imageModel = rememberAnimatedImageRequest(
        data = stickerImageData(sticker),
        reducedMotion = reduced,
    )

    Box(
        modifier = Modifier
            .aspectRatio(1f)
            .graphicsLayer {
                scaleX = scale
                scaleY = scale
            }
            .clip(RoundedCornerShape(14.dp))
            .combinedClickable(
                interactionSource = interactionSource,
                indication = null,
                onClick = {
                    ChatHaptics.confirm(view)
                    onTap()
                },
                onLongClick = {
                    ChatHaptics.grip(view)
                    onLongPress()
                },
            )
            .padding(4.dp),
        contentAlignment = Alignment.Center,
    ) {
        if (sticker.isLottieTgs && mediaReq != null && resolveLottieStickerJson != null) {
            LottieStickerView(
                request = mediaReq,
                fallbackEmoji = sticker.emoji,
                resolveLottieStickerJson = resolveLottieStickerJson,
                fallbackFontSize = 34.sp,
                modifier = Modifier.fillMaxSize(),
            )
        } else if (imageModel != null) {
            AsyncImage(
                model = imageModel,
                contentDescription = sticker.label,
                contentScale = ContentScale.Fit,
                modifier = Modifier.fillMaxSize(),
            )
        } else {
            Text(text = sticker.emoji, fontSize = 38.sp)
        }
    }
}

@Composable
internal fun TraySearchField(
    query: String,
    placeholder: String,
    onQueryChange: (String) -> Unit,
    onFocused: () -> Unit,
    onBack: (() -> Unit)? = null,
    autoFocus: Boolean = false,
    modifier: Modifier = Modifier,
) {
    val palette = LocalChatPalette.current
    val keyboardController = LocalSoftwareKeyboardController.current
    val focusRequester = remember { FocusRequester() }
    val latestQuery by rememberUpdatedState(query)
    val latestOnQueryChange by rememberUpdatedState(onQueryChange)
    val latestOnFocused by rememberUpdatedState(onFocused)
    val state = rememberTextFieldState(initialText = query)
    LaunchedEffect(query) {
        if (state.text.toString() != query) state.setTextAndPlaceCursorAtEnd(query)
    }
    LaunchedEffect(state) {
        snapshotFlow { state.text.toString() }.collect { next ->
            if (next != latestQuery) latestOnQueryChange(next)
        }
    }
    val interactionSource = remember { MutableInteractionSource() }
    val isFocused by interactionSource.collectIsFocusedAsState()
    LaunchedEffect(isFocused) {
        if (isFocused) latestOnFocused()
    }
    LaunchedEffect(autoFocus) {
        if (autoFocus) {
            focusRequester.requestFocus()
            keyboardController?.show()
        }
    }

    FocusLiftWell(
        focused = isFocused,
        shape = CircleShape,
        restingColor = palette.subtleSurface,
        focusedColor = palette.cardSurface,
        modifier = modifier
            .fillMaxWidth()
            .height(48.dp),
    ) {
        Row(
            modifier = Modifier
                .fillMaxSize()
                .padding(start = if (onBack != null) 2.dp else 14.dp, end = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            if (onBack != null) {
                Box(
                    modifier = Modifier
                        .size(48.dp)
                        .clip(CircleShape)
                        .tactileClickable(
                            onClick = {
                                keyboardController?.hide()
                                onBack()
                            },
                            pressedScale = 0.88f,
                        ),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(
                        imageVector = PhosphorIcons.Bold.ArrowLeft,
                        contentDescription = "Close search",
                        tint = palette.secondaryText,
                        modifier = Modifier
                            .mirrorInRtl()
                            .size(17.dp),
                    )
                }
            } else {
                val searchIconTint by animateColorAsState(
                    targetValue = if (isFocused) palette.accentContent else palette.secondaryText,
                    animationSpec = chatMotionSpec(ChatMotion.ease(160)),
                    label = "tray_search_icon_tint",
                )
                Icon(
                    imageVector = PhosphorIcons.Regular.MagnifyingGlass,
                    contentDescription = null,
                    tint = searchIconTint,
                    modifier = Modifier.size(17.dp),
                )
                Spacer(Modifier.width(8.dp))
            }

            BasicTextField(
                state = state,
                lineLimits = TextFieldLineLimits.SingleLine,
                interactionSource = interactionSource,
                textStyle = MaterialTheme.typography.bodyMedium.copy(
                    color = MaterialTheme.colorScheme.onSurface,
                ),
                cursorBrush = SolidColor(palette.accent),
                modifier = Modifier
                    .weight(1f)
                    .focusRequester(focusRequester),
                decorator = { innerTextField ->
                    Box(
                        modifier = Modifier.fillMaxSize(),
                        contentAlignment = Alignment.CenterStart,
                    ) {
                        if (query.isEmpty()) {
                            Text(
                                text = placeholder,
                                style = MaterialTheme.typography.bodyMedium,
                                color = palette.secondaryText,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                        innerTextField()
                    }
                },
            )
            if (query.isNotEmpty()) {
                Box(
                    modifier = Modifier
                        .size(48.dp)
                        .clip(CircleShape)
                        .tactileClickable(
                            onClick = { onQueryChange("") },
                            pressedScale = 0.88f,
                        ),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(
                        imageVector = PhosphorIcons.Bold.X,
                        contentDescription = "Clear search",
                        tint = palette.secondaryText,
                        modifier = Modifier.size(15.dp),
                    )
                }
            }
        }
    }
}

@Composable
internal fun TrayEmptyState(
    title: String,
    subtitle: String,
    actionLabel: String? = null,
    onAction: (() -> Unit)? = null,
    bottomContentPadding: androidx.compose.ui.unit.Dp = 78.dp,
) {
    val palette = LocalChatPalette.current
    Box(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(start = 24.dp, end = 24.dp, top = 12.dp, bottom = bottomContentPadding),
        contentAlignment = Alignment.Center,
    ) {
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Text(
                text = title,
                style = MaterialTheme.typography.titleSmall,
                color = MaterialTheme.colorScheme.onSurface,
                textAlign = TextAlign.Center,
            )
            Text(
                text = subtitle,
                style = MaterialTheme.typography.bodySmall,
                color = palette.secondaryText,
                textAlign = TextAlign.Center,
            )
            if (actionLabel != null && onAction != null) {
                Spacer(Modifier.height(6.dp))
                Box(
                    modifier = Modifier
                        .heightIn(min = 48.dp)
                        .clip(CircleShape)
                        .background(palette.subtleSurface)
                        .tactileClickable(
                            onClick = onAction,
                            feedback = TactileFeedback.Tap,
                            pressedScale = 0.94f,
                        )
                        .padding(horizontal = 18.dp, vertical = 12.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        text = actionLabel,
                        style = MaterialTheme.typography.labelLarge,
                        color = MaterialTheme.colorScheme.onSurface,
                    )
                }
            }
        }
    }
}

private fun StickerUi.matchesSearch(needle: String): Boolean =
    label.lowercase().contains(needle) ||
        shortcode.lowercase().contains(needle) ||
        emoji.contains(needle)
