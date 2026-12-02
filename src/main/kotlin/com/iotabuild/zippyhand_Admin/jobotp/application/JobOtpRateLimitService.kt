package com.iotabuild.zippyhand_Admin.jobotp.application

import com.iotabuild.zippyhand_Admin.common.time.ClockProvider
import com.iotabuild.zippyhand_Admin.jobotp.domain.model.JobOtpRateLimitBucket
import com.iotabuild.zippyhand_Admin.jobotp.infrastructure.persistence.JobOtpRateLimitRepository
import org.springframework.dao.DataIntegrityViolationException
import org.springframework.stereotype.Service
import org.springframework.transaction.annotation.Propagation
import org.springframework.transaction.annotation.Transactional
import java.time.Duration

@Service
class JobOtpRateLimitService(
    private val repository: JobOtpRateLimitRepository,
    private val clockProvider: ClockProvider
) {
    /**
     * Persistent, multi-instance safe rate-limit check.
     * Uses REQUIRES_NEW so counters persist even if the caller returns an HTTP error.
     */
    @Transactional(propagation = Propagation.REQUIRES_NEW)
    fun tryConsume(bucketKey: String, maxRequests: Int, window: Duration): Boolean {
        val now = clockProvider.now()
        var bucket = repository.findByKeyForUpdate(bucketKey)
        if (bucket == null) {
            return try {
                repository.saveAndFlush(
                    JobOtpRateLimitBucket(
                        bucketKey = bucketKey,
                        requestCount = 1,
                        windowStart = now,
                        updatedAt = now
                    )
                )
                true
            } catch (_: DataIntegrityViolationException) {
                bucket = repository.findByKeyForUpdate(bucketKey) ?: return false
                updateBucket(bucket, maxRequests, window, now)
            }
        }
        return updateBucket(bucket, maxRequests, window, now)
    }

    private fun updateBucket(
        bucket: JobOtpRateLimitBucket,
        maxRequests: Int,
        window: Duration,
        now: java.time.Instant
    ): Boolean {
        if (!bucket.windowStart.plus(window).isAfter(now)) {
            bucket.windowStart = now
            bucket.requestCount = 1
            bucket.updatedAt = now
            repository.save(bucket)
            return true
        }
        if (bucket.requestCount >= maxRequests) {
            return false
        }
        bucket.requestCount += 1
        bucket.updatedAt = now
        repository.save(bucket)
        return true
    }
}
