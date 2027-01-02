package dev.chat.feature.timeline.components

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.horizontalScroll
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
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.staggeredgrid.LazyVerticalStaggeredGrid
import androidx.compose.foundation.lazy.staggeredgrid.StaggeredGridCells
import androidx.compose.foundation.lazy.staggeredgrid.StaggeredGridItemSpan
import androidx.compose.foundation.lazy.staggeredgrid.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import coil3.compose.AsyncImage
import com.adamglin.PhosphorIcons
import com.adamglin.phosphoricons.Fill
import com.adamglin.phosphoricons.Regular
import com.adamglin.phosphoricons.fill.Star
import com.adamglin.phosphoricons.regular.Globe
import com.adamglin.phosphoricons.regular.Image
import com.adamglin.phosphoricons.regular.MagnifyingGlass
import dev.chat.core.design.components.ChatHaptics
import dev.chat.core.design.components.ChatMotion
import dev.chat.core.design.components.TactileFeedback
import dev.chat.core.design.components.chatMotionSpec
import dev.chat.core.design.components.rememberReducedMotion
import dev.chat.core.design.components.tactileClickable
import dev.chat.core.design.theme.LocalChatPalette
import dev.chat.core.rust.media.RemoteGifPreviewRequest
import dev.chat.core.rust.model.GifSearchConfigUi
import dev.chat.core.rust.model.RemoteGifUi
import dev.chat.core.rust.model.SavedGifUi
import kotlinx.collections.immutable.ImmutableList
import kotlinx.coroutines.delay

private enum class GifFilter(val label: String) {
    Saved("Saved"),
    Favorites("Favorites"),
    Trending("Trending"),
}

