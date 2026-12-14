package dev.abeta.kmp.atoms.atoms

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import dev.abeta.kmp.atoms.modifiers.LocalUiHapticFeedback
import dev.abeta.kmp.atoms.modifiers.UiHapticKind
import dev.abeta.kmp.contracts.ColorTokenRef
import dev.abeta.kmp.contracts.IconAtom
import dev.abeta.kmp.tokens.ThemeTokens

private const val CHEVRON_ICON_SIZE_DP = 18
private const val EXPANDED_ROTATION_DEG = 180f
private const val COLLAPSED_ROTATION_DEG = 0f

/**
 * Stateless inline expandable surface card with a themed header, optional [subtitle] and
 * [trailingHeader] slot, animated chevron indicator, and reduced-motion-aware collapsible [content].
 */
@Composable
@Suppress("ktlint:standard:function-naming", "FunctionName", "LongParameterList")
fun UiInlineExpandableCard(
    title: String,
    subtitle: String? = null,
    expanded: Boolean,
    onToggle: () -> Unit,
    modifier: Modifier = Modifier,
    trailingHeader: (@Composable () -> Unit)? = null,
    content: @Composable ColumnScope.() -> Unit,
) {
    val colors = ThemeTokens.colors
    val cornerRadius = ThemeTokens.cornerRadius
    val strokeWidth = ThemeTokens.strokeWidth
    val motion = ThemeTokens.motion
    val shape = remember(cornerRadius.md) { RoundedCornerShape(cornerRadius.md) }

    Column(
        modifier =
            modifier
                .fillMaxWidth()
                .testTag("expandable_card")
                .clip(shape)
                .background(colors.surface.elevated, shape)
                .border(strokeWidth.thin, colors.border.subtle, shape),
    ) {
        UiExpandableCardHeader(
            title = title,
            subtitle = subtitle,
            expanded = expanded,
            trailingHeader = trailingHeader,
            onToggle = onToggle,
        )
        if (motion.reducedMotion) {
            if (expanded) {
                UiExpandableCardBody(content = content)
            }
        } else {
            AnimatedVisibility(
                visible = expanded,
                enter =
                    expandVertically(animationSpec = tween(durationMillis = motion.normalMs)) +
                        fadeIn(animationSpec = tween(durationMillis = motion.fastMs)),
                exit =
                    shrinkVertically(animationSpec = tween(durationMillis = motion.fastMs)) +
                        fadeOut(animationSpec = tween(durationMillis = motion.fastMs)),
            ) {
                UiExpandableCardBody(content = content)
            }
        }
    }
}

@Composable
@Suppress("ktlint:standard:function-naming", "FunctionName")
private fun UiExpandableCardHeader(
    title: String,
    subtitle: String?,
    expanded: Boolean,
    trailingHeader: (@Composable () -> Unit)?,
    onToggle: () -> Unit,
) {
    val spacing = ThemeTokens.spacing
    val sizing = ThemeTokens.sizing
    val motion = ThemeTokens.motion
    val haptic = LocalUiHapticFeedback.current
    val chevronRotation by animateFloatAsState(
        targetValue = if (expanded) EXPANDED_ROTATION_DEG else COLLAPSED_ROTATION_DEG,
        animationSpec = if (motion.reducedMotion) snap() else tween(durationMillis = motion.fastMs),
        label = "expandable_card_chevron",
    )

    Row(
        modifier =
            Modifier
                .fillMaxWidth()
                .defaultMinSize(minHeight = sizing.minTouchTarget)
                .minimumInteractiveComponentSize()
                .testTag("expandable_card_header")
                .semantics(mergeDescendants = true) {
                    stateDescription = if (expanded) "Expanded" else "Collapsed"
                }.clickable(
                    role = Role.Button,
                    onClickLabel = if (expanded) "Collapse $title" else "Expand $title",
                ) {
                    haptic(UiHapticKind.CLICK)
                    onToggle()
                }.padding(horizontal = spacing.space16, vertical = spacing.space12),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(spacing.space12),
    ) {
        UiExpandableCardTitleColumn(
            title = title,
            subtitle = subtitle,
            modifier = Modifier.weight(1f),
        )
        trailingHeader?.invoke()
        Box(
            modifier = Modifier.graphicsLayer { rotationZ = chevronRotation },
            contentAlignment = Alignment.Center,
        ) {
            UiIcon(
                atom =
                    IconAtom(
                        name = "chevron_down",
                        sizeDp = CHEVRON_ICON_SIZE_DP,
                        color = ColorTokenRef(token = "icon.secondary"),
                    ),
            )
        }
    }
}

@Composable
@Suppress("ktlint:standard:function-naming", "FunctionName")
private fun UiExpandableCardTitleColumn(
    title: String,
    subtitle: String?,
    modifier: Modifier = Modifier,
) {
    val colors = ThemeTokens.colors
    val spacing = ThemeTokens.spacing
    val typography = ThemeTokens.typography

    Column(
        modifier = modifier,
        verticalArrangement = Arrangement.spacedBy(spacing.space2),
    ) {
        Text(
            text = title,
            style = typography.titleSmall.copy(fontWeight = FontWeight.SemiBold),
            color = colors.text.primary,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
        )
        subtitle?.takeIf { it.isNotBlank() }?.let { sub ->
            Text(
                text = sub,
                style = typography.bodySmall,
                color = colors.text.secondary,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

@Composable
@Suppress("ktlint:standard:function-naming", "FunctionName")
private fun UiExpandableCardBody(content: @Composable ColumnScope.() -> Unit) {
    val colors = ThemeTokens.colors
    val spacing = ThemeTokens.spacing
    val strokeWidth = ThemeTokens.strokeWidth

    Column(
        modifier =
            Modifier
                .fillMaxWidth()
                .testTag("expandable_card_body"),
    ) {
        Box(
            modifier =
                Modifier
                    .fillMaxWidth()
                    .height(strokeWidth.thin)
                    .background(colors.border.divider),
        )
        Column(
            modifier = Modifier.fillMaxWidth().padding(spacing.space16),
            content = content,
        )
    }
}
