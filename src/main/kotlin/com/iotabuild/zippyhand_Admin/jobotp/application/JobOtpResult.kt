package com.iotabuild.zippyhand_Admin.jobotp.application

import com.iotabuild.zippyhand_Admin.jobotp.domain.model.JobOtpPurpose
import com.iotabuild.zippyhand_Admin.jobotp.domain.model.JobOtpStatus
import com.iotabuild.zippyhand_Admin.order.entity.OrderStatus
import org.springframework.http.HttpStatus
import java.time.Instant
import java.util.UUID

sealed interface JobOtpError {
    val httpStatus: HttpStatus
    val errorCode: String
    val message: String
    val remainingAttempts: Int? get() = null
    val lockedUntil: Instant? get() = null
}

data class SimpleJobOtpError(
    override val httpStatus: HttpStatus,
    override val errorCode: String,
    override val message: String,
    override val remainingAttempts: Int? = null,
    override val lockedUntil: Instant? = null
) : JobOtpError

sealed interface ArrivalResult {
    data class Success(val orderId: String, val status: OrderStatus) : ArrivalResult
    data class Failure(val error: JobOtpError) : ArrivalResult
}

sealed interface ChallengeInitiationResult {
    data class Success(
        val challengeId: UUID,
        val purpose: JobOtpPurpose,
        val status: JobOtpStatus,
        val expiresAt: Instant,
        val created: Boolean
    ) : ChallengeInitiationResult

    data class Failure(val error: JobOtpError) : ChallengeInitiationResult
}

sealed interface OtpVerificationResult {
    data class Success(
        val orderId: String,
        val bookingStatus: OrderStatus,
        val challengeId: UUID,
        val purpose: JobOtpPurpose,
        val verifiedAt: Instant
    ) : OtpVerificationResult

    data class Failure(val error: JobOtpError) : OtpVerificationResult
}

sealed interface CustomerOtpResult {
    data class Active(
        val challengeId: UUID,
        val purpose: JobOtpPurpose,
        val code: String,
        val expiresAt: Instant,
        val remainingSeconds: Long
    ) : CustomerOtpResult

    data class Failure(val error: JobOtpError) : CustomerOtpResult
}

sealed interface CustomerOtpStatusResult {
    data class Status(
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
    ) : CustomerOtpStatusResult

    data class Failure(val error: JobOtpError) : CustomerOtpStatusResult
}

sealed interface ResendOtpResult {
    data class Success(
        val challengeId: UUID,
        val purpose: JobOtpPurpose,
        val expiresAt: Instant,
        val resendCount: Int,
        val maxResends: Int,
        val nextResendAvailableAt: Instant
    ) : ResendOtpResult

    data class Failure(val error: JobOtpError) : ResendOtpResult
}