@Composable
internal fun GifsTabContent(
    savedGifs: ImmutableList<SavedGifUi>,
    gifSearchConfig: GifSearchConfigUi,
    sendingRemoteGifId: String?,
    bottomContentPadding: androidx.compose.ui.unit.Dp = 66.dp,
    onRequestExpand: () -> Unit,
    onPickDeviceGif: () -> Unit,
    onOpenGifSearchSetup: () -> Unit,
    onSearchRemoteGifs: suspend (String) -> Result<List<RemoteGifUi>>,
    onSendSavedGif: (SavedGifUi) -> Unit,
    onSendRemoteGif: (RemoteGifUi) -> Unit,
    onPreviewSavedGif: (SavedGifUi) -> Unit,
    onPreviewRemoteGif: (RemoteGifUi) -> Unit,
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
    var activeFilter by remember(gifSearchConfig.enabled) {
        mutableStateOf(
            if (gifSearchConfig.enabled && savedGifs.isEmpty()) GifFilter.Trending else GifFilter.Saved,
        )
    }
    var remoteResults by remember { mutableStateOf<List<RemoteGifUi>>(emptyList()) }
    var remoteLoading by remember { mutableStateOf(false) }
    var remoteError by remember { mutableStateOf<String?>(null) }
    var reloadNonce by remember { mutableIntStateOf(0) }

    val showRemoteMode = gifSearchConfig.enabled &&
        (activeFilter == GifFilter.Trending || searchQuery.isNotBlank())

    LaunchedEffect(showRemoteMode, searchQuery, gifSearchConfig, reloadNonce) {
        if (!showRemoteMode) {
            remoteLoading = false
            remoteError = null
            return@LaunchedEffect
        }
        val q = searchQuery.trim()
        if (q.isNotEmpty()) {
            delay(240L)
        }
        remoteLoading = true
        remoteError = null
        val res = onSearchRemoteGifs(q)
        remoteLoading = false
        res.fold(
            onSuccess = { items -> remoteResults = items },
            onFailure = { err ->
                remoteResults = emptyList()
                val raw = err.message.orEmpty()
                remoteError = when {
                    raw.contains("API key", ignoreCase = true) || raw.contains("401") || raw.contains("403") ->
                        "Check your GIF search key in settings"
                    else -> "Check your connection and try again."
                }
            },
        )
    }

    val filteredSavedGifs = remember(savedGifs, activeFilter, searchQuery) {
        val q = searchQuery.trim().lowercase()
        savedGifs.filter { gif ->
            val matchesFilter = activeFilter != GifFilter.Favorites || gif.isFavorite
            val matchesQuery = q.isEmpty() || gif.title.lowercase().contains(q)
            matchesFilter && matchesQuery
        }
    }

    Column(modifier = modifier.fillMaxSize()) {
        // Unified compact top bar matching StickersTabContent: [Search | Filter Chips | Device]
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
            label = "gif_topbar_mode",
        ) { isSearching ->
            if (isSearching) {
                TraySearchField(
                    query = searchQuery,
                    placeholder = if (gifSearchConfig.enabled) "Search GIFs" else "Search saved GIFs",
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
                                contentDescription = "Search GIFs",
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

                    Row(
                        modifier = Modifier
                            .weight(1f)
                            .horizontalScroll(rememberScrollState())
                            .padding(horizontal = 4.dp),
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        val filters = remember(gifSearchConfig.enabled) {
                            if (gifSearchConfig.enabled) {
                                listOf(GifFilter.Saved, GifFilter.Favorites, GifFilter.Trending)
                            } else {
                                listOf(GifFilter.Saved, GifFilter.Favorites)
                            }
                        }
                        Row(
                            modifier = Modifier.selectableGroup(),
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            filters.forEach { filter ->
                                val isSelected = activeFilter == filter
                                val activeBg = if (palette.isDark) Color(0xFFF5F0E9) else Color(0xFF241F1C)
                                val activeInk = if (palette.isDark) Color(0xFF171412) else Color(0xFFFAF7F2)
                                val chipBg by animateColorAsState(
                                    targetValue = if (isSelected) activeBg else palette.subtleSurface.copy(alpha = 0.85f),
                                    animationSpec = chatMotionSpec(ChatMotion.ease(180)),
                                    label = "gif_filter_bg",
                                )
                                val chipInk by animateColorAsState(
                                    targetValue = if (isSelected) activeInk else palette.secondaryText,
                                    animationSpec = chatMotionSpec(ChatMotion.ease(180)),
                                    label = "gif_filter_ink",
                                )
                                Box(
                                    modifier = Modifier
                                        .widthIn(min = 48.dp)
                                        .heightIn(min = 48.dp)
                                        .tactileClickable(
                                            onClick = { activeFilter = filter },
                                            role = Role.Tab,
                                            pressedScale = 0.94f,
                                        )
                                        .semantics { selected = isSelected },
                                    contentAlignment = Alignment.Center,
                                ) {
                                    Box(
                                        modifier = Modifier
                                            .clip(CircleShape)
                                            .background(chipBg)
                                            .padding(horizontal = 13.dp, vertical = 7.dp),
                                        contentAlignment = Alignment.Center,
                                    ) {
                                        Text(
                                            text = filter.label,
                                            style = MaterialTheme.typography.labelMedium,
                                            fontWeight = if (isSelected) FontWeight.SemiBold else FontWeight.Medium,
                                            color = chipInk,
                                        )
                                    }
                                }
                            }
                        }

                        Box(
                            modifier = Modifier
                                .heightIn(min = 48.dp)
                                .tactileClickable(
                                    onClick = onPickDeviceGif,
                                    role = Role.Button,
                                    feedback = TactileFeedback.Confirm,
                                    pressedScale = 0.94f,
                                ),
                            contentAlignment = Alignment.Center,
                        ) {
                            Surface(
                                shape = CircleShape,
                                color = palette.accentSoft,
                                border = BorderStroke(0.75.dp, palette.accent.copy(alpha = 0.3f)),
                            ) {
                                Row(
                                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 7.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(5.dp),
                                ) {
                                    Icon(
                                        imageVector = PhosphorIcons.Regular.Image,
                                        contentDescription = null,
                                        tint = palette.accentContent,
                                        modifier = Modifier.size(14.dp),
                                    )
                                    Text(
                                        text = "Device",
                                        style = MaterialTheme.typography.labelMedium,
                                        fontWeight = FontWeight.SemiBold,
                                        color = palette.accentContent,
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }

        if (showRemoteMode) {
            when {
                remoteLoading -> {
                    GifSkeletonGrid(
                        bottomContentPadding = bottomContentPadding,
                        modifier = Modifier.weight(1f),
                    )
                }

                remoteError != null -> {
                    TrayEmptyState(
                        title = "Can't reach GIF search",
                        subtitle = remoteError.orEmpty(),
                        actionLabel = "Retry",
                        onAction = { reloadNonce++ },
                        bottomContentPadding = bottomContentPadding + 12.dp,
                    )
                }

                remoteResults.isEmpty() -> {
                    TrayEmptyState(
                        title = if (searchQuery.isBlank()) "No trending GIFs" else "No GIFs match \"${searchQuery.trim()}\"",
                        subtitle = "Try another search term or check your GIF catalog settings.",
                        actionLabel = "GIF settings",
                        onAction = onOpenGifSearchSetup,
                        bottomContentPadding = bottomContentPadding + 12.dp,
                    )
                }

                else -> {
                    LazyVerticalStaggeredGrid(
                        columns = StaggeredGridCells.Fixed(2),
                        contentPadding = PaddingValues(start = 10.dp, end = 10.dp, top = 2.dp, bottom = bottomContentPadding),
                        verticalItemSpacing = 6.dp,
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        modifier = Modifier.weight(1f),
                    ) {
                        itemsIndexed(
                            items = remoteResults,
                            key = { idx, gif -> "remote_${idx}_${gif.id}" },
                            contentType = { _, _ -> "remote_gif" },
                        ) { _, gif ->
                            RemoteGifTile(
                                gif = gif,
                                isSending = sendingRemoteGifId == gif.id,
                                onTap = { onSendRemoteGif(gif) },
                                onLongPress = { onPreviewRemoteGif(gif) },
                            )
                        }
                    }
                }
            }
        } else if (filteredSavedGifs.isEmpty()) {
            if (activeFilter == GifFilter.Favorites) {
                TrayEmptyState(
                    title = "No favorite GIFs yet",
                    subtitle = "Hold any GIF in chat or here to save it to favorites.",
                    bottomContentPadding = bottomContentPadding + 12.dp,
                )
            } else if (searchQuery.isNotBlank()) {
                TrayEmptyState(
                    title = "No saved GIFs match \"${searchQuery.trim()}\"",
                    subtitle = if (gifSearchConfig.enabled) {
                        "Try another keyword."
                    } else {
                        "Enable live GIF search to browse an online catalog."
                    },
                    actionLabel = if (gifSearchConfig.enabled) "Clear search" else "Enable GIF search",
                    onAction = if (gifSearchConfig.enabled) ({ searchQuery = "" }) else onOpenGifSearchSetup,
                    bottomContentPadding = bottomContentPadding + 12.dp,
                )
            } else {
                PrivacyFirstGifEmptyCard(
                    liveSearchEnabled = gifSearchConfig.enabled,
                    onPickDeviceGif = onPickDeviceGif,
                    onOpenGifSearchSetup = onOpenGifSearchSetup,
                    bottomContentPadding = bottomContentPadding + 12.dp,
                    modifier = Modifier.weight(1f),
                )
            }
        } else {
            LazyVerticalStaggeredGrid(
                columns = StaggeredGridCells.Fixed(2),
                contentPadding = PaddingValues(start = 10.dp, end = 10.dp, top = 2.dp, bottom = bottomContentPadding),
                verticalItemSpacing = 6.dp,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                modifier = Modifier.weight(1f),
            ) {
                itemsIndexed(
                    items = filteredSavedGifs,
                    key = { idx, gif -> "saved_${idx}_${gif.id}" },
                    contentType = { _, _ -> "saved_gif" },
                ) { _, gif ->
                    SavedGifTile(
                        gif = gif,
                        onTap = { onSendSavedGif(gif) },
                        onLongPress = { onPreviewSavedGif(gif) },
                    )
                }

                if (!gifSearchConfig.enabled) {
                    item(key = "opt_in_gif_search_footer", span = StaggeredGridItemSpan.FullLine) {
                        GifOptInStrip(onClick = onOpenGifSearchSetup)
                    }
                }
            }
        }
    }
}

@Composable
private fun PrivacyFirstGifEmptyCard(
    liveSearchEnabled: Boolean,
    onPickDeviceGif: () -> Unit,
    onOpenGifSearchSetup: () -> Unit,
    bottomContentPadding: androidx.compose.ui.unit.Dp = 78.dp,
    modifier: Modifier = Modifier,
) {
    val palette = LocalChatPalette.current
    Box(
        modifier = modifier
            .fillMaxWidth()
            .verticalScroll(rememberScrollState())
            .padding(start = 24.dp, end = 24.dp, top = 12.dp, bottom = bottomContentPadding),
        contentAlignment = Alignment.Center,
    ) {
        Column(
            modifier = Modifier.fillMaxWidth(),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Text(
                text = "Your private GIF library",
                style = MaterialTheme.typography.titleSmall,
                color = MaterialTheme.colorScheme.onSurface,
                textAlign = TextAlign.Center,
            )
            Text(
                text = "Send GIFs from your phone or save received GIFs from any chat. External search stays off until enabled.",
                style = MaterialTheme.typography.bodySmall,
                color = palette.secondaryText,
                textAlign = TextAlign.Center,
            )
            Spacer(Modifier.height(4.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .heightIn(min = 48.dp)
                        .clip(CircleShape)
                        .background(palette.accent)
                        .tactileClickable(
                            onClick = onPickDeviceGif,
                            feedback = TactileFeedback.Confirm,
                            pressedScale = 0.95f,
                        )
                        .padding(horizontal = 14.dp, vertical = 10.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        text = "Pick GIF",
                        style = MaterialTheme.typography.labelLarge,
                        color = Color.White,
                        textAlign = TextAlign.Center,
                    )
                }
                if (!liveSearchEnabled) {
                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .heightIn(min = 48.dp)
                            .clip(CircleShape)
                            .background(palette.subtleSurface)
                            .tactileClickable(
                                onClick = onOpenGifSearchSetup,
                                pressedScale = 0.95f,
                            )
                            .padding(horizontal = 14.dp, vertical = 10.dp),
                        contentAlignment = Alignment.Center,
                    ) {
                        Text(
                            text = "Enable search",
                            style = MaterialTheme.typography.labelLarge,
                            color = MaterialTheme.colorScheme.onSurface,
                            textAlign = TextAlign.Center,
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun GifOptInStrip(onClick: () -> Unit) {
    val palette = LocalChatPalette.current
    Surface(
        shape = RoundedCornerShape(16.dp),
        color = palette.cardSurface,
        border = BorderStroke(1.dp, palette.cardBorder),
        modifier = Modifier
            .fillMaxWidth()
            .padding(top = 4.dp)
            .clip(RoundedCornerShape(16.dp))
            .tactileClickable(onClick = onClick, pressedScale = 0.98f),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = 48.dp)
                .padding(horizontal = 14.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Icon(
                imageVector = PhosphorIcons.Regular.Globe,
                contentDescription = null,
                tint = palette.accentContent,
                modifier = Modifier.size(18.dp),
            )
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = "Enable live GIF search",
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.onSurface,
                )
                Text(
                    text = "Opt in to search an external catalog",
                    style = MaterialTheme.typography.bodySmall,
                    color = palette.secondaryText,
                )
            }
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun SavedGifTile(
    gif: SavedGifUi,
    onTap: () -> Unit,
    onLongPress: () -> Unit,
) {
    val palette = LocalChatPalette.current
    val reduced = rememberReducedMotion()
    val view = LocalView.current
    val req = rememberAnimatedImageRequest(
        data = savedGifImageData(gif),
        reducedMotion = reduced,
    )

    Box(
        modifier = Modifier
            .fillMaxWidth()
            .aspectRatio(gif.aspectRatio.coerceIn(0.65f, 1.85f))
            .clip(RoundedCornerShape(16.dp))
            .background(palette.subtleSurface)
            .combinedClickable(
                onClick = {
                    ChatHaptics.confirm(view)
                    onTap()
                },
                onLongClick = {
                    ChatHaptics.grip(view)
                    onLongPress()
                },
            ),
    ) {
        if (req != null) {
            AsyncImage(
                model = req,
                contentDescription = gif.title,
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize(),
            )
        }
        if (gif.isFavorite) {
            Box(
                modifier = Modifier
                    .align(Alignment.TopEnd)
                    .padding(6.dp)
                    .size(24.dp)
                    .clip(CircleShape)
                    .background(Color(0xFF1A1613).copy(alpha = 0.62f)),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    imageVector = PhosphorIcons.Fill.Star,
                    contentDescription = "Favorite",
                    tint = Color(0xFFF6C244),
                    modifier = Modifier.size(13.dp),
                )
            }
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun RemoteGifTile(
    gif: RemoteGifUi,
    isSending: Boolean,
    onTap: () -> Unit,
    onLongPress: () -> Unit,
) {
    val palette = LocalChatPalette.current
    val reduced = rememberReducedMotion()
    val view = LocalView.current
    val previewReq = rememberAnimatedImageRequest(
        data = RemoteGifPreviewRequest(gif.previewUrl),
        reducedMotion = reduced,
    )

    Box(
        modifier = Modifier
            .fillMaxWidth()
            .aspectRatio(gif.aspectRatio.coerceIn(0.65f, 1.85f))
            .clip(RoundedCornerShape(16.dp))
            .background(palette.subtleSurface)
            .combinedClickable(
                enabled = !isSending,
                onClick = {
                    ChatHaptics.confirm(view)
                    onTap()
                },
                onLongClick = {
                    ChatHaptics.grip(view)
                    onLongPress()
                },
            ),
    ) {
        AsyncImage(
            model = previewReq,
            contentDescription = gif.title,
            contentScale = ContentScale.Crop,
            modifier = Modifier.fillMaxSize(),
        )
        if (isSending) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(Color(0xFF171412).copy(alpha = 0.56f)),
                contentAlignment = Alignment.Center,
            ) {
                CircularProgressIndicator(
                    color = Color.White,
                    strokeWidth = 2.5.dp,
                    modifier = Modifier.size(26.dp),
                )
            }
        }
    }
}

@Composable
private fun GifSkeletonGrid(
    bottomContentPadding: androidx.compose.ui.unit.Dp = 78.dp,
    modifier: Modifier = Modifier,
) {
    val palette = LocalChatPalette.current
    val ratios = remember { listOf(1.25f, 0.92f, 1.0f, 1.45f, 1.15f, 0.85f) }
    LazyVerticalStaggeredGrid(
        columns = StaggeredGridCells.Fixed(2),
        contentPadding = PaddingValues(start = 12.dp, end = 12.dp, top = 4.dp, bottom = bottomContentPadding),
        verticalItemSpacing = 8.dp,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        modifier = modifier,
    ) {
        items(ratios.size) { idx ->
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .aspectRatio(ratios[idx])
                    .clip(RoundedCornerShape(16.dp))
                    .background(palette.subtleSurface),
            )
        }
    }
}
