package dev.chat.feature.roomlist

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.input.TextFieldLineLimits
import androidx.compose.foundation.text.input.rememberTextFieldState
import androidx.compose.foundation.text.input.setTextAndPlaceCursorAtEnd
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.adamglin.PhosphorIcons
import com.adamglin.phosphoricons.Bold
import com.adamglin.phosphoricons.Regular
import com.adamglin.phosphoricons.bold.Plus
import com.adamglin.phosphoricons.bold.X
import com.adamglin.phosphoricons.regular.LockSimple
import com.adamglin.phosphoricons.regular.MagnifyingGlass
import com.adamglin.phosphoricons.regular.Users
import dev.chat.core.design.components.BlurBehindWindow
import dev.chat.core.design.components.CapsuleTabOption
import dev.chat.core.design.components.FocusLiftWell
import dev.chat.core.design.components.IconMedallion
import dev.chat.core.design.components.LiquidCapsuleTabs
import dev.chat.core.design.components.MishmishSheetDragHandle
import dev.chat.core.design.components.MishmishSheetShape
import dev.chat.core.design.components.TactileAvatar
import dev.chat.core.design.components.TactileCard
import dev.chat.core.design.components.TactileFeedback
import dev.chat.core.design.components.coralGlow
import dev.chat.core.design.components.tactileClickable
import dev.chat.core.design.theme.LocalChatPalette
import dev.chat.core.rust.model.DirectoryUserUi
import dev.chat.core.rust.repo.ChatRepository
import kotlinx.coroutines.delay

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
internal fun NewChatBottomSheet(
    repository: ChatRepository,
    onDismiss: () -> Unit,
    onStartDm: (userId: String) -> Unit,
    onCreateGroup: (name: String, topic: String?, inviteUserIds: List<String>, encrypted: Boolean) -> Unit,
) {
    val palette = LocalChatPalette.current
    var modeIndex by rememberSaveable { mutableIntStateOf(0) } // 0 = Direct, 1 = Group
    val modeTabs = remember {
        listOf(
            CapsuleTabOption("Direct"),
            CapsuleTabOption("New group"),
        )
    }

    // Direct message state
    var dmQuery by rememberSaveable { mutableStateOf("") }
    var directoryMatches by remember { mutableStateOf<List<DirectoryUserUi>>(emptyList()) }

    // Group creation state
    var groupName by rememberSaveable { mutableStateOf("") }
    var groupTopic by rememberSaveable { mutableStateOf("") }
    var memberQuery by rememberSaveable { mutableStateOf("") }
    var groupEncrypted by rememberSaveable { mutableStateOf(true) }
    val invitedMembers = remember { mutableStateListOf<String>() }
    var memberMatches by remember { mutableStateOf<List<DirectoryUserUi>>(emptyList()) }

    LaunchedEffect(dmQuery) {
        val q = dmQuery.trim()
        if (q.isEmpty()) {
            directoryMatches = emptyList()
            return@LaunchedEffect
        }
        delay(180)
        directoryMatches = repository.searchUserDirectory(q)
    }

    LaunchedEffect(memberQuery) {
        val q = memberQuery.trim()
        if (q.isEmpty()) {
            memberMatches = emptyList()
            return@LaunchedEffect
        }
        delay(180)
        memberMatches = repository.searchUserDirectory(q)
    }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        containerColor = palette.canvasBackground,
        shape = MishmishSheetShape,
        dragHandle = { MishmishSheetDragHandle() },
        scrimColor = Color.Black.copy(alpha = 0.14f),
    ) {
        BlurBehindWindow()
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .navigationBarsPadding()
                .padding(horizontal = 18.dp)
                .padding(bottom = 22.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Text(
                    text = if (modeIndex == 0) "New message" else "Create group",
                    style = MaterialTheme.typography.headlineSmall,
                    color = MaterialTheme.colorScheme.onBackground,
                )
                IconMedallion(
                    icon = PhosphorIcons.Bold.X,
                    contentDescription = "Close",
                    tint = palette.secondaryText,
                    containerColor = palette.subtleSurface,
                    visualSize = 36.dp,
                    iconSize = 16.dp,
                    onClick = onDismiss,
                )
            }

            LiquidCapsuleTabs(
                options = modeTabs,
                selectedIndex = modeIndex,
                onSelect = { modeIndex = it },
                modifier = Modifier.fillMaxWidth(),
            )

            if (modeIndex == 0) {
                SheetTextField(
                    value = dmQuery,
                    onValueChange = { dmQuery = it },
                    placeholder = "Search people or enter @user:server",
                    leadingIcon = PhosphorIcons.Regular.MagnifyingGlass,
                )

                val cleanHandle = dmQuery.trim()
                val looksLikeHandle = cleanHandle.startsWith("@") && cleanHandle.contains(":")

                if (directoryMatches.isNotEmpty()) {
                    Text(
                        text = "Directory",
                        style = MaterialTheme.typography.labelMedium,
                        color = palette.secondaryText,
                        modifier = Modifier.padding(start = 4.dp),
                    )
                    Column(modifier = Modifier.fillMaxWidth()) {
                        directoryMatches.forEachIndexed { idx, user ->
                            DirectoryUserRow(
                                user = user,
                                trailingLabel = "Message",
                                onClick = {
                                    onStartDm(user.userId)
                                    onDismiss()
                                },
                            )
                            if (idx < directoryMatches.lastIndex) {
                                HorizontalDivider(
                                    color = palette.divider.copy(alpha = 0.72f),
                                    thickness = 0.5.dp,
                                    modifier = Modifier.padding(start = 58.dp, end = 4.dp),
                                )
                            }
                        }
                    }
                }

                if (looksLikeHandle && directoryMatches.none { it.userId.equals(cleanHandle, ignoreCase = true) }) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = 52.dp)
                            .coralGlow(CircleShape, strength = 0.7f, radius = 12.dp)
                            .clip(CircleShape)
                            .background(palette.accent)
                            .tactileClickable(
                                onClick = {
                                    onStartDm(cleanHandle)
                                    onDismiss()
                                },
                                feedback = TactileFeedback.Confirm,
                                pressedScale = 0.96f,
                            ),
                        contentAlignment = Alignment.Center,
                    ) {
                        Text(
                            text = "Start chat with $cleanHandle",
                            style = MaterialTheme.typography.labelLarge,
                            color = Color.White,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.padding(horizontal = 20.dp),
                        )
                    }
                } else if (dmQuery.isBlank()) {
                    Text(
                        text = "Search by name, or enter a Matrix ID like @alice:mishmi.sh.",
                        style = MaterialTheme.typography.bodySmall,
                        color = palette.secondaryText,
                        modifier = Modifier.padding(horizontal = 4.dp),
                    )
                }
            } else {
                // New Group Mode
                SheetTextField(
                    value = groupName,
                    onValueChange = { groupName = it },
                    placeholder = "Group name (e.g. Weekend Trip)",
                    leadingIcon = PhosphorIcons.Regular.Users,
                )

                SheetTextField(
                    value = groupTopic,
                    onValueChange = { groupTopic = it },
                    placeholder = "Topic (optional)",
                    leadingIcon = null,
                )

                // Invite members section
                SheetTextField(
                    value = memberQuery,
                    onValueChange = { memberQuery = it },
                    placeholder = "Invite people (@handle:server or name)",
                    leadingIcon = PhosphorIcons.Regular.MagnifyingGlass,
                    trailingAction = {
                        val candidate = memberQuery.trim()
                        if (candidate.startsWith("@") && candidate.contains(":") && candidate !in invitedMembers) {
                            Box(
                                modifier = Modifier
                                    .size(48.dp)
                                    .clip(CircleShape)
                                    .tactileClickable(
                                        onClick = {
                                            invitedMembers.add(candidate)
                                            memberQuery = ""
                                        },
                                        feedback = TactileFeedback.Confirm,
                                        pressedScale = 0.90f,
                                    ),
                                contentAlignment = Alignment.Center,
                            ) {
                                Box(
                                    modifier = Modifier
                                        .size(38.dp)
                                        .clip(CircleShape)
                                        .background(palette.accent),
                                    contentAlignment = Alignment.Center,
                                ) {
                                    Icon(
                                        imageVector = PhosphorIcons.Bold.Plus,
                                        contentDescription = "Add member",
                                        tint = Color.White,
                                        modifier = Modifier.size(18.dp),
                                    )
                                }
                            }
                        }
                    },
                )

                if (memberMatches.isNotEmpty()) {
                    Column(modifier = Modifier.fillMaxWidth()) {
                        memberMatches.take(4).forEachIndexed { idx, user ->
                            val alreadyAdded = user.userId in invitedMembers
                            DirectoryUserRow(
                                user = user,
                                trailingLabel = if (alreadyAdded) "Added" else "Add",
                                onClick = {
                                    if (!alreadyAdded) invitedMembers.add(user.userId)
                                    memberQuery = ""
                                },
                            )
                            if (idx < memberMatches.take(4).lastIndex) {
                                HorizontalDivider(
                                    color = palette.divider.copy(alpha = 0.72f),
                                    thickness = 0.5.dp,
                                    modifier = Modifier.padding(start = 58.dp, end = 4.dp),
                                )
                            }
                        }
                    }
                }

                if (invitedMembers.isNotEmpty()) {
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        invitedMembers.forEach { handle ->
                            Box(
                                modifier = Modifier
                                    .heightIn(min = 48.dp)
                                    .tactileClickable(
                                        onClick = { invitedMembers.remove(handle) },
                                        pressedScale = 0.94f,
                                    ),
                                contentAlignment = Alignment.Center,
                            ) {
                                Surface(
                                    shape = CircleShape,
                                    color = palette.accentSoft,
                                    border = BorderStroke(1.dp, palette.accent.copy(alpha = 0.35f)),
                                ) {
                                    Row(
                                        modifier = Modifier.padding(start = 12.dp, end = 9.dp, top = 7.dp, bottom = 7.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                                    ) {
                                        Text(
                                            text = handle,
                                            style = MaterialTheme.typography.labelMedium,
                                            color = palette.accentContent,
                                            fontWeight = FontWeight.SemiBold,
                                        )
                                        Icon(
                                            imageVector = PhosphorIcons.Bold.X,
                                            contentDescription = "Remove $handle",
                                            tint = palette.accentContent,
                                            modifier = Modifier.size(13.dp),
                                        )
                                    }
                                }
                            }
                        }
                    }
                }

                // Private encryption toggle card
                TactileCard(modifier = Modifier.fillMaxWidth(), shape = RoundedCornerShape(20.dp)) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 14.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        IconMedallion(
                            icon = PhosphorIcons.Regular.LockSimple,
                            contentDescription = null,
                            tint = palette.onlineGreen,
                            containerColor = palette.onlineSoft,
                            visualSize = 38.dp,
                            iconSize = 18.dp,
                        )
                        Spacer(Modifier.width(12.dp))
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = "Encrypted group",
                                style = MaterialTheme.typography.titleSmall,
                                color = MaterialTheme.colorScheme.onSurface,
                            )
                            Text(
                                text = "Only members can read messages",
                                style = MaterialTheme.typography.bodySmall,
                                color = palette.secondaryText,
                            )
                        }
                        Switch(
                            checked = groupEncrypted,
                            onCheckedChange = { groupEncrypted = it },
                            colors = SwitchDefaults.colors(
                                checkedThumbColor = Color.White,
                                checkedTrackColor = palette.accent,
                            ),
                        )
                    }
                }

                val canCreate = groupName.trim().isNotEmpty()
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 52.dp)
                        .then(
                            if (canCreate) {
                                Modifier.coralGlow(CircleShape, strength = 0.72f, radius = 12.dp)
                            } else {
                                Modifier
                            },
                        )
                        .clip(CircleShape)
                        .background(if (canCreate) palette.accent else palette.subtleSurface)
                        .tactileClickable(
                            onClick = {
                                if (canCreate) {
                                    onCreateGroup(
                                        groupName.trim(),
                                        groupTopic.trim().takeIf { it.isNotEmpty() },
                                        invitedMembers.toList(),
                                        groupEncrypted,
                                    )
                                    onDismiss()
                                }
                            },
                            enabled = canCreate,
                            feedback = TactileFeedback.Confirm,
                            pressedScale = 0.96f,
                        ),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        text = if (invitedMembers.isEmpty()) {
                            "Create group"
                        } else {
                            "Create group (${invitedMembers.size} invited)"
                        },
                        style = MaterialTheme.typography.labelLarge,
                        color = if (canCreate) Color.White else palette.secondaryText,
                    )
                }
            }
        }
    }
}

