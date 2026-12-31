package com.robin.facedemo.domain.service

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertThrows
import org.junit.Test

class BackupCryptoTest {

    @Test
    fun `encrypt and decrypt round-trip preserves exact bytes`() {
        val plain = "FaceDemo 端侧离线人脸库备份数据 512D".toByteArray(Charsets.UTF_8)
        val encrypted = BackupCrypto.encrypt(plain, "strongPass123")
        val decrypted = BackupCrypto.decrypt(encrypted, "strongPass123")
        assertArrayEquals(plain, decrypted)
    }

    @Test
    fun `rejects passwords shorter than 6 characters`() {
        assertThrows(IllegalArgumentException::class.java) {
            BackupCrypto.encrypt(byteArrayOf(1, 2, 3), "12345")
        }
    }

    @Test
    fun `wrong password or tampered ciphertext fails GCM authentication`() {
        val encrypted = BackupCrypto.encrypt("secret payload".toByteArray(), "correctPass")

        assertThrows(IllegalArgumentException::class.java) {
            BackupCrypto.decrypt(encrypted, "wrongPass99")
        }

        val tampered = encrypted.copyOf()
        tampered[tampered.lastIndex] = (tampered[tampered.lastIndex].toInt() xor 0xFF).toByte()
        assertThrows(IllegalArgumentException::class.java) {
            BackupCrypto.decrypt(tampered, "correctPass")
        }
    }

    @Test
    fun `rejects invalid magic header`() {
        val garbage = ByteArray(80) { 0x42 }
        assertThrows(IllegalArgumentException::class.java) {
            BackupCrypto.decrypt(garbage, "validPass123")
        }
    }
}
