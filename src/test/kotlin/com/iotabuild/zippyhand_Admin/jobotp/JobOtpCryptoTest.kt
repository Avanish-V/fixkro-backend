package com.iotabuild.zippyhand_Admin.jobotp

import com.iotabuild.zippyhand_Admin.jobotp.config.JobOtpProperties
import com.iotabuild.zippyhand_Admin.jobotp.domain.model.JobOtpPurpose
import com.iotabuild.zippyhand_Admin.jobotp.infrastructure.crypto.AesGcmOtpEncryptor
import com.iotabuild.zippyhand_Admin.jobotp.infrastructure.crypto.HmacSha256OtpHasher
import com.iotabuild.zippyhand_Admin.jobotp.infrastructure.crypto.SecureRandomOtpGenerator
import org.junit.jupiter.api.Assertions.*
import org.junit.jupiter.api.Test
import java.util.UUID

class JobOtpCryptoTest {

    private val properties = JobOtpProperties().apply {
        length = 6
        // 32 bytes encoded as Base64 (44 characters)
        val key32Bytes = java.util.Base64.getEncoder().encodeToString(ByteArray(32) { (it + 1).toByte() })
        hmacKey = key32Bytes
        hmacKeyVersion = "v1"
        encryptionKey = key32Bytes
        encryptionKeyVersion = "v1"
    }

    private val generator = SecureRandomOtpGenerator(properties)
    private val hasher = HmacSha256OtpHasher(properties)
    private val encryptor = AesGcmOtpEncryptor(properties)

    @Test
    fun `generator produces 6-digit numeric string`() {
        for (i in 1..100) {
            val otp = generator.generate()
            assertEquals(6, otp.length)
            assertTrue(otp.all { it.isDigit() }, "OTP should be all numeric: $otp")
        }
    }

    @Test
    fun `hasher correctly verifies valid OTP and rejects invalid OTP`() {
        val challengeId = UUID.randomUUID()
        val orderId = "ORD12345"
        val purpose = JobOtpPurpose.JOB_START
        val otp = "482910"

        val hash = hasher.hash(challengeId, orderId, purpose, otp)
        assertNotNull(hash)
        assertTrue(hash.isNotEmpty())

        // Matching OTP verifies
        assertTrue(hasher.verify(challengeId, orderId, purpose, otp, hash, "v1"))

        // Wrong OTP fails
        assertFalse(hasher.verify(challengeId, orderId, purpose, "123456", hash, "v1"))

        // Wrong challenge ID fails (AAD mismatch)
        assertFalse(hasher.verify(UUID.randomUUID(), orderId, purpose, otp, hash, "v1"))

        // Wrong order ID fails (AAD mismatch)
        assertFalse(hasher.verify(challengeId, "ORD99999", purpose, otp, hash, "v1"))

        // Wrong purpose fails (AAD mismatch)
        assertFalse(hasher.verify(challengeId, orderId, JobOtpPurpose.JOB_COMPLETION, otp, hash, "v1"))
    }

    @Test
    fun `encryptor round trips plaintext OTP and enforces authenticated data`() {
        val challengeId = UUID.randomUUID()
        val orderId = "ORD67890"
        val purpose = JobOtpPurpose.JOB_COMPLETION
        val otp = "839201"

        val payload = encryptor.encrypt(challengeId, orderId, purpose, otp)
        assertEquals("v1", payload.keyVersion)
        assertNotEquals(otp, payload.ciphertextBase64)

        // Successful decryption
        val decrypted = encryptor.decrypt(
            challengeId = challengeId,
            orderId = orderId,
            purpose = purpose,
            ciphertextBase64 = payload.ciphertextBase64,
            nonceBase64 = payload.nonceBase64,
            keyVersion = payload.keyVersion
        )
        assertEquals(otp, decrypted)

        // Decryption fails with wrong AAD (e.g. wrong purpose)
        assertThrows(Exception::class.java) {
            encryptor.decrypt(
                challengeId = challengeId,
                orderId = orderId,
                purpose = JobOtpPurpose.JOB_START,
                ciphertextBase64 = payload.ciphertextBase64,
                nonceBase64 = payload.nonceBase64,
                keyVersion = payload.keyVersion
            )
        }

        // Decryption fails with wrong order ID
        assertThrows(Exception::class.java) {
            encryptor.decrypt(
                challengeId = challengeId,
                orderId = "WRONG_ORDER",
                purpose = purpose,
                ciphertextBase64 = payload.ciphertextBase64,
                nonceBase64 = payload.nonceBase64,
                keyVersion = payload.keyVersion
            )
        }

        // Decryption fails with wrong challenge ID
        assertThrows(Exception::class.java) {
            encryptor.decrypt(
                challengeId = UUID.randomUUID(),
                orderId = orderId,
                purpose = purpose,
                ciphertextBase64 = payload.ciphertextBase64,
                nonceBase64 = payload.nonceBase64,
                keyVersion = payload.keyVersion
            )
        }
    }

    @Test
    fun `encryptor rejects mismatched key version`() {
        val challengeId = UUID.randomUUID()
        val orderId = "ORD11111"
        val purpose = JobOtpPurpose.JOB_START
        val otp = "112233"

        val payload = encryptor.encrypt(challengeId, orderId, purpose, otp)

        assertThrows(IllegalStateException::class.java) {
            encryptor.decrypt(
                challengeId = challengeId,
                orderId = orderId,
                purpose = purpose,
                ciphertextBase64 = payload.ciphertextBase64,
                nonceBase64 = payload.nonceBase64,
                keyVersion = "v99"
            )
        }
    }
}