@Composable
private fun DirectoryUserRow(
    user: DirectoryUserUi,
    trailingLabel: String,
    onClick: () -> Unit,
) {
    val palette = LocalChatPalette.current
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(14.dp))
            .tactileClickable(onClick = onClick, pressedScale = 0.985f)
            .padding(horizontal = 4.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        TactileAvatar(
            seedKey = user.userId,
            displayName = user.displayName,
            avatarModel = dev.chat.core.rust.media.matrixAvatarRequest(user.avatarMxc),
            size = 42.dp,
        )
        Spacer(Modifier.width(12.dp))
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = user.displayName,
                style = MaterialTheme.typography.titleSmall,
                color = MaterialTheme.colorScheme.onSurface,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                text = user.userId,
                style = MaterialTheme.typography.bodySmall,
                color = palette.secondaryText,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
        Surface(
            shape = CircleShape,
            color = palette.accentSoft,
        ) {
            Text(
                text = trailingLabel,
                style = MaterialTheme.typography.labelSmall,
                fontWeight = FontWeight.SemiBold,
                color = palette.accentContent,
                modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
            )
        }
    }
}

@Composable
private fun SheetTextField(
    value: String,
    onValueChange: (String) -> Unit,
    placeholder: String,
    leadingIcon: androidx.compose.ui.graphics.vector.ImageVector?,
    trailingAction: @Composable (() -> Unit)? = null,
) {
    val palette = LocalChatPalette.current
    val latestValue by rememberUpdatedState(value)
    val latestOnValueChange by rememberUpdatedState(onValueChange)
    val state = rememberTextFieldState(initialText = value)
    LaunchedEffect(value) {
        if (state.text.toString() != value) state.setTextAndPlaceCursorAtEnd(value)
    }
    LaunchedEffect(state) {
        snapshotFlow { state.text.toString() }.collect { current ->
            if (current != latestValue) latestOnValueChange(current)
        }
    }
    val interactionSource = remember { MutableInteractionSource() }
    val isFocused by interactionSource.collectIsFocusedAsState()

    FocusLiftWell(
        focused = isFocused,
        shape = RoundedCornerShape(18.dp),
        restingColor = palette.subtleSurface,
        focusedColor = palette.cardSurface,
        modifier = Modifier
            .fillMaxWidth()
            .height(50.dp),
    ) {
        Row(
            modifier = Modifier
                .fillMaxSize()
                .padding(start = 14.dp, end = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            if (leadingIcon != null) {
                Icon(
                    imageVector = leadingIcon,
                    contentDescription = null,
                    tint = if (isFocused) palette.accentContent else palette.secondaryText,
                    modifier = Modifier.size(19.dp),
                )
                Spacer(Modifier.width(10.dp))
            }
            BasicTextField(
                state = state,
                lineLimits = TextFieldLineLimits.SingleLine,
                interactionSource = interactionSource,
                textStyle = MaterialTheme.typography.bodyMedium.copy(
                    color = MaterialTheme.colorScheme.onSurface,
                ),
                cursorBrush = SolidColor(palette.accent),
                modifier = Modifier.weight(1f),
                decorator = { innerTextField ->
                    Box(
                        modifier = Modifier.fillMaxSize(),
                        contentAlignment = Alignment.CenterStart,
                    ) {
                        if (value.isEmpty()) {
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
            trailingAction?.invoke()
        }
    }
}
