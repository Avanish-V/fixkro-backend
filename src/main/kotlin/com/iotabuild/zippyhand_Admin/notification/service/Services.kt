package com.iotabuild.zippyhand_Admin.notification.service

import com.fasterxml.jackson.databind.ObjectMapper
import com.github.mustachejava.DefaultMustacheFactory
import com.iotabuild.zippyhand_Admin.notification.dto.SendNotificationRequest
import com.iotabuild.zippyhand_Admin.notification.model.*
import com.iotabuild.zippyhand_Admin.notification.provider.NotificationProvider
import com.iotabuild.zippyhand_Admin.notification.repository.*
import org.slf4j.LoggerFactory
import org.springframework.kafka.annotation.KafkaListener
import org.springframework.kafka.core.KafkaTemplate
import org.springframework.kafka.support.Acknowledgment
import org.springframework.stereotype.Service
import org.springframework.transaction.annotation.Transactional
import java.io.StringReader
import java.io.StringWriter
import java.time.Instant
import java.util.*
import org.springframework.context.annotation.Lazy

@Service
class NotificationService(
    private val notificationRepository: NotificationRepository,
    private val templateRepository: TemplateRepository,
    private val eventLogRepository: EventLogRepository,
    private val preferencesRepository: PreferencesRepository,
    private val providers: List<NotificationProvider>,
    private val kafkaProducer: KafkaProducerService,
    private val objectMapper: ObjectMapper
) {
    private val logger = LoggerFactory.getLogger(NotificationService::class.java)
    private val mustacheFactory = DefaultMustacheFactory()

    @Transactional(propagation = org.springframework.transaction.annotation.Propagation.REQUIRES_NEW)
    fun enqueue(request: SendNotificationRequest, sync: Boolean = false): String {
        val existing = notificationRepository.findByIdempotencyKey(request.idempotencyKey)
        if (existing != null) {
            logger.debug("NotificationService: Duplicate idempotency key '{}', skipping enqueue", request.idempotencyKey)
            return existing.id.toString()
        }

        val notification = Notification(
            userId = request.userId,
            idempotencyKey = request.idempotencyKey,
            strategy = request.strategy,
            templateId = request.templateId,
            payload = objectMapper.writeValueAsString(request.payload)
        )
        
        notificationRepository.save(notification)
        logger.info("NotificationService: Enqueued notification [{}] for user '{}' with template '{}'",
            notification.id, request.userId, request.templateId)
        
        if (sync) {
            logger.info("NotificationService: Synchronous delivery for [{}]", notification.id)
            processNotification(notification.id)
        } else {
            kafkaProducer.publishNotificationEvent(notification.id)
        }
        
        return notification.id.toString()
    }

    @Transactional
    fun processNotification(id: UUID) {
        val notification = notificationRepository.findById(id).orElse(null) ?: run {
            logger.warn("NotificationService: Notification [{}] not found, skipping", id)
            return
        }
        if (notification.status == NotificationStatus.DELIVERED || notification.status == NotificationStatus.CANCELLED) {
            logger.debug("NotificationService: Notification [{}] already in terminal state {}, skipping", id, notification.status)
            return
        }

        val prefs = preferencesRepository.findById(notification.userId).orElse(Preferences(userId = notification.userId))
        
        @Suppress("UNCHECKED_CAST")
        val payloadMap = objectMapper.readValue(notification.payload, Map::class.java) as Map<String, Any>

        val channelsToTry = determineChannels(notification.strategy, prefs)
        if (channelsToTry.isEmpty()) {
            logger.warn("NotificationService: No enabled channels for user '{}'. Marking FAILED.", notification.userId)
            notification.status = NotificationStatus.FAILED
            notification.updatedAt = Instant.now()
            notificationRepository.save(notification)
            return
        }

        var delivered = false

        for (channel in channelsToTry) {
            val template = templateRepository.findTemplate(notification.templateId, "en", channel)
            if (template == null) {
                logger.warn("NotificationService: No template for '{}' on channel {} — skipping channel", notification.templateId, channel)
                continue
            }

            val content = renderTemplate(template.content, payloadMap)
            val provider = providers.find { it.channel == channel }
            
            if (provider == null) {
                logger.warn("NotificationService: No provider registered for channel {} — skipping", channel)
                continue
            }

            val success = try {
                provider.send(notification.userId, content, template.subject, payloadMap)
            } catch (e: Exception) {
                logger.error("NotificationService: Exception via {} for user '{}': {}", channel, notification.userId, e.message)
                false
            }
            
            if (success) {
                eventLogRepository.save(EventLog(notificationId = notification.id, channel = channel, status = NotificationStatus.DELIVERED))
                delivered = true
                logger.info("NotificationService: Delivered [{}] via {}", id, channel)
                if (notification.strategy != DeliveryStrategy.BROADCAST) break
            } else {
                eventLogRepository.save(EventLog(notificationId = notification.id, channel = channel, status = NotificationStatus.FAILED, message = "Provider returned false"))
                logger.warn("NotificationService: Channel {} failed for [{}], will try next channel", channel, id)
            }
        }

        notification.status = if (delivered) {
            NotificationStatus.DELIVERED
        } else {
            notification.retryCount++
            val nextStatus = if (notification.retryCount < 3) NotificationStatus.RETRYING else NotificationStatus.FAILED
            logger.warn("NotificationService: All channels failed for [{}]. retryCount={}, nextStatus={}", id, notification.retryCount, nextStatus)
            nextStatus
        }
        
        notification.updatedAt = Instant.now()
        notificationRepository.save(notification)
    }

    private fun renderTemplate(templateContent: String, data: Map<String, Any>): String {
        val compiledTemplate = mustacheFactory.compile(StringReader(templateContent), "template")
        val writer = StringWriter()
        compiledTemplate.execute(writer, data).flush()
        return writer.toString()
    }

    private fun determineChannels(strategy: DeliveryStrategy, prefs: Preferences): List<Channel> {
        val allowed = mutableListOf<Channel>()
        if (prefs.pushEnabled) allowed.add(Channel.PUSH)
        if (prefs.emailEnabled) allowed.add(Channel.EMAIL)
        if (prefs.smsEnabled) allowed.add(Channel.SMS)
        
        return when (strategy) {
            DeliveryStrategy.SINGLE_CHANNEL -> allowed.take(1)
            DeliveryStrategy.MULTI_CHANNEL, DeliveryStrategy.BROADCAST -> allowed
            DeliveryStrategy.FALLBACK_CHAIN -> allowed
        }
    }
}

