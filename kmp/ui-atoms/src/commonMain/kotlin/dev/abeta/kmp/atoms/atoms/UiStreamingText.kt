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
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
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
        var index = 0
        while (index < text.length) {
            val nextIndex =
                tryAppendDelimitedSpan(text, index, BOLD_ITALIC_DELIMITER, BoldItalicStyle)
                    ?: tryAppendDelimitedSpan(text, index, BOLD_DELIMITER, BoldStyle)
                    ?: tryAppendItalicSpan(text, index)
            if (nextIndex != null) {
                index = nextIndex
            } else {
                append(text[index])
                index++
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
                .semantics { contentDescription = "Streaming response" },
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
            color = colors.text.tertiary,
        )
    }
}

private fun AnnotatedString.Builder.tryAppendDelimitedSpan(
    text: String,
    start: Int,
    delimiter: String,
    style: SpanStyle,
): Int? {
    if (!text.startsWith(delimiter, startIndex = start)) {
        return null
    }
    val contentStart = start + delimiter.length
    val closeIndex = text.indexOf(delimiter, startIndex = contentStart)
    val isValidSpan =
        closeIndex > contentStart &&
            !text.substring(contentStart, closeIndex).contains('\n')
    return if (isValidSpan) {
        withStyle(style) { append(text, contentStart, closeIndex) }
        closeIndex + delimiter.length
    } else {
        null
    }
}

private fun AnnotatedString.Builder.tryAppendItalicSpan(
    text: String,
    start: Int,
): Int? {
    val contentStart = start + 1
    val canStartItalic =
        text[start] == '*' &&
            !text.startsWith(BOLD_DELIMITER, startIndex = start) &&
            contentStart < text.length &&
            !text[contentStart].isWhitespace()
    if (!canStartItalic) {
        return null
    }
    val closeIndex = findClosingSingleAsterisk(text, contentStart)
    return if (closeIndex != null) {
        withStyle(ItalicStyle) { append(text, contentStart, closeIndex) }
        closeIndex + 1
    } else {
        null
    }
}

private fun findClosingSingleAsterisk(
    text: String,
    fromIndex: Int,
): Int? {
    var cursor = fromIndex
    var found: Int? = null
    while (cursor < text.length && found == null) {
        val ch = text[cursor]
        if (ch == '\n') {
            break
        }
        val isSingleClosingAsterisk =
            ch == '*' &&
                text[cursor - 1] != '*' &&
                !text[cursor - 1].isWhitespace() &&
                (cursor + 1 >= text.length || text[cursor + 1] != '*')
        if (isSingleClosingAsterisk) {
            found = cursor
        } else {
            cursor++
        }
    }
    return found
}
