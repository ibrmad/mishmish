package dev.chat.feature.timeline.components

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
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
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.hideFromAccessibility
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import coil3.compose.AsyncImage
import com.adamglin.PhosphorIcons
import com.adamglin.phosphoricons.Bold
import com.adamglin.phosphoricons.Fill
import com.adamglin.phosphoricons.Regular
import com.adamglin.phosphoricons.bold.ArrowLeft
import com.adamglin.phosphoricons.bold.Plus
import com.adamglin.phosphoricons.fill.Bell
import com.adamglin.phosphoricons.fill.BellSlash
import com.adamglin.phosphoricons.fill.Check
import com.adamglin.phosphoricons.fill.Phone
import com.adamglin.phosphoricons.fill.Play
import com.adamglin.phosphoricons.fill.PushPin
import com.adamglin.phosphoricons.fill.VideoCamera
import com.adamglin.phosphoricons.regular.Camera
import com.adamglin.phosphoricons.regular.Copy
import com.adamglin.phosphoricons.regular.Link
import com.adamglin.phosphoricons.regular.PencilSimple
import com.adamglin.phosphoricons.regular.ShareNetwork
import com.adamglin.phosphoricons.regular.SignOut
import dev.chat.core.design.components.ChatMotion
import dev.chat.core.design.components.TactileAvatar
import dev.chat.core.design.components.TactileFeedback
import dev.chat.core.design.components.chatMotionSpec
import dev.chat.core.design.components.mirrorInRtl
import dev.chat.core.design.components.rememberReducedMotion
import dev.chat.core.design.components.tabular
import dev.chat.core.design.components.tactileClickable
import dev.chat.core.design.theme.LocalChatPalette
import dev.chat.core.rust.media.MatrixMediaRequest
import dev.chat.core.rust.media.matrixAvatarRequest
import dev.chat.core.rust.model.MediaAlbumItemUi
import dev.chat.core.rust.model.MessageContentUi
import dev.chat.core.rust.model.RoomDetailsUi
import dev.chat.core.rust.model.RoomMemberUi
import dev.chat.core.rust.model.RoomSummaryUi
import dev.chat.core.rust.model.TimelineRowUi
import dev.chat.core.rust.model.VerificationStageUi
import dev.chat.core.rust.repo.ChatRepository

/**
 * Full-bleed Chat & Group Profile screen:
 * - Avatar, room name, topic, and tonal quick actions (Voice, Video, Pin, Mute)
 * - Group link row with copy/share actions
 * - Edge-to-edge Shared Media gallery grid
 * - Virtualized Room Members list with verification/moderation actions + Leave conversation
 */
