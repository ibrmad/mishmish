package dev.chat.feature.timeline.components

import org.junit.Assert.assertEquals
import org.junit.Test

class PollSelectionLogicTest {

    @Test
    fun singleChoiceTogglesAndReplacesSelection() {
        assertEquals(
            listOf("opt_1"),
            computeNextPollSelection(emptyList(), "opt_1", maxSelections = 1),
        )
        assertEquals(
            listOf("opt_2"),
            computeNextPollSelection(listOf("opt_1"), "opt_2", maxSelections = 1),
        )
        assertEquals(
            emptyList<String>(),
            computeNextPollSelection(listOf("opt_2"), "opt_2", maxSelections = 1),
        )
    }

    @Test
    fun multiChoiceAddsRemovesAndEnforcesMaxCap() {
        val one = computeNextPollSelection(emptyList(), "opt_1", maxSelections = 2)
        assertEquals(listOf("opt_1"), one)

        val two = computeNextPollSelection(one, "opt_2", maxSelections = 2)
        assertEquals(listOf("opt_1", "opt_2"), two)

        val capped = computeNextPollSelection(two, "opt_3", maxSelections = 2)
        assertEquals(listOf("opt_2", "opt_3"), capped)

        val toggledOff = computeNextPollSelection(capped, "opt_2", maxSelections = 2)
        assertEquals(listOf("opt_3"), toggledOff)
    }
}
