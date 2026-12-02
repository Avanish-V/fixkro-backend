package com.iotabuild.zippyhand_Admin.jobotp

import com.iotabuild.zippyhand_Admin.jobotp.config.JobOtpProperties
import com.iotabuild.zippyhand_Admin.jobotp.domain.model.*
import com.iotabuild.zippyhand_Admin.jobotp.domain.policy.JobOtpPolicy
import com.iotabuild.zippyhand_Admin.jobotp.domain.policy.JobOtpPolicy.ResendEligibility
import com.iotabuild.zippyhand_Admin.order.entity.OrderStatus
import org.junit.jupiter.api.Assertions.*
import org.junit.jupiter.api.Test
import java.time.Duration
import java.time.Instant
import java.time.temporal.ChronoUnit
import java.util.UUID

class JobOtpPolicyTest {

    private val properties = JobOtpProperties().apply {
        length = 6
        expiry = Duration.ofMinutes(10)
        maxAttempts = 5
        resendCooldown = Duration.ofSeconds(60)
        maxResends = 3
        lockDuration = Duration.ofMinutes(15)
    }

    private val policy = JobOtpPolicy(properties)
    private val now = Instant.parse("2026-11-30T12:00:00Z")

    private fun createChallenge(
        status: JobOtpStatus = JobOtpStatus.ACTIVE,
        expiresAt: Instant = now.plus(10, ChronoUnit.MINUTES),
        lastSentAt: Instant? = null,
        resendCount: Int = 0
    ) = JobOtpChallenge(
        id = UUID.randomUUID(),
        orderId = "ORD12345",
        assignmentId = 100L,
        purpose = JobOtpPurpose.JOB_START,
        otpHash = "hmac_value",
        otpEncrypted = "encrypted_value",
        encryptionNonce = "nonce",
        keyVersion = "v1",
        hmacKeyVersion = "v1",
        status = status,
        expiresAt = expiresAt,
        attempts = 0,
        maxAttempts = 5,
        resendCount = resendCount,
        lastSentAt = lastSentAt,
        createdAt = now.minus(2, ChronoUnit.MINUTES),
        updatedAt = now.minus(2, ChronoUnit.MINUTES)
    )

    @Test
    fun `isExpired returns true for past expiry`() {
        val expiredChallenge = createChallenge(expiresAt = now.minus(1, ChronoUnit.SECONDS))
        assertTrue(policy.isExpired(expiredChallenge, now))

        val activeChallenge = createChallenge(expiresAt = now.plus(5, ChronoUnit.MINUTES))
        assertFalse(policy.isExpired(activeChallenge, now))
    }

    @Test
    fun `isLocked correctly checks lockout expiration`() {
        val activeLockout = JobOtpLockout(
            id = JobOtpLockoutId("ORD12345", JobOtpPurpose.JOB_START),
            failedAttempts = 5,
            lockedUntil = now.plus(10, ChronoUnit.MINUTES)
        )
        assertTrue(policy.isLocked(activeLockout, now))

        val expiredLockout = JobOtpLockout(
            id = JobOtpLockoutId("ORD12345", JobOtpPurpose.JOB_START),
            failedAttempts = 5,
            lockedUntil = now.minus(1, ChronoUnit.MINUTES)
        )
        assertFalse(policy.isLocked(expiredLockout, now))
        assertFalse(policy.isLocked(null, now))
    }

    @Test
    fun `canResend enforces max resends and cooldown`() {
        val inCooldownChallenge = createChallenge(
            resendCount = 1,
            lastSentAt = now.minus(30, ChronoUnit.SECONDS)
        )

        // In cooldown: last sent 30s ago, cooldown is 60s
        val cooldownResult = policy.canResend(inCooldownChallenge, now)
        assertEquals(ResendEligibility.COOLDOWN_ACTIVE, cooldownResult)

        // Cooldown passed: last sent 70s ago
        val eligibleChallenge = createChallenge(
            resendCount = 1,
            lastSentAt = now.minus(70, ChronoUnit.SECONDS)
        )
        val eligibleResult = policy.canResend(eligibleChallenge, now)
        assertEquals(ResendEligibility.ALLOWED, eligibleResult)

        // Max resends exceeded
        val maxResentChallenge = createChallenge(
            resendCount = 3,
            lastSentAt = now.minus(100, ChronoUnit.SECONDS)
        )
        val maxResendResult = policy.canResend(maxResentChallenge, now)
        assertEquals(ResendEligibility.LIMIT_EXCEEDED, maxResendResult)
    }

    @Test
    fun `expectedOrderStatusFor matches spec lifecycle`() {
        assertEquals(OrderStatus.ASSIGNED, policy.expectedOrderStatusFor(JobOtpPurpose.JOB_START))
        assertEquals(OrderStatus.IN_PROGRESS, policy.expectedOrderStatusFor(JobOtpPurpose.JOB_COMPLETION))
    }

    @Test
    fun `remainingSeconds computes correctly`() {
        val future = now.plus(120, ChronoUnit.SECONDS)
        assertEquals(120L, policy.remainingSeconds(future, now))

        val past = now.minus(10, ChronoUnit.SECONDS)
        assertEquals(0L, policy.remainingSeconds(past, now))
    }
}
