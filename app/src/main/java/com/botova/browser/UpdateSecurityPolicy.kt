package com.botova.browser

import org.json.JSONObject
import java.io.File
import java.io.FileInputStream
import java.security.MessageDigest
import java.time.Instant

data class RemoteUpdatePolicy(
    val updatesEnabled: Boolean,
    val blockedTags: Set<String>,
    val blockedGeckoVersions: Set<String>,
    val minimumReleaseAgeHours: Long,
    val minimumReviewAgeHours: Long,
    val maximumRolloutPercent: Int
)

data class ReleaseApprovalMetadata(
    val securityApproved: Boolean,
    val rolloutPercent: Int,
    val reviewedAtMs: Long,
    val geckoViewVersion: String,
    val engineRollback: Boolean = false
)

/**
 * Client-side release gate. It verifies explicit release approval evidence and a remotely
 * controlled emergency policy, but does not claim to prove that GeckoView has no zero-days.
 */
object UpdateSecurityPolicy {
    const val POLICY_URL =
        "https://raw.githubusercontent.com/busyshubham24-boop/Botova-android/main/update-policy.json"
    const val MINIMUM_QUARANTINE_HOURS = 72L

    fun parseRemotePolicy(raw: String): RemoteUpdatePolicy {
        require(raw.length in 2..32_768) { "Update policy is missing or oversized" }
        val json = JSONObject(raw)
        require(json.optInt("schema_version", -1) == 1) { "Unsupported update policy schema" }
        require(json.has("updates_enabled") && json.has("blocked_tags") && json.has("blocked_gecko_versions") &&
            json.has("minimum_release_age_hours") && json.has("minimum_review_age_hours") &&
            json.has("maximum_rollout_percent")) { "Incomplete update policy" }

        val blocked = json.optJSONArray("blocked_tags")
            ?: throw IllegalArgumentException("Invalid blocked tag list")
        val blockedTags = buildSet {
            for (i in 0 until blocked.length()) {
                val tag = blocked.optString(i).trim()
                require(tag.isNotBlank() && tag.length <= 128) { "Invalid blocked tag" }
                add(tag)
            }
        }
        val blockedGecko = json.optJSONArray("blocked_gecko_versions")
            ?: throw IllegalArgumentException("Invalid blocked GeckoView version list")
        val blockedGeckoVersions = buildSet {
            for (i in 0 until blockedGecko.length()) {
                val version = blockedGecko.optString(i).trim()
                require(version.matches(Regex("\\d+(?:\\.\\d+)+"))) {
                    "Invalid blocked GeckoView version"
                }
                add(version)
            }
        }
        val releaseAge = json.optLong("minimum_release_age_hours", -1L)
        val reviewAge = json.optLong("minimum_review_age_hours", -1L)
        val rollout = json.optInt("maximum_rollout_percent", -1)
        require(releaseAge >= MINIMUM_QUARANTINE_HOURS && reviewAge >= MINIMUM_QUARANTINE_HOURS) {
            "Quarantine periods may not be reduced below 72 hours"
        }
        require(rollout in setOf(10, 50, 100)) { "Invalid rollout ceiling" }

        return RemoteUpdatePolicy(
            updatesEnabled = json.getBoolean("updates_enabled"),
            blockedTags = blockedTags,
            blockedGeckoVersions = blockedGeckoVersions,
            minimumReleaseAgeHours = releaseAge,
            minimumReviewAgeHours = reviewAge,
            maximumRolloutPercent = rollout
        )
    }

    fun parseApprovalMetadata(body: String): ReleaseApprovalMetadata {
        require(body.length <= 100_000) { "Release notes are oversized" }
        fun marker(name: String): String? {
            val regex = Regex("(?m)^\\s*${Regex.escape(name)}:\\s*([^\\r\\n]+)\\s*$")
            return regex.find(body)?.groupValues?.getOrNull(1)?.trim()
        }

        val approved = marker("BOTOVA_SECURITY_REVIEW") == "APPROVED"
        val rollout = marker("BOTOVA_ROLLOUT_PERCENT")?.toIntOrNull() ?: -1
        require(rollout in setOf(10, 50, 100)) { "Missing or invalid staged rollout marker" }
        val reviewedAt = marker("BOTOVA_REVIEWED_AT")
            ?.let { runCatching { Instant.parse(it).toEpochMilli() }.getOrNull() } ?: 0L
        val geckoVersion = marker("BOTOVA_GECKOVIEW_VERSION").orEmpty()
        require(reviewedAt > 0L && geckoVersion.matches(Regex("\\d+(?:\\.\\d+)+"))) {
            "Missing or invalid GeckoView version metadata"
        }
        val rollback = marker("BOTOVA_ENGINE_ROLLBACK") == "APPROVED"
        return ReleaseApprovalMetadata(approved, rollout, reviewedAt, geckoVersion, rollback)
    }

    fun isReleaseAllowed(
        policy: RemoteUpdatePolicy,
        tagName: String,
        publishedAtMs: Long,
        approval: ReleaseApprovalMetadata,
        nowMs: Long,
        installationCohortId: String
    ): Boolean {
        if (!policy.updatesEnabled || tagName.isBlank() || tagName in policy.blockedTags ||
            approval.geckoViewVersion in policy.blockedGeckoVersions) return false
        if (!approval.securityApproved) return false
        if (approval.rolloutPercent > policy.maximumRolloutPercent) return false
        if (publishedAtMs <= 0L || approval.reviewedAtMs <= 0L) return false
        if (publishedAtMs > nowMs || approval.reviewedAtMs > nowMs) return false

        val minimumReleaseAge = policy.minimumReleaseAgeHours * 60L * 60L * 1000L
        val minimumReviewAge = policy.minimumReviewAgeHours * 60L * 60L * 1000L
        if (nowMs - publishedAtMs < minimumReleaseAge) return false
        if (nowMs - approval.reviewedAtMs < minimumReviewAge) return false
        return isInRollout(installationCohortId, approval.rolloutPercent)
    }

    fun isInRollout(installationCohortId: String, rolloutPercent: Int): Boolean {
        if (installationCohortId.isBlank() || rolloutPercent !in setOf(10, 50, 100)) return false
        val digest = MessageDigest.getInstance("SHA-256")
            .digest(installationCohortId.toByteArray(Charsets.UTF_8))
        val bucket = (((digest[0].toInt() and 0xff) shl 8) or (digest[1].toInt() and 0xff)) % 100
        return bucket < rolloutPercent
    }

    fun normalizeSha256(raw: String?): String? {
        val value = raw?.trim()?.lowercase().orEmpty()
        val match = Regex("^sha256:([0-9a-f]{64})$").matchEntire(value) ?: return null
        return match.groupValues[1]
    }

    fun sha256Bytes(bytes: ByteArray): String =
        MessageDigest.getInstance("SHA-256").digest(bytes).joinToString("") { "%02x".format(it) }

    fun sha256(file: File): String {
        val digest = MessageDigest.getInstance("SHA-256")
        FileInputStream(file).use { input ->
            val buffer = ByteArray(64 * 1024)
            while (true) {
                val count = input.read(buffer)
                if (count < 0) break
                if (count > 0) digest.update(buffer, 0, count)
            }
        }
        return digest.digest().joinToString("") { "%02x".format(it) }
    }
}