@Composable
fun RoomInfoScreen(
    room: RoomSummaryUi,
    timelineRows: List<TimelineRowUi>,
    repository: ChatRepository,
    onBack: () -> Unit,
    onStartVoiceCall: () -> Unit,
    onStartVideoCall: () -> Unit,
    onOpenPhoto: (HeroPhotoPayload) -> Unit,
    onOpenVideo: (HeroVideoPayload) -> Unit,
    onRoomLeft: () -> Unit,
    modifier: Modifier = Modifier,
) {
    BackHandler(onBack = onBack)
    val palette = LocalChatPalette.current
    val context = LocalContext.current
    val density = LocalDensity.current
    val reduced = rememberReducedMotion()
    val listState = rememberLazyListState()
    val dividerThresholdPx = with(density) { 4.dp.roundToPx() }
    val compactTitleThresholdPx = with(density) { 140.dp.roundToPx() }
    val isScrolled by remember(dividerThresholdPx) {
        derivedStateOf {
            listState.firstVisibleItemIndex > 0 ||
                listState.firstVisibleItemScrollOffset > dividerThresholdPx
        }
    }
    val showCompactTitle by remember(compactTitleThresholdPx) {
        derivedStateOf {
            listState.firstVisibleItemIndex > 0 ||
                listState.firstVisibleItemScrollOffset > compactTitleThresholdPx
        }
    }
    val headerDividerAlpha = animateFloatAsState(
        targetValue = if (isScrolled) 0.72f else 0f,
        animationSpec = chatMotionSpec(ChatMotion.ease(180)),
        label = "room_info_divider_alpha",
    )
    val compactTitleAlpha = animateFloatAsState(
        targetValue = if (showCompactTitle) 1f else 0f,
        animationSpec = chatMotionSpec(ChatMotion.ease(180)),
        label = "room_info_compact_title_alpha",
    )

    var details by remember(room.roomId) { mutableStateOf<RoomDetailsUi?>(null) }
    var isLoadingDetails by remember(room.roomId) { mutableStateOf(true) }
    var loadDetailsFailed by remember(room.roomId) { mutableStateOf(false) }
    var reloadNonce by remember(room.roomId) { mutableIntStateOf(0) }
    val activeVerification by repository.activeVerification.collectAsStateWithLifecycle()
    var showEditDialog by remember { mutableStateOf(false) }
    var showInviteDialog by remember { mutableStateOf(false) }
    var showLeaveDialog by remember { mutableStateOf(false) }
    var selectedMemberForAction by remember { mutableStateOf<RoomMemberUi?>(null) }

    val roomAvatarPicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.PickVisualMedia(),
    ) { uri ->
        if (uri != null) {
            repository.uploadRoomAvatar(context, room.roomId, uri) {
                reloadNonce++
            }
        }
    }

    LaunchedEffect(activeVerification?.stage) {
        if (activeVerification?.stage == VerificationStageUi.Done) {
            reloadNonce++
        }
    }

    LaunchedEffect(room.roomId, reloadNonce) {
        isLoadingDetails = true
        val loaded = repository.loadRoomDetails(room.roomId)
        isLoadingDetails = false
        if (loaded != null) {
            details = loaded
            loadDetailsFailed = false
        } else if (details == null) {
            loadDetailsFailed = true
        }
    }

    val sharedMedia = remember(timelineRows) {
        buildList {
            for (row in timelineRows) {
                val content = row.content
                if (content is MessageContentUi.MediaAlbum) {
                    for (item in content.items) {
                        if (item.mxcUri.startsWith("mxc://")) {
                            add(Triple(item, row.senderName, row.timeLabel))
                        }
                    }
                }
            }
        }
    }

    val isPinned = details?.isPinned ?: room.isPinned
    val isMuted = room.isMuted
    val displayTitle = details?.displayName ?: room.displayName
    val displayTopic = details?.topic
    val selfPowerLevel = remember(details) {
        details?.members?.find { it.isSelf }?.powerLevel ?: 0L
    }
    val canEditGroup = !room.isDirect && selfPowerLevel >= 50L

    Column(
        modifier = modifier
            .fillMaxSize()
            .background(palette.canvasBackground),
    ) {
        // Pinned top bar: Back & Edit stay reachable while scrolling, with scroll-reactive hairline & title
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .background(palette.canvasBackground)
                .statusBarsPadding(),
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 56.dp)
                    .padding(horizontal = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                RoomInfoActionIcon(
                    icon = PhosphorIcons.Bold.ArrowLeft,
                    contentDescription = "Back",
                    onClick = onBack,
                    iconModifier = Modifier.mirrorInRtl(),
                )
                Text(
                    text = displayTitle,
                    style = MaterialTheme.typography.titleMedium,
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier
                        .weight(1f)
                        .padding(horizontal = 6.dp)
                        .graphicsLayer { alpha = compactTitleAlpha.value }
                        .then(
                            if (!showCompactTitle) {
                                Modifier.clearAndSetSemantics { hideFromAccessibility() }
                            } else {
                                Modifier
                            },
                        ),
                )
                if (canEditGroup) {
                    RoomInfoActionIcon(
                        icon = PhosphorIcons.Regular.PencilSimple,
                        contentDescription = "Edit group",
                        onClick = { showEditDialog = true },
                    )
                } else {
                    Spacer(Modifier.width(48.dp))
                }
            }
            HorizontalDivider(
                color = palette.divider,
                thickness = 0.5.dp,
                modifier = Modifier.graphicsLayer { alpha = headerDividerAlpha.value },
            )
        }

        LazyColumn(
            state = listState,
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth()
                .navigationBarsPadding(),
            contentPadding = PaddingValues(top = 6.dp, bottom = 36.dp),
        ) {
            item(key = "profile_hero", contentType = "profile_hero") {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(start = 16.dp, end = 16.dp, top = 6.dp, bottom = 18.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    val roomAvatarMxc = details?.avatarMxc ?: room.avatarMxc
                    val roomAvatarReq = remember(roomAvatarMxc) {
                        matrixAvatarRequest(roomAvatarMxc, sizePx = 280)
                    }
                    Box(
                        modifier = if (canEditGroup) {
                            Modifier
                                .tactileClickable(
                                    onClick = {
                                        roomAvatarPicker.launch(
                                            PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly),
                                        )
                                    },
                                    role = Role.Button,
                                    pressedScale = 0.94f,
                                )
                                .semantics { contentDescription = "Change group photo" }
                        } else {
                            Modifier
                        },
                    ) {
                        TactileAvatar(
                            seedKey = room.roomId,
                            displayName = displayTitle,
                            avatarModel = roomAvatarReq,
                            size = 86.dp,
                            modifier = if (canEditGroup) Modifier.clearAndSetSemantics {} else Modifier,
                        )
                        if (canEditGroup) {
                            Surface(
                                shape = CircleShape,
                                color = palette.cardSurface,
                                border = BorderStroke(0.75.dp, palette.cardBorder),
                                modifier = Modifier
                                    .align(Alignment.BottomEnd)
                                    .size(30.dp),
                            ) {
                                Box(contentAlignment = Alignment.Center) {
                                    Icon(
                                        imageVector = PhosphorIcons.Regular.Camera,
                                        contentDescription = null,
                                        tint = MaterialTheme.colorScheme.onSurface,
                                        modifier = Modifier.size(16.dp),
                                    )
                                }
                            }
                        }
                    }
                    Spacer(Modifier.height(12.dp))
                    Text(
                        text = displayTitle,
                        style = MaterialTheme.typography.headlineSmall,
                        color = MaterialTheme.colorScheme.onBackground,
                        textAlign = TextAlign.Center,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Spacer(Modifier.height(3.dp))
                    Text(
                        text = if (room.isDirect) {
                            "Direct chat"
                        } else {
                            val count = details?.members?.size ?: 0
                            if (count > 0) "$count members" else "Group chat"
                        },
                        style = MaterialTheme.typography.bodySmall.tabular(),
                        color = palette.secondaryText,
                    )
                    if (!displayTopic.isNullOrBlank()) {
                        Spacer(Modifier.height(6.dp))
                        Text(
                            text = displayTopic,
                            style = MaterialTheme.typography.bodyMedium,
                            color = palette.secondaryText,
                            textAlign = TextAlign.Center,
                            maxLines = 3,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }

                    Spacer(Modifier.height(18.dp))

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        QuickActionTile(
                            icon = PhosphorIcons.Fill.Phone,
                            label = "Voice",
                            tint = palette.onlineGreen,
                            tileBg = palette.onlineSoft,
                            onClick = onStartVoiceCall,
                            modifier = Modifier.weight(1f),
                        )
                        QuickActionTile(
                            icon = PhosphorIcons.Fill.VideoCamera,
                            label = "Video",
                            tint = MaterialTheme.colorScheme.onSurface,
                            tileBg = palette.subtleSurface,
                            onClick = onStartVideoCall,
                            modifier = Modifier.weight(1f),
                        )
                        QuickActionTile(
                            icon = PhosphorIcons.Fill.PushPin,
                            label = if (isPinned) "Pinned" else "Pin",
                            tint = if (isPinned) palette.accentContent else MaterialTheme.colorScheme.onSurface,
                            tileBg = if (isPinned) palette.accentSoft else palette.subtleSurface,
                            isSelected = isPinned,
                            onClick = {
                                repository.toggleRoomPinned(room.roomId, !isPinned) {
                                    reloadNonce++
                                }
                            },
                            modifier = Modifier.weight(1f),
                        )
                        QuickActionTile(
                            icon = if (isMuted) PhosphorIcons.Fill.BellSlash else PhosphorIcons.Fill.Bell,
                            label = if (isMuted) "Muted" else "Mute",
                            tint = if (isMuted) palette.accentContent else MaterialTheme.colorScheme.onSurface,
                            tileBg = if (isMuted) palette.accentSoft else palette.subtleSurface,
                            isSelected = isMuted,
                            onClick = { repository.toggleRoomMuted(room.roomId) },
                            modifier = Modifier.weight(1f),
                        )
                    }
                }
                HorizontalDivider(color = palette.divider.copy(alpha = 0.85f), thickness = 0.5.dp)
            }

            val inviteLink = details?.inviteLink
            if (!room.isDirect && !inviteLink.isNullOrBlank()) {
                item(key = "group_invite_link", contentType = "group_invite_link") {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(start = 16.dp, end = 6.dp, top = 12.dp, bottom = 12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Icon(
                            imageVector = PhosphorIcons.Regular.Link,
                            contentDescription = null,
                            tint = palette.accentContent,
                            modifier = Modifier.size(20.dp),
                        )
                        Spacer(Modifier.width(14.dp))
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = "Group link",
                                style = MaterialTheme.typography.titleSmall,
                                color = MaterialTheme.colorScheme.onSurface,
                            )
                            Text(
                                text = inviteLink,
                                style = MaterialTheme.typography.bodySmall,
                                color = palette.secondaryText,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                        RoomInfoActionIcon(
                            icon = PhosphorIcons.Regular.Copy,
                            contentDescription = "Copy group link",
                            onClick = {
                                val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                                cm.setPrimaryClip(ClipData.newPlainText("Group link", inviteLink))
                                repository.emitNoticeMessage("Group link copied")
                            },
                        )
                        RoomInfoActionIcon(
                            icon = PhosphorIcons.Regular.ShareNetwork,
                            contentDescription = "Share group link",
                            onClick = {
                                val shareIntent = Intent(Intent.ACTION_SEND).apply {
                                    type = "text/plain"
                                    putExtra(Intent.EXTRA_TEXT, inviteLink)
                                }
                                try {
                                    context.startActivity(Intent.createChooser(shareIntent, "Share group link"))
                                } catch (_: Exception) {
                                    repository.emitNoticeMessage("Couldn't share link")
                                }
                            },
                        )
                    }
                    HorizontalDivider(color = palette.divider.copy(alpha = 0.85f), thickness = 0.5.dp)
                }
            }

            if (sharedMedia.isNotEmpty()) {
                item(key = "shared_media", contentType = "shared_media") {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 16.dp, vertical = 14.dp),
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween,
                        ) {
                            Text(
                                text = "Shared media",
                                style = MaterialTheme.typography.labelMedium,
                                fontWeight = FontWeight.SemiBold,
                                color = palette.accentContent,
                            )
                            Text(
                                text = "${sharedMedia.size}",
                                style = MaterialTheme.typography.labelMedium.tabular(),
                                color = palette.secondaryText,
                            )
                        }
                        Spacer(Modifier.height(10.dp))
                        val rowsChunked = sharedMedia.take(9).chunked(3)
                        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            rowsChunked.forEach { rowItems ->
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                                ) {
                                    rowItems.forEach { (item, sender, time) ->
                                        SharedMediaThumb(
                                            item = item,
                                            resolveVideoThumbnailFile = repository::resolveVideoThumbnailFile,
                                            onClick = {
                                                if (item.isVideo) {
                                                    onOpenVideo(
                                                        HeroVideoPayload(
                                                            mxcUri = item.mxcUri,
                                                            encryptedFileJson = item.encryptedFileJson,
                                                            senderName = sender,
                                                            timeLabel = time,
                                                        ),
                                                    )
                                                } else {
                                                    onOpenPhoto(
                                                        HeroPhotoPayload(
                                                            mxcUri = item.mxcUri,
                                                            encryptedFileJson = item.encryptedFileJson,
                                                            senderName = sender,
                                                            timeLabel = time,
                                                            caption = item.caption,
                                                            eventId = item.eventId,
                                                        ),
                                                    )
                                                }
                                            },
                                            modifier = Modifier.weight(1f),
                                        )
                                    }
                                    repeat(3 - rowItems.size) {
                                        Spacer(Modifier.weight(1f))
                                    }
                                }
                            }
                        }
                    }
                    HorizontalDivider(color = palette.divider.copy(alpha = 0.85f), thickness = 0.5.dp)
                }
            }

            val members = details?.members.orEmpty()
            if (members.isNotEmpty() || !room.isDirect || isLoadingDetails || loadDetailsFailed) {
                item(key = "members_header", contentType = "members_header") {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(start = 16.dp, end = 16.dp, top = 12.dp, bottom = 4.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween,
                    ) {
                        Text(
                            text = when {
                                members.isNotEmpty() -> "Members (${members.size})"
                                isLoadingDetails -> "Loading members…"
                                loadDetailsFailed -> "Couldn't load members"
                                else -> "Members (0)"
                            },
                            style = MaterialTheme.typography.labelMedium.tabular(),
                            fontWeight = FontWeight.SemiBold,
                            color = palette.accentContent,
                            modifier = Modifier.padding(vertical = 6.dp),
                        )
                        if (loadDetailsFailed && !isLoadingDetails && members.isEmpty()) {
                            Box(
                                modifier = Modifier
                                    .widthIn(min = 48.dp)
                                    .heightIn(min = 48.dp)
                                    .tactileClickable(
                                        onClick = { reloadNonce++ },
                                        feedback = TactileFeedback.Tap,
                                        pressedScale = 0.92f,
                                    ),
                                contentAlignment = Alignment.Center,
                            ) {
                                Surface(
                                    shape = CircleShape,
                                    color = palette.subtleSurface,
                                ) {
                                    Text(
                                        text = "Retry",
                                        style = MaterialTheme.typography.labelSmall,
                                        fontWeight = FontWeight.SemiBold,
                                        color = palette.accentContent,
                                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 7.dp),
                                    )
                                }
                            }
                        } else if (!room.isDirect) {
                            Box(
                                modifier = Modifier
                                    .widthIn(min = 48.dp)
                                    .heightIn(min = 48.dp)
                                    .tactileClickable(
                                        onClick = { showInviteDialog = true },
                                        feedback = TactileFeedback.Confirm,
                                        pressedScale = 0.92f,
                                    ),
                                contentAlignment = Alignment.Center,
                            ) {
                                Surface(
                                    shape = CircleShape,
                                    color = palette.accentSoft,
                                ) {
                                    Row(
                                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 7.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(5.dp),
                                    ) {
                                        Icon(
                                            imageVector = PhosphorIcons.Bold.Plus,
                                            contentDescription = null,
                                            tint = palette.accentContent,
                                            modifier = Modifier.size(13.dp),
                                        )
                                        Text(
                                            text = "Invite",
                                            style = MaterialTheme.typography.labelSmall,
                                            fontWeight = FontWeight.SemiBold,
                                            color = palette.accentContent,
                                        )
                                    }
                                }
                            }
                        }
                    }
                    if (members.isEmpty() && isLoadingDetails) {
                        RoomMembersSkeletonRows(reducedMotion = reduced)
                        HorizontalDivider(
                            color = palette.divider.copy(alpha = 0.85f),
                            thickness = 0.5.dp,
                        )
                    } else if (members.isEmpty()) {
                        HorizontalDivider(
                            color = palette.divider.copy(alpha = 0.85f),
                            thickness = 0.5.dp,
                        )
                    }
                }

                itemsIndexed(
                    items = members,
                    key = { _, member -> "member_${member.userId}" },
                    contentType = { _, _ -> "room_member" },
                ) { idx, member ->
                    val isLast = idx == members.lastIndex
                    val canManageMember = !room.isDirect &&
                        !member.isSelf &&
                        selfPowerLevel >= 50L &&
                        selfPowerLevel > member.powerLevel
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .then(
                                if (reduced) {
                                    Modifier
                                } else {
                                    Modifier.animateItem(
                                        fadeInSpec = tween(170, easing = ChatMotion.EaseOutQuint),
                                        placementSpec = spring(dampingRatio = 0.88f, stiffness = 540f),
                                        fadeOutSpec = tween(120),
                                    )
                                },
                            ),
                    ) {
                        MemberRowItem(
                            member = member,
                            onClick = if (canManageMember) {
                                { selectedMemberForAction = member }
                            } else {
                                null
                            },
                            onVerifyMember = if (!member.isSelf && !member.isInvited && !member.isVerified) {
                                { repository.startUserVerification(member.userId) }
                            } else {
                                null
                            },
                        )
                        if (!isLast) {
                            HorizontalDivider(
                                color = palette.divider.copy(alpha = 0.72f),
                                thickness = 0.5.dp,
                                modifier = Modifier.padding(start = 70.dp, end = 16.dp),
                            )
                        } else {
                            HorizontalDivider(
                                color = palette.divider.copy(alpha = 0.85f),
                                thickness = 0.5.dp,
                            )
                        }
                    }
                }
            }

            item(key = "leave_row", contentType = "leave_row") {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 58.dp)
                        .tactileClickable(
                            onClick = { showLeaveDialog = true },
                            pressedScale = 0.985f,
                        )
                        .padding(horizontal = 16.dp, vertical = 14.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Icon(
                        imageVector = PhosphorIcons.Regular.SignOut,
                        contentDescription = null,
                        tint = palette.destructive,
                        modifier = Modifier
                            .mirrorInRtl()
                            .size(21.dp),
                    )
                    Spacer(Modifier.width(15.dp))
                    Text(
                        text = if (room.isDirect) "Leave chat" else "Leave group",
                        style = MaterialTheme.typography.bodyLarge,
                        fontWeight = FontWeight.Medium,
                        color = palette.destructive,
                    )
                }
            }
        }
    }

    if (showEditDialog) {
        EditGroupDialog(
            initialName = displayTitle,
            initialTopic = displayTopic.orEmpty(),
            onDismiss = { showEditDialog = false },
            onSave = { nextName, nextTopic ->
                if (nextName.isNotEmpty() && nextName != displayTitle) {
                    repository.renameRoom(room.roomId, nextName) { reloadNonce++ }
                }
                if (nextTopic != displayTopic.orEmpty()) {
                    repository.setRoomTopic(room.roomId, nextTopic) { reloadNonce++ }
                }
                showEditDialog = false
            },
        )
    }

    if (showInviteDialog) {
        InviteMemberDialog(
            repository = repository,
            onDismiss = { showInviteDialog = false },
            onInvite = { userId ->
                repository.inviteUserToRoom(room.roomId, userId) { reloadNonce++ }
                showInviteDialog = false
            },
        )
    }

    if (showLeaveDialog) {
        LeaveRoomDialog(
            isDirect = room.isDirect,
            displayTitle = displayTitle,
            onDismiss = { showLeaveDialog = false },
            onConfirmLeave = {
                showLeaveDialog = false
                repository.leaveRoom(room.roomId, onLeft = onRoomLeft)
            },
        )
    }

    selectedMemberForAction?.let { member ->
        MemberActionsBottomSheet(
            member = member,
            canChangeRole = selfPowerLevel >= 100L && selfPowerLevel > member.powerLevel,
            onDismiss = { selectedMemberForAction = null },
            onSetPowerLevel = { nextLevel ->
                selectedMemberForAction = null
                repository.setMemberPowerLevel(room.roomId, member.userId, nextLevel) {
                    reloadNonce++
                }
            },
            onKick = {
                selectedMemberForAction = null
                repository.kickMemberFromRoom(room.roomId, member.userId) {
                    reloadNonce++
                }
            },
            onBan = {
                selectedMemberForAction = null
                repository.banMemberFromRoom(room.roomId, member.userId) {
                    reloadNonce++
                }
            },
        )
    }
}

