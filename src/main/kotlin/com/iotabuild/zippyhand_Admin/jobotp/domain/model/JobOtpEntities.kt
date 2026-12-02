package com.iotabuild.zippyhand_Admin.jobotp.domain.model

import jakarta.persistence.*
import java.io.Serializable
import java.time.Instant
import java.util.UUID

@Entity
@Table(name = "job_otp_challenges")
class JobOtpChallenge(
    @Id
    val id: UUID = UUID.randomUUID(),

    @Column(name = "order_id", nullable = false)
    val orderId: String,

    @Column(name = "assignment_id", nullable = false)
    val assignmentId: Long,

    @Enumerated(EnumType.STRING)
    @Column(nullable = false)
    val purpose: JobOtpPurpose,

    @Column(name = "otp_hash", nullable = false, length = 128)
    val otpHash: String,

    @Column(name = "otp_encrypted", nullable = false, columnDefinition = "TEXT")
    val otpEncrypted: String,

    @Column(name = "encryption_nonce", nullable = false, length = 64)
    val encryptionNonce: String,

    @Column(name = "key_version", nullable = false, length = 30)
    val keyVersion: String,

    @Column(name = "hmac_key_version", nullable = false, length = 30)
    val hmacKeyVersion: String,

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 20)
    var status: JobOtpStatus = JobOtpStatus.ACTIVE,

    @Column(name = "expires_at", nullable = false)
    val expiresAt: Instant,

    @Column(nullable = false)
    var attempts: Int = 0,

    @Column(name = "max_attempts", nullable = false)
    val maxAttempts: Int = 5,

    @Column(name = "resend_count", nullable = false)
    var resendCount: Int = 0,

    @Column(name = "last_sent_at")
    var lastSentAt: Instant? = null,

    @Column(name = "verified_at")
    var verifiedAt: Instant? = null,

    @Column(name = "created_at", nullable = false, updatable = false)
    val createdAt: Instant = Instant.now(),

    @Column(name = "updated_at", nullable = false)
    var updatedAt: Instant = Instant.now()
)

@Embeddable
data class JobOtpLockoutId(
    @Column(name = "order_id", nullable = false)
    val orderId: String = "",

    @Enumerated(EnumType.STRING)
    @Column(name = "purpose", nullable = false, length = 32)
    val purpose: JobOtpPurpose = JobOtpPurpose.JOB_START
) : Serializable

@Entity
@Table(name = "job_otp_lockouts")
class JobOtpLockout(
    @EmbeddedId
    val id: JobOtpLockoutId,

    @Column(name = "failed_attempts", nullable = false)
    var failedAttempts: Int = 0,

    @Column(name = "locked_until")
    var lockedUntil: Instant? = null,

    @Column(name = "last_failed_at")
    var lastFailedAt: Instant? = null,

    @Column(name = "updated_at", nullable = false)
    var updatedAt: Instant = Instant.now()
)

@Entity
@Table(name = "job_otp_delivery_attempts")
class JobOtpDeliveryAttempt(
    @Id
    val id: UUID = UUID.randomUUID(),

    @Column(name = "challenge_id", nullable = false)
    val challengeId: UUID,

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 20)
    val channel: DeliveryChannel,

    @Enumerated(EnumType.STRING)
    @Column(name = "delivery_status", nullable = false, length = 20)
    var deliveryStatus: DeliveryStatus,

    @Column(name = "provider_message_id")
    var providerMessageId: String? = null,

    @Column(name = "retry_count", nullable = false)
    var retryCount: Int = 0,

    @Column(name = "last_error", length = 500)
    var lastError: String? = null,

    @Column(name = "created_at", nullable = false, updatable = false)
    val createdAt: Instant = Instant.now(),

    @Column(name = "delivered_at")
    var deliveredAt: Instant? = null
)

@Entity
@Table(name = "job_otp_outbox")
class JobOtpOutboxEvent(
    @Id
    val id: UUID = UUID.randomUUID(),

    @Column(name = "event_type", nullable = false, length = 64)
    val eventType: String,

    @Column(name = "aggregate_id", nullable = false)
    val aggregateId: UUID,

    @Column(name = "order_id", nullable = false)
    val orderId: String,

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 20)
    var status: OutboxStatus = OutboxStatus.PENDING,

    @Column(name = "retry_count", nullable = false)
    var retryCount: Int = 0,

    @Column(name = "next_attempt_at", nullable = false)
    var nextAttemptAt: Instant = Instant.now(),

    @Column(name = "last_error", length = 500)
    var lastError: String? = null,

    @Column(name = "created_at", nullable = false, updatable = false)
    val createdAt: Instant = Instant.now(),

    @Column(name = "processed_at")
    var processedAt: Instant? = null
)

@Entity
@Table(name = "job_otp_idempotency_keys")
class JobOtpIdempotencyRecord(
    @Id
    val id: UUID = UUID.randomUUID(),

    @Column(name = "actor_uid", nullable = false)
    val actorUid: String,

    @Column(name = "order_id", nullable = false)
    val orderId: String,

    @Column(nullable = false, length = 64)
    val operation: String,

    @Column(name = "idempotency_key", nullable = false, length = 128)
    val idempotencyKey: String,

    @Column(name = "response_status", nullable = false)
    val responseStatus: Int,

    @Column(name = "response_body", nullable = false, columnDefinition = "TEXT")
    val responseBody: String,

    @Column(name = "created_at", nullable = false, updatable = false)
    val createdAt: Instant = Instant.now()
)

@Entity
@Table(name = "job_otp_rate_limits")
class JobOtpRateLimitBucket(
    @Id
    @Column(name = "bucket_key", nullable = false)
    val bucketKey: String,

    @Column(name = "request_count", nullable = false)
    var requestCount: Int = 0,

    @Column(name = "window_start", nullable = false)
    var windowStart: Instant = Instant.now(),

    @Column(name = "updated_at", nullable = false)
    var updatedAt: Instant = Instant.now()
)

@Entity
@Table(name = "booking_lifecycle_events")
class BookingLifecycleEvent(
    @Id
    val id: UUID = UUID.randomUUID(),

    @Column(name = "order_id", nullable = false)
    val orderId: String,

    @Column(name = "actor_uid", nullable = false)
    val actorUid: String,

    @Enumerated(EnumType.STRING)
    @Column(name = "actor_type", nullable = false, length = 32)
    val actorType: ActorType,

    @Enumerated(EnumType.STRING)
    @Column(name = "event_type", nullable = false, length = 64)
    val eventType: LifecycleEventType,

    @Column(name = "previous_status", length = 32)
    val previousStatus: String? = null,

    @Column(name = "new_status", length = 32)
    val newStatus: String? = null,

    @Column(name = "challenge_id")
    val challengeId: UUID? = null,

    @Column(columnDefinition = "TEXT")
    val metadata: String? = null,

    @Column(name = "created_at", nullable = false, updatable = false)
    val createdAt: Instant = Instant.now()
)
