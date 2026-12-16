package dev.abeta.kmp.push

import dev.abeta.kmp.core.error.NetworkError
import dev.abeta.kmp.core.platform.OsPermission
import dev.abeta.kmp.core.platform.PermissionPort
import dev.abeta.kmp.core.platform.PermissionStatus
import dev.abeta.kmp.core.platform.PushNotificationPort
import dev.abeta.kmp.core.result.AppResult
import dev.abeta.kmp.network.client.HttpMethodType
import dev.abeta.kmp.network.client.HttpRequestBody
import dev.abeta.kmp.network.client.HttpTransport
import dev.abeta.kmp.network.sse.SseEvent
import dev.abeta.kmp.network.sse.SseReconnectPolicy
import dev.abeta.kmp.network.sse.SseTransport
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.DeserializationStrategy
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class PushContractsAndCoordinatorTest {
    @Test
    fun clickPathSanitizerRejectsOpenRedirectsAndResolvesDeepLinks() {
        assertEquals("/orders/PO-4821?tab=items", PushClickPathSanitizer.sanitize(" /orders/PO-4821?tab=items "))
        assertEquals("/", PushClickPathSanitizer.sanitize("//evil.example/phish"))
        assertEquals("/", PushClickPathSanitizer.sanitize("https://evil.example/steal"))
        assertEquals("/", PushClickPathSanitizer.sanitize("javascript:alert(1)"))
        assertEquals("/", PushClickPathSanitizer.sanitize("/orders\\..\\admin"))
        assertEquals("/", PushClickPathSanitizer.sanitize("/orders/\u0007bad"))
        assertEquals("/", PushClickPathSanitizer.sanitize(null))

        val target = PushClickPathSanitizer.toDeepLink("/orders/PO-4821?tab=items")
        assertNotNull(target)
        assertEquals("abeta", target.scheme)
        assertEquals("orders", target.host)
        assertEquals("PO-4821", target.screenId)
        assertEquals("items", target.params["tab"])
        assertNull(PushClickPathSanitizer.toDeepLink("https://evil.example/x"))
    }

    @Test
    fun wireContractsSerializeMatchingSduiBffV060Schema() {
        val reg =
            PushDeviceRegistration(
                deviceId = "dev_android_1",
                transport = PushTransportType.FCM_ANDROID,
                platform = PushPlatformType.ANDROID,
                token = "test-token-1",
                locale = "en-IN",
                timezone = "Asia/Kolkata",
                appVersion = "0.12.0",
            )
        val encoded = HttpPushGateway.DefaultPushJson.encodeToString(PushDeviceRegistration.serializer(), reg)
        assertTrue("\"device_id\":\"dev_android_1\"" in encoded)
        assertTrue("\"transport\":\"fcm_android\"" in encoded)
        assertTrue("\"platform\":\"android\"" in encoded)
        assertTrue("\"app_version\":\"0.12.0\"" in encoded)

        val decoded = HttpPushGateway.DefaultPushJson.decodeFromString(PushDeviceRegistration.serializer(), encoded)
        assertEquals(reg, decoded)
        assertEquals(5, DefaultPushChannels.all.size)
        assertTrue(DefaultPushChannels.security.bypassesQuietHours)
    }

    @Test
    fun httpPushGatewayCallsAllEndpointsAndDecodesSseNotifications() =
        runTest {
            val recorded = mutableListOf<Pair<HttpMethodType, String>>()
            val fakeHttp = FakeHttpTransport(recorded)
            val sseItemJson =
                """{"id":"n_live_1","category":"orders","title":"Dispatched",""" +
                    """"body":"Order PO-99 is out for delivery","click_path":"/orders/PO-99","priority":"high"}"""
            val fakeSse =
                object : SseTransport {
                    override fun connect(
                        path: String,
                        headers: Map<String, String>,
                        queryParams: Map<String, String>,
                        lastEventId: String?,
                        reconnectPolicy: SseReconnectPolicy,
                    ): Flow<AppResult<SseEvent>> =
                        flowOf(
                            AppResult.Success(SseEvent(id = "hb", event = "connected", data = "{}")),
                            AppResult.Success(SseEvent(id = "n_live_1", event = "notification", data = sseItemJson)),
                        )
                }

            val gateway =
                HttpPushGateway(
                    transport = fakeHttp,
                    sseTransport = fakeSse,
                    headersProvider = { mapOf("X-Tenant-ID" to "tenant-1") },
                )

            val cfg = assertIs<AppResult.Success<PushConfig>>(gateway.getConfig()).value
            assertEquals("BTestVapidKey", cfg.vapidPublicKey)

            val dev =
                assertIs<AppResult.Success<PushDeviceRecord>>(
                    gateway.registerDevice(
                        PushDeviceRegistration(
                            deviceId = "dev/1",
                            transport = PushTransportType.FCM_ANDROID,
                            platform = PushPlatformType.ANDROID,
                            token = "tok_1",
                        ),
                    ),
                ).value
            assertEquals("dev/1", dev.deviceId)

            val devices = assertIs<AppResult.Success<List<PushDeviceRecord>>>(gateway.listDevices()).value
            assertEquals(1, devices.size)

            assertIs<AppResult.Success<Unit>>(gateway.revokeDevice("dev/1"))
            val expectedDelete = HttpMethodType.DELETE to "/api/v1/push/devices/dev%2F1"
            assertTrue(expectedDelete in recorded)

            val prefs = assertIs<AppResult.Success<PushPreferences>>(gateway.getPreferences()).value
            assertTrue(prefs.globalEnabled)

            val updatedPrefs =
                assertIs<AppResult.Success<PushPreferences>>(
                    gateway.updatePreferences(UpdatePushPreferencesInput(quietHoursEnabled = true)),
                ).value
            assertTrue(updatedPrefs.quietHoursEnabled)

            val inboxRes = gateway.listInbox(unreadOnly = true, limit = 10)
            val inbox = assertIs<AppResult.Success<NotificationInboxList>>(inboxRes).value
            assertEquals(1, inbox.unreadCount)

            val marked =
                assertIs<AppResult.Success<MarkNotificationsReadResult>>(
                    gateway.markRead(MarkNotificationsReadInput(ids = listOf("n_1"))),
                ).value
            assertEquals(0, marked.unreadCount)

            assertIs<AppResult.Success<Unit>>(
                gateway.recordReceipt(PushReceiptInput(notificationId = "n_1", deviceId = "dev/1", status = "clicked")),
            )

            val streamed = gateway.streamInbox(lastEventId = "0").toList()
            assertEquals(1, streamed.size)
            val liveItem = assertIs<AppResult.Success<NotificationInboxItem>>(streamed.single()).value
            assertEquals("n_live_1", liveItem.id)
            assertEquals("/orders/PO-99", liveItem.clickPath)
        }

    @Test
    fun coordinatorFullLifecycleEnableRotateInboxAndLogoutRevocation() =
        runTest {
            val recorded = mutableListOf<Pair<HttpMethodType, String>>()
            val gateway = HttpPushGateway(transport = FakeHttpTransport(recorded))
            val permPort = FakePermissionPort(initial = PermissionStatus.DENIED, onRequest = PermissionStatus.GRANTED)
            val pushPort = FakePushPort(token = "test-token-1")
            val coordinator = PushCoordinator(gateway = gateway, pushPort = pushPort, permissionPort = permPort)

            coordinator.bootstrap()
            assertEquals(PushRegistrationStatus.DENIED, coordinator.state.value.status)
            assertEquals(1, coordinator.inbox.value.unreadCount)

            val meta =
                PushDeviceMetadata(
                    deviceId = "dev_kmp_1",
                    transport = PushTransportType.FCM_ANDROID,
                    platform = PushPlatformType.ANDROID,
                    appVersion = "0.12.0",
                )
            val enabled = assertIs<AppResult.Success<PushDeviceRecord>>(coordinator.enablePush(meta)).value
            assertEquals("dev_kmp_1", enabled.deviceId)
            assertTrue(coordinator.state.value.isSubscribed)

            assertIs<AppResult.Success<PushDeviceRecord>>(coordinator.onTokenRotated(meta, "test-token-2"))
            assertIs<AppResult.Success<PushPreferences>>(
                coordinator.updatePreferences(UpdatePushPreferencesInput(quietHoursEnabled = true)),
            )
            assertTrue(
                coordinator.state.value.preferences
                    ?.quietHoursEnabled == true,
            )

            coordinator.applyIncomingNotification(
                NotificationInboxItem(id = "n_2", title = "Payout Sent", body = "INR 50,000 settled", read = false),
            )
            assertEquals(2, coordinator.inbox.value.unreadCount)

            assertIs<AppResult.Success<MarkNotificationsReadResult>>(coordinator.markRead(all = true))
            assertEquals(0, coordinator.inbox.value.unreadCount)
            assertTrue(
                coordinator.inbox.value.items
                    .all { it.read },
            )

            val link = coordinator.resolveClickDeepLink("/invoices/INV-2026")
            assertNotNull(link)
            assertEquals("INV-2026", link.screenId)

            assertIs<AppResult.Success<Unit>>(coordinator.revokeOnLogout("dev_kmp_1"))
            assertFalse(coordinator.state.value.isSubscribed)
            assertTrue(
                coordinator.inbox.value.items
                    .isEmpty(),
            )
        }

    @Test
    fun coordinatorHandlesPermissionDeniedCleanly() =
        runTest {
            val gateway = HttpPushGateway(transport = FakeHttpTransport(mutableListOf()))
            val permPort =
                FakePermissionPort(
                    initial = PermissionStatus.DENIED,
                    onRequest = PermissionStatus.PERMANENTLY_DENIED,
                )
            val coordinator = PushCoordinator(gateway, FakePushPort("tok"), permPort)

            val res = coordinator.enablePush(PushDeviceMetadata(deviceId = "dev_denied"))
            assertIs<AppResult.Failure>(res)
            assertEquals(PushRegistrationStatus.DENIED, coordinator.state.value.status)
            assertFalse(coordinator.state.value.isSubscribed)
        }
}