@Composable
private fun RoomInfoActionIcon(
    icon: ImageVector,
    contentDescription: String,
    onClick: () -> Unit,
    iconModifier: Modifier = Modifier,
) {
    Box(
        modifier = Modifier
            .size(48.dp)
            .clip(CircleShape)
            .tactileClickable(onClick = onClick, pressedScale = 0.88f),
        contentAlignment = Alignment.Center,
    ) {
        Icon(
            imageVector = icon,
            contentDescription = contentDescription,
            tint = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.88f),
            modifier = iconModifier.size(20.dp),
        )
    }
}

@Composable
private fun QuickActionTile(
    icon: ImageVector,
    label: String,
    tint: Color,
    tileBg: Color,
    isSelected: Boolean? = null,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val animatedBg by animateColorAsState(
        targetValue = tileBg,
        animationSpec = chatMotionSpec(ChatMotion.ease(180)),
        label = "quick_action_bg",
    )
    val animatedTint by animateColorAsState(
        targetValue = tint,
        animationSpec = chatMotionSpec(ChatMotion.ease(180)),
        label = "quick_action_tint",
    )
    Column(
        modifier = modifier
            .heightIn(min = 66.dp)
            .clip(RoundedCornerShape(16.dp))
            .background(animatedBg)
            .tactileClickable(
                onClick = onClick,
                role = Role.Button,
                pressedScale = 0.94f,
            )
            .then(
                if (isSelected != null) {
                    Modifier.semantics { selected = isSelected }
                } else {
                    Modifier
                },
            )
            .padding(vertical = 11.dp, horizontal = 6.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(5.dp),
    ) {
        Icon(
            imageVector = icon,
            contentDescription = null,
            tint = animatedTint,
            modifier = Modifier.size(20.dp),
        )
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall,
            fontWeight = FontWeight.SemiBold,
            color = animatedTint,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

@Composable
private fun RoomMembersSkeletonRows(reducedMotion: Boolean) {
    val palette = LocalChatPalette.current
    val pulseState = if (reducedMotion) {
        null
    } else {
        val transition = rememberInfiniteTransition(label = "room_members_skeleton")
        transition.animateFloat(
            initialValue = 0.45f,
            targetValue = 0.85f,
            animationSpec = infiniteRepeatable(
                animation = tween(900),
                repeatMode = RepeatMode.Reverse,
            ),
            label = "room_members_skeleton_alpha",
        )
    }
    val widths = remember { listOf(0.44f to 0.56f, 0.36f to 0.50f) }
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clearAndSetSemantics { hideFromAccessibility() }
            .graphicsLayer { alpha = pulseState?.value ?: 0.65f },
    ) {
        widths.forEach { (nameFrac, idFrac) ->
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Box(
                    modifier = Modifier
                        .size(42.dp)
                        .clip(CircleShape)
                        .background(palette.subtleSurface),
                )
                Spacer(Modifier.width(12.dp))
                Column(
                    modifier = Modifier.weight(1f),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth(nameFrac)
                            .height(13.dp)
                            .clip(CircleShape)
                            .background(palette.subtleSurface),
                    )
                    Box(
                        modifier = Modifier
                            .fillMaxWidth(idFrac)
                            .height(11.dp)
                            .clip(CircleShape)
                            .background(palette.subtleSurface.copy(alpha = 0.72f)),
                    )
                }
            }
        }
    }
}

