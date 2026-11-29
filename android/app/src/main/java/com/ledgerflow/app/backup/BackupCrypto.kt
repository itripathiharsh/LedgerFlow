package com.ledgerflow.app.backup

import java.security.GeneralSecurityException
import java.security.SecureRandom
import javax.crypto.Cipher
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.PBEKeySpec
import javax.crypto.spec.SecretKeySpec

/**
 * Password protection for backup files that leave the app's private storage.
 * Layout: "LFB1", 16 bytes of salt, 12 bytes of IV, then AES-256-GCM output.
 */
object BackupCrypto {
    private val magic = "LFB1".toByteArray(Charsets.US_ASCII)
    private const val SALT_BYTES = 16
    private const val IV_BYTES = 12
    private const val ITERATIONS = 150_000
    private val random = SecureRandom()

    fun isEncrypted(bytes: ByteArray): Boolean =
        bytes.size >= magic.size && magic.indices.all { bytes[it] == magic[it] }

    fun encrypt(plain: ByteArray, passphrase: String): ByteArray {
        require(passphrase.isNotEmpty()) { "A password is needed" }
        val salt = ByteArray(SALT_BYTES).also { random.nextBytes(it) }
        val iv = ByteArray(IV_BYTES).also { random.nextBytes(it) }
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.ENCRYPT_MODE, key(passphrase, salt), GCMParameterSpec(128, iv))
        cipher.updateAAD(magic)
        return magic + salt + iv + cipher.doFinal(plain)
    }

    /** Returns null for a wrong password or a damaged file. */
    fun decrypt(bytes: ByteArray, passphrase: String): ByteArray? {
        val header = magic.size + SALT_BYTES + IV_BYTES
        if (!isEncrypted(bytes) || bytes.size <= header || passphrase.isEmpty()) return null
        val salt = bytes.copyOfRange(magic.size, magic.size + SALT_BYTES)
        val iv = bytes.copyOfRange(magic.size + SALT_BYTES, header)
        return try {
            val cipher = Cipher.getInstance("AES/GCM/NoPadding")
            cipher.init(Cipher.DECRYPT_MODE, key(passphrase, salt), GCMParameterSpec(128, iv))
            cipher.updateAAD(magic)
            cipher.doFinal(bytes, header, bytes.size - header)
        } catch (_: GeneralSecurityException) {
            null
        }
    }

    private fun key(passphrase: String, salt: ByteArray): SecretKeySpec {
        val spec = PBEKeySpec(passphrase.toCharArray(), salt, ITERATIONS, 256)
        val bytes = SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256").generateSecret(spec).encoded
        return SecretKeySpec(bytes, "AES")
    }
}