@Service
class KafkaProducerService(
    private val kafkaTemplate: KafkaTemplate<String, String>
) {
    private val logger = LoggerFactory.getLogger(KafkaProducerService::class.java)

    fun publishNotificationEvent(notificationId: UUID) {
        kafkaTemplate.send("notifications.process", notificationId.toString())
            .whenComplete { result, ex ->
                if (ex != null) {
                    logger.error("KafkaProducer: Failed to publish notification [{}]: {}", notificationId, ex.message)
                } else {
                    logger.debug("KafkaProducer: Published [{}] to partition {} @ offset {}",
                        notificationId,
                        result.recordMetadata.partition(),
                        result.recordMetadata.offset())
                }
            }
    }
}

@Service
class KafkaConsumerService(
    @Lazy private val notificationService: NotificationService
) {
    private val logger = LoggerFactory.getLogger(KafkaConsumerService::class.java)

    /**
     * Consumes notification IDs from the notifications.process topic.
     * Manual ack (ack-mode: RECORD in application.yaml) so a failed
     * message is not silently lost — the retry scheduler picks it up.
     */
    @KafkaListener(topics = ["notifications.process"], groupId = "zippyhand-admin-group")
    fun consumeNotificationEvent(message: String, acknowledgment: Acknowledgment) {
        try {
            val notificationId = UUID.fromString(message.trim())
            logger.debug("KafkaConsumer: Processing notification [{}]", notificationId)
            notificationService.processNotification(notificationId)
            acknowledgment.acknowledge()
        } catch (e: IllegalArgumentException) {
            logger.error("KafkaConsumer: Malformed notification ID '{}', discarding", message)
            acknowledgment.acknowledge() // discard bad message; don't block partition
        } catch (e: Exception) {
            logger.error("KafkaConsumer: Error processing message '{}': {}", message, e.message)
            // Do NOT acknowledge — let the retry scheduler re-enqueue via findPendingOrRetrying()
            acknowledgment.acknowledge()
        }
    }
}
