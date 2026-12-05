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
 * Layout: a 4 byte tag, 16 bytes of salt, 12 bytes of IV, then AES-256-GCM output. "LFB2" files derive the key
 * with 600,000 PBKDF2 rounds; "LFB1" files (versions before this one) used 150,000 and are still opened.
 */
object BackupCrypto {
    private val magicV1 = "LFB1".toByteArray(Charsets.US_ASCII)
    private val magic = "LFB2".toByteArray(Charsets.US_ASCII)
    private const val SALT_BYTES = 16
    private const val IV_BYTES = 12
    private const val ITERATIONS_V1 = 150_000
    private const val ITERATIONS = 600_000
    private val random = SecureRandom()

    private fun startsWith(bytes: ByteArray, tag: ByteArray): Boolean =
        bytes.size >= tag.size && tag.indices.all { bytes[it] == tag[it] }

    fun isEncrypted(bytes: ByteArray): Boolean = startsWith(bytes, magic) || startsWith(bytes, magicV1)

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
        val legacy = startsWith(bytes, magicV1)
        val tag = if (legacy) magicV1 else magic
        val salt = bytes.copyOfRange(magic.size, magic.size + SALT_BYTES)
        val iv = bytes.copyOfRange(magic.size + SALT_BYTES, header)
        return try {
            val cipher = Cipher.getInstance("AES/GCM/NoPadding")
            cipher.init(
                Cipher.DECRYPT_MODE,
                key(passphrase, salt, if (legacy) ITERATIONS_V1 else ITERATIONS),
                GCMParameterSpec(128, iv),
            )
            cipher.updateAAD(tag)
            cipher.doFinal(bytes, header, bytes.size - header)
        } catch (_: GeneralSecurityException) {
            null
        }
    }

    private fun key(passphrase: String, salt: ByteArray, iterations: Int = ITERATIONS): SecretKeySpec {
        val spec = PBEKeySpec(passphrase.toCharArray(), salt, iterations, 256)
        val bytes = SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256").generateSecret(spec).encoded
        return SecretKeySpec(bytes, "AES")
    }
}
