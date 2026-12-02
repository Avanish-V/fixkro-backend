package com.iotabuild.zippyhand_Admin.jobotp

import com.iotabuild.zippyhand_Admin.common.time.ClockProvider
import com.iotabuild.zippyhand_Admin.jobs.entity.JobAssignment
import com.iotabuild.zippyhand_Admin.jobs.repository.JobAssignmentRepository
import com.iotabuild.zippyhand_Admin.jobotp.application.*
import com.iotabuild.zippyhand_Admin.jobotp.config.JobOtpProperties
import com.iotabuild.zippyhand_Admin.jobotp.domain.model.*
import com.iotabuild.zippyhand_Admin.jobotp.domain.policy.JobOtpPolicy
import com.iotabuild.zippyhand_Admin.jobotp.domain.port.EncryptedOtpPayload
import com.iotabuild.zippyhand_Admin.jobotp.domain.port.OtpEncryptor
import com.iotabuild.zippyhand_Admin.jobotp.domain.port.OtpGenerator
import com.iotabuild.zippyhand_Admin.jobotp.domain.port.OtpHasher
import com.iotabuild.zippyhand_Admin.jobotp.infrastructure.persistence.*
import com.iotabuild.zippyhand_Admin.order.entity.OrderEntity
import com.iotabuild.zippyhand_Admin.order.entity.OrderStatus
import com.iotabuild.zippyhand_Admin.order.repository.OrderRepository
import com.iotabuild.zippyhand_Admin.wallet.service.WalletService
import org.junit.jupiter.api.Assertions.*
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.mockito.kotlin.*
import java.time.Duration
import java.time.Instant
import java.time.temporal.ChronoUnit
import java.util.UUID

class JobOtpServiceUnitTest {

    private val properties = JobOtpProperties().apply {
        length = 6
        expiry = Duration.ofMinutes(10)
        maxAttempts = 5
        resendCooldown = Duration.ofSeconds(60)
        maxResends = 3
        lockDuration = Duration.ofMinutes(15)
        val key32 = java.util.Base64.getEncoder().encodeToString(ByteArray(32) { 1 })
        hmacKey = key32
        hmacKeyVersion = "v1"
        encryptionKey = key32
        encryptionKeyVersion = "v1"
    }

    private val policy = JobOtpPolicy(properties)
    private val authorizationService: JobOtpAuthorizationService = mock()
    private val rateLimitService: JobOtpRateLimitService = mock()
    private val orderRepository: OrderRepository = mock()
    private val jobAssignmentRepository: JobAssignmentRepository = mock()
    private val challengeRepository: JobOtpChallengeRepository = mock()
    private val lockoutRepository: JobOtpLockoutRepository = mock()
    private val deliveryAttemptRepository: JobOtpDeliveryAttemptRepository = mock()
    private val outboxRepository: JobOtpOutboxRepository = mock()
    private val otpGenerator: OtpGenerator = mock()
    private val otpHasher: OtpHasher = mock()
    private val otpEncryptor: OtpEncryptor = mock()
    private val auditService: JobOtpAuditService = mock()
    private val walletService: WalletService = mock()
    private val clockProvider: ClockProvider = mock()

    private val fixedNow = Instant.parse("2026-11-30T12:00:00Z")

    private lateinit var commandService: JobOtpCommandService
    private lateinit var verificationService: JobOtpVerificationService

    @BeforeEach
    fun setUp() {
        whenever(clockProvider.now()).thenReturn(fixedNow)
        whenever(rateLimitService.tryConsume(any(), any(), any())).thenReturn(true)

        commandService = JobOtpCommandService(
            properties = properties,
            policy = policy,
            authorizationService = authorizationService,
            rateLimitService = rateLimitService,
            orderRepository = orderRepository,
            challengeRepository = challengeRepository,
            lockoutRepository = lockoutRepository,
            deliveryAttemptRepository = deliveryAttemptRepository,
            outboxRepository = outboxRepository,
            otpGenerator = otpGenerator,
            otpHasher = otpHasher,
            otpEncryptor = otpEncryptor,
            auditService = auditService,
            clockProvider = clockProvider
        )

        verificationService = JobOtpVerificationService(
            properties = properties,
            policy = policy,
            authorizationService = authorizationService,
            rateLimitService = rateLimitService,
            orderRepository = orderRepository,
            jobAssignmentRepository = jobAssignmentRepository,
            challengeRepository = challengeRepository,
            lockoutRepository = lockoutRepository,
            otpHasher = otpHasher,
            walletService = walletService,
            auditService = auditService,
            clockProvider = clockProvider
        )
    }

