package dev.abeta.kmp.atoms.atoms

import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import dev.abeta.kmp.tokens.ThemeTokens

private const val BOLD_ITALIC_DELIMITER = "***"
private const val BOLD_DELIMITER = "**"
private const val STREAM_DOT_SIZE_DP = 8
private const val PULSE_MIN_ALPHA = 0.25f
private const val PULSE_MAX_ALPHA = 1.0f
private const val PULSE_DURATION_MULTIPLIER = 2

private val BoldStyle = SpanStyle(fontWeight = FontWeight.Bold)
private val ItalicStyle = SpanStyle(fontStyle = FontStyle.Italic)
private val BoldItalicStyle = SpanStyle(fontWeight = FontWeight.Bold, fontStyle = FontStyle.Italic)

/**
 * Pure linear-time parser converting safe inline Markdown (`**bold**`, `*italic*`, `***bold italic***`)
 * into a styled [AnnotatedString] while preserving unclosed markers literally during live streaming.
 */
fun parseSafeInlineMarkdown(text: String): AnnotatedString =
    buildAnnotatedString {
        var lineStart = 0
        while (lineStart < text.length) {
            val newlineIndex = text.indexOf('\n', startIndex = lineStart)
            val lineEnd = if (newlineIndex == -1) text.length else newlineIndex
            appendParsedMarkdownLine(text, lineStart, lineEnd)
            if (newlineIndex != -1) {
                append('\n')
                lineStart = newlineIndex + 1
            } else {
                lineStart = lineEnd
            }
        }
    }

/**
 * Stateless streaming text atom rendering safe inline Markdown (`**bold**` and `*italic*`)
 * together with a subtle reduced-motion-aware streaming indicator while [isStreaming] is `true`.
 */
@Composable
@Suppress("ktlint:standard:function-naming", "FunctionName")
fun UiStreamingText(
    text: String,
    isStreaming: Boolean = false,
    modifier: Modifier = Modifier,
) {
    val colors = ThemeTokens.colors
    val spacing = ThemeTokens.spacing
    val typography = ThemeTokens.typography
    val formatted = remember(text) { parseSafeInlineMarkdown(text) }

    Column(
        modifier = modifier.testTag("streaming_text"),
        verticalArrangement = Arrangement.spacedBy(spacing.space4),
    ) {
        Text(
            text = formatted,
            style = typography.bodyMedium,
            color = colors.text.primary,
        )
        if (isStreaming) {
            UiStreamingIndicator()
        }
    }
}

@Composable
@Suppress("ktlint:standard:function-naming", "FunctionName")
private fun UiStreamingIndicator() {
    val colors = ThemeTokens.colors
    val spacing = ThemeTokens.spacing
    val typography = ThemeTokens.typography
    val motion = ThemeTokens.motion

    val dotAlpha =
        if (motion.reducedMotion) {
            PULSE_MAX_ALPHA
        } else {
            val transition = rememberInfiniteTransition(label = "streaming_indicator_pulse")
            val animated by transition.animateFloat(
                initialValue = PULSE_MIN_ALPHA,
                targetValue = PULSE_MAX_ALPHA,
                animationSpec =
                    infiniteRepeatable(
                        animation = tween(durationMillis = motion.slowMs * PULSE_DURATION_MULTIPLIER),
                        repeatMode = RepeatMode.Reverse,
                    ),
                label = "streaming_dot_alpha",
            )
            animated
        }

    Row(
        modifier =
            Modifier
                .testTag("streaming_text_indicator")
                .clearAndSetSemantics {
                    contentDescription = "Streaming response"
                    liveRegion = LiveRegionMode.Polite
                },
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(spacing.space4),
    ) {
        Box(
            modifier =
                Modifier
                    .size(STREAM_DOT_SIZE_DP.dp)
                    .graphicsLayer { alpha = dotAlpha }
                    .clip(CircleShape)
                    .background(colors.brand.primary, CircleShape),
        )
        Text(
            text = "Streaming…",
            style = typography.labelSmall,
            color = colors.text.secondary,
        )
    }
}

private data class LineDelimiterBounds(
    val lastTripleStar: Int,
    val lastDoubleStar: Int,
    val lastClosingSingleStar: Int,
)