@Composable
private fun SharedMediaThumb(
    item: MediaAlbumItemUi,
    resolveVideoThumbnailFile: suspend (MatrixMediaRequest) -> java.io.File?,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val palette = LocalChatPalette.current
    val reduced = rememberReducedMotion()
    val req = remember(item.mxcUri, item.encryptedFileJson) {
        MatrixMediaRequest(
            mxcUri = item.mxcUri,
            encryptedFileJson = item.encryptedFileJson,
            isThumbnail = item.encryptedFileJson == null,
            widthPx = 300,
            heightPx = 300,
        )
    }
    var videoThumbFile by remember(req) { mutableStateOf<java.io.File?>(null) }
    LaunchedEffect(req, item.isVideo) {
        if (item.isVideo) {
            videoThumbFile = resolveVideoThumbnailFile(req)
        }
    }
    val model: Any? = if (item.isVideo) videoThumbFile else req
    val imageModel = rememberAnimatedImageRequest(data = model, reducedMotion = reduced)
    val thumbShape = RoundedCornerShape(10.dp)
    val mediaLabel = when {
        item.isVideo -> "Open video"
        item.isGif -> "Open GIF"
        else -> "Open photo"
    }
    Box(
        modifier = modifier
            .aspectRatio(1f)
            .clip(thumbShape)
            .background(palette.subtleSurface)
            .border(0.5.dp, palette.divider.copy(alpha = 0.55f), thumbShape)
            .tactileClickable(
                onClick = onClick,
                role = Role.Button,
                pressedScale = 0.94f,
            )
            .semantics { contentDescription = mediaLabel },
    ) {
        if (imageModel != null) {
            AsyncImage(
                model = imageModel,
                contentDescription = null,
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize(),
            )
        }
        if (item.isVideo) {
            Box(
                modifier = Modifier
                    .align(Alignment.Center)
                    .size(34.dp)
                    .clip(CircleShape)
                    .background(Color.Black.copy(alpha = 0.56f)),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    imageVector = PhosphorIcons.Fill.Play,
                    contentDescription = null,
                    tint = Color.White,
                    modifier = Modifier.size(15.dp),
                )
            }
        }
    }
}

