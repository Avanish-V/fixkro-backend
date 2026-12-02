package com.iotabuild.zippyhand_Admin.jobotp.infrastructure.notification

import com.fasterxml.jackson.databind.ObjectMapper
import com.iotabuild.zippyhand_Admin.jobotp.config.JobOtpProperties
import com.iotabuild.zippyhand_Admin.jobotp.domain.model.JobOtpPurpose
import com.iotabuild.zippyhand_Admin.jobotp.domain.port.OtpWhatsAppSender
import com.iotabuild.zippyhand_Admin.jobotp.domain.port.WhatsAppDeliveryResult
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.slf4j.LoggerFactory
import org.springframework.stereotype.Component
import java.time.Duration

@Component
class WhatsAppCloudOtpAdapter(
    private val properties: JobOtpProperties,
    private val objectMapper: ObjectMapper
) : OtpWhatsAppSender {

    private val logger = LoggerFactory.getLogger(WhatsAppCloudOtpAdapter::class.java)
    private val httpClient = OkHttpClient.Builder()
        .connectTimeout(Duration.ofSeconds(5))
        .readTimeout(Duration.ofSeconds(10))
        .build()

    override fun sendOtp(phoneNumber: String, purpose: JobOtpPurpose, otp: String): WhatsAppDeliveryResult {
        val wa = properties.whatsapp
        if (!wa.enabled || wa.phoneNumberId.isBlank() || wa.accessToken.isBlank()) {
            return WhatsAppDeliveryResult.Unconfigured
        }

        val normalizedPhone = normalizePhone(phoneNumber)
            ?: return WhatsAppDeliveryResult.Failed("Invalid customer phone number", retryable = false)

        val templateName = when (purpose) {
            JobOtpPurpose.JOB_START -> wa.startTemplateName
            JobOtpPurpose.JOB_COMPLETION -> wa.completionTemplateName
        }

        val payload = mapOf(
            "messaging_product" to "whatsapp",
            "to" to normalizedPhone,
            "type" to "template",
            "template" to mapOf(
                "name" to templateName,
                "language" to mapOf("code" to wa.templateLanguage),
                "components" to listOf(
                    mapOf(
                        "type" to "body",
                        "parameters" to listOf(
                            mapOf("type" to "text", "text" to otp)
                        )
                    )
                )
            )
        )

        val url = "${wa.apiBaseUrl.trimEnd('/')}/${wa.phoneNumberId}/messages"
        val requestBody = objectMapper.writeValueAsString(payload)
            .toRequestBody("application/json; charset=utf-8".toMediaType())

        val request = Request.Builder()
            .url(url)
            .addHeader("Authorization", "Bearer ${wa.accessToken}")
            .post(requestBody)
            .build()

        return try {
            httpClient.newCall(request).execute().use { response ->
                val bodyStr = response.body?.string().orEmpty()
                if (response.isSuccessful) {
                    val parsed = runCatching { objectMapper.readTree(bodyStr) }.getOrNull()
                    val msgId = parsed?.path("messages")?.firstOrNull()?.path("id")?.asText() ?: "accepted"
                    WhatsAppDeliveryResult.Accepted(msgId)
                } else {
                    val retryable = response.code == 429 || response.code >= 500
                    logger.warn("WhatsApp API returned HTTP {} (retryable={})", response.code, retryable)
                    WhatsAppDeliveryResult.Failed("WhatsApp API HTTP ${response.code}", retryable = retryable)
                }
            }
        } catch (e: Exception) {
            logger.warn("WhatsApp delivery error: {}", e.message)
            WhatsAppDeliveryResult.Failed(e.message?.take(400) ?: "WhatsApp network error", retryable = true)
        }
    }

    private fun normalizePhone(raw: String): String? {
        val digits = raw.filter { it.isDigit() }
        return when {
            digits.length == 10 -> "91$digits"
            digits.length in 11..15 -> digits
            else -> null
        }
    }
}
