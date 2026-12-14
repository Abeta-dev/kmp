package dev.abeta.kmp.storybook

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import dev.abeta.kmp.actions.model.ActionTypes
import dev.abeta.kmp.atoms.atoms.UiInlineExpandableCard
import dev.abeta.kmp.atoms.atoms.UiSpacer
import dev.abeta.kmp.atoms.atoms.UiStreamingText
import dev.abeta.kmp.atoms.atoms.UiSurfaceCard
import dev.abeta.kmp.atoms.atoms.UiTag
import dev.abeta.kmp.atoms.atoms.UiText
import dev.abeta.kmp.atoms.atoms.UiUndoToast
import dev.abeta.kmp.contracts.ActionRef
import dev.abeta.kmp.contracts.SpacerAtom
import dev.abeta.kmp.contracts.TagAtom
import dev.abeta.kmp.contracts.TagVariant
import dev.abeta.kmp.contracts.TextAtom
import dev.abeta.kmp.contracts.TypographyTokenRef
import dev.abeta.kmp.tokens.ThemeTokens
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put

private const val V11_SPACER_SM_DP = 8
private const val V11_SPACER_MD_DP = 12

private val STREAMING_SAMPLES =
    listOf(
        "LWW sync merged **12 records** with *zero* conflicts and `0` zombie resurrections.",
        "Streaming ***on-device Gemma 2B*** response: checking **HMAC-SHA256** and **unclosed token",
    )

/**
 * Interactive Storybook showcase for the `v0.11.0` stateless UI atoms:
 * [UiUndoToast], [UiInlineExpandableCard], and [UiStreamingText].
 */
@Composable
@Suppress("ktlint:standard:function-naming", "FunctionName")
internal fun PrimitivesV11StorySections(onAction: (ActionRef) -> Unit) {
    val spacing = ThemeTokens.spacing
    Column(verticalArrangement = Arrangement.spacedBy(spacing.space16)) {
        UndoToastSpecimenCard(onAction = onAction)
        InlineExpandableCardSpecimen(onAction = onAction)
        StreamingTextSpecimenCard()
    }
}

@Composable
@Suppress("ktlint:standard:function-naming", "FunctionName")
private fun UndoToastSpecimenCard(onAction: (ActionRef) -> Unit) {
    var toastVisible by remember { mutableStateOf(true) }
    var statusText by remember { mutableStateOf("Item archived to offline queue") }

    UiSurfaceCard(modifier = Modifier.fillMaxWidth()) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            UiText(
                TextAtom(
                    text = "UiUndoToast · Accessible Undo Banner",
                    typography = TypographyTokenRef("title.large"),
                ),
            )
            if (!toastVisible) {
                OutlinedButton(onClick = { toastVisible = true }) { Text("Restore Toast") }
            }
        }
        UiSpacer(SpacerAtom(heightDp = V11_SPACER_MD_DP))
        if (toastVisible) {
            UiUndoToast(
                message = statusText,
                undoLabel = "Undo",
                onUndo = {
                    statusText = "Archive reverted cleanly"
                    onAction(
                        ActionRef(
                            id = "story_undo_toast_revert",
                            type = ActionTypes.SHOW_TOAST,
                            payload = buildJsonObject { put("message", "Archive reverted") },
                        ),
                    )
                },
                onDismiss = {
                    toastVisible = false
                    onAction(ActionRef(id = "story_undo_toast_dismiss", type = ActionTypes.TRACK_EVENT))
                },
            )
        }
    }
}

@Composable
@Suppress("ktlint:standard:function-naming", "FunctionName")
private fun InlineExpandableCardSpecimen(onAction: (ActionRef) -> Unit) {
    var expanded by remember { mutableStateOf(false) }

    UiSurfaceCard(modifier = Modifier.fillMaxWidth()) {
        UiText(
            TextAtom(
                text = "UiInlineExpandableCard · Disclosure Card",
                typography = TypographyTokenRef("title.large"),
            ),
        )
        UiSpacer(SpacerAtom(heightDp = V11_SPACER_MD_DP))
        UiInlineExpandableCard(
            title = "Delta Sync & HMAC Telemetry",
            subtitle = "LWW cursor 1,733,822,762 · LAN failover active",
            expanded = expanded,
            onToggle = {
                expanded = !expanded
                onAction(ActionRef(id = "story_expandable_toggle", type = ActionTypes.TRACK_EVENT))
            },
            trailingHeader = {
                UiTag(TagAtom(label = if (expanded) "OPEN" else "READY", variant = TagVariant.SUCCESS))
            },
        ) {
            UiText(
                TextAtom(
                    text =
                        "BidirectionalLwwSyncEngine merges offline envelopes deterministically " +
                            "with tombstone-wins tie-breaking and echo suppression.",
                    typography = TypographyTokenRef("body.small"),
                ),
            )
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
@Suppress("ktlint:standard:function-naming", "FunctionName")
private fun StreamingTextSpecimenCard() {
    val spacing = ThemeTokens.spacing
    var isStreaming by remember { mutableStateOf(true) }
    var sampleIndex by remember { mutableIntStateOf(0) }

    UiSurfaceCard(modifier = Modifier.fillMaxWidth()) {
        UiText(
            TextAtom(
                text = "UiStreamingText · Safe Inline Markdown",
                typography = TypographyTokenRef("title.large"),
            ),
        )
        UiSpacer(SpacerAtom(heightDp = V11_SPACER_SM_DP))
        FlowRow(
            horizontalArrangement = Arrangement.spacedBy(spacing.space8),
            verticalArrangement = Arrangement.spacedBy(spacing.space8),
        ) {
            OutlinedButton(onClick = { isStreaming = !isStreaming }) {
                Text(if (isStreaming) "Finish Stream" else "Resume Stream")
            }
            OutlinedButton(onClick = { sampleIndex = (sampleIndex + 1) % STREAMING_SAMPLES.size }) {
                Text("Switch Sample")
            }
        }
        UiSpacer(SpacerAtom(heightDp = V11_SPACER_MD_DP))
        UiStreamingText(
            text = STREAMING_SAMPLES[sampleIndex],
            isStreaming = isStreaming,
        )
    }
}
