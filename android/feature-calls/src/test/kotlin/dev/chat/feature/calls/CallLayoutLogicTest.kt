package dev.chat.feature.calls

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class CallLayoutLogicTest {

    @Test
    fun resolveParticipantDisplayName_prefersFriendlyLiveKitName() {
        val name = CallLayoutLogic.resolveParticipantDisplayName(
            identity = "@alice:mishmi.sh",
            liveKitName = "Alice",
            isDirect = false,
            roomTitle = "Family",
        )
        assertEquals("Alice", name)
    }

    @Test
    fun resolveParticipantDisplayName_usesRoomTitleForDirectRawMxid() {
        val name = CallLayoutLogic.resolveParticipantDisplayName(
            identity = "@bob:mishmi.sh",
            liveKitName = "@bob:mishmi.sh",
            isDirect = true,
            roomTitle = "Bob Hassan",
        )
        assertEquals("Bob Hassan", name)
    }

    @Test
    fun resolveParticipantDisplayName_formatsGroupMxidLocalpart() {
        val name = CallLayoutLogic.resolveParticipantDisplayName(
            identity = "@sara:mishmi.sh",
            liveKitName = null,
            isDirect = false,
            roomTitle = "Weekend",
        )
        assertEquals("Sara", name)
    }

    @Test
    fun selectPrimaryRemoteParticipant_prefersSpeakingVideoParticipant() {
        val alice = CallParticipantUi(identity = "alice", displayName = "Alice", isSpeaking = false, isVideoEnabled = true)
        val bob = CallParticipantUi(identity = "bob", displayName = "Bob", isSpeaking = true, isVideoEnabled = true)
        val carol = CallParticipantUi(identity = "carol", displayName = "Carol", isSpeaking = true, isVideoEnabled = false)

        val picked = CallLayoutLogic.selectPrimaryRemoteParticipant(
            remoteParticipants = listOf(alice, carol, bob),
            remoteVideoIds = setOf("alice", "bob"),
        )
        assertEquals("bob", picked?.identity)
    }

    @Test
    fun selectPrimaryRemoteParticipant_handlesEmptyList() {
        assertNull(CallLayoutLogic.selectPrimaryRemoteParticipant(emptyList(), emptySet()))
    }

    @Test
    fun nearestCorner_snapsAcrossMidlineWithVelocity() {
        val corner = CallLayoutLogic.nearestCorner(
            centerX = 180f,
            centerY = 120f,
            boundsWidth = 400f,
            boundsHeight = 800f,
            velocityX = 900f,
            velocityY = 0f,
        )
        assertEquals(CallPipCorner.TopEnd, corner)
    }

    @Test
    fun nearestCorner_snapsToBottomStartAtRest() {
        val corner = CallLayoutLogic.nearestCorner(
            centerX = 90f,
            centerY = 620f,
            boundsWidth = 400f,
            boundsHeight = 800f,
        )
        assertEquals(CallPipCorner.BottomStart, corner)
    }

    @Test
    fun shouldCommitVerticalAnswer_commitsOnDistanceOrUpwardFlick() {
        assertTrue(CallLayoutLogic.shouldCommitVerticalAnswer(upwardProgress = 0.68f))
        assertTrue(
            CallLayoutLogic.shouldCommitVerticalAnswer(
                upwardProgress = 0.32f,
                velocityYPxPerSec = -1_400f,
            ),
        )
        assertFalse(
            CallLayoutLogic.shouldCommitVerticalAnswer(
                upwardProgress = 0.20f,
                velocityYPxPerSec = -200f,
            ),
        )
    }
}
