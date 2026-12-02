package com.iotabuild.zippyhand_Admin.jobotp.api.dto

import com.iotabuild.zippyhand_Admin.jobotp.domain.model.JobOtpPurpose
import com.iotabuild.zippyhand_Admin.jobotp.domain.model.JobOtpStatus
import com.iotabuild.zippyhand_Admin.order.entity.OrderStatus
import jakarta.validation.constraints.NotNull
import jakarta.validation.constraints.Pattern
import java.time.Instant
import java.util.UUID

data class VerifyJobOtpRequest(
    @field:NotNull(message = "challengeId is required")
    val challengeId: UUID?,

    @field:NotNull(message = "otp is required")
    @field:Pattern(regexp = "^\\d{6}$", message = "OTP must be exactly 6 numeric digits")
    val otp: String?
)

data class ArrivalResponse(
    val orderId: String,
    val status: OrderStatus
)

data class OtpChallengeInitiationResponse(
    val challengeId: UUID,
    val purpose: JobOtpPurpose,
    val status: JobOtpStatus,
    val expiresAt: Instant,
    val created: Boolean
)

data class OtpVerificationResponse(
    val orderId: String,
    val bookingStatus: OrderStatus,
    val challengeId: UUID,
    val purpose: JobOtpPurpose,
    val verifiedAt: Instant
)

data class CustomerOtpResponse(
    val challengeId: UUID,
    val purpose: JobOtpPurpose,
    val code: String,
    val expiresAt: Instant,
    val remainingSeconds: Long
)

data class CustomerOtpStatusResponse(
    val bookingStatus: OrderStatus,
    val hasActiveChallenge: Boolean,
    val challengeId: UUID?,
    val purpose: JobOtpPurpose?,
    val status: JobOtpStatus?,
    val expiresAt: Instant?,
    val remainingSeconds: Long?,
    val resendCount: Int,
    val maxResends: Int,
    val canResend: Boolean,
    val nextResendAvailableAt: Instant?,
    val lockedUntil: Instant?
)

data class ResendOtpResponse(
    val challengeId: UUID,
    val purpose: JobOtpPurpose,
    val expiresAt: Instant,
    val resendCount: Int,
    val maxResends: Int,
    val nextResendAvailableAt: Instant
)