private fun scanLineDelimiterBounds(
    text: String,
    lineStart: Int,
    lineEnd: Int,
): LineDelimiterBounds {
    var lastTriple = -1
    var lastDouble = -1
    var lastSingle = -1
    for (pos in lineStart until lineEnd) {
        if (text[pos] != '*') continue
        if (pos + 2 < lineEnd && text[pos + 1] == '*' && text[pos + 2] == '*') {
            lastTriple = pos
        }
        if (pos + 1 < lineEnd && text[pos + 1] == '*') {
            lastDouble = pos
        }
        if (isClosingSingleAsterisk(text, pos, lineStart, lineEnd)) {
            lastSingle = pos
        }
    }
    return LineDelimiterBounds(
        lastTripleStar = lastTriple,
        lastDoubleStar = lastDouble,
        lastClosingSingleStar = lastSingle,
    )
}

private fun AnnotatedString.Builder.appendParsedMarkdownLine(
    text: String,
    lineStart: Int,
    lineEnd: Int,
) {
    val bounds = scanLineDelimiterBounds(text, lineStart, lineEnd)
    var index = lineStart
    while (index < lineEnd) {
        val nextIndex =
            if (text[index] == '*') {
                tryAppendDelimitedSpan(
                    text = text,
                    start = index,
                    lineEnd = lineEnd,
                    delimiter = BOLD_ITALIC_DELIMITER,
                    lastDelimiterOnLine = bounds.lastTripleStar,
                    style = BoldItalicStyle,
                )
                    ?: tryAppendDelimitedSpan(
                        text = text,
                        start = index,
                        lineEnd = lineEnd,
                        delimiter = BOLD_DELIMITER,
                        lastDelimiterOnLine = bounds.lastDoubleStar,
                        style = BoldStyle,
                    )
                    ?: tryAppendItalicSpan(text, index, lineStart, lineEnd, bounds.lastClosingSingleStar)
            } else {
                null
            }
        if (nextIndex != null) {
            index = nextIndex
        } else {
            append(text[index])
            index++
        }
    }
}

@Suppress("LongParameterList")
private fun AnnotatedString.Builder.tryAppendDelimitedSpan(
    text: String,
    start: Int,
    lineEnd: Int,
    delimiter: String,
    lastDelimiterOnLine: Int,
    style: SpanStyle,
): Int? {
    val contentStart = start + delimiter.length
    if (contentStart >= lastDelimiterOnLine || !matchesAt(text, start, lineEnd, delimiter)) {
        return null
    }
    val closeIndex = findDelimiterInLine(text, contentStart, lineEnd, delimiter)
    return if (closeIndex > contentStart) {
        withStyle(style) { append(text, contentStart, closeIndex) }
        closeIndex + delimiter.length
    } else {
        null
    }
}

private fun AnnotatedString.Builder.tryAppendItalicSpan(
    text: String,
    start: Int,
    lineStart: Int,
    lineEnd: Int,
    lastClosingSingleStar: Int,
): Int? {
    val contentStart = start + 1
    val canStartItalic =
        contentStart < lastClosingSingleStar &&
            !matchesAt(text, start, lineEnd, BOLD_DELIMITER) &&
            !text[contentStart].isWhitespace()
    if (!canStartItalic) {
        return null
    }
    val closeIndex = findClosingSingleAsterisk(text, contentStart, lineStart, lineEnd)
    return if (closeIndex != null) {
        withStyle(ItalicStyle) { append(text, contentStart, closeIndex) }
        closeIndex + 1
    } else {
        null
    }
}

private fun matchesAt(
    text: String,
    start: Int,
    lineEnd: Int,
    delimiter: String,
): Boolean = start + delimiter.length <= lineEnd && text.startsWith(delimiter, startIndex = start)

private fun findDelimiterInLine(
    text: String,
    fromIndex: Int,
    lineEnd: Int,
    delimiter: String,
): Int {
    val limit = lineEnd - delimiter.length
    var cursor = fromIndex
    while (cursor <= limit) {
        if (text[cursor] == '*' && text.startsWith(delimiter, startIndex = cursor)) {
            return cursor
        }
        cursor++
    }
    return -1
}

private fun findClosingSingleAsterisk(
    text: String,
    fromIndex: Int,
    lineStart: Int,
    lineEnd: Int,
): Int? {
    for (cursor in fromIndex until lineEnd) {
        if (isClosingSingleAsterisk(text, cursor, lineStart, lineEnd)) {
            return cursor
        }
    }
    return null
}

private fun isClosingSingleAsterisk(
    text: String,
    pos: Int,
    lineStart: Int,
    lineEnd: Int,
): Boolean =
    pos > lineStart &&
        text[pos] == '*' &&
        text[pos - 1] != '*' &&
        !text[pos - 1].isWhitespace() &&
        (pos + 1 >= lineEnd || text[pos + 1] != '*')
