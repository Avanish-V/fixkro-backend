package com.iotabuild.zippyhand_Admin.jobotp.config

import jakarta.validation.Valid
import jakarta.validation.constraints.Max
import jakarta.validation.constraints.Min
import jakarta.validation.constraints.NotBlank
import org.springframework.boot.context.properties.ConfigurationProperties
import org.springframework.stereotype.Component
import org.springframework.validation.annotation.Validated
import java.time.Duration

@Component
@Validated
@ConfigurationProperties(prefix = "fixkro.job-otp")
class JobOtpProperties {
    @field:Min(6)
    @field:Max(6)
    var length: Int = 6

    var expiry: Duration = Duration.ofMinutes(10)

    @field:Min(1)
    @field:Max(10)
    var maxAttempts: Int = 5

    var resendCooldown: Duration = Duration.ofSeconds(60)

    @field:Min(0)
    @field:Max(10)
    var maxResends: Int = 3

    var lockDuration: Duration = Duration.ofMinutes(15)

    @field:NotBlank
    var hmacKeyVersion: String = "v1"

    /** Base64-encoded 32+ byte secret for HMAC-SHA256, injected via JOB_OTP_HMAC_KEY. */
    var hmacKey: String = ""

    @field:NotBlank
    var encryptionKeyVersion: String = "v1"

    /** Base64-encoded 32-byte secret for AES-256-GCM, injected via JOB_OTP_ENC_KEY. */
    var encryptionKey: String = ""

    @field:Valid
    var whatsapp: WhatsAppProperties = WhatsAppProperties()

    @field:Valid
    var rateLimit: RateLimitProperties = RateLimitProperties()

    class WhatsAppProperties {
        var enabled: Boolean = false
        var apiBaseUrl: String = "https://graph.facebook.com/v20.0"
        var phoneNumberId: String = ""
        var accessToken: String = ""
        var startTemplateName: String = "fixkro_job_start_otp"
        var completionTemplateName: String = "fixkro_job_completion_otp"
        var templateLanguage: String = "en"
        var webhookAppSecret: String = ""
    }

    class RateLimitProperties {
        @field:Min(1)
        var retrievalMaxRequests: Int = 30
        var retrievalWindow: Duration = Duration.ofMinutes(1)

        @field:Min(1)
        var initiationMaxRequests: Int = 10
        var initiationWindow: Duration = Duration.ofMinutes(1)

        @field:Min(1)
        var verifyMaxRequests: Int = 15
        var verifyWindow: Duration = Duration.ofMinutes(1)

        @field:Min(1)
        var resendMaxRequests: Int = 5
        var resendWindow: Duration = Duration.ofMinutes(5)
    }
}