private class FakePermissionPort(
    private var initial: PermissionStatus,
    private val onRequest: PermissionStatus,
) : PermissionPort {
    override suspend fun checkStatus(permission: OsPermission): PermissionStatus = initial

    override suspend fun request(
        permission: OsPermission,
        rationale: String?,
    ): PermissionStatus {
        initial = onRequest
        return onRequest
    }
}

private class FakePushPort(
    private val token: String,
) : PushNotificationPort {
    override suspend fun currentToken(): AppResult<String?> = AppResult.Success(token)

    override suspend fun registerForPush(): AppResult<String> = AppResult.Success(token)
}

private class FakeHttpTransport(
    private val recorded: MutableList<Pair<HttpMethodType, String>>,
) : HttpTransport {
    private val json = HttpPushGateway.DefaultPushJson

    override suspend fun <T> request(
        method: HttpMethodType,
        path: String,
        deserializer: DeserializationStrategy<T>,
        headers: Map<String, String>,
        queryParams: Map<String, String>,
        body: HttpRequestBody?,
    ): AppResult<T> {
        recorded.add(method to path)
        val deviceIdFromBody =
            (body as? HttpRequestBody.Serialized<*>)?.value?.let { (it as? PushDeviceRegistration)?.deviceId }
        val payload =
            resolveFixture(method, path, deviceIdFromBody)
                ?: return AppResult.Failure(NetworkError(message = "No fixture for $method $path"))
        return AppResult.Success(json.decodeFromString(deserializer, payload))
    }

    private val staticFixtures: Map<Pair<HttpMethodType, String>, String> =
        mapOf(
            (HttpMethodType.GET to "/api/v1/push/config") to
                """{"success":true,"data":{"vapid_public_key":"BTestVapidKey",""" +
                """"transports":["web_vapid","fcm_android"],"categories":["orders","security"],""" +
                """"fcm_enabled":true}}""",
            (HttpMethodType.GET to "/api/v1/push/devices") to
                """{"success":true,"data":{"devices":[{"device_id":"dev/1",""" +
                """"transport":"fcm_android","platform":"android","active":true}]}}""",
            (HttpMethodType.GET to "/api/v1/push/preferences") to
                """{"success":true,"data":{"global_enabled":true,""" +
                """"categories":{"orders":true,"security":true},"quiet_hours_enabled":false,""" +
                """"quiet_hours_start":22,"quiet_hours_end":7,"timezone":"Asia/Kolkata"}}""",
            (HttpMethodType.PATCH to "/api/v1/push/preferences") to
                """{"success":true,"data":{"global_enabled":true,""" +
                """"categories":{"orders":true,"security":true},"quiet_hours_enabled":true,""" +
                """"quiet_hours_start":22,"quiet_hours_end":7,"timezone":"Asia/Kolkata"}}""",
            (HttpMethodType.GET to "/api/v1/notifications") to
                """{"success":true,"data":{"items":[{"id":"n_1","category":"orders",""" +
                """"title":"Order Confirmed","body":"PO-101 confirmed",""" +
                """"click_path":"/orders/PO-101","priority":"normal","read":false}],""" +
                """"unread_count":1,"total":1}}""",
            (HttpMethodType.POST to "/api/v1/notifications/read") to
                """{"success":true,"data":{"updated":1,"unread_count":0}}""",
            (HttpMethodType.POST to "/api/v1/push/receipts") to
                """{"success":true,"data":{"recorded":true}}""",
        )

    private fun resolveFixture(
        method: HttpMethodType,
        path: String,
        deviceIdFromBody: String?,
    ): String? =
        when {
            method == HttpMethodType.PUT && path == "/api/v1/push/devices" -> {
                val id = deviceIdFromBody ?: "dev_kmp_1"
                """{"success":true,"data":{"device_id":"$id",""" +
                    """"transport":"fcm_android","platform":"android","active":true}}"""
            }

            method == HttpMethodType.DELETE && path.startsWith("/api/v1/push/devices/") -> {
                """{"success":true,"data":{"revoked":true}}"""
            }

            else -> {
                staticFixtures[method to path]
            }
        }
}
