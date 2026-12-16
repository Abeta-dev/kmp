package dev.abeta.kmp.atoms.atoms

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontWeight
import dev.abeta.kmp.atoms.modifiers.LocalUiHapticFeedback
import dev.abeta.kmp.atoms.modifiers.UiHapticKind
import dev.abeta.kmp.atoms.modifiers.pressBounce
import dev.abeta.kmp.contracts.ColorTokenRef
import dev.abeta.kmp.contracts.IconAtom
import dev.abeta.kmp.tokens.ThemeTokens

private const val BANNER_ICON_SIZE_DP = 20

/**
 * Presentation mode for [UiPushPermissionBanner].
 */
enum class PushPermissionBannerMode {
    PROMPT_READY,
    DENIED,
    SUBSCRIBING,
    SUBSCRIBED,
}

/**
 * Immutable UI model driving [UiPushPermissionBanner].
 */
data class PushPermissionBannerState(
    val mode: PushPermissionBannerMode = PushPermissionBannerMode.PROMPT_READY,
    val title: String = "Stay updated in real time",
    val description: String = "Enable push notifications for live order updates, approvals, and security alerts.",
    val enableLabel: String = "Enable Notifications",
    val dismissLabel: String = "Not now",
    val deniedTitle: String = "Notifications are blocked",
    val deniedDescription: String = "Allow notifications in your device settings to receive live alerts.",
    val openSettingsLabel: String = "Open Settings",
    val id: String = "default",
)

/**
 * Stateless soft-ask and denied-recovery push permission banner using semantic design tokens,
 * polite screen-reader live-region announcements, remembered shapes, and >=48dp touch targets.
 */
@Composable
@Suppress("ktlint:standard:function-naming", "FunctionName")
fun UiPushPermissionBanner(
    state: PushPermissionBannerState,
    modifier: Modifier = Modifier,
    onEnable: () -> Unit = {},
    onDismiss: () -> Unit = {},
    onOpenSettings: () -> Unit = {},
) {
    if (state.mode == PushPermissionBannerMode.SUBSCRIBED) return

    val colors = ThemeTokens.colors
    val spacing = ThemeTokens.spacing
    val cornerRadius = ThemeTokens.cornerRadius
    val strokeWidth = ThemeTokens.strokeWidth
    val isDenied = state.mode == PushPermissionBannerMode.DENIED
    val isBusy = state.mode == PushPermissionBannerMode.SUBSCRIBING
    val shape = remember(cornerRadius.md) { RoundedCornerShape(cornerRadius.md) }
    val bgColor = if (isDenied) colors.status.warningSubtle else colors.surface.secondary
    val borderColor = if (isDenied) colors.status.warning else colors.border.default
    val heading = if (isDenied) state.deniedTitle else state.title
    val bodyText = if (isDenied) state.deniedDescription else state.description

    Column(
        modifier =
            modifier
                .fillMaxWidth()
                .testTag("push_permission_banner_${state.id}")
                .semantics { liveRegion = LiveRegionMode.Polite }
                .clip(shape)
                .background(bgColor, shape)
                .border(strokeWidth.thin, borderColor, shape)
                .padding(spacing.space16),
        verticalArrangement = Arrangement.spacedBy(spacing.space12),
    ) {
        UiPushBannerHeader(
            heading = heading,
            body = bodyText,
            isDenied = isDenied,
        )
        UiPushBannerActions(
            state = state,
            isDenied = isDenied,
            isBusy = isBusy,
            onEnable = onEnable,
            onDismiss = onDismiss,
            onOpenSettings = onOpenSettings,
        )
    }
}

