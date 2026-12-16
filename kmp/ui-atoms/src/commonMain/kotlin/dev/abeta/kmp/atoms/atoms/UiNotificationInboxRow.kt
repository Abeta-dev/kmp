package dev.abeta.kmp.atoms.atoms

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import dev.abeta.kmp.atoms.modifiers.LocalUiHapticFeedback
import dev.abeta.kmp.atoms.modifiers.UiHapticKind
import dev.abeta.kmp.tokens.ThemeTokens

private const val UNREAD_DOT_SIZE_DP = 8
private const val BODY_MAX_LINES = 2
private const val UNREAD_BG_ALPHA = 0.08f

/**
 * Immutable display state for a single notification row in [UiNotificationInboxRow].
 */
data class NotificationInboxRowState(
    val id: String,
    val title: String,
    val body: String,
    val category: String,
    val timestampLabel: String = "",
    val unread: Boolean = false,
)

/**
 * Stateless durable notification inbox row atom with semantic unread indicator, WCAG AA contrast
 * across all themes/polarities, merged TalkBack/VoiceOver semantics, and >=48dp touch height.
 */
@Composable
@Suppress("ktlint:standard:function-naming", "FunctionName")
fun UiNotificationInboxRow(
    state: NotificationInboxRowState,
    modifier: Modifier = Modifier,
    onClick: () -> Unit = {},
) {
    val colors = ThemeTokens.colors
    val spacing = ThemeTokens.spacing
    val sizing = ThemeTokens.sizing
    val cornerRadius = ThemeTokens.cornerRadius
    val strokeWidth = ThemeTokens.strokeWidth
    val haptic = LocalUiHapticFeedback.current
    val shape = remember(cornerRadius.md) { RoundedCornerShape(cornerRadius.md) }
    val backgroundColor =
        if (state.unread) {
            colors.brand.primary.copy(alpha = UNREAD_BG_ALPHA)
        } else {
            colors.surface.primary
        }
    val readStateLabel = if (state.unread) "Unread notification" else "Read notification"

    Row(
        modifier =
            modifier
                .fillMaxWidth()
                .heightIn(min = sizing.minTouchTarget)
                .minimumInteractiveComponentSize()
                .testTag("notification_inbox_row_${state.id}")
                .clip(shape)
                .background(backgroundColor, shape)
                .border(strokeWidth.thin, colors.border.subtle, shape)
                .semantics(mergeDescendants = true) {
                    stateDescription = readStateLabel
                }.clickable(
                    role = Role.Button,
                    onClick = {
                        haptic(UiHapticKind.CLICK)
                        onClick()
                    },
                ).padding(spacing.space12),
        horizontalArrangement = Arrangement.spacedBy(spacing.space12),
        verticalAlignment = Alignment.Top,
    ) {
        Box(
            modifier =
                Modifier
                    .padding(top = spacing.space4)
                    .size(UNREAD_DOT_SIZE_DP.dp)
                    .clip(CircleShape)
                    .background(if (state.unread) colors.brand.primary else colors.border.subtle),
        )
        UiNotificationInboxRowContent(state = state, modifier = Modifier.weight(1f))
    }
}

@Composable
@Suppress("ktlint:standard:function-naming", "FunctionName")
private fun UiNotificationInboxRowContent(
    state: NotificationInboxRowState,
    modifier: Modifier = Modifier,
) {
    val colors = ThemeTokens.colors
    val spacing = ThemeTokens.spacing
    val typography = ThemeTokens.typography

    Column(
        modifier = modifier,
        verticalArrangement = Arrangement.spacedBy(spacing.space4),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = state.title,
                style =
                    typography.titleSmall.copy(
                        fontWeight = if (state.unread) FontWeight.SemiBold else FontWeight.Medium,
                    ),
                color = colors.text.primary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f),
            )
            if (state.timestampLabel.isNotBlank()) {
                Text(
                    text = state.timestampLabel,
                    style = typography.labelSmall,
                    color = colors.text.secondary,
                )
            }
        }
        Text(
            text = state.body,
            style = typography.bodySmall,
            color = colors.text.secondary,
            maxLines = BODY_MAX_LINES,
            overflow = TextOverflow.Ellipsis,
        )
        Text(
            text = state.category.uppercase(),
            style = typography.labelSmall,
            color = colors.brand.primary,
        )
    }
}
