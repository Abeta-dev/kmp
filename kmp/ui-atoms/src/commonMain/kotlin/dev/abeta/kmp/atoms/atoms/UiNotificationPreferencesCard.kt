package dev.abeta.kmp.atoms.atoms

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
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
import dev.abeta.kmp.tokens.ThemeTokens

/**
 * Single notification category preference row model for [UiNotificationPreferencesCard].
 */
data class UiNotificationCategoryOption(
    val key: String,
    val label: String,
    val description: String,
    val enabled: Boolean,
    val locked: Boolean = false,
)

/**
 * Immutable UI state driving [UiNotificationPreferencesCard].
 */
data class NotificationPreferencesCardState(
    val title: String = "Notification Preferences",
    val subtitle: String = "Choose which alerts reach this device and configure overnight quiet hours.",
    val categories: List<UiNotificationCategoryOption> = emptyList(),
    val quietHoursEnabled: Boolean = false,
    val quietHoursSummary: String = "22:00 – 07:00 UTC (security alerts always deliver)",
    val saving: Boolean = false,
    val id: String = "default",
)

/**
 * Stateless Compose Multiplatform notification preferences card with per-category switches,
 * locked security alert indication, quiet-hours switch, WCAG AA tokens, and >=48dp touch rows.
 */
@Composable
@Suppress("ktlint:standard:function-naming", "FunctionName")
fun UiNotificationPreferencesCard(
    state: NotificationPreferencesCardState,
    modifier: Modifier = Modifier,
    onToggleCategory: (String, Boolean) -> Unit = { _, _ -> },
    onToggleQuietHours: (Boolean) -> Unit = {},
) {
    val colors = ThemeTokens.colors
    val spacing = ThemeTokens.spacing
    val cornerRadius = ThemeTokens.cornerRadius
    val strokeWidth = ThemeTokens.strokeWidth
    val cardShape = remember(cornerRadius.lg) { RoundedCornerShape(cornerRadius.lg) }

    Column(
        modifier =
            modifier
                .fillMaxWidth()
                .testTag("notification_preferences_card_${state.id}")
                .clip(cardShape)
                .background(colors.surface.primary, cardShape)
                .border(strokeWidth.thin, colors.border.default, cardShape)
                .padding(spacing.space16),
        verticalArrangement = Arrangement.spacedBy(spacing.space12),
    ) {
        UiNotificationPreferencesHeader(title = state.title, subtitle = state.subtitle)
        HorizontalDivider(color = colors.border.subtle)
        state.categories.forEach { category ->
            UiPreferenceToggleRow(
                tag = "notification_category_${category.key}",
                label = category.label,
                description = category.description,
                checked = if (category.locked) true else category.enabled,
                enabled = !category.locked && !state.saving,
                lockedLabel = if (category.locked) "Always enabled" else null,
                onToggle = { next -> onToggleCategory(category.key, next) },
            )
        }
        HorizontalDivider(color = colors.border.subtle)
        UiPreferenceToggleRow(
            tag = "notification_quiet_hours_${state.id}",
            label = "Quiet Hours",
            description = state.quietHoursSummary,
            checked = state.quietHoursEnabled,
            enabled = !state.saving,
            lockedLabel = null,
            onToggle = onToggleQuietHours,
        )
    }
}

@Composable
@Suppress("ktlint:standard:function-naming", "FunctionName")
private fun UiNotificationPreferencesHeader(
    title: String,
    subtitle: String,
) {
    val colors = ThemeTokens.colors
    val spacing = ThemeTokens.spacing
    val typography = ThemeTokens.typography

    Column(verticalArrangement = Arrangement.spacedBy(spacing.space4)) {
        Text(
            text = title,
            style = typography.titleMedium.copy(fontWeight = FontWeight.SemiBold),
            color = colors.text.primary,
        )
        Text(
            text = subtitle,
            style = typography.bodySmall,
            color = colors.text.secondary,
        )
    }
}

@Composable
@Suppress("ktlint:standard:function-naming", "FunctionName", "LongParameterList")
private fun UiPreferenceToggleRow(
    tag: String,
    label: String,
    description: String,
    checked: Boolean,
    enabled: Boolean,
    lockedLabel: String?,
    onToggle: (Boolean) -> Unit,
) {
    val colors = ThemeTokens.colors
    val spacing = ThemeTokens.spacing
    val sizing = ThemeTokens.sizing
    val typography = ThemeTokens.typography
    val statusText =
        when {
            lockedLabel != null -> lockedLabel
            checked -> "Enabled"
            else -> "Disabled"
        }

    Row(
        modifier =
            Modifier
                .fillMaxWidth()
                .heightIn(min = sizing.minTouchTarget)
                .testTag(tag)
                .toggleable(
                    value = checked,
                    enabled = enabled,
                    role = Role.Switch,
                    onValueChange = onToggle,
                ).semantics(mergeDescendants = true) {
                    stateDescription = statusText
                },
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(spacing.space12),
    ) {
        Column(
            modifier = Modifier.weight(1f),
            verticalArrangement = Arrangement.spacedBy(spacing.space2),
        ) {
            Text(
                text = label,
                style = typography.bodyLarge.copy(fontWeight = FontWeight.Medium),
                color = if (enabled || lockedLabel != null) colors.text.primary else colors.text.disabled,
            )
            Text(
                text = description,
                style = typography.bodySmall,
                color = colors.text.secondary,
            )
        }
        Switch(
            checked = checked,
            onCheckedChange = null,
            enabled = enabled,
            colors =
                SwitchDefaults.colors(
                    checkedThumbColor = colors.brand.onPrimary,
                    checkedTrackColor = colors.brand.primary,
                    uncheckedThumbColor = colors.text.secondary,
                    uncheckedTrackColor = colors.surface.secondary,
                    uncheckedBorderColor = colors.border.default,
                ),
        )
    }
}
