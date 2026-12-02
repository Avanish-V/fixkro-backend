package com.iotabuild.zippyhand_Admin.jobotp.application

import com.iotabuild.zippyhand_Admin.common.time.ClockProvider
import com.iotabuild.zippyhand_Admin.jobotp.infrastructure.persistence.JobOtpChallengeRepository
import net.javacrumbs.shedlock.spring.annotation.SchedulerLock
import org.slf4j.LoggerFactory
import org.springframework.scheduling.annotation.Scheduled
import org.springframework.stereotype.Component
import org.springframework.transaction.annotation.Transactional
import java.time.Duration

@Component
class JobOtpCleanupScheduler(
    private val challengeRepository: JobOtpChallengeRepository,
    private val clockProvider: ClockProvider
) {
    private val logger = LoggerFactory.getLogger(JobOtpCleanupScheduler::class.java)

    @Scheduled(fixedDelay = 60_000)
    @SchedulerLock(name = "expireStaleJobOtpChallenges", lockAtMostFor = "5m", lockAtLeastFor = "30s")
    @Transactional
    fun expireStaleChallenges() {
        val now = clockProvider.now()
        val expiredCount = challengeRepository.expireStaleChallenges(now)
        if (expiredCount > 0) {
            logger.info("Expired {} stale job OTP challenges", expiredCount)
        }
    }

    @Scheduled(cron = "0 0 3 * * *")
    @SchedulerLock(name = "purgeOldInactiveJobOtpChallenges", lockAtMostFor = "15m", lockAtLeastFor = "1m")
    @Transactional
    fun purgeOldInactiveChallenges() {
        val cutoff = clockProvider.now().minus(Duration.ofDays(30))
        val deletedCount = challengeRepository.deleteOldInactiveChallenges(cutoff)
        if (deletedCount > 0) {
            logger.info("Purged {} old inactive job OTP challenges", deletedCount)
        }
    }
}
