package com.iotabuild.zippyhand_Admin.jobotp.infrastructure.crypto

import com.iotabuild.zippyhand_Admin.jobotp.config.JobOtpProperties
import com.iotabuild.zippyhand_Admin.jobotp.domain.model.JobOtpPurpose
import com.iotabuild.zippyhand_Admin.jobotp.domain.port.EncryptedOtpPayload
import com.iotabuild.zippyhand_Admin.jobotp.domain.port.OtpEncryptor
import org.springframework.stereotype.Component
import java.nio.charset.StandardCharsets
import java.security.SecureRandom
import java.util.Base64
import java.util.UUID
import javax.crypto.Cipher
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.SecretKeySpec

@Component
class AesGcmOtpEncryptor(
    private val properties: JobOtpProperties
) : OtpEncryptor {

    private val secureRandom = SecureRandom()

    override fun encrypt(challengeId: UUID, orderId: String, purpose: JobOtpPurpose, otp: String): EncryptedOtpPayload {
        val keyVersion = properties.encryptionKeyVersion
        val key = resolveKey(keyVersion)
        val nonce = ByteArray(12).also { secureRandom.nextBytes(it) }

        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.ENCRYPT_MODE, key, GCMParameterSpec(128, nonce))
        cipher.updateAAD(aadBytes(challengeId, orderId, purpose))
        val ciphertext = cipher.doFinal(otp.toByteArray(StandardCharsets.UTF_8))

        return EncryptedOtpPayload(
            ciphertextBase64 = Base64.getEncoder().encodeToString(ciphertext),
            nonceBase64 = Base64.getEncoder().encodeToString(nonce),
            keyVersion = keyVersion
        )
    }

    override fun decrypt(
        challengeId: UUID,
        orderId: String,
        purpose: JobOtpPurpose,
        ciphertextBase64: String,
        nonceBase64: String,
        keyVersion: String
    ): String {
        val key = resolveKey(keyVersion)
        val nonce = Base64.getDecoder().decode(nonceBase64)
        val ciphertext = Base64.getDecoder().decode(ciphertextBase64)

        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.DECRYPT_MODE, key, GCMParameterSpec(128, nonce))
        cipher.updateAAD(aadBytes(challengeId, orderId, purpose))
        val plaintext = cipher.doFinal(ciphertext)
        return String(plaintext, StandardCharsets.UTF_8)
    }

    private fun aadBytes(challengeId: UUID, orderId: String, purpose: JobOtpPurpose): ByteArray {
        return "$challengeId:$orderId:${purpose.name}".toByteArray(StandardCharsets.UTF_8)
    }

    private fun resolveKey(keyVersion: String): SecretKey {
        check(keyVersion == properties.encryptionKeyVersion) {
            "Unsupported encryption key version: $keyVersion"
        }
        val raw = properties.encryptionKey.trim()
        check(raw.isNotEmpty()) {
            "JOB_OTP_ENC_KEY must be configured"
        }
        val decoded = try {
            Base64.getDecoder().decode(raw)
        } catch (_: IllegalArgumentException) {
            raw.toByteArray(StandardCharsets.UTF_8)
        }
        check(decoded.size == 32) {
            "AES-256-GCM key must be exactly 32 bytes (got ${decoded.size})"
        }
        return SecretKeySpec(decoded, "AES")
    }
}
