package com.botova.browser

import android.content.Context
import android.net.Uri
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import org.json.JSONArray
import org.json.JSONObject
import java.io.BufferedReader
import java.io.File
import java.io.InputStream
import java.io.InputStreamReader
import java.security.KeyStore
import java.security.MessageDigest
import java.security.SecureRandom
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.PBEKeySpec

import java.util.UUID
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

data class SavedCredential(
    val id: String,
    val siteName: String,
    val url: String,
    val username: String,
    val password: String,
    val createdAt: Long = System.currentTimeMillis(),
    val updatedAt: Long = System.currentTimeMillis()
) {
    val host: String
        get() = try {
            val raw = if (url.contains("://")) url else "https://$url"
            (Uri.parse(raw).host ?: "").removePrefix("www.").lowercase()
        } catch (_: Exception) {
            url.lowercase()
        }
}

data class CsvImportResult(
    val imported: Int,
    val updated: Int,
    val skipped: Int
)

/**
 * Hardware-backed encrypted local password vault using Android Keystore (AES-256-GCM).
 * Zero external dependencies, zero cloud sync, atomic encrypted storage in filesDir/botova_passwords.enc.
 * Supports RFC-4180 CSV import from Chrome, Firefox, Edge, Brave, Safari, and Bitwarden exports.
 */
class PasswordManager(private val appContext: Context) {

    companion object {
        private const val KEYSTORE_PROVIDER = "AndroidKeyStore"
        private const val KEY_ALIAS = "botova_password_vault_v1"
        private const val TRANSFORMATION = "AES/GCM/NoPadding"
        private const val GCM_TAG_BITS = 128
        private const val IV_LENGTH = 12
        private const val FORMAT_VERSION: Byte = 1
        private const val VAULT_FILENAME = "botova_passwords.enc"
    }

    private val vaultFile: File
        get() = File(appContext.filesDir, VAULT_FILENAME)

    private var cache: MutableList<SavedCredential>? = null

