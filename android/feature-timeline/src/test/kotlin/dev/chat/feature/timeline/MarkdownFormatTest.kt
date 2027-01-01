package dev.chat.feature.timeline

import dev.chat.feature.timeline.components.MarkdownFormatter
import org.junit.Assert.assertEquals
import org.junit.Test

class MarkdownFormatTest {

    @Test
    fun wrapsAndUnwrapsSelectedTextCleanly() {
        val wrapped = MarkdownFormatter.toggleWrap("hello world", 6, 11, "**")
        assertEquals("hello **world**", wrapped.text)
        assertEquals(8, wrapped.selectionStart)
        assertEquals(13, wrapped.selectionEnd)

        val unwrapped = MarkdownFormatter.toggleWrap(wrapped.text, wrapped.selectionStart, wrapped.selectionEnd, "**")
        assertEquals("hello world", unwrapped.text)
        assertEquals(6, unwrapped.selectionStart)
        assertEquals(11, unwrapped.selectionEnd)
    }

    @Test
    fun combinesBoldAndItalicIntoTripleAsterisksAndUnwrapsCleanly() {
        val bold = MarkdownFormatter.toggleWrap("hello world", 6, 11, "**")
        val boldItalic = MarkdownFormatter.toggleWrap(bold.text, bold.selectionStart, bold.selectionEnd, "*")
        assertEquals("hello ***world***", boldItalic.text)
        assertEquals(9, boldItalic.selectionStart)
        assertEquals(14, boldItalic.selectionEnd)

        // Tapping italic again removes only italic, preserving bold
        val backToBold = MarkdownFormatter.toggleWrap(
            boldItalic.text,
            boldItalic.selectionStart,
            boldItalic.selectionEnd,
            "*",
        )
        assertEquals("hello **world**", backToBold.text)
        assertEquals(8, backToBold.selectionStart)
        assertEquals(13, backToBold.selectionEnd)
    }

    @Test
    fun unwrapsWhenDelimitersAreInsideSelectionAndHandlesSpoilers() {
        val spoiler = MarkdownFormatter.toggleWrap("watch out secret!", 10, 16, "||")
        assertEquals("watch out ||secret||!", spoiler.text)
        assertEquals(12, spoiler.selectionStart)
        assertEquals(18, spoiler.selectionEnd)

        val unwrapped = MarkdownFormatter.toggleWrap(spoiler.text, 10, 20, "||")
        assertEquals("watch out secret!", unwrapped.text)
        assertEquals(10, unwrapped.selectionStart)
        assertEquals(16, unwrapped.selectionEnd)
    }

    @Test
    fun handlesReversedAndCollapsedSelectionsSafely() {
        val reversed = MarkdownFormatter.toggleWrap("code block", 4, 0, "`")
        assertEquals("`code` block", reversed.text)
        assertEquals(1, reversed.selectionStart)
        assertEquals(5, reversed.selectionEnd)

        val collapsed = MarkdownFormatter.toggleWrap("unchanged", 3, 3, "*")
        assertEquals("unchanged", collapsed.text)
        assertEquals(3, collapsed.selectionStart)
        assertEquals(3, collapsed.selectionEnd)
    }
}
