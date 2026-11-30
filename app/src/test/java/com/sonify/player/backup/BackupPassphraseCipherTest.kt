package com.sonify.player.backup

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class BackupPassphraseCipherTest {

    @Test
    fun `encrypt and decrypt round-trip preserves unicode json`() {
        val plain = """{"schemaVersion":1,"deviceModel":"3917JR","note":"黑胶无损测试 🎵"}"""
        val env = BackupPassphraseCipher.encrypt(plain, "MyStrongPass#2026")
        assertTrue(BackupPassphraseCipher.isEncryptedEnvelope(env))
        assertFalse(env.contains("黑胶无损测试"))

        val decrypted = BackupPassphraseCipher.decrypt(env, "MyStrongPass#2026")
        assertEquals(plain, decrypted)
    }

    @Test
    fun `random salt and iv produce distinct ciphertexts for identical plaintext`() {
        val plain = """{"schemaVersion":1}"""
        val c1 = BackupPassphraseCipher.encrypt(plain, "same-pass")
        val c2 = BackupPassphraseCipher.encrypt(plain, "same-pass")
        assertNotEquals(c1, c2)
        assertEquals(plain, BackupPassphraseCipher.decrypt(c1, "same-pass"))
        assertEquals(plain, BackupPassphraseCipher.decrypt(c2, "same-pass"))
    }

    @Test(expected = InvalidPassphraseException::class)
    fun `wrong passphrase throws InvalidPassphraseException`() {
        val env = BackupPassphraseCipher.encrypt("""{"ok":true}""", "correct-pass")
        BackupPassphraseCipher.decrypt(env, "wrong-pass")
    }

    @Test(expected = InvalidPassphraseException::class)
    fun `tampered ciphertext fails gcm authentication`() {
        val env = BackupPassphraseCipher.encrypt("""{"ok":true}""", "pass123")
        val tampered = env.replaceFirst("\"ct\":\"", "\"ct\":\"AA")
        BackupPassphraseCipher.decrypt(tampered, "pass123")
    }
}
