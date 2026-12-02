package com.iotabuild.zippyhand_Admin.jobotp.application

import com.iotabuild.zippyhand_Admin.common.exception.ErrorCode
import com.iotabuild.zippyhand_Admin.common.time.ClockProvider
import com.iotabuild.zippyhand_Admin.jobs.repository.JobAssignmentRepository
import com.iotabuild.zippyhand_Admin.jobotp.config.JobOtpProperties
import com.iotabuild.zippyhand_Admin.jobotp.domain.model.*
import com.iotabuild.zippyhand_Admin.jobotp.domain.policy.JobOtpPolicy
import com.iotabuild.zippyhand_Admin.jobotp.domain.port.OtpHasher
import com.iotabuild.zippyhand_Admin.jobotp.infrastructure.persistence.JobOtpChallengeRepository
import com.iotabuild.zippyhand_Admin.jobotp.infrastructure.persistence.JobOtpLockoutRepository
import com.iotabuild.zippyhand_Admin.order.entity.OrderStatus
import com.iotabuild.zippyhand_Admin.order.repository.OrderRepository
import com.iotabuild.zippyhand_Admin.wallet.service.WalletService
import org.slf4j.LoggerFactory
import org.springframework.http.HttpStatus
import org.springframework.stereotype.Service
import org.springframework.transaction.annotation.Transactional
import java.math.BigDecimal
import java.time.LocalDateTime
import java.time.ZoneOffset
import java.util.UUID

