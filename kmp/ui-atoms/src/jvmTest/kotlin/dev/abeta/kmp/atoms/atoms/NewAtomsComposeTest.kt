package dev.abeta.kmp.atoms.atoms

import androidx.compose.foundation.clickable
import androidx.compose.material3.Text
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.v2.runComposeUiTest
import dev.abeta.kmp.tokens.ColorAccessibility
import dev.abeta.kmp.tokens.DesignTheme
import dev.abeta.kmp.tokens.ThemePreset
import dev.abeta.kmp.tokens.resolveColorTokens
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

@OptIn(ExperimentalTestApi::class)
class NewAtomsComposeTest {
    @Test
    fun undoToastInvokesUndoAndDismissCallbacks() =
        runComposeUiTest {
            var undoClicks = 0
            var dismissClicks = 0

            setContent {
                DesignTheme(darkTheme = false, reducedMotion = true) {
                    UiUndoToast(
                        message = "Item archived",
                        undoLabel = "Revert",
                        onUndo = { undoClicks++ },
                        onDismiss = { dismissClicks++ },
                        dismissContentDescription = "Close toast",
                    )
                }
            }

            onNodeWithTag("undo_toast")
                .assertIsDisplayed()
                .assert(SemanticsMatcher.expectValue(SemanticsProperties.LiveRegion, LiveRegionMode.Polite))
            onNodeWithText("Item archived").assertIsDisplayed()
            onNodeWithTag("undo_toast_action").performClick()
            onNodeWithContentDescription("Close toast").performClick()

            assertEquals(1, undoClicks)
            assertEquals(1, dismissClicks)
        }

    @Test
    fun inlineExpandableCardTogglesBodyVisibility() =
        runComposeUiTest {
            setContent {
                DesignTheme(darkTheme = false, reducedMotion = true) {
                    var expanded by remember { mutableStateOf(false) }
                    UiInlineExpandableCard(
                        title = "Sync Details",
                        subtitle = "Last synced 2m ago",
                        expanded = expanded,
                        onToggle = { expanded = !expanded },
                    ) {
                        Text("Expanded payload")
                    }
                }
            }

            onNodeWithTag("expandable_card_header")
                .assertIsDisplayed()
                .assert(SemanticsMatcher.expectValue(SemanticsProperties.StateDescription, "Collapsed"))
            onNodeWithTag("expandable_card_body").assertDoesNotExist()
            onNodeWithTag("expandable_card_header").performClick()
            onNodeWithTag("expandable_card_header")
                .assert(SemanticsMatcher.expectValue(SemanticsProperties.StateDescription, "Expanded"))
            onNodeWithText("Expanded payload").assertIsDisplayed()
        }

    @Test
    fun inlineExpandableCardPreservesChildAndTrailingHeaderClickHandlers() =
        runComposeUiTest {
            var toggleClicks = 0
            var trailingClicks = 0
            var bodyClicks = 0

            setContent {
                DesignTheme(darkTheme = false, reducedMotion = true) {
                    UiInlineExpandableCard(
                        title = "Sync Details",
                        expanded = true,
                        onToggle = { toggleClicks++ },
                        trailingHeader = {
                            Text(
                                text = "Sync now",
                                modifier = Modifier.testTag("trailing_action").clickable { trailingClicks++ },
                            )
                        },
                    ) {
                        Text(
                            text = "Retry failed item",
                            modifier = Modifier.testTag("body_action").clickable { bodyClicks++ },
                        )
                    }
                }
            }

            onNodeWithTag("trailing_action").performClick()
            onNodeWithTag("body_action").performClick()
            onNodeWithTag("expandable_card_header").performClick()

            assertEquals(1, trailingClicks)
            assertEquals(1, bodyClicks)
            assertEquals(1, toggleClicks)
        }

    @Test
    fun streamingTextRendersMarkdownAndStreamingIndicator() =
        runComposeUiTest {
            setContent {
                DesignTheme(darkTheme = false, reducedMotion = true) {
                    UiStreamingText(
                        text = "Summary: **All checks passed** with *zero* errors.",
                        isStreaming = true,
                    )
                }
            }

            onNodeWithText("Summary: All checks passed with zero errors.").assertIsDisplayed()
            onNodeWithTag("streaming_text_indicator")
                .assertIsDisplayed()
                .assert(SemanticsMatcher.expectValue(SemanticsProperties.LiveRegion, LiveRegionMode.Polite))
        }

    @Test
    fun newAtomsMeetWcagAaContrastAcrossAllPresetsAndPolarities() {
        for (preset in ThemePreset.entries) {
            for (dark in listOf(false, true)) {
                val colors = resolveColorTokens(preset = preset, darkTheme = dark)
                assertTrue(
                    ColorAccessibility.meetsWcagAA(colors.text.inverse, colors.surface.inverse),
                    "Toast text contrast failed for $preset dark=$dark",
                )
                assertTrue(
                    ColorAccessibility.meetsWcagAA(colors.brand.onContainer, colors.brand.container),
                    "Toast undo pill text contrast failed for $preset dark=$dark",
                )
                assertTrue(
                    ColorAccessibility.meetsWcagAA(colors.brand.container, colors.surface.inverse),
                    "Toast undo pill surface contrast failed for $preset dark=$dark",
                )
                assertTrue(
                    ColorAccessibility.meetsWcagAA(colors.text.secondary, colors.surface.secondary),
                    "Streaming indicator text contrast failed for $preset dark=$dark",
                )
                assertTrue(
                    ColorAccessibility.meetsWcagAA(colors.icon.brand, colors.surface.elevated, largeText = true),
                    "Streaming dot contrast on elevated surface failed for $preset dark=$dark",
                )
                assertTrue(
                    ColorAccessibility.meetsWcagAA(colors.icon.brand, colors.surface.primary, largeText = true),
                    "Streaming dot contrast on primary surface failed for $preset dark=$dark",
                )
                assertTrue(
                    ColorAccessibility.meetsWcagAA(colors.text.primary, colors.surface.elevated),
                    "Expandable card title contrast failed for $preset dark=$dark",
                )
                assertTrue(
                    ColorAccessibility.meetsWcagAA(colors.text.secondary, colors.surface.elevated),
                    "Expandable card subtitle contrast failed for $preset dark=$dark",
                )
                assertTrue(
                    ColorAccessibility.meetsWcagAA(colors.icon.secondary, colors.surface.elevated, largeText = true),
                    "Expandable card chevron contrast failed for $preset dark=$dark",
                )
            }
        }
    }
}
