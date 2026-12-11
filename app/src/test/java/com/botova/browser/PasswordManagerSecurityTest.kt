package com.botova.browser

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.ByteArrayInputStream
import java.io.File
import java.security.SecureRandom
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

class PasswordManagerSecurityTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    private class InMemoryAesGcmCrypto(
        var secretKey: SecretKey = generateKey(),
        var forceDecryptFailure: Boolean = false
    ) : VaultCrypto {
        companion object {
            fun generateKey(): SecretKey =
                KeyGenerator.getInstance("AES").apply { init(256) }.generateKey()
        }

        override fun encrypt(plainBytes: ByteArray): ByteArray {
            val cipher = Cipher.getInstance("AES/GCM/NoPadding")
            val iv = ByteArray(12).also { SecureRandom().nextBytes(it) }
            cipher.init(Cipher.ENCRYPT_MODE, secretKey, GCMParameterSpec(128, iv))
            val enc = cipher.doFinal(plainBytes)
            val out = ByteArray(1 + iv.size + enc.size)
            out[0] = 1
            System.arraycopy(iv, 0, out, 1, iv.size)
            System.arraycopy(enc, 0, out, 1 + iv.size, enc.size)
            return out
        }

        override fun decrypt(payload: ByteArray): ByteArray {
            if (forceDecryptFailure) throw SecurityException("Key invalidated")
            val iv = payload.copyOfRange(1, 13)
            val enc = payload.copyOfRange(13, payload.size)
            val cipher = Cipher.getInstance("AES/GCM/NoPadding")
            cipher.init(Cipher.DECRYPT_MODE, secretKey, GCMParameterSpec(128, iv))
            return cipher.doFinal(enc)
        }
    }

    @Test
    fun lockedVaultBlocksAllReadsAndWritesInDataLayer() {
        val dir = tempFolder.newFolder("vault_lock_test")
        val crypto = InMemoryAesGcmCrypto()
        val pm = PasswordManager(dir, crypto)

        val saved = pm.addOrUpdate("GitHub", "https://github.com", "alice", "s3cr3t-pass")
        assertEquals(1, pm.count())

        assertFalse("Short passphrase under 8 chars must be rejected", pm.setMasterKey("1234"))
        assertTrue("8+ char passphrase must be accepted", pm.setMasterKey("botova-strong-key"))
        pm.lockVault()

        assertFalse(pm.isAccessAllowed())
        assertEquals(0, pm.count())
        assertTrue(pm.getAll().isEmpty())
        assertTrue(pm.search("github").isEmpty())
        assertFalse(pm.delete(saved.id))
        assertFalse(pm.clearAll())

        try {
            pm.addOrUpdate("Example", "https://example.com", "bob", "pass1234")
            fail("addOrUpdate must throw while vault is locked")
        } catch (_: IllegalStateException) {
            // Expected
        }

        try {
            val csv = "name,url,username,password\nSite,https://site.test,u,p\n"
            pm.importCsv(ByteArrayInputStream(csv.toByteArray()))
            fail("importCsv must throw while vault is locked")
        } catch (_: IllegalStateException) {
            // Expected
        }

        assertFalse(pm.unlockVault("wrong-key"))
        assertTrue(pm.unlockVault("botova-strong-key"))
        assertEquals(1, pm.count())
        assertEquals("alice", pm.getAll().first().username)
    }

    @Test
    fun corruptedVaultIsPreservedAndNeverSilentlyOverwritten() {
        val dir = tempFolder.newFolder("vault_corrupt_test")
        val crypto = InMemoryAesGcmCrypto()
        val pm = PasswordManager(dir, crypto)

        pm.addOrUpdate("Bank", "https://bank.example", "user1", "pw1")
        val vaultFile = File(dir, "botova_passwords.enc")
        val originalBytes = vaultFile.readBytes()
        assertTrue(originalBytes.isNotEmpty())

        // Simulate keystore invalidation on a fresh PasswordManager instance
        crypto.forceDecryptFailure = true
        val pmAfterKeyLoss = PasswordManager(dir, crypto)
        assertTrue(pmAfterKeyLoss.getAll().isEmpty())
        assertEquals(VaultHealth.CORRUPTED_OR_KEY_INVALIDATED, pmAfterKeyLoss.vaultHealth)
        assertTrue("Backup file must be created on decrypt failure", File(dir, "botova_passwords.enc.bak").exists())

        // Attempting to write must fail instead of overwriting the encrypted file
        try {
            pmAfterKeyLoss.addOrUpdate("NewSite", "https://new.example", "u2", "p2")
            fail("Writing over an unreadable vault must throw")
        } catch (_: IllegalStateException) {
            // Expected
        }
        assertTrue("Original encrypted vault bytes must remain intact", vaultFile.readBytes().contentEquals(originalBytes))

        // Explicit user recovery resets health while keeping the backup
        crypto.forceDecryptFailure = false
        pmAfterKeyLoss.resetCorruptedVault()
        assertEquals(VaultHealth.HEALTHY, pmAfterKeyLoss.vaultHealth)
        assertTrue(File(dir, "botova_passwords.enc.bak").exists())
        pmAfterKeyLoss.addOrUpdate("Recovered", "https://recovered.example", "u3", "p3")
        assertEquals(1, pmAfterKeyLoss.count())
    }
}