@Composable
@Suppress("ktlint:standard:function-naming", "FunctionName")
private fun UiPushBannerHeader(
    heading: String,
    body: String,
    isDenied: Boolean,
) {
    val colors = ThemeTokens.colors
    val spacing = ThemeTokens.spacing
    val typography = ThemeTokens.typography
    val iconName = if (isDenied) "warning" else "notifications"
    val iconToken = if (isDenied) "icon.warning" else "icon.brand"
    val titleColor = if (isDenied) colors.text.warning else colors.text.primary

    Row(
        horizontalArrangement = Arrangement.spacedBy(spacing.space12),
        verticalAlignment = Alignment.Top,
    ) {
        UiIcon(
            atom =
                IconAtom(
                    name = iconName,
                    sizeDp = BANNER_ICON_SIZE_DP,
                    color = ColorTokenRef(token = iconToken),
                ),
        )
        Column(
            modifier = Modifier.weight(1f),
            verticalArrangement = Arrangement.spacedBy(spacing.space4),
        ) {
            Text(
                text = heading,
                style = typography.titleSmall.copy(fontWeight = FontWeight.SemiBold),
                color = titleColor,
            )
            Text(
                text = body,
                style = typography.bodySmall,
                color = colors.text.secondary,
            )
        }
    }
}

@Composable
@Suppress("ktlint:standard:function-naming", "FunctionName", "LongParameterList")
private fun UiPushBannerActions(
    state: PushPermissionBannerState,
    isDenied: Boolean,
    isBusy: Boolean,
    onEnable: () -> Unit,
    onDismiss: () -> Unit,
    onOpenSettings: () -> Unit,
) {
    val spacing = ThemeTokens.spacing
    val haptic = LocalUiHapticFeedback.current
    val primaryLabel =
        when {
            isDenied -> state.openSettingsLabel
            isBusy -> "Enabling..."
            else -> state.enableLabel
        }

    Row(
        horizontalArrangement = Arrangement.spacedBy(spacing.space8),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        UiPushBannerButton(
            tag = "push_banner_primary_${state.id}",
            label = primaryLabel,
            primary = true,
            enabled = !isBusy,
            stateLabel = if (isBusy) "Enabling notifications" else "Ready",
            onClick = {
                haptic(UiHapticKind.CLICK)
                if (isDenied) onOpenSettings() else onEnable()
            },
        )
        UiPushBannerButton(
            tag = "push_banner_dismiss_${state.id}",
            label = state.dismissLabel,
            primary = false,
            enabled = true,
            stateLabel = null,
            onClick = {
                haptic(UiHapticKind.CLICK)
                onDismiss()
            },
        )
    }
}

@Composable
@Suppress("ktlint:standard:function-naming", "FunctionName", "LongParameterList")
private fun UiPushBannerButton(
    tag: String,
    label: String,
    primary: Boolean,
    enabled: Boolean,
    stateLabel: String?,
    onClick: () -> Unit,
) {
    val colors = ThemeTokens.colors
    val spacing = ThemeTokens.spacing
    val sizing = ThemeTokens.sizing
    val typography = ThemeTokens.typography
    val cornerRadius = ThemeTokens.cornerRadius
    val buttonShape = remember(cornerRadius.sm) { RoundedCornerShape(cornerRadius.sm) }
    val baseModifier =
        Modifier
            .defaultMinSize(minWidth = sizing.minTouchTarget, minHeight = sizing.minTouchTarget)
            .minimumInteractiveComponentSize()
            .testTag(tag)
            .clip(buttonShape)
            .then(if (primary) Modifier.background(colors.brand.primary, buttonShape).pressBounce() else Modifier)
            .then(
                if (stateLabel != null) {
                    Modifier.semantics(mergeDescendants = true) { stateDescription = stateLabel }
                } else {
                    Modifier
                },
            ).clickable(enabled = enabled, role = Role.Button, onClick = onClick)
            .padding(horizontal = if (primary) spacing.space16 else spacing.space12, vertical = spacing.space12)

    val textStyle =
        if (primary) {
            typography.labelLarge.copy(fontWeight = FontWeight.SemiBold)
        } else {
            typography.labelLarge
        }

    Box(modifier = baseModifier, contentAlignment = Alignment.Center) {
        Text(
            text = label,
            style = textStyle,
            color = if (primary) colors.brand.onPrimary else colors.text.secondary,
        )
    }
}