@Composable
private fun MemberRowItem(
    member: RoomMemberUi,
    onClick: (() -> Unit)? = null,
    onVerifyMember: (() -> Unit)? = null,
) {
    val palette = LocalChatPalette.current
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .then(
                if (onClick != null) {
                    Modifier.tactileClickable(
                        onClick = onClick,
                        onClickLabel = "Manage ${member.displayName}",
                        pressedScale = 0.985f,
                    )
                } else {
                    Modifier
                },
            )
            .padding(horizontal = 16.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        val memberAvatarReq = remember(member.avatarMxc) { matrixAvatarRequest(member.avatarMxc) }
        TactileAvatar(
            seedKey = member.userId,
            displayName = member.displayName,
            avatarModel = memberAvatarReq,
            size = 42.dp,
        )
        Spacer(Modifier.width(12.dp))
        Column(modifier = Modifier.weight(1f)) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(5.dp),
            ) {
                Text(
                    text = if (member.isSelf) "${member.displayName} (You)" else member.displayName,
                    style = MaterialTheme.typography.titleSmall,
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f, fill = false),
                )
                if (member.isVerified && !member.isSelf) {
                    Box(
                        modifier = Modifier
                            .size(16.dp)
                            .clip(CircleShape)
                            .background(palette.onlineSoft),
                        contentAlignment = Alignment.Center,
                    ) {
                        Icon(
                            imageVector = PhosphorIcons.Fill.Check,
                            contentDescription = "Verified",
                            tint = palette.onlineGreen,
                            modifier = Modifier.size(10.dp),
                        )
                    }
                }
            }
            Text(
                text = member.userId,
                style = MaterialTheme.typography.bodySmall,
                color = palette.secondaryText,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
        val roleLabel = when {
            member.isInvited -> "Invited"
            member.powerLevel >= 100 -> "Admin"
            member.powerLevel >= 50 -> "Mod"
            else -> null
        }
        if (onVerifyMember != null) {
            Box(
                modifier = Modifier
                    .widthIn(min = 48.dp)
                    .heightIn(min = 48.dp)
                    .tactileClickable(
                        onClick = onVerifyMember,
                        role = Role.Button,
                        onClickLabel = "Verify ${member.displayName}",
                        feedback = TactileFeedback.Tap,
                        pressedScale = 0.92f,
                    ),
                contentAlignment = Alignment.Center,
            ) {
                Surface(
                    shape = CircleShape,
                    color = palette.subtleSurface,
                ) {
                    Text(
                        text = "Verify",
                        style = MaterialTheme.typography.labelSmall,
                        fontWeight = FontWeight.SemiBold,
                        color = palette.accentContent,
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
                    )
                }
            }
            if (roleLabel != null) {
                Spacer(Modifier.width(6.dp))
            }
        }
        if (roleLabel != null) {
            Surface(
                shape = CircleShape,
                color = if (member.isInvited) palette.subtleSurface else palette.accentSoft,
            ) {
                Text(
                    text = roleLabel,
                    style = MaterialTheme.typography.labelSmall,
                    fontWeight = FontWeight.SemiBold,
                    color = if (member.isInvited) palette.secondaryText else palette.accentContent,
                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
                )
            }
        }
    }
}
