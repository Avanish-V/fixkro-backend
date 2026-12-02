package com.iotabuild.zippyhand_Admin.jobotp.application

import com.iotabuild.zippyhand_Admin.common.exception.ErrorCode
import com.iotabuild.zippyhand_Admin.common.time.ClockProvider
import com.iotabuild.zippyhand_Admin.jobotp.config.JobOtpProperties
import com.iotabuild.zippyhand_Admin.jobotp.domain.model.JobOtpLockoutId
import com.iotabuild.zippyhand_Admin.jobotp.domain.model.JobOtpPurpose
import com.iotabuild.zippyhand_Admin.jobotp.domain.model.JobOtpStatus
import com.iotabuild.zippyhand_Admin.jobotp.domain.policy.JobOtpPolicy
import com.iotabuild.zippyhand_Admin.jobotp.domain.port.OtpEncryptor
import com.iotabuild.zippyhand_Admin.jobotp.infrastructure.persistence.JobOtpChallengeRepository
import com.iotabuild.zippyhand_Admin.jobotp.infrastructure.persistence.JobOtpLockoutRepository
import com.iotabuild.zippyhand_Admin.order.entity.OrderStatus
import org.springframework.http.HttpStatus
import org.springframework.stereotype.Service
import org.springframework.transaction.annotation.Transactional

@Service
class JobOtpQueryService(
    private val properties: JobOtpProperties,
    private val policy: JobOtpPolicy,
    private val authorizationService: JobOtpAuthorizationService,
    private val rateLimitService: JobOtpRateLimitService,
    private val challengeRepository: JobOtpChallengeRepository,
    private val lockoutRepository: JobOtpLockoutRepository,
    private val otpEncryptor: OtpEncryptor,
    private val clockProvider: ClockProvider
) {
    @Transactional(readOnly = true)
    fun getActiveOtpForCustomer(orderId: String, customerUid: String): CustomerOtpResult {
        if (!rateLimitService.tryConsume(
                bucketKey = "retrieve:$customerUid:$orderId",
                maxRequests = properties.rateLimit.retrievalMaxRequests,
                window = properties.rateLimit.retrievalWindow
            )
        ) {
            return CustomerOtpResult.Failure(
                SimpleJobOtpError(HttpStatus.TOO_MANY_REQUESTS, ErrorCode.OTP_RATE_LIMITED, "Too many OTP retrieval requests")
            )
        }

        val auth = authorizationService.findOrderForCustomer(orderId, customerUid)
        if (auth is JobOtpAuthorizationService.EitherOrderOrError.Err) {
            return CustomerOtpResult.Failure(auth.error)
        }
        val order = (auth as JobOtpAuthorizationService.EitherOrderOrError.Ok).value

        val purpose = activePurposeForStatus(order.status)
            ?: return CustomerOtpResult.Failure(
                SimpleJobOtpError(HttpStatus.CONFLICT, ErrorCode.INVALID_JOB_STATE, "No active OTP is available in booking state ${order.status}")
            )

        val now = clockProvider.now()
        val lockout = lockoutRepository.findById(JobOtpLockoutId(order.orderId, purpose)).orElse(null)
        if (policy.isLocked(lockout, now)) {
            return CustomerOtpResult.Failure(
                SimpleJobOtpError(
                    HttpStatus.LOCKED,
                    ErrorCode.OTP_LOCKED,
                    "OTP is temporarily locked",
                    lockedUntil = lockout?.lockedUntil
                )
            )
        }

        val challenge = challengeRepository.findActive(order.orderId, purpose)
            ?: return CustomerOtpResult.Failure(
                SimpleJobOtpError(HttpStatus.CONFLICT, ErrorCode.INVALID_JOB_STATE, "No active OTP challenge exists")
            )

        if (policy.isExpired(challenge, now)) {
            return CustomerOtpResult.Failure(
                SimpleJobOtpError(HttpStatus.BAD_REQUEST, ErrorCode.OTP_EXPIRED, "OTP challenge has expired")
            )
        }

        val code = otpEncryptor.decrypt(
            challengeId = challenge.id,
            orderId = order.orderId,
            purpose = purpose,
            ciphertextBase64 = challenge.otpEncrypted,
            nonceBase64 = challenge.encryptionNonce,
            keyVersion = challenge.keyVersion
        )

        return CustomerOtpResult.Active(
            challengeId = challenge.id,
            purpose = purpose,
            code = code,
            expiresAt = challenge.expiresAt,
            remainingSeconds = policy.remainingSeconds(challenge.expiresAt, now)
        )
    }

    @Transactional(readOnly = true)
    fun getOtpStatusForCustomer(orderId: String, customerUid: String): CustomerOtpStatusResult {
        val auth = authorizationService.findOrderForCustomer(orderId, customerUid)
        if (auth is JobOtpAuthorizationService.EitherOrderOrError.Err) {
            return CustomerOtpStatusResult.Failure(auth.error)
        }
        val order = (auth as JobOtpAuthorizationService.EitherOrderOrError.Ok).value

        val purpose = activePurposeForStatus(order.status)
        if (purpose == null) {
            return CustomerOtpStatusResult.Status(
                bookingStatus = order.status,
                hasActiveChallenge = false,
                challengeId = null,
                purpose = null,
                status = null,
                expiresAt = null,
                remainingSeconds = null,
                resendCount = 0,
                maxResends = properties.maxResends,
                canResend = false,
                nextResendAvailableAt = null,
                lockedUntil = null
            )
        }

        val now = clockProvider.now()
        val lockout = lockoutRepository.findById(JobOtpLockoutId(order.orderId, purpose)).orElse(null)
        val lockedUntil = if (policy.isLocked(lockout, now)) lockout?.lockedUntil else null
        val challenge = challengeRepository.findActive(order.orderId, purpose)

        if (challenge == null || policy.isExpired(challenge, now)) {
            return CustomerOtpStatusResult.Status(
                bookingStatus = order.status,
                hasActiveChallenge = false,
                challengeId = challenge?.id,
                purpose = purpose,
                status = if (challenge != null) JobOtpStatus.EXPIRED else null,
                expiresAt = challenge?.expiresAt,
                remainingSeconds = 0,
                resendCount = challenge?.resendCount ?: 0,
                maxResends = properties.maxResends,
                canResend = false,
                nextResendAvailableAt = null,
                lockedUntil = lockedUntil
            )
        }

        val resendEligibility = policy.canResend(challenge, now)
        val nextResendAt = challenge.lastSentAt?.plus(properties.resendCooldown)
            ?.takeIf { it.isAfter(now) }

        return CustomerOtpStatusResult.Status(
            bookingStatus = order.status,
            hasActiveChallenge = lockedUntil == null,
            challengeId = challenge.id,
            purpose = purpose,
            status = if (lockedUntil != null) JobOtpStatus.LOCKED else challenge.status,
            expiresAt = challenge.expiresAt,
            remainingSeconds = policy.remainingSeconds(challenge.expiresAt, now),
            resendCount = challenge.resendCount,
            maxResends = properties.maxResends,
            canResend = lockedUntil == null && resendEligibility == JobOtpPolicy.ResendEligibility.ALLOWED,
            nextResendAvailableAt = nextResendAt,
            lockedUntil = lockedUntil
        )
    }

    private fun activePurposeForStatus(status: OrderStatus): JobOtpPurpose? {
        return when (status) {
            OrderStatus.ASSIGNED -> JobOtpPurpose.JOB_START
            OrderStatus.IN_PROGRESS -> JobOtpPurpose.JOB_COMPLETION
            else -> null
        }
    }
}
