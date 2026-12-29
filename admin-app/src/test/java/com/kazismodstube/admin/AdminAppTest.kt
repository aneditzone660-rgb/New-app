package com.kazismodstube.admin

import com.kazismodstube.admin.data.AdminApiClient
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class AdminAppTest {

    @Test
    fun normalizeHttpsBaseUrl_blocksInsecureAndLoopbackHosts() {
        assertNull(AdminApiClient.normalizeHttpsBaseUrl(""))
        assertNull(AdminApiClient.normalizeHttpsBaseUrl("http://admin.example.com"))
        assertNull(AdminApiClient.normalizeHttpsBaseUrl("https://localhost"))
        assertNull(AdminApiClient.normalizeHttpsBaseUrl("https://127.0.0.1:8443"))
        assertNull(AdminApiClient.normalizeHttpsBaseUrl("https://10.0.2.2"))
        assertNull(AdminApiClient.normalizeHttpsBaseUrl("https://169.254.169.254"))
        assertEquals(
            "https://control.kazismodstube.example",
            AdminApiClient.normalizeHttpsBaseUrl("https://control.kazismodstube.example/"),
        )
    }

    @Test
    fun parseAuthResult_extractsUserAndOneTimeRecoveryCodes() {
        val json = JSONObject()
            .put("access_token", "opaque-test-token-1234567890")
            .put("session_id", 7)
            .put("expires_at", 1900000000L)
            .put(
                "user",
                JSONObject()
                    .put("id", 1)
                    .put("email", "admin@example.com")
                    .put("display_name", "Owner")
                    .put("role", "SUPER_ADMIN")
                    .put("status", "ACTIVE"),
            )
            .put("recovery_codes", JSONArray().put("ABCD-1234").put("EF56-7890"))

        val parsed = AdminApiClient.parseAuthResult(json)
        assertEquals(7, parsed.sessionId)
        assertEquals("SUPER_ADMIN", parsed.user.role)
        assertEquals("admin@example.com", parsed.user.email)
        assertEquals(listOf("ABCD-1234", "EF56-7890"), parsed.recoveryCodes)
    }
}
