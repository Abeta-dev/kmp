package dev.abeta.kmp.atoms.atoms

import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class StreamingTextMarkdownTest {
    @Test
    fun parsesBoldItalicAndBoldItalicInlineSpans() {
        val parsed = parseSafeInlineMarkdown("Hello **bold**, *italic*, and ***both***!")

        assertEquals("Hello bold, italic, and both!", parsed.text)
        assertEquals(3, parsed.spanStyles.size)

        val boldSpan = parsed.spanStyles[0]
        assertEquals("bold", parsed.text.substring(boldSpan.start, boldSpan.end))
        assertEquals(FontWeight.Bold, boldSpan.item.fontWeight)

        val italicSpan = parsed.spanStyles[1]
        assertEquals("italic", parsed.text.substring(italicSpan.start, italicSpan.end))
        assertEquals(FontStyle.Italic, italicSpan.item.fontStyle)

        val bothSpan = parsed.spanStyles[2]
        assertEquals("both", parsed.text.substring(bothSpan.start, bothSpan.end))
        assertEquals(FontWeight.Bold, bothSpan.item.fontWeight)
        assertEquals(FontStyle.Italic, bothSpan.item.fontStyle)
    }

    @Test
    fun preservesUnclosedStreamingMarkersAndBulletListsLiterally() {
        val unclosed = parseSafeInlineMarkdown("Streaming **partial token and *more")
        assertEquals("Streaming **partial token and *more", unclosed.text)
        assertTrue(unclosed.spanStyles.isEmpty())

        val mathAndList = parseSafeInlineMarkdown("* bullet item\n2 * 3 * 4 = 24")
        assertEquals("* bullet item\n2 * 3 * 4 = 24", mathAndList.text)
        assertTrue(mathAndList.spanStyles.isEmpty())
    }

    @Test
    fun handlesEmptyAndDegenerateAsteriskRunsWithoutCrashing() {
        assertEquals("", parseSafeInlineMarkdown("").text)
        assertEquals("****", parseSafeInlineMarkdown("****").text)
        assertEquals("***", parseSafeInlineMarkdown("***").text)
        assertTrue(parseSafeInlineMarkdown("****").spanStyles.isEmpty())
    }

    @Test
    fun doesNotSpanInlineFormattingAcrossLineBreaks() {
        val multiline = parseSafeInlineMarkdown("Line 1 **unclosed\nLine 2 **bold** done")
        assertEquals("Line 1 **unclosed\nLine 2 bold done", multiline.text)
        assertEquals(1, multiline.spanStyles.size)
        val span = multiline.spanStyles.single()
        assertEquals("bold", multiline.text.substring(span.start, span.end))
        assertEquals(FontWeight.Bold, span.item.fontWeight)
    }

    @Test
    fun parsesLargeAdversarialUnclosedMarkersInLinearTime() {
        val adversarial = (1..2_000).joinToString(separator = "\n") { "Line $it **unclosed and *also unclosed" }
        val parsed = parseSafeInlineMarkdown(adversarial)
        assertEquals(adversarial, parsed.text)
        assertTrue(parsed.spanStyles.isEmpty())

        val singleLineAdversarial = "*a ".repeat(5_000) + "*** ``` [a]( ****a****"
        val parsedSingle = parseSafeInlineMarkdown(singleLineAdversarial)
        assertTrue(parsedSingle.text.contains("``` [a]("))
    }
}
