package com.botova.browser

import org.json.JSONObject
import java.io.File
import java.io.FileInputStream
import java.security.MessageDigest

/**
 * Emergency controls for Botova app releases. GeckoView version selection is handled
 * separately by the Mozilla Maven scheduled workflow, not by the app's GitHub updater.
 */
data class RemoteUpdatePolicy(
    val updatesEnabled: Boolean,
    val blockedTags: Set<String>
)

object UpdateSecurityPolicy {
    const val POLICY_URL =
        "https://raw.githubusercontent.com/busyshubham24-boop/Botova-android/main/update-policy.json"

    fun parseRemotePolicy(raw: String): RemoteUpdatePolicy {
        require(raw.length in 2..32_768) { "Update policy is missing or oversized" }
        val json = JSONObject(raw)
        require(json.optInt("schema_version", -1) == 1) { "Unsupported update policy schema" }
        require(json.has("updates_enabled") && json.has("blocked_tags")) {
            "Incomplete update policy"
        }

        val blocked = json.optJSONArray("blocked_tags")
            ?: throw IllegalArgumentException("Invalid blocked tag list")
        val blockedTags = buildSet {
            for (i in 0 until blocked.length()) {
                val tag = blocked.optString(i).trim()
                require(tag.isNotBlank() && tag.length <= 128) { "Invalid blocked tag" }
                add(tag)
            }
        }
        return RemoteUpdatePolicy(
            updatesEnabled = json.getBoolean("updates_enabled"),
            blockedTags = blockedTags
        )
    }

    fun isReleaseAllowed(policy: RemoteUpdatePolicy, tagName: String): Boolean =
        policy.updatesEnabled && tagName.isNotBlank() && tagName !in policy.blockedTags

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
