package dev.chat.feature.timeline.components

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import dev.chat.core.design.components.TactileAvatar
import dev.chat.core.design.components.TactileFeedback
import dev.chat.core.design.components.tactileClickable
import dev.chat.core.design.theme.LocalChatPalette
import dev.chat.core.rust.media.matrixAvatarRequest
import dev.chat.core.rust.model.RoomMemberUi
import kotlinx.collections.immutable.ImmutableList

data class MentionQueryMatch(
    val startIndex: Int,
    val query: String,
)

object MentionAutocompleteLogic {
    private const val MAX_QUERY_LEN = 32
    private val VALID_MENTION_HANDLE_REGEX = Regex("""^[\p{L}\p{N}._=-]{1,48}$""")

    /**
     * Extracts an active trailing `@query` token when `@` is at index 0 or preceded by whitespace,
     * ignoring email addresses (`alice@example.com`) and oversized tokens.
     */
    fun extractActiveMentionQuery(text: String): MentionQueryMatch? {
        if (text.isEmpty()) return null
        var idx = text.length - 1
        while (idx >= 0 && !text[idx].isWhitespace()) {
            if (text[idx] == '@') {
                val atBoundary = idx == 0 || text[idx - 1].isWhitespace()
                if (!atBoundary) return null
                val query = text.substring(idx + 1)
                if (query.length > MAX_QUERY_LEN || query.contains('@')) return null
                return MentionQueryMatch(startIndex = idx, query = query)
            }
            idx--
        }
        return null
    }

    fun filterCandidates(
        members: List<RoomMemberUi>,
        query: String,
        ownUserId: String?,
        limit: Int = 6,
    ): List<RoomMemberUi> {
        val needle = query.trim().lowercase()
        val eligible = members.asSequence()
            .filter { !it.isSelf && !it.isInvited && (ownUserId == null || it.userId != ownUserId) }

        if (needle.isEmpty()) {
            return eligible
                .sortedBy { it.displayName.lowercase() }
                .take(limit)
                .toList()
        }

        return eligible
            .mapNotNull { member ->
                val nameLower = member.displayName.lowercase()
                val localpartLower = member.userId.removePrefix("@").substringBefore(":").lowercase()
                val rank = when {
                    nameLower.startsWith(needle) -> 0
                    localpartLower.startsWith(needle) -> 1
                    nameLower.contains(needle) -> 2
                    localpartLower.contains(needle) -> 3
                    else -> return@mapNotNull null
                }
                rank to member
            }
            .sortedWith(compareBy<Pair<Int, RoomMemberUi>> { it.first }.thenBy { it.second.displayName.lowercase() })
            .map { it.second }
            .take(limit)
            .toList()
    }

    fun applyReplacement(
        text: String,
        match: MentionQueryMatch,
        member: RoomMemberUi,
    ): String {
        val safeStart = match.startIndex.coerceIn(0, text.length)
        val cleanedDisplayName = member.displayName.trim().trimStart('@')
        val localpart = member.userId.removePrefix("@").substringBefore(":").trim()
        val handle = when {
            VALID_MENTION_HANDLE_REGEX.matches(cleanedDisplayName) -> cleanedDisplayName
            localpart.isNotEmpty() -> localpart
            else -> member.userId.removePrefix("@").trim()
        }
        return buildString(safeStart + handle.length + 2) {
            append(text, 0, safeStart)
            append('@')
            append(handle)
            append(' ')
        }
    }
}

@Composable
internal fun MentionAutocompleteBar(
    members: ImmutableList<RoomMemberUi>,
    onSelect: (RoomMemberUi) -> Unit,
    modifier: Modifier = Modifier,
) {
    val palette = LocalChatPalette.current
    Column(
        modifier = modifier
            .fillMaxWidth()
            .background(palette.chromeSurface),
    ) {
        HorizontalDivider(
            color = palette.divider.copy(alpha = 0.72f),
            thickness = 0.5.dp,
        )
        LazyColumn(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(max = 196.dp),
        ) {
            itemsIndexed(
                items = members,
                key = { _, m -> m.userId },
                contentType = { _, _ -> "mention_candidate" },
            ) { idx, member ->
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 48.dp)
                        .tactileClickable(
                            onClick = { onSelect(member) },
                            feedback = TactileFeedback.Confirm,
                            pressedScale = 0.99f,
                        )
                        .padding(horizontal = 16.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    TactileAvatar(
                        seedKey = member.userId,
                        displayName = member.displayName,
                        avatarModel = matrixAvatarRequest(member.avatarMxc, sizePx = 96),
                        size = 32.dp,
                    )
                    Spacer(Modifier.width(12.dp))
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = member.displayName,
                            style = MaterialTheme.typography.bodyMedium,
                            fontWeight = FontWeight.SemiBold,
                            color = MaterialTheme.colorScheme.onSurface,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                        Text(
                            text = member.userId,
                            style = MaterialTheme.typography.labelSmall,
                            color = palette.secondaryText,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
                if (idx < members.lastIndex) {
                    HorizontalDivider(
                        color = palette.divider.copy(alpha = 0.6f),
                        thickness = 0.5.dp,
                        modifier = Modifier.padding(start = 60.dp, end = 16.dp),
                    )
                }
            }
        }
    }
}
