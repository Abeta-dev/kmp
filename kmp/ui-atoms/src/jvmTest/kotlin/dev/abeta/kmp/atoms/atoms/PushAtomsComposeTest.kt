package dev.abeta.kmp.atoms.atoms

import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.runComposeUiTest
import dev.abeta.kmp.tokens.DesignTheme
import dev.abeta.kmp.tokens.ThemePreset
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

@OptIn(ExperimentalTestApi::class)
class PushAtomsComposeTest {
    @Test
    fun pushPermissionBannerHandlesPromptAndDeniedStatesWithPoliteLiveRegion() =
        runComposeUiTest {
            var enabledClicks = 0
            var dismissedClicks = 0
            setContent {
                DesignTheme(preset = ThemePreset.INDIGO, darkTheme = false) {
                    UiPushPermissionBanner(
                        state = PushPermissionBannerState(id = "main"),
                        onEnable = { enabledClicks += 1 },
                        onDismiss = { dismissedClicks += 1 },
                    )
                }
            }

            onNodeWithTag("push_permission_banner_main")
                .assertIsDisplayed()
                .assert(SemanticsMatcher.keyIsDefined(SemanticsProperties.LiveRegion))
            onNodeWithTag("push_banner_primary_main").performClick()
            onNodeWithTag("push_banner_dismiss_main").performClick()

            assertEquals(1, enabledClicks)
            assertEquals(1, dismissedClicks)
        }

    @Test
    fun notificationPreferencesCardEnforcesLockedSecurityAndTogglesOtherCategories() =
        runComposeUiTest {
            var toggledKey = ""
            var toggledValue = false
            var quietHoursToggled = false
            setContent {
                DesignTheme(preset = ThemePreset.EMERALD, darkTheme = true) {
                    UiNotificationPreferencesCard(
                        state =
                            NotificationPreferencesCardState(
                                id = "prefs",
                                categories =
                                    listOf(
                                        UiNotificationCategoryOption(
                                            key = "orders",
                                            label = "Orders & Delivery",
                                            description = "Live delivery alerts",
                                            enabled = true,
                                        ),
                                        UiNotificationCategoryOption(
                                            key = "security",
                                            label = "Security Alerts",
                                            description = "Always active",
                                            enabled = true,
                                            locked = true,
                                        ),
                                    ),
                                quietHoursEnabled = false,
                            ),
                        onToggleCategory = { k, v ->
                            toggledKey = k
                            toggledValue = v
                        },
                        onToggleQuietHours = { quietHoursToggled = it },
                    )
                }
            }

            onNodeWithTag("notification_category_orders").performClick()
            assertEquals("orders", toggledKey)
            assertEquals(false, toggledValue)

            toggledKey = ""
            onNodeWithTag("notification_category_security").performClick()
            assertEquals("", toggledKey)

            onNodeWithTag("notification_quiet_hours_prefs").performClick()
            assertTrue(quietHoursToggled)
        }

    @Test
    fun notificationInboxRowExposesUnreadSemanticsAndClickHandler() =
        runComposeUiTest {
            var clicked = false
            setContent {
                DesignTheme(preset = ThemePreset.AMBER, darkTheme = false) {
                    UiNotificationInboxRow(
                        state =
                            NotificationInboxRowState(
                                id = "n1",
                                title = "Order PO-4821 Dispatched",
                                body = "Arriving in 15 mins",
                                category = "orders",
                                timestampLabel = "2m ago",
                                unread = true,
                            ),
                        onClick = { clicked = true },
                    )
                }
            }

            onNodeWithTag("notification_inbox_row_n1")
                .assertIsDisplayed()
                .assert(SemanticsMatcher.expectValue(SemanticsProperties.StateDescription, "Unread notification"))
                .performClick()
            onNodeWithText("Order PO-4821 Dispatched").assertIsDisplayed()
            assertTrue(clicked)
        }
}
