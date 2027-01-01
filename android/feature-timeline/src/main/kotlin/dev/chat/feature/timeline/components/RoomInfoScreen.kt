package dev.chat.feature.timeline.components

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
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
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.HorizontalDivider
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
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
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
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.chat.core.design.components.IconMedallion
import dev.chat.core.design.components.TactileAvatar
import dev.chat.core.design.components.TactileCard
import dev.chat.core.design.components.TactileFeedback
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
 * Full-screen Chat & Group Profile screen:
 * - Avatar, room name, topic, and quick actions (Voice, Video, Pin, Mute)
 * - Shared Media gallery grid (photos & videos straight from timeline)
 * - Room members list with power-level badges + live directory Invite dialog
 * - Edit group name/topic & Leave conversation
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

    var details by remember(room.roomId) { mutableStateOf<RoomDetailsUi?>(null) }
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
        val loaded = repository.loadRoomDetails(room.roomId)
        if (loaded != null) details = loaded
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

    Box(
        modifier = modifier
            .fillMaxSize()
            .background(palette.canvasBackground),
    ) {
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .statusBarsPadding()
                .navigationBarsPadding(),
            contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 8.dp, bottom = 32.dp),
            verticalArrangement = Arrangement.spacedBy(0.dp),
        ) {
            item(key = "header_nav") {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(bottom = 14.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    IconMedallion(
                        icon = PhosphorIcons.Bold.ArrowLeft,
                        contentDescription = "Back",
                        tint = MaterialTheme.colorScheme.onSurface,
                        containerColor = palette.subtleSurface,
                        visualSize = 40.dp,
                        iconSize = 19.dp,
                        onClick = onBack,
                    )
                    if (canEditGroup) {
                        IconMedallion(
                            icon = PhosphorIcons.Regular.PencilSimple,
                            contentDescription = "Edit group",
                            tint = MaterialTheme.colorScheme.onSurface,
                            containerColor = palette.subtleSurface,
                            visualSize = 40.dp,
                            iconSize = 19.dp,
                            onClick = { showEditDialog = true },
                        )
                    }
                }
            }

            item(key = "profile_hero") {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(top = 4.dp, bottom = 18.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    val roomAvatarMxc = details?.avatarMxc ?: room.avatarMxc
                    Box(
                        modifier = if (canEditGroup) {
                            Modifier.tactileClickable(
                                onClick = {
                                    roomAvatarPicker.launch(
                                        PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly),
                                    )
                                },
                                pressedScale = 0.94f,
                            )
                        } else {
                            Modifier
                        },
                    ) {
                        TactileAvatar(
                            seedKey = room.roomId,
                            displayName = displayTitle,
                            avatarModel = matrixAvatarRequest(roomAvatarMxc, sizePx = 280),
                            size = 86.dp,
                        )
                        if (canEditGroup) {
                            Surface(
                                shape = CircleShape,
                                color = palette.cardSurface,
                                border = BorderStroke(1.dp, palette.cardBorder),
                                modifier = Modifier
                                    .align(Alignment.BottomEnd)
                                    .size(30.dp),
                            ) {
                                Box(contentAlignment = Alignment.Center) {
                                    Icon(
                                        imageVector = PhosphorIcons.Regular.Camera,
                                        contentDescription = "Change group photo",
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
                            maxLines = 3,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }

                    Spacer(Modifier.height(18.dp))

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        QuickActionTile(
                            icon = PhosphorIcons.Fill.Phone,
                            label = "Voice",
                            tint = palette.onlineGreen,
                            iconBg = palette.onlineSoft,
                            onClick = onStartVoiceCall,
                            modifier = Modifier.weight(1f),
                        )
                        QuickActionTile(
                            icon = PhosphorIcons.Fill.VideoCamera,
                            label = "Video",
                            tint = MaterialTheme.colorScheme.onSurface,
                            iconBg = palette.subtleSurface,
                            onClick = onStartVideoCall,
                            modifier = Modifier.weight(1f),
                        )
                        QuickActionTile(
                            icon = PhosphorIcons.Fill.PushPin,
                            label = if (isPinned) "Pinned" else "Pin",
                            tint = if (isPinned) palette.accentContent else MaterialTheme.colorScheme.onSurface,
                            iconBg = if (isPinned) palette.accentSoft else palette.subtleSurface,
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
                            iconBg = if (isMuted) palette.accentSoft else palette.subtleSurface,
                            onClick = { repository.toggleRoomMuted(room.roomId) },
                            modifier = Modifier.weight(1f),
                        )
                    }
                }
            }

            val inviteLink = details?.inviteLink
            if (!room.isDirect && !inviteLink.isNullOrBlank()) {
                item(key = "group_invite_link") {
                    TactileCard(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(bottom = 14.dp),
                        shape = RoundedCornerShape(22.dp),
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 14.dp, vertical = 12.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            IconMedallion(
                                icon = PhosphorIcons.Regular.Link,
                                contentDescription = null,
                                tint = palette.accentContent,
                                containerColor = palette.accentSoft,
                                visualSize = 38.dp,
                                iconSize = 18.dp,
                            )
                            Spacer(Modifier.width(12.dp))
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
                            IconMedallion(
                                icon = PhosphorIcons.Regular.Copy,
                                contentDescription = "Copy group link",
                                tint = MaterialTheme.colorScheme.onSurface,
                                containerColor = palette.subtleSurface,
                                visualSize = 36.dp,
                                iconSize = 17.dp,
                                onClick = {
                                    val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                                    cm.setPrimaryClip(ClipData.newPlainText("Group link", inviteLink))
                                    repository.emitNoticeMessage("Group link copied")
                                },
                            )
                            IconMedallion(
                                icon = PhosphorIcons.Regular.ShareNetwork,
                                contentDescription = "Share group link",
                                tint = MaterialTheme.colorScheme.onSurface,
                                containerColor = palette.subtleSurface,
                                visualSize = 36.dp,
                                iconSize = 17.dp,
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
                    }
                }
            }

            if (sharedMedia.isNotEmpty()) {
                item(key = "shared_media") {
                    TactileCard(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(bottom = 14.dp),
                        shape = RoundedCornerShape(22.dp),
                    ) {
                        Column(modifier = Modifier.padding(14.dp)) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween,
                            ) {
                                Text(
                                    text = "Shared media",
                                    style = MaterialTheme.typography.titleSmall,
                                    color = MaterialTheme.colorScheme.onSurface,
                                )
                                Text(
                                    text = "${sharedMedia.size}",
                                    style = MaterialTheme.typography.labelMedium.tabular(),
                                    color = palette.secondaryText,
                                )
                            }
                            Spacer(Modifier.height(10.dp))
                            val rowsChunked = sharedMedia.take(9).chunked(3)
                            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                rowsChunked.forEach { rowItems ->
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.spacedBy(6.dp),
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
                    }
                }
            }

            val members = details?.members.orEmpty()
            if (members.isNotEmpty() || !room.isDirect) {
                val hasMembers = members.isNotEmpty()
                val headerShape = if (hasMembers) {
                    RoundedCornerShape(topStart = 22.dp, topEnd = 22.dp)
                } else {
                    RoundedCornerShape(22.dp)
                }
                val borderColor = palette.cardBorder
                item(key = "members_header") {
                    Surface(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(bottom = if (hasMembers) 0.dp else 14.dp),
                        shape = headerShape,
                        color = palette.cardSurface,
                        border = if (hasMembers) null else BorderStroke(1.dp, borderColor),
                    ) {
                        Column(
                            modifier = if (hasMembers) {
                                Modifier.drawWithContent {
                                    drawContent()
                                    val stroke = 1.dp.toPx()
                                    val half = stroke / 2f
                                    val r = (22.dp.toPx() - half).coerceAtLeast(0f)
                                    val path = Path().apply {
                                        moveTo(half, size.height)
                                        lineTo(half, half + r)
                                        arcTo(
                                            rect = Rect(half, half, half + 2 * r, half + 2 * r),
                                            startAngleDegrees = 180f,
                                            sweepAngleDegrees = 90f,
                                            forceMoveTo = false,
                                        )
                                        lineTo(size.width - half - r, half)
                                        arcTo(
                                            rect = Rect(size.width - half - 2 * r, half, size.width - half, half + 2 * r),
                                            startAngleDegrees = 270f,
                                            sweepAngleDegrees = 90f,
                                            forceMoveTo = false,
                                        )
                                        lineTo(size.width - half, size.height)
                                    }
                                    drawPath(path, color = borderColor, style = Stroke(width = stroke))
                                }
                            } else {
                                Modifier
                            },
                        ) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(start = 16.dp, end = 10.dp, top = 8.dp, bottom = 8.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween,
                            ) {
                                Text(
                                    text = "Members (${members.size})",
                                    style = MaterialTheme.typography.titleSmall.tabular(),
                                    color = MaterialTheme.colorScheme.onSurface,
                                    modifier = Modifier.padding(vertical = 6.dp),
                                )
                                if (!room.isDirect) {
                                    Box(
                                        modifier = Modifier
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
                                                    contentDescription = "Invite member",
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
                            if (hasMembers) {
                                HorizontalDivider(
                                    color = palette.divider,
                                    thickness = 1.dp,
                                )
                            }
                        }
                    }
                }

                itemsIndexed(
                    items = members,
                    key = { _, member -> "member_${member.userId}" },
                    contentType = { _, _ -> "room_member" },
                ) { idx, member ->
                    val isLast = idx == members.lastIndex
                    val rowShape = if (isLast) {
                        RoundedCornerShape(bottomStart = 22.dp, bottomEnd = 22.dp)
                    } else {
                        RoundedCornerShape(0.dp)
                    }
                    val canManageMember = !room.isDirect &&
                        !member.isSelf &&
                        selfPowerLevel >= 50L &&
                        selfPowerLevel > member.powerLevel
                    Surface(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(bottom = if (isLast) 14.dp else 0.dp),
                        shape = rowShape,
                        color = palette.cardSurface,
                    ) {
                        Column(
                            modifier = Modifier.drawWithContent {
                                drawContent()
                                val stroke = 1.dp.toPx()
                                val half = stroke / 2f
                                if (isLast) {
                                    val r = (22.dp.toPx() - half).coerceAtLeast(0f)
                                    val path = Path().apply {
                                        moveTo(half, 0f)
                                        lineTo(half, size.height - half - r)
                                        arcTo(
                                            rect = Rect(half, size.height - half - 2 * r, half + 2 * r, size.height - half),
                                            startAngleDegrees = 180f,
                                            sweepAngleDegrees = -90f,
                                            forceMoveTo = false,
                                        )
                                        lineTo(size.width - half - r, size.height - half)
                                        arcTo(
                                            rect = Rect(
                                                size.width - half - 2 * r,
                                                size.height - half - 2 * r,
                                                size.width - half,
                                                size.height - half,
                                            ),
                                            startAngleDegrees = 90f,
                                            sweepAngleDegrees = -90f,
                                            forceMoveTo = false,
                                        )
                                        lineTo(size.width - half, 0f)
                                    }
                                    drawPath(path, color = borderColor, style = Stroke(width = stroke))
                                } else {
                                    drawLine(
                                        color = borderColor,
                                        start = Offset(half, 0f),
                                        end = Offset(half, size.height),
                                        strokeWidth = stroke,
                                    )
                                    drawLine(
                                        color = borderColor,
                                        start = Offset(size.width - half, 0f),
                                        end = Offset(size.width - half, size.height),
                                        strokeWidth = stroke,
                                    )
                                }
                            },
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
                                    color = palette.divider,
                                    thickness = 1.dp,
                                    modifier = Modifier.padding(start = 68.dp, end = 16.dp),
                                )
                            }
                        }
                    }
                }
            }

            item(key = "leave_card") {
                TactileCard(modifier = Modifier.fillMaxWidth(), shape = RoundedCornerShape(22.dp)) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = 58.dp)
                            .tactileClickable(
                                onClick = { showLeaveDialog = true },
                                pressedScale = 0.985f,
                            )
                            .padding(horizontal = 14.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        IconMedallion(
                            icon = PhosphorIcons.Regular.SignOut,
                            contentDescription = null,
                            tint = palette.destructive,
                            containerColor = palette.destructiveSoft,
                            visualSize = 38.dp,
                            iconSize = 18.dp,
                        )
                        Spacer(Modifier.width(14.dp))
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
private fun QuickActionTile(
    icon: ImageVector,
    label: String,
    tint: Color,
    iconBg: Color,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Column(
        modifier = modifier
            .clip(RoundedCornerShape(16.dp))
            .tactileClickable(onClick = onClick, pressedScale = 0.92f)
            .padding(vertical = 8.dp, horizontal = 4.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(7.dp),
    ) {
        Box(
            modifier = Modifier
                .size(48.dp)
                .clip(CircleShape)
                .background(iconBg),
            contentAlignment = Alignment.Center,
        ) {
            Icon(
                imageVector = icon,
                contentDescription = label,
                tint = tint,
                modifier = Modifier.size(21.dp),
            )
        }
        Text(
            text = label,
            style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.onSurface,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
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
    val req = remember(item.mxcUri, item.encryptedFileJson) {
        MatrixMediaRequest(
            mxcUri = item.mxcUri,
            encryptedFileJson = item.encryptedFileJson,
            isThumbnail = item.encryptedFileJson == null,
            widthPx = 300,
            heightPx = 300,
        )
    }
    var videoThumbFile by remember(item.mxcUri) { mutableStateOf<java.io.File?>(null) }
    LaunchedEffect(item.mxcUri, item.isVideo) {
        if (item.isVideo) {
            videoThumbFile = resolveVideoThumbnailFile(req)
        }
    }
    Box(
        modifier = modifier
            .aspectRatio(1f)
            .clip(RoundedCornerShape(14.dp))
            .background(palette.subtleSurface)
            .tactileClickable(onClick = onClick, pressedScale = 0.94f),
    ) {
        val model: Any? = if (item.isVideo) videoThumbFile else req
        if (model != null) {
            AsyncImage(
                model = model,
                contentDescription = if (item.isVideo) "Video preview" else "Photo",
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize(),
            )
        }
        if (item.isVideo) {
            Box(
                modifier = Modifier
                    .align(Alignment.Center)
                    .size(36.dp)
                    .clip(CircleShape)
                    .background(Color.Black.copy(alpha = 0.56f)),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    imageVector = PhosphorIcons.Fill.Play,
                    contentDescription = "Play video",
                    tint = Color.White,
                    modifier = Modifier.size(16.dp),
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
                    Modifier.tactileClickable(onClick = onClick, pressedScale = 0.985f)
                } else {
                    Modifier
                },
            )
            .padding(horizontal = 14.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        TactileAvatar(
            seedKey = member.userId,
            displayName = member.displayName,
            avatarModel = matrixAvatarRequest(member.avatarMxc),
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
                    .heightIn(min = 48.dp)
                    .tactileClickable(
                        onClick = onVerifyMember,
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
