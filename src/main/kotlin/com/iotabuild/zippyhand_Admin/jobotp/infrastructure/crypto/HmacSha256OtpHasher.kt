package com.iotabuild.zippyhand_Admin.jobotp.infrastructure.crypto

import com.iotabuild.zippyhand_Admin.jobotp.config.JobOtpProperties
import com.iotabuild.zippyhand_Admin.jobotp.domain.model.JobOtpPurpose
import com.iotabuild.zippyhand_Admin.jobotp.domain.port.OtpHasher
import org.springframework.stereotype.Component
import java.nio.charset.StandardCharsets
import java.security.MessageDigest
import java.util.Base64
import java.util.UUID
import javax.crypto.Mac
import javax.crypto.spec.SecretKeySpec

@Component
class HmacSha256OtpHasher(
    private val properties: JobOtpProperties
) : OtpHasher {

    override fun currentKeyVersion(): String = properties.hmacKeyVersion

    override fun hash(challengeId: UUID, orderId: String, purpose: JobOtpPurpose, otp: String): String {
        val keyBytes = resolveKeyBytes(properties.hmacKeyVersion)
        return computeHmacHex(keyBytes, challengeId, orderId, purpose, otp)
    }

    override fun verify(
        challengeId: UUID,
        orderId: String,
        purpose: JobOtpPurpose,
        otp: String,
        expectedHash: String,
        keyVersion: String
    ): Boolean {
        val keyBytes = resolveKeyBytes(keyVersion)
        val computed = computeHmacHex(keyBytes, challengeId, orderId, purpose, otp)
        return MessageDigest.isEqual(
            computed.toByteArray(StandardCharsets.UTF_8),
            expectedHash.toByteArray(StandardCharsets.UTF_8)
        )
    }

    private fun computeHmacHex(
        keyBytes: ByteArray,
        challengeId: UUID,
        orderId: String,
        purpose: JobOtpPurpose,
        otp: String
    ): String {
        val context = "$challengeId:$orderId:${purpose.name}:$otp"
        val mac = Mac.getInstance("HmacSHA256")
        mac.init(SecretKeySpec(keyBytes, "HmacSHA256"))
        val digest = mac.doFinal(context.toByteArray(StandardCharsets.UTF_8))
        return digest.joinToString("") { "%02x".format(it) }
    }

    private fun resolveKeyBytes(keyVersion: String): ByteArray {
        check(keyVersion == properties.hmacKeyVersion) {
            "Unsupported HMAC key version: $keyVersion"
        }
        val raw = properties.hmacKey.trim()
        check(raw.isNotEmpty()) {
            "JOB_OTP_HMAC_KEY must be configured"
        }
        return try {
            val decoded = Base64.getDecoder().decode(raw)
            if (decoded.size >= 32) decoded else raw.toByteArray(StandardCharsets.UTF_8)
        } catch (_: IllegalArgumentException) {
            raw.toByteArray(StandardCharsets.UTF_8)
        }.also {
            check(it.size >= 32) { "HMAC key must be at least 32 bytes" }
        }
    }
}
