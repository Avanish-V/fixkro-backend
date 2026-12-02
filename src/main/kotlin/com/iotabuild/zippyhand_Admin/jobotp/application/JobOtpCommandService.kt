package com.iotabuild.zippyhand_Admin.jobotp.application

import com.iotabuild.zippyhand_Admin.common.exception.ErrorCode
import com.iotabuild.zippyhand_Admin.common.time.ClockProvider
import com.iotabuild.zippyhand_Admin.jobotp.config.JobOtpProperties
import com.iotabuild.zippyhand_Admin.jobotp.domain.model.*
import com.iotabuild.zippyhand_Admin.jobotp.domain.policy.JobOtpPolicy
import com.iotabuild.zippyhand_Admin.jobotp.domain.port.OtpEncryptor
import com.iotabuild.zippyhand_Admin.jobotp.domain.port.OtpGenerator
import com.iotabuild.zippyhand_Admin.jobotp.domain.port.OtpHasher
import com.iotabuild.zippyhand_Admin.jobotp.infrastructure.persistence.*
import com.iotabuild.zippyhand_Admin.order.entity.OrderStatus
import com.iotabuild.zippyhand_Admin.order.repository.OrderRepository
import org.slf4j.LoggerFactory
import org.springframework.http.HttpStatus
import org.springframework.stereotype.Service
import org.springframework.transaction.annotation.Transactional
import java.util.UUID

