package dev.abeta.kmp.atoms.atoms

import androidx.compose.material3.Text
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.v2.runComposeUiTest
import dev.abeta.kmp.tokens.DesignTheme
import kotlin.test.Test
import kotlin.test.assertEquals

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
                    )
                }
            }

            onNodeWithText("Item archived").assertIsDisplayed()
            onNodeWithTag("undo_toast_action").performClick()
            onNodeWithTag("undo_toast_dismiss").performClick()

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

            onNodeWithText("Sync Details").assertIsDisplayed()
            onNodeWithTag("expandable_card_body").assertDoesNotExist()
            onNodeWithTag("expandable_card_header").performClick()
            onNodeWithText("Expanded payload").assertIsDisplayed()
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
            onNodeWithTag("streaming_text_indicator").assertIsDisplayed()
        }
}
