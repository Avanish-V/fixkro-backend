package com.iotabuild.zippyhand_Admin.order.service

import com.iotabuild.zippyhand_Admin.order.entity.OrderEntity
import com.iotabuild.zippyhand_Admin.order.entity.OrderPayment
import com.iotabuild.zippyhand_Admin.order.entity.OrderStatus
import com.iotabuild.zippyhand_Admin.order.entity.PaymentMode
import com.iotabuild.zippyhand_Admin.order.entity.PaymentStatus
import com.iotabuild.zippyhand_Admin.order.repository.OrderPaymentRepository
import com.iotabuild.zippyhand_Admin.order.repository.OrderRepository
import com.iotabuild.zippyhand_Admin.payment.repository.PaymentRepository
import org.slf4j.LoggerFactory
import org.springframework.stereotype.Service
import org.springframework.transaction.annotation.Transactional
import java.time.LocalDateTime

/**
* Application service managing order lifecycle transitions and external state mutations.
* Serves as an explicit application boundary preventing cross-feature direct access to OrderRepository.
*/
@Service
class OrderLifecycleService(
private val orderRepository: OrderRepository,
private val orderPaymentRepository: OrderPaymentRepository,
private val paymentRepository: PaymentRepository
) {
private val logger = LoggerFactory.getLogger(OrderLifecycleService::class.java)

@Transactional(readOnly = true)
fun findByOrderId(orderId: String): OrderEntity? {
return orderRepository.findByOrderId(orderId).orElse(null)
}

@Transactional
fun saveOrder(order: OrderEntity): OrderEntity {
return orderRepository.save(order)
}

@Transactional(readOnly = true)
fun isOrderCancelled(orderId: String): Boolean {
return orderRepository.findByOrderId(orderId)
.map { it.status == OrderStatus.CANCELLED }
.orElse(false)
}

@Transactional
fun markOrderInProgress(orderId: String) {
orderRepository.findByOrderId(orderId).ifPresent { order ->
if (order.status == OrderStatus.ASSIGNED) {
order.status = OrderStatus.IN_PROGRESS
orderRepository.save(order)
logger.info("Order {} transitioned to IN_PROGRESS", orderId)
}
}
}

@Transactional
fun markOrderCompleted(orderId: String) {
val order = orderRepository.findByOrderId(orderId)
.orElseThrow { NoSuchElementException("Order not found with orderId: $orderId") }
order.status = OrderStatus.COMPLETED
order.completedAt = LocalDateTime.now()
orderRepository.save(order)
logger.info("Order {} transitioned to COMPLETED", orderId)
}

/**
* Updates payment status and details for BOTH orders and orders_payment in a single transaction.
*/
@Transactional
fun markPaymentFromWebhook(
orderId: String,
targetPaymentStatus: PaymentStatus,
cfOrderId: String? = null,
cfPaymentId: String? = null,
bankReference: String? = null,
paymentMessage: String? = null,
paymentTime: LocalDateTime? = null,
paymentMode: PaymentMode? = null,
webhookPayload: String? = null
): OrderEntity {
logger.info("Marking payment status in one transaction for orderId={}, targetStatus={}", orderId, targetPaymentStatus)

// 1. Locate the order by orderId or cfOrderId
val order = orderRepository.findByOrderId(orderId)
.or {
orderPaymentRepository.findByCfOrderId(orderId)
.flatMap { op -> orderRepository.findByOrderId(op.orderId) }
}
.or {
paymentRepository.findByCfOrderId(orderId)
.flatMap { p -> orderRepository.findByOrderId(p.orderId) }
}
.orElseThrow {
logger.warn("Order not found for payment update: {}", orderId)
NoSuchElementException("Order not found with orderId: $orderId")
}

// 2. Idempotency Check: if already PAID, update metadata if PAID, but NEVER downgrade to FAILED/PENDING
if (order.paymentStatus == PaymentStatus.PAID) {
if (targetPaymentStatus == PaymentStatus.PAID) {
logger.info("Order {} is already PAID. Updating extra transaction metadata idempotently.", order.orderId)
order.payment?.let { op ->
if (cfPaymentId != null && op.cfPaymentId == null) op.cfPaymentId = cfPaymentId
if (bankReference != null && op.bankReference == null) op.bankReference = bankReference
if (webhookPayload != null) op.webhookData = webhookPayload
op.updatedAt = LocalDateTime.now()
}
return orderRepository.save(order)
} else {
logger.warn("Order {} is already confirmed PAID. Ignoring delayed/stale status update to {}", order.orderId, targetPaymentStatus)
return order
}
}

// 3. Update orders table fields
order.paymentStatus = targetPaymentStatus
if (paymentMode != null) {
order.paymentMode = paymentMode
}

// 4. Update orders_payment table fields (mapped via @OneToOne)
val orderPayment = order.payment ?: orderPaymentRepository.findByOrderId(order.orderId).orElseGet {
OrderPayment(
orderId = order.orderId,
amount = order.totalAmount,
currency = "INR",
customerName = order.fullName,
customerPhone = order.phone
)
}

orderPayment.paymentStatus = targetPaymentStatus
if (cfOrderId != null) orderPayment.cfOrderId = cfOrderId
if (cfPaymentId != null) orderPayment.cfPaymentId = cfPaymentId
if (bankReference != null) orderPayment.bankReference = bankReference
if (paymentMessage != null) orderPayment.paymentMessage = paymentMessage
if (paymentTime != null) orderPayment.paymentTime = paymentTime
if (paymentMode != null) orderPayment.paymentMode = paymentMode
if (webhookPayload != null) orderPayment.webhookData = webhookPayload
orderPayment.updatedAt = LocalDateTime.now()

order.payment = orderPayment

// 5. Keep legacy payments table synchronized if present
paymentRepository.findByOrderId(order.orderId).ifPresent { p ->
p.paymentStatus = if (targetPaymentStatus == PaymentStatus.PAID) {
com.iotabuild.zippyhand_Admin.payment.entity.PaymentStatus.SUCCESS
} else {
com.iotabuild.zippyhand_Admin.payment.entity.PaymentStatus.FAILED
}
if (cfPaymentId != null) p.cfPaymentId = cfPaymentId
if (bankReference != null) p.bankReference = bankReference
if (paymentMessage != null) p.paymentMessage = paymentMessage
if (paymentTime != null) p.paymentTime = paymentTime
p.updatedAt = LocalDateTime.now()
paymentRepository.save(p)
}

// 6. Save in single transaction: Cascade updates BOTH orders and orders_payment
val savedOrder = orderRepository.save(order)
logger.info("Successfully updated both orders and orders_payment in single transaction: orderId={}, status={}",
savedOrder.orderId, targetPaymentStatus)

return savedOrder
}

@Transactional
fun updatePaymentStatus(
orderId: String,
status: PaymentStatus,
cfPaymentId: String? = null,
bankReference: String? = null,
paymentMessage: String? = null,
paymentTime: LocalDateTime? = null
) {
markPaymentFromWebhook(
orderId = orderId,
targetPaymentStatus = status,
cfPaymentId = cfPaymentId,
bankReference = bankReference,
paymentMessage = paymentMessage,
paymentTime = paymentTime
)
}
}
