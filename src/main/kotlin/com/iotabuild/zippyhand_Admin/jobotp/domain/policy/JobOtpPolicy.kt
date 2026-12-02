package com.iotabuild.zippyhand_Admin.jobotp.domain.policy

import com.iotabuild.zippyhand_Admin.jobotp.config.JobOtpProperties
import com.iotabuild.zippyhand_Admin.jobotp.domain.model.JobOtpChallenge
import com.iotabuild.zippyhand_Admin.jobotp.domain.model.JobOtpLockout
import com.iotabuild.zippyhand_Admin.jobotp.domain.model.JobOtpPurpose
import com.iotabuild.zippyhand_Admin.order.entity.OrderStatus
import org.springframework.stereotype.Component
import java.time.Instant

@Component
class JobOtpPolicy(
    private val properties: JobOtpProperties
) {
    fun expectedOrderStatusFor(purpose: JobOtpPurpose): OrderStatus {
        return when (purpose) {
            JobOtpPurpose.JOB_START -> OrderStatus.ASSIGNED
            JobOtpPurpose.JOB_COMPLETION -> OrderStatus.IN_PROGRESS
        }
    }

    fun verifiedOrderStatusFor(purpose: JobOtpPurpose): OrderStatus {
        return when (purpose) {
            JobOtpPurpose.JOB_START -> OrderStatus.IN_PROGRESS
            JobOtpPurpose.JOB_COMPLETION -> OrderStatus.COMPLETED
        }
    }

    fun isOrderStateValidFor(purpose: JobOtpPurpose, status: OrderStatus): Boolean {
        return status == expectedOrderStatusFor(purpose)
    }

    fun isLocked(lockout: JobOtpLockout?, now: Instant): Boolean {
        val lockedUntil = lockout?.lockedUntil ?: return false
        return lockedUntil.isAfter(now)
    }

    fun isExpired(challenge: JobOtpChallenge, now: Instant): Boolean {
        return !challenge.expiresAt.isAfter(now)
    }

    fun canResend(challenge: JobOtpChallenge, now: Instant): ResendEligibility {
        if (challenge.resendCount >= properties.maxResends) {
            return ResendEligibility.LIMIT_EXCEEDED
        }
        val lastSent = challenge.lastSentAt
        if (lastSent != null && lastSent.plus(properties.resendCooldown).isAfter(now)) {
            return ResendEligibility.COOLDOWN_ACTIVE
        }
        return ResendEligibility.ALLOWED
    }

    fun remainingSeconds(expiresAt: Instant, now: Instant): Long {
        val diff = expiresAt.epochSecond - now.epochSecond
        return if (diff > 0) diff else 0L
    }

    enum class ResendEligibility {
        ALLOWED,
        COOLDOWN_ACTIVE,
        LIMIT_EXCEEDED
    }
}