@Service
class JobOtpCommandService(
    private val properties: JobOtpProperties,
    private val policy: JobOtpPolicy,
    private val authorizationService: JobOtpAuthorizationService,
    private val rateLimitService: JobOtpRateLimitService,
    private val orderRepository: OrderRepository,
    private val challengeRepository: JobOtpChallengeRepository,
    private val lockoutRepository: JobOtpLockoutRepository,
    private val deliveryAttemptRepository: JobOtpDeliveryAttemptRepository,
    private val outboxRepository: JobOtpOutboxRepository,
    private val otpGenerator: OtpGenerator,
    private val otpHasher: OtpHasher,
    private val otpEncryptor: OtpEncryptor,
    private val auditService: JobOtpAuditService,
    private val clockProvider: ClockProvider
) {
    private val logger = LoggerFactory.getLogger(JobOtpCommandService::class.java)

    @Transactional
    fun initiateStartOtp(orderId: String, technicianUid: String): ChallengeInitiationResult {
        if (!rateLimitService.tryConsume(
                bucketKey = "init:$technicianUid:$orderId:JOB_START",
                maxRequests = properties.rateLimit.initiationMaxRequests,
                window = properties.rateLimit.initiationWindow
            )
        ) {
            return ChallengeInitiationResult.Failure(
                SimpleJobOtpError(HttpStatus.TOO_MANY_REQUESTS, ErrorCode.OTP_RATE_LIMITED, "Too many OTP initiation requests")
            )
        }

        val auth = authorizationService.lockOrderForTechnician(orderId, technicianUid)
        if (auth is JobOtpAuthorizationService.EitherOrderOrError.Err) {
            return ChallengeInitiationResult.Failure(auth.error)
        }
        val (order, assignment) = (auth as JobOtpAuthorizationService.EitherOrderOrError.Ok).value

        if (order.status != OrderStatus.ASSIGNED) {
            return ChallengeInitiationResult.Failure(
                SimpleJobOtpError(
                    HttpStatus.CONFLICT,
                    ErrorCode.INVALID_JOB_STATE,
                    "Start OTP can only be requested when booking is ASSIGNED (current state: ${order.status})"
                )
            )
        }

        return getOrCreateChallenge(order.orderId, assignment.id!!, technicianUid, JobOtpPurpose.JOB_START)
    }

    @Transactional
    fun initiateCompletionOtp(orderId: String, technicianUid: String): ChallengeInitiationResult {
        if (!rateLimitService.tryConsume(
                bucketKey = "init:$technicianUid:$orderId:JOB_COMPLETION",
                maxRequests = properties.rateLimit.initiationMaxRequests,
                window = properties.rateLimit.initiationWindow
            )
        ) {
            return ChallengeInitiationResult.Failure(
                SimpleJobOtpError(HttpStatus.TOO_MANY_REQUESTS, ErrorCode.OTP_RATE_LIMITED, "Too many OTP initiation requests")
            )
        }

        val auth = authorizationService.lockOrderForTechnician(orderId, technicianUid)
        if (auth is JobOtpAuthorizationService.EitherOrderOrError.Err) {
            return ChallengeInitiationResult.Failure(auth.error)
        }
        val (order, assignment) = (auth as JobOtpAuthorizationService.EitherOrderOrError.Ok).value

        if (order.hasActiveDispute) {
            return ChallengeInitiationResult.Failure(
                SimpleJobOtpError(
                    HttpStatus.CONFLICT,
                    ErrorCode.INVALID_JOB_STATE,
                    "Booking has an active customer dispute and cannot be completed"
                )
            )
        }

        if (order.status != OrderStatus.IN_PROGRESS) {
            return ChallengeInitiationResult.Failure(
                SimpleJobOtpError(
                    HttpStatus.CONFLICT,
                    ErrorCode.INVALID_JOB_STATE,
                    "Completion OTP can only be requested when booking is IN_PROGRESS (current state: ${order.status})"
                )
            )
        }

        return getOrCreateChallenge(order.orderId, assignment.id!!, technicianUid, JobOtpPurpose.JOB_COMPLETION)
    }

    @Transactional
    fun resendActiveOtp(orderId: String, customerUid: String): ResendOtpResult {
        if (!rateLimitService.tryConsume(
                bucketKey = "resend:$customerUid:$orderId",
                maxRequests = properties.rateLimit.resendMaxRequests,
                window = properties.rateLimit.resendWindow
            )
        ) {
            return ResendOtpResult.Failure(
                SimpleJobOtpError(HttpStatus.TOO_MANY_REQUESTS, ErrorCode.OTP_RATE_LIMITED, "Resend rate limit exceeded")
            )
        }

        val auth = authorizationService.lockOrderForCustomer(orderId, customerUid)
        if (auth is JobOtpAuthorizationService.EitherOrderOrError.Err) {
            return ResendOtpResult.Failure(auth.error)
        }
        val order = (auth as JobOtpAuthorizationService.EitherOrderOrError.Ok).value

        val purpose = when (order.status) {
            OrderStatus.ASSIGNED -> JobOtpPurpose.JOB_START
            OrderStatus.IN_PROGRESS -> JobOtpPurpose.JOB_COMPLETION
            else -> return ResendOtpResult.Failure(
                SimpleJobOtpError(HttpStatus.CONFLICT, ErrorCode.INVALID_JOB_STATE, "No active OTP phase for booking status ${order.status}")
            )
        }

        val now = clockProvider.now()
        val lockout = lockoutRepository.findByIdForUpdate(JobOtpLockoutId(order.orderId, purpose))
        if (policy.isLocked(lockout, now)) {
            return ResendOtpResult.Failure(
                SimpleJobOtpError(
                    HttpStatus.LOCKED,
                    ErrorCode.OTP_LOCKED,
                    "OTP verification is temporarily locked",
                    lockedUntil = lockout?.lockedUntil
                )
            )
        }

        val challenge = challengeRepository.findActiveForUpdate(order.orderId, purpose)
            ?: return ResendOtpResult.Failure(
                SimpleJobOtpError(HttpStatus.CONFLICT, ErrorCode.INVALID_JOB_STATE, "No active OTP challenge exists")
            )

        if (policy.isExpired(challenge, now)) {
            challenge.status = JobOtpStatus.EXPIRED
            challenge.updatedAt = now
            challengeRepository.save(challenge)
            return ResendOtpResult.Failure(
                SimpleJobOtpError(HttpStatus.BAD_REQUEST, ErrorCode.OTP_EXPIRED, "OTP challenge has expired")
            )
        }

        when (policy.canResend(challenge, now)) {
            JobOtpPolicy.ResendEligibility.COOLDOWN_ACTIVE -> return ResendOtpResult.Failure(
                SimpleJobOtpError(HttpStatus.TOO_MANY_REQUESTS, ErrorCode.OTP_RATE_LIMITED, "Please wait before requesting another resend")
            )
            JobOtpPolicy.ResendEligibility.LIMIT_EXCEEDED -> return ResendOtpResult.Failure(
                SimpleJobOtpError(HttpStatus.TOO_MANY_REQUESTS, ErrorCode.OTP_RATE_LIMITED, "Maximum resend attempts reached for this OTP")
            )
            JobOtpPolicy.ResendEligibility.ALLOWED -> Unit
        }

        challenge.resendCount += 1
        challenge.lastSentAt = now
        challenge.updatedAt = now
        challengeRepository.save(challenge)

        outboxRepository.save(
            JobOtpOutboxEvent(
                eventType = "${purpose.name}_OTP_RESEND",
                aggregateId = challenge.id,
                orderId = order.orderId,
                status = OutboxStatus.PENDING,
                nextAttemptAt = now,
                createdAt = now
            )
        )

        auditService.record(
            orderId = order.orderId,
            actorUid = customerUid,
            actorType = ActorType.CUSTOMER,
            eventType = LifecycleEventType.JOB_OTP_RESENT,
            challengeId = challenge.id,
            metadata = "purpose=${purpose.name},resendCount=${challenge.resendCount}"
        )

        return ResendOtpResult.Success(
            challengeId = challenge.id,
            purpose = purpose,
            expiresAt = challenge.expiresAt,
            resendCount = challenge.resendCount,
            maxResends = properties.maxResends,
            nextResendAvailableAt = now.plus(properties.resendCooldown)
        )
    }

    @Transactional
    fun revokeActiveChallengesForOrder(
        orderId: String,
        actorUid: String,
        actorType: ActorType,
        reasonEventType: LifecycleEventType
    ) {
        val activeChallenges = challengeRepository.findAllActiveByOrderIdForUpdate(orderId)
        if (activeChallenges.isEmpty()) return

        val now = clockProvider.now()
        activeChallenges.forEach { challenge ->
            challenge.status = JobOtpStatus.REVOKED
            challenge.updatedAt = now
            challengeRepository.save(challenge)

            auditService.record(
                orderId = orderId,
                actorUid = actorUid,
                actorType = actorType,
                eventType = LifecycleEventType.JOB_OTP_REVOKED,
                challengeId = challenge.id,
                metadata = "reason=${reasonEventType.name},purpose=${challenge.purpose.name}"
            )
        }
    }

    private fun getOrCreateChallenge(
        orderId: String,
        assignmentId: Long,
        technicianUid: String,
        purpose: JobOtpPurpose
    ): ChallengeInitiationResult {
        val now = clockProvider.now()
        val lockout = lockoutRepository.findByIdForUpdate(JobOtpLockoutId(orderId, purpose))
        if (policy.isLocked(lockout, now)) {
            return ChallengeInitiationResult.Failure(
                SimpleJobOtpError(
                    HttpStatus.LOCKED,
                    ErrorCode.OTP_LOCKED,
                    "Too many failed OTP attempts. Please try again later.",
                    lockedUntil = lockout?.lockedUntil
                )
            )
        }

        val existing = challengeRepository.findActiveForUpdate(orderId, purpose)
        if (existing != null) {
            if (!policy.isExpired(existing, now) && existing.assignmentId == assignmentId) {
                return ChallengeInitiationResult.Success(
                    challengeId = existing.id,
                    purpose = existing.purpose,
                    status = existing.status,
                    expiresAt = existing.expiresAt,
                    created = false
                )
            }
            existing.status = if (policy.isExpired(existing, now)) JobOtpStatus.EXPIRED else JobOtpStatus.REVOKED
            existing.updatedAt = now
            challengeRepository.saveAndFlush(existing)
        }

        val challengeId = UUID.randomUUID()
        val plainOtp = otpGenerator.generate()
        val otpHash = otpHasher.hash(challengeId, orderId, purpose, plainOtp)
        val encrypted = otpEncryptor.encrypt(challengeId, orderId, purpose, plainOtp)
        val expiresAt = now.plus(properties.expiry)

        val challenge = challengeRepository.save(
            JobOtpChallenge(
                id = challengeId,
                orderId = orderId,
                assignmentId = assignmentId,
                purpose = purpose,
                otpHash = otpHash,
                otpEncrypted = encrypted.ciphertextBase64,
                encryptionNonce = encrypted.nonceBase64,
                keyVersion = encrypted.keyVersion,
                hmacKeyVersion = otpHasher.currentKeyVersion(),
                status = JobOtpStatus.ACTIVE,
                expiresAt = expiresAt,
                attempts = 0,
                maxAttempts = properties.maxAttempts,
                resendCount = 0,
                lastSentAt = now,
                createdAt = now,
                updatedAt = now
            )
        )

        deliveryAttemptRepository.save(
            JobOtpDeliveryAttempt(
                challengeId = challenge.id,
                channel = DeliveryChannel.IN_APP,
                deliveryStatus = DeliveryStatus.DELIVERED,
                createdAt = now,
                deliveredAt = now
            )
        )

        outboxRepository.save(
            JobOtpOutboxEvent(
                eventType = "${purpose.name}_OTP_CREATED",
                aggregateId = challenge.id,
                orderId = orderId,
                status = OutboxStatus.PENDING,
                nextAttemptAt = now,
                createdAt = now
            )
        )

        val eventType = when (purpose) {
            JobOtpPurpose.JOB_START -> LifecycleEventType.JOB_START_OTP_CREATED
            JobOtpPurpose.JOB_COMPLETION -> LifecycleEventType.JOB_COMPLETION_OTP_CREATED
        }
        auditService.record(
            orderId = orderId,
            actorUid = technicianUid,
            actorType = ActorType.TECHNICIAN,
            eventType = eventType,
            challengeId = challenge.id,
            metadata = "purpose=${purpose.name}"
        )

        logger.info("Created {} OTP challengeId={} for orderId={}", purpose, challenge.id, orderId)
        return ChallengeInitiationResult.Success(
            challengeId = challenge.id,
            purpose = challenge.purpose,
            status = challenge.status,
            expiresAt = challenge.expiresAt,
            created = true
        )
    }
}