@Service
class JobOtpVerificationService(
    private val properties: JobOtpProperties,
    private val policy: JobOtpPolicy,
    private val authorizationService: JobOtpAuthorizationService,
    private val rateLimitService: JobOtpRateLimitService,
    private val orderRepository: OrderRepository,
    private val jobAssignmentRepository: JobAssignmentRepository,
    private val challengeRepository: JobOtpChallengeRepository,
    private val lockoutRepository: JobOtpLockoutRepository,
    private val otpHasher: OtpHasher,
    private val walletService: WalletService,
    private val auditService: JobOtpAuditService,
    private val clockProvider: ClockProvider
) {
    private val logger = LoggerFactory.getLogger(JobOtpVerificationService::class.java)

    /**
     * Atomically verifies an OTP challenge and transitions the booking state.
     * Returns a typed result without throwing on business failures so failed-attempt
     * and lockout counters commit cleanly.
     */
    @Transactional
    fun verifyOtp(
        orderId: String,
        technicianUid: String,
        purpose: JobOtpPurpose,
        challengeId: UUID,
        otp: String
    ): OtpVerificationResult {
        if (!rateLimitService.tryConsume(
                bucketKey = "verify:$technicianUid:$orderId:${purpose.name}",
                maxRequests = properties.rateLimit.verifyMaxRequests,
                window = properties.rateLimit.verifyWindow
            )
        ) {
            return OtpVerificationResult.Failure(
                SimpleJobOtpError(HttpStatus.TOO_MANY_REQUESTS, ErrorCode.OTP_RATE_LIMITED, "Too many verification attempts")
            )
        }

        // Lock ordering: 1. Order -> 2. Challenge -> 3. Lockout
        val auth = authorizationService.lockOrderForTechnician(orderId, technicianUid)
        if (auth is JobOtpAuthorizationService.EitherOrderOrError.Err) {
            return OtpVerificationResult.Failure(auth.error)
        }
        val (order, assignment) = (auth as JobOtpAuthorizationService.EitherOrderOrError.Ok).value

        if (purpose == JobOtpPurpose.JOB_COMPLETION && order.hasActiveDispute) {
            return OtpVerificationResult.Failure(
                SimpleJobOtpError(HttpStatus.CONFLICT, ErrorCode.INVALID_JOB_STATE, "Booking has an active customer dispute")
            )
        }

        if (!policy.isOrderStateValidFor(purpose, order.status)) {
            return OtpVerificationResult.Failure(
                SimpleJobOtpError(
                    HttpStatus.CONFLICT,
                    ErrorCode.INVALID_JOB_STATE,
                    "Booking status ${order.status} does not allow ${purpose.name} verification"
                )
            )
        }

        val challenge = challengeRepository.findByIdForUpdate(challengeId)
            ?: return OtpVerificationResult.Failure(
                SimpleJobOtpError(HttpStatus.BAD_REQUEST, ErrorCode.INVALID_OTP, "Invalid OTP challenge")
            )

        if (challenge.orderId != order.orderId || challenge.assignmentId != assignment.id || challenge.purpose != purpose) {
            return OtpVerificationResult.Failure(
                SimpleJobOtpError(HttpStatus.BAD_REQUEST, ErrorCode.INVALID_OTP, "OTP challenge does not match this booking or purpose")
            )
        }

        val now = clockProvider.now()
        val lockoutId = JobOtpLockoutId(order.orderId, purpose)
        val lockout = lockoutRepository.findByIdForUpdate(lockoutId)
            ?: JobOtpLockout(id = lockoutId)

        if (challenge.status == JobOtpStatus.VERIFIED) {
            return OtpVerificationResult.Failure(
                SimpleJobOtpError(HttpStatus.CONFLICT, ErrorCode.OTP_ALREADY_VERIFIED, "OTP challenge has already been verified")
            )
        }

        if (challenge.status == JobOtpStatus.LOCKED || policy.isLocked(lockout, now)) {
            return OtpVerificationResult.Failure(
                SimpleJobOtpError(
                    HttpStatus.LOCKED,
                    ErrorCode.OTP_LOCKED,
                    "OTP verification is locked due to too many failed attempts",
                    remainingAttempts = 0,
                    lockedUntil = lockout.lockedUntil
                )
            )
        }

        if (challenge.status != JobOtpStatus.ACTIVE) {
            return OtpVerificationResult.Failure(
                SimpleJobOtpError(HttpStatus.CONFLICT, ErrorCode.INVALID_JOB_STATE, "OTP challenge is ${challenge.status}")
            )
        }

        if (policy.isExpired(challenge, now)) {
            challenge.status = JobOtpStatus.EXPIRED
            challenge.updatedAt = now
            challengeRepository.save(challenge)
            return OtpVerificationResult.Failure(
                SimpleJobOtpError(HttpStatus.BAD_REQUEST, ErrorCode.OTP_EXPIRED, "OTP has expired")
            )
        }

        val isMatch = otpHasher.verify(
            challengeId = challenge.id,
            orderId = order.orderId,
            purpose = purpose,
            otp = otp,
            expectedHash = challenge.otpHash,
            keyVersion = challenge.hmacKeyVersion
        )

        if (!isMatch) {
            challenge.attempts += 1
            challenge.updatedAt = now

            lockout.failedAttempts += 1
            lockout.lastFailedAt = now
            lockout.updatedAt = now

            val failedEventType = when (purpose) {
                JobOtpPurpose.JOB_START -> LifecycleEventType.JOB_START_OTP_FAILED
                JobOtpPurpose.JOB_COMPLETION -> LifecycleEventType.JOB_COMPLETION_OTP_FAILED
            }
            auditService.record(
                orderId = order.orderId,
                actorUid = technicianUid,
                actorType = ActorType.TECHNICIAN,
                eventType = failedEventType,
                challengeId = challenge.id,
                metadata = "attempt=${challenge.attempts},bookingFailedAttempts=${lockout.failedAttempts}"
            )

            val shouldLock = challenge.attempts >= challenge.maxAttempts ||
                lockout.failedAttempts >= properties.maxAttempts

            if (shouldLock) {
                val lockedUntil = now.plus(properties.lockDuration)
                challenge.status = JobOtpStatus.LOCKED
                lockout.lockedUntil = lockedUntil
                challengeRepository.save(challenge)
                lockoutRepository.save(lockout)

                auditService.record(
                    orderId = order.orderId,
                    actorUid = technicianUid,
                    actorType = ActorType.SYSTEM,
                    eventType = LifecycleEventType.JOB_OTP_LOCKED,
                    challengeId = challenge.id,
                    metadata = "purpose=${purpose.name},lockedUntil=$lockedUntil"
                )

                logger.warn("Locked {} OTP for orderId={} challengeId={}", purpose, order.orderId, challenge.id)
                return OtpVerificationResult.Failure(
                    SimpleJobOtpError(
                        HttpStatus.LOCKED,
                        ErrorCode.OTP_LOCKED,
                        "Maximum OTP attempts exceeded. Verification is temporarily locked.",
                        remainingAttempts = 0,
                        lockedUntil = lockedUntil
                    )
                )
            }

            challengeRepository.save(challenge)
            lockoutRepository.save(lockout)
            val remaining = (challenge.maxAttempts - challenge.attempts).coerceAtLeast(0)
            logger.warn("Invalid {} OTP attempt for orderId={} remaining={}", purpose, order.orderId, remaining)
            return OtpVerificationResult.Failure(
                SimpleJobOtpError(
                    HttpStatus.BAD_REQUEST,
                    ErrorCode.INVALID_OTP,
                    "Invalid OTP provided ($remaining attempts remaining)",
                    remainingAttempts = remaining
                )
            )
        }

        // Valid OTP: mark challenge VERIFIED, reset booking lockout, and transition booking atomically
        challenge.status = JobOtpStatus.VERIFIED
        challenge.verifiedAt = now
        challenge.updatedAt = now
        challengeRepository.save(challenge)

        lockout.failedAttempts = 0
        lockout.lockedUntil = null
        lockout.updatedAt = now
        lockoutRepository.save(lockout)

        val previousStatus = order.status.name
        val newStatus = when (purpose) {
            JobOtpPurpose.JOB_START -> {
                order.status = OrderStatus.IN_PROGRESS
                orderRepository.save(order)
                OrderStatus.IN_PROGRESS
            }
            JobOtpPurpose.JOB_COMPLETION -> {
                order.status = OrderStatus.COMPLETED
                order.completedAt = LocalDateTime.ofInstant(now, ZoneOffset.UTC)
                orderRepository.save(order)

                assignment.status = "COMPLETED"
                assignment.completedAt = LocalDateTime.ofInstant(now, ZoneOffset.UTC)
                jobAssignmentRepository.save(assignment)

                walletService.recordJobEarning(
                    technicianUid = technicianUid,
                    orderId = order.orderId,
                    jobTitle = order.productTitle,
                    totalAmount = BigDecimal(order.totalAmount),
                    commissionAmount = BigDecimal.ZERO
                )
                OrderStatus.COMPLETED
            }
        }

        val verifiedEventType = when (purpose) {
            JobOtpPurpose.JOB_START -> LifecycleEventType.JOB_START_OTP_VERIFIED
            JobOtpPurpose.JOB_COMPLETION -> LifecycleEventType.JOB_COMPLETION_OTP_VERIFIED
        }
        auditService.record(
            orderId = order.orderId,
            actorUid = technicianUid,
            actorType = ActorType.TECHNICIAN,
            eventType = verifiedEventType,
            previousStatus = previousStatus,
            newStatus = newStatus.name,
            challengeId = challenge.id
        )

        logger.info("Verified {} OTP for orderId={} -> {}", purpose, order.orderId, newStatus)
        return OtpVerificationResult.Success(
            orderId = order.orderId,
            bookingStatus = newStatus,
            challengeId = challenge.id,
            purpose = purpose,
            verifiedAt = now
        )
    }
}
