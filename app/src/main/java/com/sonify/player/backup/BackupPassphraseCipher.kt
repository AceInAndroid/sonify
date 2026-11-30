package com.sonify.player.backup

import org.json.JSONObject
import java.security.SecureRandom
import java.util.Base64
import javax.crypto.AEADBadTagException
import javax.crypto.Cipher
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.PBEKeySpec
import javax.crypto.spec.SecretKeySpec

class InvalidPassphraseException(message: String, cause: Throwable? = null) : Exception(message, cause)

/**
 * 跨设备端到端备份加密器（纯 javax.crypto / java.util.Base64，零 Android 依赖，可直接在 JVM 单元测试）：
 * - KDF：PBKDF2WithHmacSHA256（100,000 次迭代，16 字节随机 Salt，输出 256-bit AES 密钥）；
 * - AEAD：AES/GCM/NoPadding（12 字节随机 IV，128-bit 认证标签）；
 * - 封装格式：紧凑 JSON `{"format":"sonify-backup-enc","v":1,"kdf":"PBKDF2WithHmacSHA256","iter":100000,"salt":"...","iv":"...","ct":"..."}`。
 */
object BackupPassphraseCipher {

    const val ENVELOPE_FORMAT = "sonify-backup-enc"
    private const val ENVELOPE_VERSION = 1
    private const val KDF_ALGO = "PBKDF2WithHmacSHA256"
    private const val KDF_ITERATIONS = 100_000
    private const val KEY_BITS = 256
    private const val SALT_BYTES = 16
    private const val IV_BYTES = 12
    private const val GCM_TAG_BITS = 128

    private val secureRandom = SecureRandom()

    fun isEncryptedEnvelope(rawText: String): Boolean {
        val trimmed = rawText.trim()
        if (!trimmed.startsWith("{")) return false
        return runCatching {
            val obj = JSONObject(trimmed)
            obj.optString("format") == ENVELOPE_FORMAT
        }.getOrDefault(false)
    }

    fun encrypt(plainJson: String, passphrase: String): String {
        require(passphrase.isNotEmpty()) { "Passphrase must not be empty" }
        val salt = ByteArray(SALT_BYTES).also { secureRandom.nextBytes(it) }
        val iv = ByteArray(IV_BYTES).also { secureRandom.nextBytes(it) }
        val key = deriveKey(passphrase, salt, KDF_ITERATIONS)

        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.ENCRYPT_MODE, key, GCMParameterSpec(GCM_TAG_BITS, iv))
        val ct = cipher.doFinal(plainJson.toByteArray(Charsets.UTF_8))

        val b64 = Base64.getEncoder()
        return JSONObject().apply {
            put("format", ENVELOPE_FORMAT)
            put("v", ENVELOPE_VERSION)
            put("kdf", KDF_ALGO)
            put("iter", KDF_ITERATIONS)
            put("salt", b64.encodeToString(salt))
            put("iv", b64.encodeToString(iv))
            put("ct", b64.encodeToString(ct))
        }.toString()
    }

    fun decrypt(envelopeJson: String, passphrase: String): String {
        if (passphrase.isEmpty()) {
            throw InvalidPassphraseException("Passphrase is empty")
        }
        val obj = runCatching { JSONObject(envelopeJson) }.getOrElse {
            throw IllegalArgumentException("Invalid encrypted backup envelope", it)
        }
        require(obj.optString("format") == ENVELOPE_FORMAT) { "Unsupported backup envelope format" }
        val iter = obj.optInt("iter", KDF_ITERATIONS).coerceIn(10_000, 1_000_000)
        val b64 = Base64.getDecoder()
        val salt = b64.decode(obj.getString("salt"))
        val iv = b64.decode(obj.getString("iv"))
        val ct = b64.decode(obj.getString("ct"))

        val key = deriveKey(passphrase, salt, iter)
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.DECRYPT_MODE, key, GCMParameterSpec(GCM_TAG_BITS, iv))
        return try {
            val plain = cipher.doFinal(ct)
            String(plain, Charsets.UTF_8)
        } catch (e: AEADBadTagException) {
            throw InvalidPassphraseException("Invalid backup passphrase or corrupted data", e)
        } catch (e: Exception) {
            throw InvalidPassphraseException("Failed to decrypt backup", e)
        }
    }

    private fun deriveKey(passphrase: String, salt: ByteArray, iterations: Int): SecretKeySpec {
        val spec = PBEKeySpec(passphrase.toCharArray(), salt, iterations, KEY_BITS)
        return try {
            val factory = SecretKeyFactory.getInstance(KDF_ALGO)
            val keyBytes = factory.generateSecret(spec).encoded
            SecretKeySpec(keyBytes, "AES")
        } finally {
            spec.clearPassword()
        }
    }
}
