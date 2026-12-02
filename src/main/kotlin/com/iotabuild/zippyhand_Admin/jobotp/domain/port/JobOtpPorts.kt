package com.iotabuild.zippyhand_Admin.jobotp.domain.port

import com.iotabuild.zippyhand_Admin.jobotp.domain.model.JobOtpPurpose
import java.util.UUID

interface OtpGenerator {
    fun generate(): String
}

interface OtpHasher {
    fun currentKeyVersion(): String
    fun hash(challengeId: UUID, orderId: String, purpose: JobOtpPurpose, otp: String): String
    fun verify(challengeId: UUID, orderId: String, purpose: JobOtpPurpose, otp: String, expectedHash: String, keyVersion: String): Boolean
}

data class EncryptedOtpPayload(
    val ciphertextBase64: String,
    val nonceBase64: String,
    val keyVersion: String
)

interface OtpEncryptor {
    fun encrypt(challengeId: UUID, orderId: String, purpose: JobOtpPurpose, otp: String): EncryptedOtpPayload
    fun decrypt(challengeId: UUID, orderId: String, purpose: JobOtpPurpose, ciphertextBase64: String, nonceBase64: String, keyVersion: String): String
}

sealed interface WhatsAppDeliveryResult {
    data class Accepted(val providerMessageId: String) : WhatsAppDeliveryResult
    data class Failed(val error: String, val retryable: Boolean) : WhatsAppDeliveryResult
    data object Unconfigured : WhatsAppDeliveryResult
}

interface OtpWhatsAppSender {
    fun sendOtp(phoneNumber: String, purpose: JobOtpPurpose, otp: String): WhatsAppDeliveryResult
}

interface OtpPushNotifier {
    fun notifyOtpAvailable(customerUid: String, orderId: String, purpose: JobOtpPurpose)
}
