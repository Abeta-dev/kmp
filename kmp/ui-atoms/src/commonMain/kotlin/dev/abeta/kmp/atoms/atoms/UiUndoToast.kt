package dev.abeta.kmp.atoms.atoms

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import dev.abeta.kmp.atoms.modifiers.LocalUiHapticFeedback
import dev.abeta.kmp.atoms.modifiers.UiHapticKind
import dev.abeta.kmp.atoms.modifiers.pressBounce
import dev.abeta.kmp.contracts.ColorTokenRef
import dev.abeta.kmp.contracts.IconAtom
import dev.abeta.kmp.tokens.ThemeTokens

private const val TOAST_MAX_LINES = 2
private const val DISMISS_ICON_SIZE_DP = 14
private const val DISMISS_BADGE_SIZE_DP = 28

/**
 * Stateless toast/snackbar banner pairing a concise status [message] with an accessible
 * undo action button and dismiss control.
 */
@Composable
@Suppress("ktlint:standard:function-naming", "FunctionName")
fun UiUndoToast(
    message: String,
    undoLabel: String = "Undo",
    onUndo: () -> Unit,
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = ThemeTokens.colors
    val spacing = ThemeTokens.spacing
    val typography = ThemeTokens.typography
    val cornerRadius = ThemeTokens.cornerRadius
    val strokeWidth = ThemeTokens.strokeWidth
    val haptic = LocalUiHapticFeedback.current
    val shape = RoundedCornerShape(cornerRadius.md)

    Row(
        modifier =
            modifier
                .fillMaxWidth()
                .testTag("undo_toast")
                .clip(shape)
                .background(colors.surface.inverse, shape)
                .border(strokeWidth.thin, colors.border.subtle, shape)
                .padding(
                    start = spacing.space16,
                    end = spacing.space8,
                    top = spacing.space8,
                    bottom = spacing.space8,
                ),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(spacing.space8),
    ) {
        Text(
            text = message,
            style = typography.bodyMedium,
            color = colors.text.inverse,
            maxLines = TOAST_MAX_LINES,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f),
        )
        UiUndoToastActionButton(
            label = undoLabel,
            onClick = {
                haptic(UiHapticKind.CLICK)
                onUndo()
            },
        )
        UiUndoToastDismissButton(
            onClick = {
                haptic(UiHapticKind.CLICK)
                onDismiss()
            },
        )
    }
}

@Composable
@Suppress("ktlint:standard:function-naming", "FunctionName")
private fun UiUndoToastActionButton(
    label: String,
    onClick: () -> Unit,
) {
    val colors = ThemeTokens.colors
    val spacing = ThemeTokens.spacing
    val sizing = ThemeTokens.sizing
    val typography = ThemeTokens.typography
    val pillShape = RoundedCornerShape(ThemeTokens.cornerRadius.sm)

    Box(
        modifier =
            Modifier
                .defaultMinSize(minWidth = sizing.minTouchTarget, minHeight = sizing.minTouchTarget)
                .minimumInteractiveComponentSize()
                .testTag("undo_toast_action")
                .pressBounce()
                .clickable(role = Role.Button, onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        Box(
            modifier =
                Modifier
                    .clip(pillShape)
                    .background(colors.brand.primary, pillShape)
                    .padding(horizontal = spacing.space12, vertical = spacing.space4),
            contentAlignment = Alignment.Center,
        ) {
            Text(
                text = label,
                style = typography.labelLarge.copy(fontWeight = FontWeight.SemiBold),
                color = colors.brand.onPrimary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

@Composable
@Suppress("ktlint:standard:function-naming", "FunctionName")
private fun UiUndoToastDismissButton(onClick: () -> Unit) {
    val sizing = ThemeTokens.sizing

    Box(
        modifier =
            Modifier
                .defaultMinSize(minWidth = sizing.minTouchTarget, minHeight = sizing.minTouchTarget)
                .minimumInteractiveComponentSize()
                .testTag("undo_toast_dismiss")
                .semantics { contentDescription = "Dismiss notification" }
                .clickable(role = Role.Button, onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        Box(
            modifier = Modifier.size(DISMISS_BADGE_SIZE_DP.dp).clip(CircleShape),
            contentAlignment = Alignment.Center,
        ) {
            UiIcon(
                atom =
                    IconAtom(
                        name = "close",
                        sizeDp = DISMISS_ICON_SIZE_DP,
                        color = ColorTokenRef(token = "icon.inverse"),
                    ),
            )
        }
    }
}
