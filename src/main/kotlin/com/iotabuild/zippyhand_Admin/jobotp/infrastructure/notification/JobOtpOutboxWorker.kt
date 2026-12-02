package com.iotabuild.zippyhand_Admin.jobotp.infrastructure.notification

import com.iotabuild.zippyhand_Admin.common.time.ClockProvider
import com.iotabuild.zippyhand_Admin.jobotp.domain.model.*
import com.iotabuild.zippyhand_Admin.jobotp.domain.policy.JobOtpPolicy
import com.iotabuild.zippyhand_Admin.jobotp.domain.port.OtpEncryptor
import com.iotabuild.zippyhand_Admin.jobotp.domain.port.OtpPushNotifier
import com.iotabuild.zippyhand_Admin.jobotp.domain.port.OtpWhatsAppSender
import com.iotabuild.zippyhand_Admin.jobotp.domain.port.WhatsAppDeliveryResult
import com.iotabuild.zippyhand_Admin.jobotp.infrastructure.persistence.JobOtpChallengeRepository
import com.iotabuild.zippyhand_Admin.jobotp.infrastructure.persistence.JobOtpDeliveryAttemptRepository
import com.iotabuild.zippyhand_Admin.jobotp.infrastructure.persistence.JobOtpOutboxRepository
import com.iotabuild.zippyhand_Admin.order.repository.OrderRepository
import net.javacrumbs.shedlock.spring.annotation.SchedulerLock
import org.slf4j.LoggerFactory
import org.springframework.scheduling.annotation.Scheduled
import org.springframework.stereotype.Component
import org.springframework.transaction.annotation.Transactional
import java.security.SecureRandom
import java.time.Duration

@Component
class JobOtpOutboxWorker(
    private val outboxRepository: JobOtpOutboxRepository,
    private val challengeRepository: JobOtpChallengeRepository,
    private val deliveryAttemptRepository: JobOtpDeliveryAttemptRepository,
    private val orderRepository: OrderRepository,
    private val otpEncryptor: OtpEncryptor,
    private val whatsAppSender: OtpWhatsAppSender,
    private val pushNotifier: OtpPushNotifier,
    private val policy: JobOtpPolicy,
    private val clockProvider: ClockProvider
) {
    private val logger = LoggerFactory.getLogger(JobOtpOutboxWorker::class.java)
    private val jitterRandom = SecureRandom()

    companion object {
        private const val BATCH_SIZE = 20
        private const val MAX_RETRIES = 5
    }

    @Scheduled(fixedDelay = 5_000)
    @SchedulerLock(name = "processJobOtpOutbox", lockAtMostFor = "2m", lockAtLeastFor = "2s")
    @Transactional
    fun processPendingEvents() {
        val now = clockProvider.now()
        val batch = outboxRepository.claimPendingBatch(now, BATCH_SIZE)
        for (event in batch) {
            processSingleEvent(event)
        }
    }

    fun processSingleEvent(event: JobOtpOutboxEvent) {
        val now = clockProvider.now()
        event.status = OutboxStatus.PROCESSING
        outboxRepository.save(event)

        val challenge = challengeRepository.findById(event.aggregateId).orElse(null)
        if (challenge == null || challenge.status != JobOtpStatus.ACTIVE || policy.isExpired(challenge, now)) {
            event.status = OutboxStatus.SENT
            event.processedAt = now
            event.lastError = "Challenge no longer active; skipped"
            outboxRepository.save(event)
            return
        }

        val order = orderRepository.findByOrderId(challenge.orderId).orElse(null)
        if (order == null) {
            event.status = OutboxStatus.FAILED
            event.processedAt = now
            event.lastError = "Order not found"
            outboxRepository.save(event)
            return
        }

        // Send generic FCM push (never contains OTP)
        pushNotifier.notifyOtpAvailable(order.customerId, order.orderId, challenge.purpose)

        // Decrypt OTP only in-worker for WhatsApp delivery
        val plainOtp = otpEncryptor.decrypt(
            challengeId = challenge.id,
            orderId = challenge.orderId,
            purpose = challenge.purpose,
            ciphertextBase64 = challenge.otpEncrypted,
            nonceBase64 = challenge.encryptionNonce,
            keyVersion = challenge.keyVersion
        )

        val deliveryResult = whatsAppSender.sendOtp(order.phone, challenge.purpose, plainOtp)
        when (deliveryResult) {
            is WhatsAppDeliveryResult.Accepted -> {
                deliveryAttemptRepository.save(
                    JobOtpDeliveryAttempt(
                        challengeId = challenge.id,
                        channel = DeliveryChannel.WHATSAPP,
                        deliveryStatus = DeliveryStatus.SENT,
                        providerMessageId = deliveryResult.providerMessageId,
                        retryCount = event.retryCount,
                        createdAt = now
                    )
                )
                event.status = OutboxStatus.SENT
                event.processedAt = now
                outboxRepository.save(event)
            }
            WhatsAppDeliveryResult.Unconfigured -> {
                deliveryAttemptRepository.save(
                    JobOtpDeliveryAttempt(
                        challengeId = challenge.id,
                        channel = DeliveryChannel.WHATSAPP,
                        deliveryStatus = DeliveryStatus.FAILED,
                        retryCount = event.retryCount,
                        lastError = "WhatsApp provider not configured",
                        createdAt = now
                    )
                )
                // Do not retry unconfigured provider indefinitely; in-app delivery remains active
                event.status = OutboxStatus.SENT
                event.processedAt = now
                event.lastError = "WhatsApp unconfigured; in-app active"
                outboxRepository.save(event)
            }
            is WhatsAppDeliveryResult.Failed -> {
                deliveryAttemptRepository.save(
                    JobOtpDeliveryAttempt(
                        challengeId = challenge.id,
                        channel = DeliveryChannel.WHATSAPP,
                        deliveryStatus = DeliveryStatus.FAILED,
                        retryCount = event.retryCount,
                        lastError = deliveryResult.error.take(500),
                        createdAt = now
                    )
                )
                if (deliveryResult.retryable && event.retryCount < MAX_RETRIES) {
                    event.retryCount += 1
                    val backoffSeconds = (1L shl event.retryCount) * 5L + jitterRandom.nextInt(5)
                    event.status = OutboxStatus.PENDING
                    event.nextAttemptAt = now.plus(Duration.ofSeconds(backoffSeconds))
                    event.lastError = deliveryResult.error.take(500)
                } else {
                    event.status = OutboxStatus.FAILED
                    event.processedAt = now
                    event.lastError = deliveryResult.error.take(500)
                    logger.error("Dead-lettered job OTP outbox event {} for orderId={}", event.id, event.orderId)
                }
                outboxRepository.save(event)
            }
        }
    }
}