    private fun getOrCreateKey(): SecretKey {
        val ks = KeyStore.getInstance(KEYSTORE_PROVIDER).apply { load(null) }
        val existing = ks.getEntry(KEY_ALIAS, null) as? KeyStore.SecretKeyEntry
        if (existing != null) return existing.secretKey

        val kg = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, KEYSTORE_PROVIDER)
        val spec = KeyGenParameterSpec.Builder(
            KEY_ALIAS,
            KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT
        )
            .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
            .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
            .setKeySize(256)
            .setRandomizedEncryptionRequired(true)
            .build()
        kg.init(spec)
        return kg.generateKey()
    }

    @Synchronized
    private fun loadUnlocked(): MutableList<SavedCredential> {
        cache?.let { return it }
        val list = mutableListOf<SavedCredential>()
        val f = vaultFile
        if (!f.exists() || f.length() <= 1 + IV_LENGTH) {
            cache = list
            return list
        }
        try {
            val raw = f.readBytes()
            if (raw.size > 1 + IV_LENGTH && raw[0] == FORMAT_VERSION) {
                val iv = raw.copyOfRange(1, 1 + IV_LENGTH)
                val cipherBytes = raw.copyOfRange(1 + IV_LENGTH, raw.size)
                val cipher = Cipher.getInstance(TRANSFORMATION)
                cipher.init(Cipher.DECRYPT_MODE, getOrCreateKey(), GCMParameterSpec(GCM_TAG_BITS, iv))
                val plain = String(cipher.doFinal(cipherBytes), Charsets.UTF_8)
                val arr = JSONArray(plain)
                for (i in 0 until arr.length()) {
                    val o = arr.optJSONObject(i) ?: continue
                    val id = o.optString("id", UUID.randomUUID().toString())
                    val url = o.optString("url", "")
                    val user = o.optString("username", "")
                    val pass = o.optString("password", "")
                    if (url.isBlank() && user.isBlank() && pass.isBlank()) continue
                    val name = o.optString("siteName", "").ifBlank { deriveSiteName(url) }
                    list.add(
                        SavedCredential(
                            id = id,
                            siteName = name,
                            url = url,
                            username = user,
                            password = pass,
                            createdAt = o.optLong("createdAt", System.currentTimeMillis()),
                            updatedAt = o.optLong("updatedAt", System.currentTimeMillis())
                        )
                    )
                }
            }
        } catch (_: Exception) {
            // Corrupt or key-invalidated vault starts clean without crashing
        }
        cache = list
        return list
    }

    @Synchronized
    private fun persistLocked(list: List<SavedCredential>) {
        val arr = JSONArray()
        list.forEach { c ->
            arr.put(
                JSONObject()
                    .put("id", c.id)
                    .put("siteName", c.siteName)
                    .put("url", c.url)
                    .put("username", c.username)
                    .put("password", c.password)
                    .put("createdAt", c.createdAt)
                    .put("updatedAt", c.updatedAt)
            )
        }
        val plainBytes = arr.toString().toByteArray(Charsets.UTF_8)
        val cipher = Cipher.getInstance(TRANSFORMATION)
        cipher.init(Cipher.ENCRYPT_MODE, getOrCreateKey())
        val iv = cipher.iv
        val encrypted = cipher.doFinal(plainBytes)

        val out = ByteArray(1 + iv.size + encrypted.size)
        out[0] = FORMAT_VERSION
        System.arraycopy(iv, 0, out, 1, iv.size)
        System.arraycopy(encrypted, 0, out, 1 + iv.size, encrypted.size)

        val tmp = File(appContext.filesDir, "$VAULT_FILENAME.tmp")
        tmp.writeBytes(out)
        if (!tmp.renameTo(vaultFile)) {
            vaultFile.writeBytes(out)
            tmp.delete()
        }
    }

    @Synchronized
    fun getAll(): List<SavedCredential> {
        return loadUnlocked().sortedBy { it.siteName.lowercase() }
    }

    @Synchronized
    fun count(): Int = loadUnlocked().size

    @Synchronized
    fun search(query: String): List<SavedCredential> {
        val q = query.trim().lowercase()
        val all = getAll()
        if (q.isEmpty()) return all
        return all.filter {
            it.siteName.lowercase().contains(q) ||
                it.url.lowercase().contains(q) ||
                it.username.lowercase().contains(q)
        }
    }

    @Synchronized
    fun addOrUpdate(siteName: String, url: String, username: String, password: String, existingId: String? = null): SavedCredential {
        val list = loadUnlocked()
        val cleanUrl = url.trim().let {
            if (it.isNotEmpty() && !it.contains("://") && it.contains(".")) "https://$it" else it
        }
        val cleanName = siteName.trim().ifBlank { deriveSiteName(cleanUrl) }
        val cleanUser = username.trim()
        val now = System.currentTimeMillis()

        val matchIdx = when {
            existingId != null -> list.indexOfFirst { it.id == existingId }
            else -> list.indexOfFirst {
                it.host.isNotEmpty() && it.host == normalizeHost(cleanUrl) && it.username.equals(cleanUser, ignoreCase = true)
            }
        }

        val item = if (matchIdx >= 0) {
            val prev = list[matchIdx]
            prev.copy(
                siteName = cleanName,
                url = cleanUrl,
                username = cleanUser,
                password = password,
                updatedAt = now
            ).also { list[matchIdx] = it }
        } else {
            SavedCredential(
                id = UUID.randomUUID().toString(),
                siteName = cleanName,
                url = cleanUrl,
                username = cleanUser,
                password = password,
                createdAt = now,
                updatedAt = now
            ).also { list.add(it) }
        }
        persistLocked(list)
        return item
    }

    @Synchronized
    fun delete(id: String) {
        val list = loadUnlocked()
        if (list.removeAll { it.id == id }) {
            persistLocked(list)
        }
    }

    @Synchronized
    fun clearAll() {
        val list = loadUnlocked()
        list.clear()
        persistLocked(list)
    }

    /**
     * Imports passwords from a standard browser CSV export (Chrome, Firefox, Edge, Brave, Bitwarden, Safari).
     * Encrypts and persists immediately into the Android Keystore AES-256-GCM vault.
     */
    @Synchronized
    fun importCsv(inputStream: InputStream): CsvImportResult {
        val content = BufferedReader(InputStreamReader(inputStream, Charsets.UTF_8)).use { it.readText() }
        val cleanContent = content.removePrefix("\uFEFF")
        val rows = parseCsv(cleanContent)
        if (rows.isEmpty()) return CsvImportResult(0, 0, 0)

        val header = rows.first().map { it.trim().lowercase() }
        val hasHeader = header.any {
            it in setOf("url", "origin", "login_uri", "website", "username", "login_username", "password", "login_password")
        }

        val nameIdx = findCol(header, listOf("name", "title", "site", "service"))
        val urlIdx = findCol(header, listOf("url", "origin", "login_uri", "website", "hostname", "domain"))
        val userIdx = findCol(header, listOf("username", "login_username", "user", "email", "login"))
        val passIdx = findCol(header, listOf("password", "login_password", "pass", "secret"))

        // Fallback positional indices if CSV has no recognized header (Chrome default: name,url,username,password)
        val effNameIdx = if (hasHeader) nameIdx else 0
        val effUrlIdx = if (hasHeader) urlIdx else 1
        val effUserIdx = if (hasHeader) userIdx else 2
        val effPassIdx = if (hasHeader) passIdx else 3

        val dataRows = if (hasHeader) rows.drop(1) else rows
        val list = loadUnlocked()
        var imported = 0
        var updated = 0
        var skipped = 0
        val now = System.currentTimeMillis()

        for (r in dataRows) {
            if (r.all { it.isBlank() }) continue
            val rawUrl = r.getOrNull(effUrlIdx)?.trim() ?: ""
            val rawUser = r.getOrNull(effUserIdx)?.trim() ?: ""
            val rawPass = r.getOrNull(effPassIdx) ?: ""
            val rawName = r.getOrNull(effNameIdx)?.trim() ?: ""

            if (rawPass.isBlank() && rawUser.isBlank()) {
                skipped++
                continue
            }
            val cleanUrl = if (rawUrl.isNotEmpty() && !rawUrl.contains("://") && rawUrl.contains(".")) {
                "https://$rawUrl"
            } else rawUrl
            val siteName = rawName.ifBlank { deriveSiteName(cleanUrl) }
            val host = normalizeHost(cleanUrl)

            val existingIdx = list.indexOfFirst {
                (host.isNotEmpty() && it.host == host && it.username.equals(rawUser, ignoreCase = true)) ||
                    (it.url.equals(cleanUrl, ignoreCase = true) && it.username.equals(rawUser, ignoreCase = true))
            }
            if (existingIdx >= 0) {
                val prev = list[existingIdx]
                list[existingIdx] = prev.copy(
                    siteName = siteName.ifBlank { prev.siteName },
                    url = cleanUrl.ifBlank { prev.url },
                    password = rawPass,
                    updatedAt = now
                )
                updated++
            } else {
                list.add(
                    SavedCredential(
                        id = UUID.randomUUID().toString(),
                        siteName = siteName,
                        url = cleanUrl,
                        username = rawUser,
                        password = rawPass,
                        createdAt = now,
                        updatedAt = now
                    )
                )
                imported++
            }
        }

        if (imported > 0 || updated > 0) {
            persistLocked(list)
        }
        return CsvImportResult(imported, updated, skipped)
    }

    private fun findCol(headers: List<String>, candidates: List<String>): Int {
        for (c in candidates) {
            val exact = headers.indexOf(c)
            if (exact >= 0) return exact
        }
        for (c in candidates) {
            val partial = headers.indexOfFirst { it.contains(c) }
            if (partial >= 0) return partial
        }
        return -1
    }

    private fun normalizeHost(url: String): String {
        return try {
            val raw = if (url.contains("://")) url else "https://$url"
            (Uri.parse(raw).host ?: "").removePrefix("www.").lowercase()
        } catch (_: Exception) {
            url.lowercase()
        }
    }

    private fun deriveSiteName(url: String): String {
        val h = normalizeHost(url)
        if (h.isBlank()) return "Saved login"
        val base = h.substringBefore(".")
        return base.replaceFirstChar { it.uppercase() }
    }

    /** Full RFC-4180 CSV parser supporting quoted commas, escaped double quotes, and CRLF/LF newlines */
    private fun parseCsv(text: String): List<List<String>> {
        val rows = mutableListOf<List<String>>()
        var row = mutableListOf<String>()
        val field = StringBuilder()
        var inQuotes = false
        var i = 0
        val n = text.length

        while (i < n) {
            val ch = text[i]
            if (inQuotes) {
                if (ch == '"') {
                    if (i + 1 < n && text[i + 1] == '"') {
                        field.append('"')
                        i += 2
                        continue
                    } else {
                        inQuotes = false
                    }
                } else {
                    field.append(ch)
                }
            } else {
                when (ch) {
                    '"' -> inQuotes = true
                    ',' -> {
                        row.add(field.toString())
                        field.setLength(0)
                    }
                    '\r' -> {
                        if (i + 1 < n && text[i + 1] == '\n') i++
                        row.add(field.toString())
                        field.setLength(0)
                        rows.add(row)
                        row = mutableListOf()
                    }
                    '\n' -> {
                        row.add(field.toString())
                        field.setLength(0)
                        rows.add(row)
                        row = mutableListOf()
                    }
                    else -> field.append(ch)
                }
            }
            i++
        }
        if (field.isNotEmpty() || row.isNotEmpty()) {
            row.add(field.toString())
            rows.add(row)
        }
        return rows
    }

    // ==================== MASTER KEY LOCK (PBKDF2-HMAC-SHA256 + KEYSTORE AES-GCM) ====================
    private val masterKeyFile: File
        get() = File(appContext.filesDir, "botova_mk.enc")

    @Volatile
    var isVaultUnlocked: Boolean = false
        private set

    fun hasMasterKey(): Boolean = masterKeyFile.exists() && masterKeyFile.length() > 1 + IV_LENGTH

    fun lockVault() {
        isVaultUnlocked = false
    }

    fun isAccessAllowed(): Boolean = !hasMasterKey() || isVaultUnlocked

    @Synchronized
    fun setMasterKey(passphrase: String): Boolean {
        val clean = passphrase.trim()
        if (clean.length < 4) return false
        val salt = ByteArray(16).also { SecureRandom().nextBytes(it) }
        val hash = derivePbkdf2(clean, salt)
        val payload = JSONObject()
            .put("salt", android.util.Base64.encodeToString(salt, android.util.Base64.NO_WRAP))
            .put("hash", android.util.Base64.encodeToString(hash, android.util.Base64.NO_WRAP))
            .toString()
            .toByteArray(Charsets.UTF_8)

        val cipher = Cipher.getInstance(TRANSFORMATION)
        cipher.init(Cipher.ENCRYPT_MODE, getOrCreateKey())
        val iv = cipher.iv
        val enc = cipher.doFinal(payload)
        val out = ByteArray(1 + iv.size + enc.size)
        out[0] = FORMAT_VERSION
        System.arraycopy(iv, 0, out, 1, iv.size)
        System.arraycopy(enc, 0, out, 1 + iv.size, enc.size)

        val tmp = File(appContext.filesDir, "botova_mk.enc.tmp")
        tmp.writeBytes(out)
        if (!tmp.renameTo(masterKeyFile)) {
            masterKeyFile.writeBytes(out)
            tmp.delete()
        }
        isVaultUnlocked = true
        return true
    }

    @Synchronized
    fun verifyMasterKey(passphrase: String): Boolean {
        val f = masterKeyFile
        if (!f.exists() || f.length() <= 1 + IV_LENGTH) return true
        return try {
            val raw = f.readBytes()
            if (raw[0] != FORMAT_VERSION) return false
            val iv = raw.copyOfRange(1, 1 + IV_LENGTH)
            val enc = raw.copyOfRange(1 + IV_LENGTH, raw.size)
            val cipher = Cipher.getInstance(TRANSFORMATION)
            cipher.init(Cipher.DECRYPT_MODE, getOrCreateKey(), GCMParameterSpec(GCM_TAG_BITS, iv))
            val obj = JSONObject(String(cipher.doFinal(enc), Charsets.UTF_8))
            val salt = android.util.Base64.decode(obj.getString("salt"), android.util.Base64.NO_WRAP)
            val expected = android.util.Base64.decode(obj.getString("hash"), android.util.Base64.NO_WRAP)
            val actual = derivePbkdf2(passphrase.trim(), salt)
            MessageDigest.isEqual(expected, actual)
        } catch (_: Exception) {
            false
        }
    }

    fun unlockVault(passphrase: String): Boolean {
        val ok = verifyMasterKey(passphrase)
        if (ok) isVaultUnlocked = true
        return ok
    }

    @Synchronized
    fun removeMasterKey(currentPassphrase: String): Boolean {
        if (!verifyMasterKey(currentPassphrase)) return false
        masterKeyFile.delete()
        isVaultUnlocked = true
        return true
    }

    private fun derivePbkdf2(passphrase: String, salt: ByteArray): ByteArray {
        val spec = PBEKeySpec(passphrase.toCharArray(), salt, 100_000, 256)
        return try {
            SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256").generateSecret(spec).encoded
        } finally {
            spec.clearPassword()
        }
    }
}
