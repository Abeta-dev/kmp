package dev.abeta.kmp.layout.engine

import dev.abeta.kmp.actions.codec.BuiltInActionDecoders
import dev.abeta.kmp.actions.handler.ActionOutcome
import dev.abeta.kmp.actions.handler.BuiltInActionHandlers
import dev.abeta.kmp.actions.handler.DefaultActionDispatcher
import dev.abeta.kmp.analytics.RecordingAnalyticsTracker
import dev.abeta.kmp.contracts.ComposedBlockSnippetData
import dev.abeta.kmp.contracts.ComposedNode
import dev.abeta.kmp.contracts.ComposedNodeKind
import dev.abeta.kmp.contracts.FormSnippetData
import dev.abeta.kmp.contracts.KeyboardKind
import dev.abeta.kmp.contracts.OtpInputAtom
import dev.abeta.kmp.contracts.PageResponse
import dev.abeta.kmp.contracts.SduiJson
import dev.abeta.kmp.contracts.SnippetEnvelope
import dev.abeta.kmp.contracts.SnippetTypes
import dev.abeta.kmp.contracts.TextFieldAtom
import dev.abeta.kmp.core.error.NotFoundError
import dev.abeta.kmp.core.result.AppResult
import dev.abeta.kmp.core.storage.InMemoryKeyValueStore
import dev.abeta.kmp.layout.repository.ScreenRepository
import dev.abeta.kmp.state.session.PersistentSessionStore
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertTrue

@OptIn(ExperimentalCoroutinesApi::class)
class SensitiveFormPersistenceTest {
    private fun signInPage(): PageResponse {
        val form =
            FormSnippetData(
                formId = "sign_in",
                fields =
                    listOf(
                        TextFieldAtom(fieldId = "email", label = "Email", keyboardType = KeyboardKind.EMAIL),
                        TextFieldAtom(fieldId = "password", label = "Password", keyboardType = KeyboardKind.PASSWORD),
                        TextFieldAtom(fieldId = "pan", label = "Card number", sensitive = true),
                    ),
            )
        val composed =
            ComposedBlockSnippetData(
                blockId = "verify",
                root =
                    ComposedNode(
                        kind = ComposedNodeKind.COLUMN,
                        children =
                            listOf(
                                ComposedNode(
                                    kind = ComposedNodeKind.OTP_INPUT,
                                    otpInput = OtpInputAtom(fieldId = "otp_code"),
                                ),
                            ),
                    ),
            )
        return PageResponse(
            pageId = "sign-in",
            title = "Sign in",
            snippets =
                listOf(
                    SnippetEnvelope(
                        snippetId = "sign_in_form",
                        snippetType = SnippetTypes.FORM,
                        data = SduiJson.encodeToJsonElement(FormSnippetData.serializer(), form) as JsonObject,
                    ),
                    SnippetEnvelope(
                        snippetId = "verify_block",
                        snippetType = SnippetTypes.COMPOSED_BLOCK,
                        data =
                            SduiJson.encodeToJsonElement(ComposedBlockSnippetData.serializer(), composed)
                                as JsonObject,
                    ),
                ),
        )
    }

    private fun controller(
        scope: kotlinx.coroutines.CoroutineScope,
        sessionStore: PersistentSessionStore,
    ): LayoutController {
        val page = signInPage()
        val repository =
            ScreenRepository { id ->
                if (id == page.pageId) {
                    AppResult.Success(page)
                } else {
                    AppResult.Failure(NotFoundError(resource = id, message = "Unknown screen '$id'"))
                }
            }
        val dispatcher =
            DefaultActionDispatcher(
                decoderRegistry = BuiltInActionDecoders.createDefaultRegistry(),
                actionRegistry =
                    BuiltInActionHandlers.createDefaultRegistry { payload, _ ->
                        AppResult.Success(
                            ActionOutcome.ApiCallResult(
                                endpoint = payload.endpoint,
                                method = payload.method,
                                isSuccess = true,
                                statusCode = 200,
                            ),
                        )
                    },
            )
        return LayoutController(
            screenRepository = repository,
            actionDispatcher = dispatcher,
            sessionStore = sessionStore,
            analyticsTracker = RecordingAnalyticsTracker(),
            scope = scope,
        )
    }

    @Test
    fun sensitiveFieldValuesNeverReachDiskOrSavedStateSnapshot() =
        runTest(StandardTestDispatcher()) {
            val backing = InMemoryKeyValueStore()
            val sessionStore = PersistentSessionStore(backingStore = backing)
            val controller = controller(this, sessionStore)

            controller.loadScreen("sign-in").join()
            advanceUntilIdle()
            assertIs<LayoutUiState.Ready>(controller.uiState.value)

            controller.onFormFieldChanged("email", "ada@example.com")
            controller.onFormFieldChanged("password", "hunter2")
            controller.onFormFieldChanged("pan", "4111111111111111")
            controller.onFormFieldChanged("otp_code", "482913")

            val raw = backing.getString(PersistentSessionStore.DEFAULT_STORAGE_KEY).orEmpty()
            assertTrue(raw.contains("ada@example.com"))
            listOf("hunter2", "4111111111111111", "482913").forEach { secret ->
                assertFalse(raw.contains(secret), "'$secret' must not be written to disk")
            }

            // In-memory session state still carries the values for action dispatch (e.g. submit).
            assertEquals(JsonPrimitive("hunter2"), sessionStore.get("password"))

            val snapshot = controller.currentFormValuesSnapshot()
            assertEquals("ada@example.com", snapshot["email"])
            assertFalse("password" in snapshot)
            assertFalse("pan" in snapshot)
            assertFalse("otp_code" in snapshot)
        }

    @Test
    fun legacySavedStateSensitiveValuesAreDroppedOnRestore() =
        runTest(StandardTestDispatcher()) {
            val sessionStore = PersistentSessionStore(backingStore = InMemoryKeyValueStore())
            val controller = controller(this, sessionStore)

            controller.restoreFormValues(mapOf("email" to "ada@example.com", "password" to "from-old-build"))
            controller.loadScreen("sign-in").join()
            advanceUntilIdle()

            val ready = assertIs<LayoutUiState.Ready>(controller.uiState.value)
            assertEquals("ada@example.com", ready.formValues["email"])
            assertFalse("password" in ready.formValues)
            assertEquals(null, sessionStore.get("password"))
        }
}
