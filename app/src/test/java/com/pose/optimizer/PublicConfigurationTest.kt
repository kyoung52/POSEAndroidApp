package com.pose.optimizer

import java.io.IOException
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class PublicConfigurationTest {
    private fun expectBlocked(client: GeminiClient, message: String) = runBlocking {
        try {
            client.askFineTuned(byteArrayOf(1, 2, 3), "Test; must never reach a service")
            fail("Unconfigured/unauthenticated requests must be rejected")
        } catch (e: IOException) {
            assertTrue(e.message.orEmpty().contains(message))
        }
    }

    @Test fun defaultClientHasNoAuthenticationAndCannotSendRequests() {
        val client = GeminiClient()
        assertFalse(client.isConfigured)
        expectBlocked(client, "not configured")
    }

    @Test fun aUrlAloneDoesNotEnableCloudCoaching() {
        val client = GeminiClient("https://coach.example.invalid")
        assertFalse(client.isConfigured)
        expectBlocked(client, "not configured")
    }

    @Test fun aMissingUrlDoesNotEvenRequestAToken() {
        var called = false
        val client = GeminiClient("") { called = true; "temporary-test-token" }
        expectBlocked(client, "not configured")
        assertFalse(called)
    }

    @Test fun insecureAndCredentialBearingUrlsAreBlockedBeforeTokenOrNetwork() {
        for (url in listOf("http://coach.example.invalid", "https://name:password@coach.example.invalid", "https://coach.example.invalid?key=value")) {
            var called = false
            val client = GeminiClient(url) { called = true; "temporary-test-token" }
            expectBlocked(client, "HTTPS")
            assertFalse(called)
        }
    }

    @Test fun signedOutUsersCannotSendARequest() {
        val client = GeminiClient("https://coach.example.invalid") { null }
        expectBlocked(client, "Sign in")
    }

    @Test fun unconfiguredRecapIsBlockedBeforeImageRendering() = runBlocking {
        try {
            GeminiClient().sessionRecap(SessionReportData(5_000, 1_000, 1_000, 0, 0, 0, 4_000, 0))
            fail("A disconnected public copy must not send a recap")
        } catch (e: IOException) {
            assertTrue(e.message.orEmpty().contains("not configured"))
        }
    }
}
