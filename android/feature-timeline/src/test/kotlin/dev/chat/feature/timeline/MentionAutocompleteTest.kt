package dev.chat.feature.timeline

import dev.chat.core.rust.model.RoomMemberUi
import dev.chat.feature.timeline.components.MentionAutocompleteLogic
import dev.chat.feature.timeline.components.MentionQueryMatch
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class MentionAutocompleteTest {

    private val members = listOf(
        RoomMemberUi(userId = "@me:mishmi.sh", displayName = "Me", isSelf = true),
        RoomMemberUi(userId = "@alice:mishmi.sh", displayName = "Alice"),
        RoomMemberUi(userId = "@alex:mishmi.sh", displayName = "Alex"),
        RoomMemberUi(userId = "@bob:mishmi.sh", displayName = "Bob"),
        RoomMemberUi(userId = "@charlie:mishmi.sh", displayName = "Charlie", isInvited = true),
        RoomMemberUi(userId = "@dana:mishmi.sh", displayName = "Dana Smith"),
        RoomMemberUi(userId = "@erin:mishmi.sh", displayName = "@erin_k"),
    )

    @Test
    fun extractsMentionOnlyAtWordBoundaryAndIgnoresEmails() {
        assertEquals(MentionQueryMatch(0, ""), MentionAutocompleteLogic.extractActiveMentionQuery("@"))
        assertEquals(MentionQueryMatch(4, "al"), MentionAutocompleteLogic.extractActiveMentionQuery("hey @al"))
        assertNull(MentionAutocompleteLogic.extractActiveMentionQuery("email me@mishmi.sh"))
        assertNull(MentionAutocompleteLogic.extractActiveMentionQuery("hey @alice "))
        assertNull(MentionAutocompleteLogic.extractActiveMentionQuery("no mention here"))
    }

    @Test
    fun filtersAndRanksCandidatesExcludingSelfAndInvited() {
        val all = MentionAutocompleteLogic.filterCandidates(members, "", "@me:mishmi.sh")
        assertEquals(listOf("@erin_k", "Alex", "Alice", "Bob", "Dana Smith"), all.map { it.displayName })

        val al = MentionAutocompleteLogic.filterCandidates(members, "al", "@me:mishmi.sh")
        assertEquals(listOf("Alex", "Alice"), al.map { it.displayName })
    }

    @Test
    fun appliesMentionReplacementCleanlyIncludingSpacedAndAtPrefixedNames() {
        val match = MentionQueryMatch(startIndex = 4, query = "al")
        assertEquals(
            "hey @Alice ",
            MentionAutocompleteLogic.applyReplacement("hey @al", match, members[1]),
        )
        // Display names with spaces fall back to clean Matrix localpart
        val spaceMatch = MentionQueryMatch(startIndex = 3, query = "da")
        assertEquals(
            "hi @dana ",
            MentionAutocompleteLogic.applyReplacement("hi @da", spaceMatch, members[5]),
        )
        // Leading '@' in display name never produces '@@'
        val atMatch = MentionQueryMatch(startIndex = 0, query = "er")
        assertEquals(
            "@erin_k ",
            MentionAutocompleteLogic.applyReplacement("@er", atMatch, members[6]),
        )
    }
}
