package com.iotabuild.zippyhand_Admin.order.service

import com.iotabuild.zippyhand_Admin.jobs.service.PartnerJobService
import com.iotabuild.zippyhand_Admin.jobotp.application.JobOtpCommandService
import com.iotabuild.zippyhand_Admin.jobotp.domain.model.ActorType
import com.iotabuild.zippyhand_Admin.jobotp.domain.model.LifecycleEventType
import com.iotabuild.zippyhand_Admin.notification.dto.SendNotificationRequest
import com.iotabuild.zippyhand_Admin.notification.model.DeliveryStrategy
import com.iotabuild.zippyhand_Admin.notification.service.NotificationService
import com.iotabuild.zippyhand_Admin.notification.service.PartnerNotificationService
import com.iotabuild.zippyhand_Admin.order.dto.OrderResponse
import com.iotabuild.zippyhand_Admin.order.entity.OrderStatus
import com.iotabuild.zippyhand_Admin.order.repository.OrderRepository
import com.iotabuild.zippyhand_Admin.professionals.service.ProfessionalQueryService
import org.slf4j.LoggerFactory
import org.springframework.stereotype.Service
import org.springframework.transaction.annotation.Transactional
import java.time.LocalDateTime

@Service
class AdminOrderService(
    private val orderRepository: OrderRepository,
    private val professionalQueryService: ProfessionalQueryService,
    private val partnerJobService: PartnerJobService,
    private val jobOtpCommandService: JobOtpCommandService,
    private val notificationService: NotificationService,
    private val partnerNotificationService: PartnerNotificationService,
    private val queryService: OrderQueryService
) {
    private val logger = LoggerFactory.getLogger(AdminOrderService::class.java)

    @Transactional
    fun updateOrderStatus(orderId: Long, newStatus: OrderStatus): OrderResponse {
        val order = orderRepository.findById(orderId).orElseThrow { RuntimeException("Order not found") }
        if (!order.canTransitionTo(newStatus)) {
            throw IllegalStateException("Cannot transition order from ${order.status} to $newStatus")
        }
        order.status = newStatus
        if (newStatus == OrderStatus.COMPLETED) {
            order.completedAt = LocalDateTime.now()
        } else if (newStatus == OrderStatus.CANCELLED) {
            jobOtpCommandService.revokeActiveChallengesForOrder(
                orderId = order.orderId,
                actorUid = "ADMIN",
                actorType = ActorType.ADMIN,
                reasonEventType = LifecycleEventType.BOOKING_CANCELLED
            )
            partnerJobService.cancelAssignmentsForOrder(
                orderId = order.orderId,
                reason = "Order cancelled by administrator",
                isCustomerCancellation = false,
                productTitle = order.productTitle
            )
        }
        return queryService.getOrder(orderRepository.save(order).id)
    }

    @Transactional
    fun assignTechnician(orderId: Long, technicianId: Long): OrderResponse {
        val order = orderRepository.findById(orderId).orElseThrow { RuntimeException("Order not found") }
        val technician = professionalQueryService.getProfessionalById(technicianId)

        logger.info("Assigning technician {} to order {}", technicianId, order.orderId)

        if(order.status == OrderStatus.ASSIGNED) {

        }

        // Revoke any active OTP challenges bound to a previous assignment
        jobOtpCommandService.revokeActiveChallengesForOrder(
            orderId = order.orderId,
            actorUid = "ADMIN",
            actorType = ActorType.ADMIN,
            reasonEventType = LifecycleEventType.TECHNICIAN_REASSIGNED
        )

        partnerJobService.assignJob(
            orderId = order.orderId,
            technicianId = technicianId,
            uid = technician.firebaseUid
        )

        if (order.status == OrderStatus.CREATED) {
            order.status = OrderStatus.ASSIGNED
        }

        try {
            val scheduledTimeStr = order.scheduledAt?.toString() ?: "Not Scheduled"
            val productTitle = order.productTitle ?: "Service"
            val notifPayload = mapOf(
                "orderId" to order.orderId,
                "technicianName" to technician.name,
                "productTitle" to productTitle,
                "scheduledAt" to scheduledTimeStr,
                "customerName" to (order.fullName ?: "Customer"),
                "address" to listOfNotNull(order.addressLine1, order.city).joinToString(", ")
            )

            notificationService.enqueue(
                SendNotificationRequest(
                    userId = technician.firebaseUid,
                    idempotencyKey = "assignment_${order.orderId}_$technicianId",
                    strategy = DeliveryStrategy.FALLBACK_CHAIN,
                    templateId = "NEW_JOB_ASSIGNED",
                    payload = notifPayload
                ),
                sync = false
            )

            // 2. Always persist an in-app inbox entry so the partner notification bell
            //    works even when FCM tokens are not yet registered.
            partnerNotificationService.saveNotification(
                userUid = technician.firebaseUid,
                title = "New Job Assigned",
                body = "You have a new job: $productTitle scheduled at $scheduledTimeStr"
            )
        } catch (e: Exception) {
            logger.error("Failed to enqueue job-assign notification for order ${order.orderId}: ${e.message}")
        }
        
        return queryService.getOrder(orderRepository.save(order).id)
    }

    @Transactional
    fun unassignTechnician(orderId: Long): OrderResponse {
        val order = orderRepository.findById(orderId).orElseThrow { RuntimeException("Order not found") }
        jobOtpCommandService.revokeActiveChallengesForOrder(
            orderId = order.orderId,
            actorUid = "ADMIN",
            actorType = ActorType.ADMIN,
            reasonEventType = LifecycleEventType.TECHNICIAN_REASSIGNED
        )
        
        partnerJobService.unassignTechnicians(order.orderId)

        if (order.status == OrderStatus.ASSIGNED) {
            order.status = OrderStatus.CREATED
        }
        
        return queryService.getOrder(orderRepository.save(order).id)
    }
}
