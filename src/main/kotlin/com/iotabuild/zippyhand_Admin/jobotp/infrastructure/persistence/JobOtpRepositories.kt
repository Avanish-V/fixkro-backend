package com.iotabuild.zippyhand_Admin.jobotp.infrastructure.persistence

import com.iotabuild.zippyhand_Admin.jobotp.domain.model.*
import jakarta.persistence.LockModeType
import org.springframework.data.domain.Pageable
import org.springframework.data.jpa.repository.JpaRepository
import org.springframework.data.jpa.repository.Lock
import org.springframework.data.jpa.repository.Modifying
import org.springframework.data.jpa.repository.Query
import org.springframework.data.repository.query.Param
import org.springframework.stereotype.Repository
import java.time.Instant
import java.util.UUID

@Repository
interface JobOtpChallengeRepository : JpaRepository<JobOtpChallenge, UUID> {

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("SELECT c FROM JobOtpChallenge c WHERE c.id = :id")
    fun findByIdForUpdate(@Param("id") id: UUID): JobOtpChallenge?

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("SELECT c FROM JobOtpChallenge c WHERE c.orderId = :orderId AND c.purpose = :purpose AND c.status = 'ACTIVE'")
    fun findActiveForUpdate(
        @Param("orderId") orderId: String,
        @Param("purpose") purpose: JobOtpPurpose
    ): JobOtpChallenge?

    @Query("SELECT c FROM JobOtpChallenge c WHERE c.orderId = :orderId AND c.purpose = :purpose AND c.status = 'ACTIVE'")
    fun findActive(
        @Param("orderId") orderId: String,
        @Param("purpose") purpose: JobOtpPurpose
    ): JobOtpChallenge?

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("SELECT c FROM JobOtpChallenge c WHERE c.orderId = :orderId AND c.status = 'ACTIVE'")
    fun findAllActiveByOrderIdForUpdate(@Param("orderId") orderId: String): List<JobOtpChallenge>

    @Modifying
    @Query("UPDATE JobOtpChallenge c SET c.status = 'EXPIRED', c.updatedAt = :now WHERE c.status = 'ACTIVE' AND c.expiresAt <= :now")
    fun expireStaleChallenges(@Param("now") now: Instant): Int

    @Modifying
    @Query("DELETE FROM JobOtpChallenge c WHERE c.status IN ('EXPIRED', 'REVOKED') AND c.updatedAt < :cutoff")
    fun deleteOldInactiveChallenges(@Param("cutoff") cutoff: Instant): Int
}

@Repository
interface JobOtpLockoutRepository : JpaRepository<JobOtpLockout, JobOtpLockoutId> {

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("SELECT l FROM JobOtpLockout l WHERE l.id = :id")
    fun findByIdForUpdate(@Param("id") id: JobOtpLockoutId): JobOtpLockout?
}

@Repository
interface JobOtpDeliveryAttemptRepository : JpaRepository<JobOtpDeliveryAttempt, UUID> {
    fun findAllByChallengeIdOrderByCreatedAtDesc(challengeId: UUID): List<JobOtpDeliveryAttempt>
    fun findByProviderMessageId(providerMessageId: String): JobOtpDeliveryAttempt?
}

@Repository
interface JobOtpOutboxRepository : JpaRepository<JobOtpOutboxEvent, UUID> {

    @Query(
        value = """
            SELECT * FROM job_otp_outbox
            WHERE status = 'PENDING' AND next_attempt_at <= :now
            ORDER BY created_at ASC
            LIMIT :limit
            FOR UPDATE SKIP LOCKED
        """,
        nativeQuery = true
    )
    fun claimPendingBatch(@Param("now") now: Instant, @Param("limit") limit: Int): List<JobOtpOutboxEvent>
}

@Repository
interface JobOtpIdempotencyRepository : JpaRepository<JobOtpIdempotencyRecord, UUID> {
    fun findByActorUidAndOrderIdAndOperationAndIdempotencyKey(
        actorUid: String,
        orderId: String,
        operation: String,
        idempotencyKey: String
    ): JobOtpIdempotencyRecord?
}

@Repository
interface JobOtpRateLimitRepository : JpaRepository<JobOtpRateLimitBucket, String> {

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("SELECT b FROM JobOtpRateLimitBucket b WHERE b.bucketKey = :key")
    fun findByKeyForUpdate(@Param("key") key: String): JobOtpRateLimitBucket?
}

@Repository
interface BookingLifecycleEventRepository : JpaRepository<BookingLifecycleEvent, UUID> {
    fun findByOrderIdOrderByCreatedAtAsc(orderId: String, pageable: Pageable): List<BookingLifecycleEvent>
}
