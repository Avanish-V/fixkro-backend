package com.iotabuild.zippyhand_Admin.jobotp.infrastructure.notification

import com.google.firebase.messaging.FirebaseMessaging
import com.google.firebase.messaging.Message
import com.iotabuild.zippyhand_Admin.jobotp.domain.model.JobOtpPurpose
import com.iotabuild.zippyhand_Admin.jobotp.domain.port.OtpPushNotifier
import com.iotabuild.zippyhand_Admin.notification.repository.DeviceTokenRepository
import org.slf4j.LoggerFactory
import org.springframework.stereotype.Component

@Component
class FcmJobOtpPushAdapter(
    private val deviceTokenRepository: DeviceTokenRepository,
    private val firebaseMessaging: FirebaseMessaging
) : OtpPushNotifier {

    private val logger = LoggerFactory.getLogger(FcmJobOtpPushAdapter::class.java)

    override fun notifyOtpAvailable(customerUid: String, orderId: String, purpose: JobOtpPurpose) {
        val tokens = deviceTokenRepository.findByUserId(customerUid).map { it.token }
        if (tokens.isEmpty()) {
            logger.debug("No FCM tokens found for customerUid={} on orderId={}", customerUid, orderId)
            return
        }

        val eventType = when (purpose) {
            JobOtpPurpose.JOB_START -> "JOB_START_OTP_AVAILABLE"
            JobOtpPurpose.JOB_COMPLETION -> "JOB_COMPLETION_OTP_AVAILABLE"
        }

        // Generic event only: NEVER include OTP in FCM data or notification body
        val messages = tokens.map { token ->
            Message.builder()
                .setToken(token)
                .putData("type", eventType)
                .putData("bookingId", orderId)
                .build()
        }

        try {
            val response = firebaseMessaging.sendEach(messages)
            logger.info("Sent generic {} FCM push for orderId={}: success={}, failure={}",
                eventType, orderId, response.successCount, response.failureCount)
        } catch (e: Exception) {
            logger.warn("Failed to send generic {} FCM push for orderId={}: {}", eventType, orderId, e.message)
        }
    }
}
