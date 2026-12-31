package com.botova.browser

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.Instant
import java.time.ZoneId

class UpdateSafetyPolicyTest {

    private val validPolicy = """
        {
          "schema_version": 1,
          "updates_enabled": true,
          "blocked_tags": [],
          "blocked_gecko_versions": [],
          "minimum_release_age_hours": 72,
          "minimum_review_age_hours": 72,
          "maximum_rollout_percent": 10
        }
    """.trimIndent()

    private val reviewedRelease = """
        BOTOVA_SECURITY_REVIEW: APPROVED
        BOTOVA_ROLLOUT_PERCENT: 10
        BOTOVA_REVIEWED_AT: 2026-12-27T00:00:00Z
        BOTOVA_GECKOVIEW_VERSION: 162.0.20261218144139
    """.trimIndent()

    @Test
    fun remotePolicyRejectsMissingFieldsAndShortQuarantine() {
        assertEquals(10, UpdateSecurityPolicy.parseRemotePolicy(validPolicy).maximumRolloutPercent)
        assertFalse(UpdateSecurityPolicy.parseRemotePolicy(validPolicy).blockedTags.contains("gecko-bad"))

        val shortQuarantine = validPolicy.replace(
            "\"minimum_release_age_hours\": 72",
            "\"minimum_release_age_hours\": 24"
        )
        assertFalse(runCatching { UpdateSecurityPolicy.parseRemotePolicy(shortQuarantine) }.isSuccess)
        assertFalse(runCatching {
            UpdateSecurityPolicy.parseRemotePolicy("""{"schema_version":1,"updates_enabled":true}""")
        }.isSuccess)
    }

    @Test
    fun approvalMetadataMustBeExplicitAndWellFormed() {
        val approval = UpdateSecurityPolicy.parseApprovalMetadata(reviewedRelease)
        assertTrue(approval.securityApproved)
        assertEquals(10, approval.rolloutPercent)
        assertEquals("162.0.20261218144139", approval.geckoViewVersion)
        assertFalse(approval.engineRollback)

        assertFalse(runCatching {
            UpdateSecurityPolicy.parseApprovalMetadata("BOTOVA_SECURITY_REVIEW: APPROVED")
        }.isSuccess)
        val unapproved = reviewedRelease.replace("APPROVED", "PENDING")
        assertFalse(UpdateSecurityPolicy.parseApprovalMetadata(unapproved).securityApproved)
    }

    @Test
    fun releaseRequiresQuarantineApprovalNoRevocationAndCohortEligibility() {
        val policy = UpdateSecurityPolicy.parseRemotePolicy(validPolicy)
        val approval = UpdateSecurityPolicy.parseApprovalMetadata(reviewedRelease)
        val published = Instant.parse("2026-12-27T00:00:00Z").toEpochMilli()
        val now = Instant.parse("2026-12-31T00:00:00Z").toEpochMilli()

        assertTrue(
            UpdateSecurityPolicy.isReleaseAllowed(
                policy, "botova-7-gecko-test", published, approval, now, "stable-cohort"
            )
        )
        assertFalse(
            UpdateSecurityPolicy.isReleaseAllowed(
                policy, "botova-7-gecko-test", now, approval, now, "stable-cohort"
            )
        )
        assertFalse(
            UpdateSecurityPolicy.isReleaseAllowed(
                policy.copy(updatesEnabled = false), "botova-7-gecko-test",
                published, approval, now, "stable-cohort"
            )
        )
        assertFalse(
            UpdateSecurityPolicy.isReleaseAllowed(
                policy.copy(blockedTags = setOf("botova-7-gecko-test")),
                "botova-7-gecko-test", published, approval, now, "stable-cohort"
            )
        )
        assertFalse(
            UpdateSecurityPolicy.isReleaseAllowed(
                policy.copy(blockedGeckoVersions = setOf(approval.geckoViewVersion)),
                "botova-7-gecko-test", published, approval, now, "stable-cohort"
            )
        )
        assertFalse(
            UpdateSecurityPolicy.isReleaseAllowed(
                policy.copy(maximumRolloutPercent = 10),
                "botova-7-gecko-test", published,
                approval.copy(rolloutPercent = 50), now, "stable-cohort"
            )
        )
    }

    @Test
    fun cohortAssignmentIsStableAndRejectsInvalidInputs() {
        val first = UpdateSecurityPolicy.isInRollout("install-123", 10)
        assertEquals(first, UpdateSecurityPolicy.isInRollout("install-123", 10))
        assertTrue(UpdateSecurityPolicy.isInRollout("install-123", 100))
        assertFalse(UpdateSecurityPolicy.isInRollout("", 100))
        assertFalse(UpdateSecurityPolicy.isInRollout("install-123", 5))
    }

    @Test
    fun rollbackRequiresAnExplicitReleaseMarker() {
        val rollbackNotes = reviewedRelease + "\nBOTOVA_ENGINE_ROLLBACK: APPROVED"
        val approval = UpdateSecurityPolicy.parseApprovalMetadata(rollbackNotes)
        assertTrue(approval.engineRollback)
        assertFalse(UpdateSecurityPolicy.parseApprovalMetadata(reviewedRelease).engineRollback)
    }

    @Test
    fun sha256MetadataMustBeExactly64HexCharacters() {
        val digest = "a".repeat(64)
        assertEquals(digest, UpdateSecurityPolicy.normalizeSha256("sha256:$digest"))
        assertNull(UpdateSecurityPolicy.normalizeSha256("sha256:abc"))
        assertNull(UpdateSecurityPolicy.normalizeSha256("https://example.com/hash"))
    }

    @Test
    fun geckoViewVersionComparisonUsesEngineVersionNotAppMarketingVersion() {
        assertTrue(UpdateVersionPolicy.isNewerGeckoViewVersion("163.0.1", "162.0.999"))
        assertFalse(UpdateVersionPolicy.isNewerGeckoViewVersion("161.0.9", "162.0.1"))
        assertFalse(UpdateVersionPolicy.isNewerGeckoViewVersion("invalid", "162.0.1"))
        assertFalse(UpdateVersionPolicy.isNewerGeckoViewVersion("162.0.1", "162.0.1"))
    }

    @Test
    fun localMidnightTracksDstShortAndLongDays() {
        val newYork = ZoneId.of("America/New_York")
        val springStart = Instant.parse("2026-03-08T05:00:00Z").toEpochMilli()
        val springNext = UpdateSchedulePolicy.nextLocalMidnightEpochMs(springStart, newYork)
        assertEquals(23L * 60L * 60L * 1000L, springNext - springStart)

        val autumnStart = Instant.parse("2026-11-01T04:00:00Z").toEpochMilli()
        val autumnNext = UpdateSchedulePolicy.nextLocalMidnightEpochMs(autumnStart, newYork)
        assertEquals(25L * 60L * 60L * 1000L, autumnNext - autumnStart)
    }
}