    private fun sampleOrder(status: OrderStatus = OrderStatus.ASSIGNED): OrderEntity {
        return OrderEntity(
            id = 1L,
            customerId = "cust_123",
            orderId = "ORD12345",
            status = status,
            totalAmount = 500,
            productId = 1L,
            productTitle = "AC Repair",
            productImage = "img.png",
            price = 500,
            tax = 50,
            discount = 0,
            fullName = "John Doe",
            phone = "9876543210",
            addressLine1 = "Street 1",
            city = "City",
            state = "State",
            postalCode = "123456"
        )
    }

    private fun sampleAssignment(): JobAssignment {
        return JobAssignment(
            id = 100L,
            orderId = "ORD12345",
            professionalId = 200L,
            uid = "tech_123",
            status = "ACCEPTED"
        )
    }

    @Test
    fun `initiateStartOtp fails if order is not in ASSIGNED state`() {
        val order = sampleOrder(OrderStatus.COMPLETED)
        val assignment = sampleAssignment()

        whenever(authorizationService.lockOrderForTechnician("ORD12345", "tech_123"))
            .thenReturn(JobOtpAuthorizationService.EitherOrderOrError.Ok(Pair(order, assignment)))

        val result = commandService.initiateStartOtp("ORD12345", "tech_123")

        assertTrue(result is ChallengeInitiationResult.Failure)
    }

    @Test
    fun `initiateStartOtp succeeds when order is in ASSIGNED state`() {
        val order = sampleOrder(OrderStatus.ASSIGNED)
        val assignment = sampleAssignment()

        whenever(authorizationService.lockOrderForTechnician("ORD12345", "tech_123"))
            .thenReturn(JobOtpAuthorizationService.EitherOrderOrError.Ok(Pair(order, assignment)))
        whenever(lockoutRepository.findByIdForUpdate(JobOtpLockoutId("ORD12345", JobOtpPurpose.JOB_START)))
            .thenReturn(null)
        whenever(challengeRepository.findActiveForUpdate("ORD12345", JobOtpPurpose.JOB_START))
            .thenReturn(null)

        whenever(otpGenerator.generate()).thenReturn("123456")
        whenever(otpHasher.hash(any(), eq("ORD12345"), eq(JobOtpPurpose.JOB_START), eq("123456"))).thenReturn("hashed_otp")
        whenever(otpHasher.currentKeyVersion()).thenReturn("v1")
        whenever(otpEncryptor.encrypt(any(), eq("ORD12345"), eq(JobOtpPurpose.JOB_START), eq("123456")))
            .thenReturn(EncryptedOtpPayload("cipher", "nonce", "v1"))

        whenever(challengeRepository.save(any<JobOtpChallenge>())).thenAnswer { it.arguments[0] }

        val result = commandService.initiateStartOtp("ORD12345", "tech_123")

        assertTrue(result is ChallengeInitiationResult.Success)
        val success = result as ChallengeInitiationResult.Success
        assertEquals(JobOtpPurpose.JOB_START, success.purpose)
        assertTrue(success.created)
    }

