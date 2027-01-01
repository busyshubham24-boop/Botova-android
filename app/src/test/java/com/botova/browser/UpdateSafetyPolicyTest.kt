package com.botova.browser

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class UpdateSafetyPolicyTest {

    private val validPolicy = """
        {
          "schema_version": 1,
          "updates_enabled": true,
          "blocked_tags": []
        }
    """.trimIndent()

    @Test
    fun remotePolicyRequiresEmergencySwitchAndBlockedTagList() {
        val policy = UpdateSecurityPolicy.parseRemotePolicy(validPolicy)
        assertTrue(policy.updatesEnabled)
        assertTrue(policy.blockedTags.isEmpty())

        assertFalse(runCatching {
            UpdateSecurityPolicy.parseRemotePolicy("""{"schema_version":1,"updates_enabled":true}""")
        }.isSuccess)
        assertFalse(runCatching {
            UpdateSecurityPolicy.parseRemotePolicy(validPolicy.replace("\"updates_enabled\": true", "\"updates_enabled\": \"no\""))
        }.isSuccess)
        assertFalse(runCatching {
            UpdateSecurityPolicy.parseRemotePolicy(validPolicy.replace("\"blocked_tags\": []", "\"blocked_tags\": {}"))
        }.isSuccess)
    }

    @Test
    fun emergencyPolicyCanPauseUpdatesOrBlockAnExactReleaseTag() {
        val policy = UpdateSecurityPolicy.parseRemotePolicy(validPolicy)
        assertTrue(UpdateSecurityPolicy.isReleaseAllowed(policy, "v4.1.1"))
        assertFalse(UpdateSecurityPolicy.isReleaseAllowed(policy.copy(updatesEnabled = false), "v4.1.1"))
        assertFalse(
            UpdateSecurityPolicy.isReleaseAllowed(
                policy.copy(blockedTags = setOf("v4.1.1")),
                "v4.1.1"
            )
        )
        assertFalse(UpdateSecurityPolicy.isReleaseAllowed(policy, ""))
    }

    @Test
    fun appVersionComparisonFindsNewerBotovaReleaseIndependentOfEngineVersion() {
        assertTrue(UpdateVersionPolicy.isNewerVersion("v4.1.1", "Botova browser 4.1.1", null, "4.1"))
        assertTrue(UpdateVersionPolicy.isNewerVersion("botova-4.1.2", "Botova 4.1.2", null, "4.1.1"))
        assertFalse(UpdateVersionPolicy.isNewerVersion("v4.1", "Botova 4.1", null, "4.1"))
        assertFalse(UpdateVersionPolicy.isNewerVersion("v4.0.1", "Botova 4.0.1", null, "4.1"))
        assertFalse(UpdateVersionPolicy.isNewerVersion("not-a-version", null, null, "4.1"))
    }

    @Test
    fun sha256MetadataMustBeExactly64HexCharacters() {
        val digest = "a".repeat(64)
        assertEquals(digest, UpdateSecurityPolicy.normalizeSha256("sha256:$digest"))
        assertNull(UpdateSecurityPolicy.normalizeSha256("sha256:abc"))
        assertNull(UpdateSecurityPolicy.normalizeSha256("https://example.com/hash"))
    }
}
