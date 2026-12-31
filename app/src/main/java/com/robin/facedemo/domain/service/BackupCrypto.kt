package com.robin.facedemo.domain.service

import java.security.SecureRandom
import javax.crypto.AEADBadTagException
import javax.crypto.Cipher
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.PBEKeySpec
import javax.crypto.spec.SecretKeySpec

/**
 * 纯 JDK 端侧 AES-256-GCM 备份加解密引擎（零外部依赖）：
 * 二进制容器结构：
 * [MAGIC: 5B "FDBK\x01"][SALT: 16B][IV: 12B][AES-256-GCM CIPHERTEXT + 16B AUTH TAG]
 * 密钥派生：PBKDF2WithHmacSHA256（100,000 次迭代，256-bit AES Key）。
 */
object BackupCrypto {

    const val MIN_PASSWORD_LENGTH = 6
    private const val SALT_LEN = 16
    private const val IV_LEN = 12
    private const val GCM_TAG_BITS = 128
    private const val PBKDF2_ITERATIONS = 100_000
    private const val KEY_BITS = 256

    private val MAGIC = byteArrayOf(
        'F'.code.toByte(),
        'D'.code.toByte(),
        'B'.code.toByte(),
        'K'.code.toByte(),
        0x01
    )

    private val HEADER_LEN = MAGIC.size + SALT_LEN + IV_LEN
    private val secureRandom = SecureRandom()

    fun encrypt(plainBytes: ByteArray, password: String): ByteArray {
        require(password.length >= MIN_PASSWORD_LENGTH) {
            "备份密码长度至少为 $MIN_PASSWORD_LENGTH 位"
        }

        val salt = ByteArray(SALT_LEN).also { secureRandom.nextBytes(it) }
        val iv = ByteArray(IV_LEN).also { secureRandom.nextBytes(it) }
        val key = deriveKey(password, salt)

        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.ENCRYPT_MODE, key, GCMParameterSpec(GCM_TAG_BITS, iv))
        val cipherText = cipher.doFinal(plainBytes)

        val out = ByteArray(HEADER_LEN + cipherText.size)
        MAGIC.copyInto(out, destinationOffset = 0)
        salt.copyInto(out, destinationOffset = MAGIC.size)
        iv.copyInto(out, destinationOffset = MAGIC.size + SALT_LEN)
        cipherText.copyInto(out, destinationOffset = HEADER_LEN)
        return out
    }

    fun decrypt(encryptedBytes: ByteArray, password: String): ByteArray {
        require(password.length >= MIN_PASSWORD_LENGTH) {
            "请输入至少 $MIN_PASSWORD_LENGTH 位备份密码"
        }
        if (encryptedBytes.size <= HEADER_LEN + 16) {
            throw IllegalArgumentException("不是有效的 FaceDemo 加密备份文件")
        }
        for (i in MAGIC.indices) {
            if (encryptedBytes[i] != MAGIC[i]) {
                throw IllegalArgumentException("不是有效的 FaceDemo 加密备份文件")
            }
        }

        val salt = encryptedBytes.copyOfRange(MAGIC.size, MAGIC.size + SALT_LEN)
        val iv = encryptedBytes.copyOfRange(MAGIC.size + SALT_LEN, HEADER_LEN)
        val cipherText = encryptedBytes.copyOfRange(HEADER_LEN, encryptedBytes.size)
        val key = deriveKey(password, salt)

        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.DECRYPT_MODE, key, GCMParameterSpec(GCM_TAG_BITS, iv))
        return try {
            cipher.doFinal(cipherText)
        } catch (e: AEADBadTagException) {
            throw IllegalArgumentException("密码错误或备份文件已损坏", e)
        } catch (e: Exception) {
            throw IllegalArgumentException("解密备份失败：${e.message}", e)
        }
    }

    private fun deriveKey(password: String, salt: ByteArray): SecretKeySpec {
        val spec = PBEKeySpec(password.toCharArray(), salt, PBKDF2_ITERATIONS, KEY_BITS)
        val factory = SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256")
        val encoded = factory.generateSecret(spec).encoded
        spec.clearPassword()
        return SecretKeySpec(encoded, "AES")
    }
}