    @Test
    fun `verifyOtp fails when OTP does not match and increments attempts`() {
        val order = sampleOrder(OrderStatus.ASSIGNED)
        val assignment = sampleAssignment()
        val challengeId = UUID.randomUUID()
        val challenge = JobOtpChallenge(
            id = challengeId,
            orderId = "ORD12345",
            assignmentId = 100L,
            purpose = JobOtpPurpose.JOB_START,
            otpHash = "correct_hash",
            otpEncrypted = "enc",
            encryptionNonce = "nonce",
            keyVersion = "v1",
            hmacKeyVersion = "v1",
            status = JobOtpStatus.ACTIVE,
            expiresAt = fixedNow.plus(10, ChronoUnit.MINUTES),
            attempts = 0,
            maxAttempts = 5
        )

        whenever(authorizationService.lockOrderForTechnician("ORD12345", "tech_123"))
            .thenReturn(JobOtpAuthorizationService.EitherOrderOrError.Ok(Pair(order, assignment)))
        whenever(challengeRepository.findByIdForUpdate(challengeId)).thenReturn(challenge)
        whenever(lockoutRepository.findByIdForUpdate(JobOtpLockoutId("ORD12345", JobOtpPurpose.JOB_START)))
            .thenReturn(null)
        whenever(otpHasher.verify(challengeId, "ORD12345", JobOtpPurpose.JOB_START, "000000", "correct_hash", "v1")).thenReturn(false)
        whenever(lockoutRepository.save(any<JobOtpLockout>())).thenAnswer { it.arguments[0] }
        whenever(challengeRepository.save(any<JobOtpChallenge>())).thenAnswer { it.arguments[0] }

        val result = verificationService.verifyOtp(
            orderId = "ORD12345",
            technicianUid = "tech_123",
            purpose = JobOtpPurpose.JOB_START,
            challengeId = challengeId,
            otp = "000000"
        )

        assertTrue(result is OtpVerificationResult.Failure)
        assertEquals(1, challenge.attempts)
    }

    @Test
    fun `verifyOtp transitions to IN_PROGRESS on successful start OTP verification`() {
        val order = sampleOrder(OrderStatus.ASSIGNED)
        val assignment = sampleAssignment()
        val challengeId = UUID.randomUUID()
        val challenge = JobOtpChallenge(
            id = challengeId,
            orderId = "ORD12345",
            assignmentId = 100L,
            purpose = JobOtpPurpose.JOB_START,
            otpHash = "correct_hash",
            otpEncrypted = "enc",
            encryptionNonce = "nonce",
            keyVersion = "v1",
            hmacKeyVersion = "v1",
            status = JobOtpStatus.ACTIVE,
            expiresAt = fixedNow.plus(10, ChronoUnit.MINUTES),
            attempts = 0,
            maxAttempts = 5
        )

        whenever(authorizationService.lockOrderForTechnician("ORD12345", "tech_123"))
            .thenReturn(JobOtpAuthorizationService.EitherOrderOrError.Ok(Pair(order, assignment)))
        whenever(challengeRepository.findByIdForUpdate(challengeId)).thenReturn(challenge)
        whenever(lockoutRepository.findByIdForUpdate(JobOtpLockoutId("ORD12345", JobOtpPurpose.JOB_START)))
            .thenReturn(null)
        whenever(otpHasher.verify(challengeId, "ORD12345", JobOtpPurpose.JOB_START, "123456", "correct_hash", "v1")).thenReturn(true)
        whenever(orderRepository.save(any<OrderEntity>())).thenAnswer { it.arguments[0] }
        whenever(challengeRepository.save(any<JobOtpChallenge>())).thenAnswer { it.arguments[0] }

        val result = verificationService.verifyOtp(
            orderId = "ORD12345",
            technicianUid = "tech_123",
            purpose = JobOtpPurpose.JOB_START,
            challengeId = challengeId,
            otp = "123456"
        )

        assertTrue(result is OtpVerificationResult.Success)
        assertEquals(JobOtpStatus.VERIFIED, challenge.status)
        assertEquals(OrderStatus.IN_PROGRESS, order.status)
        verify(auditService).record(
            orderId = eq("ORD12345"),
            actorUid = eq("tech_123"),
            actorType = eq(ActorType.TECHNICIAN),
            eventType = eq(LifecycleEventType.JOB_START_OTP_VERIFIED),
            previousStatus = eq("ASSIGNED"),
            newStatus = eq("IN_PROGRESS"),
            challengeId = eq(challengeId),
            metadata = anyOrNull()
        )
    }
}
