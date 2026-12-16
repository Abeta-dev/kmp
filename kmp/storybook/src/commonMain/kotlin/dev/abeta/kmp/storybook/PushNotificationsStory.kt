package dev.abeta.kmp.storybook

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import dev.abeta.kmp.actions.model.ActionTypes
import dev.abeta.kmp.atoms.atoms.NotificationInboxRowState
import dev.abeta.kmp.atoms.atoms.NotificationPreferencesCardState
import dev.abeta.kmp.atoms.atoms.PushPermissionBannerMode
import dev.abeta.kmp.atoms.atoms.PushPermissionBannerState
import dev.abeta.kmp.atoms.atoms.UiNotificationCategoryOption
import dev.abeta.kmp.atoms.atoms.UiNotificationInboxRow
import dev.abeta.kmp.atoms.atoms.UiNotificationPreferencesCard
import dev.abeta.kmp.atoms.atoms.UiPushPermissionBanner
import dev.abeta.kmp.atoms.atoms.UiSpacer
import dev.abeta.kmp.atoms.atoms.UiSurfaceCard
import dev.abeta.kmp.atoms.atoms.UiText
import dev.abeta.kmp.contracts.ActionRef
import dev.abeta.kmp.contracts.SpacerAtom
import dev.abeta.kmp.contracts.TextAtom
import dev.abeta.kmp.contracts.TypographyTokenRef
import dev.abeta.kmp.tokens.ThemeTokens

/**
 * Interactive Storybook showcase for the 3 push & durable notification inbox atoms:
 * [UiPushPermissionBanner], [UiNotificationPreferencesCard], and [UiNotificationInboxRow].
 */
@Composable
@Suppress("ktlint:standard:function-naming", "FunctionName")
fun PushNotificationsStory(onAction: (ActionRef) -> Unit) {
    val spacing = ThemeTokens.spacing
    var bannerMode by remember { mutableStateOf(PushPermissionBannerMode.PROMPT_READY) }
    var quietHours by remember { mutableStateOf(false) }
    var categories by remember { mutableStateOf(defaultStoryNotificationCategories()) }
    var inboxItems by remember { mutableStateOf(defaultStoryInboxItems()) }

    Column(verticalArrangement = Arrangement.spacedBy(spacing.space16)) {
        PushBannerPreviewSection(
            mode = bannerMode,
            onModeChange = { bannerMode = it },
            onAction = onAction,
        )
        UiNotificationPreferencesCard(
            state =
                NotificationPreferencesCardState(
                    categories = categories,
                    quietHoursEnabled = quietHours,
                    id = "storybook",
                ),
            onToggleCategory = { key, enabled ->
                categories = categories.map { if (it.key == key) it.copy(enabled = enabled) else it }
                onAction(ActionRef(id = "push_pref_$key", type = ActionTypes.SHOW_TOAST))
            },
            onToggleQuietHours = { enabled ->
                quietHours = enabled
                onAction(ActionRef(id = "push_quiet_hours", type = ActionTypes.SHOW_TOAST))
            },
        )
        PushInboxPreviewSection(
            items = inboxItems,
            onMarkRead = { clickedId ->
                inboxItems = inboxItems.map { row -> if (row.id == clickedId) row.copy(unread = false) else row }
                onAction(ActionRef(id = "inbox_open_$clickedId", type = ActionTypes.SHOW_TOAST))
            },
        )
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
@Suppress("ktlint:standard:function-naming", "FunctionName")
private fun PushBannerPreviewSection(
    mode: PushPermissionBannerMode,
    onModeChange: (PushPermissionBannerMode) -> Unit,
    onAction: (ActionRef) -> Unit,
) {
    val spacing = ThemeTokens.spacing
    UiSurfaceCard(modifier = Modifier.fillMaxWidth()) {
        UiText(TextAtom(text = "UiPushPermissionBanner", typography = TypographyTokenRef("title.large")))
        UiSpacer(SpacerAtom(heightDp = 8))
        FlowRow(horizontalArrangement = Arrangement.spacedBy(spacing.space8)) {
            PushPermissionBannerMode.entries.forEach { entry ->
                FilterChip(
                    selected = mode == entry,
                    onClick = { onModeChange(entry) },
                    label = { Text(entry.name) },
                )
            }
        }
        UiSpacer(SpacerAtom(heightDp = 12))
        UiPushPermissionBanner(
            state = PushPermissionBannerState(mode = mode, id = "storybook"),
            onEnable = {
                onModeChange(PushPermissionBannerMode.SUBSCRIBED)
                onAction(ActionRef(id = "push_enable", type = ActionTypes.SHOW_TOAST))
            },
            onDismiss = { onAction(ActionRef(id = "push_dismiss", type = ActionTypes.SHOW_TOAST)) },
            onOpenSettings = { onAction(ActionRef(id = "push_settings", type = ActionTypes.SHOW_TOAST)) },
        )
    }
}

@Composable
@Suppress("ktlint:standard:function-naming", "FunctionName")
private fun PushInboxPreviewSection(
    items: List<NotificationInboxRowState>,
    onMarkRead: (String) -> Unit,
) {
    val spacing = ThemeTokens.spacing
    UiSurfaceCard(modifier = Modifier.fillMaxWidth()) {
        UiText(TextAtom(text = "UiNotificationInboxRow", typography = TypographyTokenRef("title.large")))
        UiSpacer(SpacerAtom(heightDp = 12))
        Column(verticalArrangement = Arrangement.spacedBy(spacing.space8)) {
            items.forEach { item ->
                UiNotificationInboxRow(state = item, onClick = { onMarkRead(item.id) })
            }
        }
    }
}

private fun defaultStoryNotificationCategories(): List<UiNotificationCategoryOption> =
    listOf(
        UiNotificationCategoryOption(
            key = "orders",
            label = "Orders & Delivery",
            description = "Live dispatch updates, rider arrival, and fulfillment milestones.",
            enabled = true,
        ),
        UiNotificationCategoryOption(
            key = "payments",
            label = "Payments & Billing",
            description = "Settlement receipts, payout confirmations, and invoice reminders.",
            enabled = true,
        ),
        UiNotificationCategoryOption(
            key = "security",
            label = "Security Alerts",
            description = "Sign-ins, password resets, and suspicious activity (always enabled).",
            enabled = true,
            locked = true,
        ),
        UiNotificationCategoryOption(
            key = "promotions",
            label = "Offers & Promotions",
            description = "Optional seasonal deals and loyalty updates.",
            enabled = false,
        ),
    )

private fun defaultStoryInboxItems(): List<NotificationInboxRowState> =
    listOf(
        NotificationInboxRowState(
            id = "n_order",
            title = "Order PO-4821 Dispatched",
            body = "Courier is 8 minutes away with live route tracking.",
            category = "orders",
            timestampLabel = "2m ago",
            unread = true,
        ),
        NotificationInboxRowState(
            id = "n_security",
            title = "New Sign-In Verified",
            body = "Authenticated session started from Bengaluru, IN.",
            category = "security",
            timestampLabel = "1h ago",
            unread = false,
        ),
    )
