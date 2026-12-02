package com.iotabuild.zippyhand_Admin.payment.service

import com.fasterxml.jackson.databind.ObjectMapper
import com.fasterxml.jackson.module.kotlin.jacksonObjectMapper
import com.iotabuild.zippyhand_Admin.order.entity.OrderEntity
import com.iotabuild.zippyhand_Admin.order.entity.OrderPayment
import com.iotabuild.zippyhand_Admin.order.entity.OrderStatus
import com.iotabuild.zippyhand_Admin.order.entity.PaymentMode
import com.iotabuild.zippyhand_Admin.order.entity.PaymentStatus as OrderPaymentStatus
import com.iotabuild.zippyhand_Admin.order.repository.OrderPaymentRepository
import com.iotabuild.zippyhand_Admin.order.repository.OrderRepository
import com.iotabuild.zippyhand_Admin.order.service.OrderLifecycleService
import com.iotabuild.zippyhand_Admin.payment.dto.*
import com.iotabuild.zippyhand_Admin.payment.repository.PaymentRepository
import com.iotabuild.zippyhand_Admin.pricing.service.PricingService
import org.junit.jupiter.api.Assertions.*
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.assertThrows
import org.mockito.ArgumentCaptor
import org.mockito.Mockito.*
import java.time.LocalDateTime
import java.util.*

class PaymentServiceTest {

    private lateinit var paymentRepository: PaymentRepository
    private lateinit var orderRepository: OrderRepository
    private lateinit var orderPaymentRepository: OrderPaymentRepository
    private lateinit var orderLifecycleService: OrderLifecycleService
    private lateinit var pricingService: PricingService
    private lateinit var cashfreeConfig: CashfreeConfig
    private lateinit var objectMapper: ObjectMapper
    private lateinit var paymentService: PaymentService

    private val testOrderId = "ORD261108ABCD"
    private val testCfOrderId = "order_12345_67890"
    private val testSessionId = "session_test_token_123"

    @BeforeEach
    fun setUp() {
        paymentRepository = mock(PaymentRepository::class.java)
        orderRepository = mock(OrderRepository::class.java)
        orderPaymentRepository = mock(OrderPaymentRepository::class.java)
        orderLifecycleService = OrderLifecycleService(orderRepository, orderPaymentRepository, paymentRepository)
        pricingService = mock(PricingService::class.java)
        cashfreeConfig = mock(CashfreeConfig::class.java)
        objectMapper = jacksonObjectMapper()

        `when`(cashfreeConfig.getBaseUrl()).thenReturn("https://sandbox.cashfree.com/pg")
        `when`(cashfreeConfig.appId).thenReturn("test_app_id")
        `when`(cashfreeConfig.secretKey).thenReturn("test_secret_key")
        `when`(cashfreeConfig.apiVersion).thenReturn("2023-08-01")

        paymentService = spy(PaymentService(
            paymentRepository = paymentRepository,
            orderLifecycleService = orderLifecycleService,
            pricingService = pricingService,
            cashfreeConfig = cashfreeConfig,
            objectMapper = objectMapper
        ))
    }

    private fun createTestOrder(paymentStatus: OrderPaymentStatus = OrderPaymentStatus.PENDING): OrderEntity {
        val payment = OrderPayment(
            id = 1L,
            orderId = testOrderId,
            cfOrderId = testCfOrderId,
            paymentSessionId = testSessionId,
            amount = 500,
            paymentStatus = paymentStatus,
            paymentMode = PaymentMode.UPI,
            customerName = "Test Customer",
            customerPhone = "9999999999",
            customerEmail = "test@example.com"
        )

        return OrderEntity(
            id = 100L,
            orderId = testOrderId,
            customerId = "cust_123",
            productId = 1L,
            productTitle = "AC Repair",
            productImage = "image.png",
            price = 450,
            tax = 50,
            totalAmount = 500,
            status = OrderStatus.CREATED,
            payment = payment,
            paymentStatus = paymentStatus,
            paymentMode = PaymentMode.UPI,
            fullName = "Test Customer",
            phone = "9999999999",
            addressLine1 = "Test Address",
            city = "Delhi",
            state = "Delhi",
            postalCode = "110001",
            scheduledAt = LocalDateTime.now().plusDays(1)
        )
    }

    @Test
    fun `verifyPayment returns PENDING when Cashfree order is ACTIVE and payment attempt is PENDING`() {
        val order = createTestOrder(OrderPaymentStatus.PENDING)
        `when`(orderRepository.findByOrderId(testOrderId)).thenReturn(Optional.of(order))

        val cfOrderResponse = CashfreeOrderResponse(
            cf_order_id = testCfOrderId,
            order_id = testOrderId,
            order_amount = 500.0,
            order_status = "ACTIVE",
            payment_session_id = testSessionId
        )
        doReturn(cfOrderResponse).`when`(paymentService).callCashfreeGetOrder(testCfOrderId)

        val pendingAttempt = CashfreePaymentResponse(
            cf_payment_id = 998877L,
            order_id = testOrderId,
            payment_amount = 500.0,
            payment_status = "PENDING",
            payment_message = "Payment is pending at bank"
        )
        doReturn(listOf(pendingAttempt)).`when`(paymentService).callCashfreeGetPayments(testCfOrderId)

        val result = paymentService.verifyPayment(VerifyPaymentRequest(testOrderId))

        // Business rule verification:
        assertEquals("PENDING", result.order_status)
        assertEquals(testOrderId, result.order_id)
        assertEquals(testCfOrderId, result.cf_order_id)
        // Internal status must remain PENDING - never saved as FAILED
        verify(orderRepository, never()).save(any(OrderEntity::class.java))
    }

    @Test
    fun `checking status repeatedly never creates another Cashfree order`() {
        val order = createTestOrder(OrderPaymentStatus.PENDING)
        `when`(orderRepository.findByOrderId(testOrderId)).thenReturn(Optional.of(order))

        val cfOrderResponse = CashfreeOrderResponse(
            cf_order_id = testCfOrderId,
            order_id = testOrderId,
            order_amount = 500.0,
            order_status = "ACTIVE",
            payment_session_id = testSessionId
        )
        doReturn(cfOrderResponse).`when`(paymentService).callCashfreeGetOrder(testCfOrderId)
        doReturn(listOf(CashfreePaymentResponse(cf_payment_id = 111L, payment_status = "PENDING"))).`when`(paymentService).callCashfreeGetPayments(testCfOrderId)

        // Multiple status checks
        val res1 = paymentService.verifyPayment(VerifyPaymentRequest(testOrderId))
        val res2 = paymentService.verifyPayment(VerifyPaymentRequest(testOrderId))
        val res3 = paymentService.verifyPayment(VerifyPaymentRequest(testOrderId))

        assertEquals("PENDING", res1.order_status)
        assertEquals("PENDING", res2.order_status)
        assertEquals("PENDING", res3.order_status)

        // Verifying that createCashfreeSession was NEVER called
        verify(paymentService, never()).createCashfreeSession(anyString(), anyDouble(), anyString(), anyString(), anyString(), anyString())
    }

    @Test
    fun `verifyPayment returns PAID and marks internal status when payment attempt is SUCCESS`() {
        val order = createTestOrder(OrderPaymentStatus.PENDING)
        `when`(orderRepository.findByOrderId(testOrderId)).thenReturn(Optional.of(order))
        `when`(orderRepository.save(any(OrderEntity::class.java))).thenAnswer { it.arguments[0] }

        val cfOrderResponse = CashfreeOrderResponse(
            cf_order_id = testCfOrderId,
            order_id = testOrderId,
            order_amount = 500.0,
            order_status = "ACTIVE",
            payment_session_id = testSessionId
        )
        doReturn(cfOrderResponse).`when`(paymentService).callCashfreeGetOrder(testCfOrderId)

        val successAttempt = CashfreePaymentResponse(
            cf_payment_id = 998877L,
            order_id = testOrderId,
            payment_amount = 500.0,
            payment_status = "SUCCESS",
            payment_message = "Payment completed successfully",
            bank_reference = "SBI123456"
        )
        doReturn(listOf(successAttempt)).`when`(paymentService).callCashfreeGetPayments(testCfOrderId)

        val result = paymentService.verifyPayment(VerifyPaymentRequest(testOrderId))

        assertEquals("PAID", result.order_status)
        val captor = ArgumentCaptor.forClass(OrderEntity::class.java)
        verify(orderRepository, atLeastOnce()).save(captor.capture())
        val saved = captor.value
        assertEquals(OrderPaymentStatus.PAID, saved.paymentStatus)
        assertEquals("998877", saved.payment?.cfPaymentId)
        assertEquals("SBI123456", saved.payment?.bankReference)
    }

    @Test
    fun `verifyPayment returns FAILED when all payment attempts have failed`() {
        val order = createTestOrder(OrderPaymentStatus.PENDING)
        `when`(orderRepository.findByOrderId(testOrderId)).thenReturn(Optional.of(order))
        `when`(orderRepository.save(any(OrderEntity::class.java))).thenAnswer { it.arguments[0] }

        val cfOrderResponse = CashfreeOrderResponse(
            cf_order_id = testCfOrderId,
            order_id = testOrderId,
            order_amount = 500.0,
            order_status = "ACTIVE",
            payment_session_id = testSessionId
        )
        doReturn(cfOrderResponse).`when`(paymentService).callCashfreeGetOrder(testCfOrderId)

        val failedAttempt = CashfreePaymentResponse(
            cf_payment_id = 998877L,
            order_id = testOrderId,
            payment_amount = 500.0,
            payment_status = "FAILED",
            payment_message = "Insufficient funds"
        )
        doReturn(listOf(failedAttempt)).`when`(paymentService).callCashfreeGetPayments(testCfOrderId)

        val result = paymentService.verifyPayment(VerifyPaymentRequest(testOrderId))

        assertEquals("FAILED", result.order_status)
        val captor = ArgumentCaptor.forClass(OrderEntity::class.java)
        verify(orderRepository, atLeastOnce()).save(captor.capture())
        val saved = captor.value
        assertEquals(OrderPaymentStatus.FAILED, saved.paymentStatus)
        assertEquals("998877", saved.payment?.cfPaymentId)
    }

    @Test
    fun `retryPayment reuses existing session when Cashfree order is ACTIVE`() {
        val order = createTestOrder(OrderPaymentStatus.FAILED)
        `when`(orderRepository.findByOrderId(testOrderId)).thenReturn(Optional.of(order))

        // No pending attempt
        doReturn(emptyList<CashfreePaymentResponse>()).`when`(paymentService).callCashfreeGetPayments(testCfOrderId)

        val activeCfOrder = CashfreeOrderResponse(
            cf_order_id = testCfOrderId,
            order_id = testOrderId,
            order_amount = 500.0,
            order_status = "ACTIVE",
            payment_session_id = testSessionId
        )
        doReturn(activeCfOrder).`when`(paymentService).callCashfreeGetOrder(testCfOrderId)

        val retryResult = paymentService.retryPayment(testOrderId)

        assertEquals(testOrderId, retryResult.orderId)
        assertEquals(testCfOrderId, retryResult.cfOrderId)
        assertEquals(testSessionId, retryResult.paymentSessionId)
        // Verify createCashfreeSession was NOT called
        verify(paymentService, never()).createCashfreeSession(anyString(), anyDouble(), anyString(), anyString(), anyString(), anyString())
    }

    @Test
    fun `retryPayment creates new Cashfree session when existing order is EXPIRED`() {
        val order = createTestOrder(OrderPaymentStatus.FAILED)
        `when`(orderRepository.findByOrderId(testOrderId)).thenReturn(Optional.of(order))
        `when`(orderRepository.save(any(OrderEntity::class.java))).thenAnswer { it.arguments[0] }

        doReturn(emptyList<CashfreePaymentResponse>()).`when`(paymentService).callCashfreeGetPayments(testCfOrderId)

        val expiredCfOrder = CashfreeOrderResponse(
            cf_order_id = testCfOrderId,
            order_id = testOrderId,
            order_amount = 500.0,
            order_status = "EXPIRED",
            payment_session_id = testSessionId
        )
        doReturn(expiredCfOrder).`when`(paymentService).callCashfreeGetOrder(testCfOrderId)

        val newSessionResponse = PaymentOrderResponse(
            orderId = "${testOrderId}_R1234",
            cfOrderId = "cf_new_order_456",
            paymentSessionId = "session_new_789",
            orderAmount = 500
        )
        doReturn(newSessionResponse).`when`(paymentService).createCashfreeSession(
            anyString(),
            anyDouble(),
            anyString(),
            anyString(),
            anyString(),
            anyString()
        )

        val retryResult = paymentService.retryPayment(testOrderId)

        // Internal orderId must be retained!
        assertEquals(testOrderId, retryResult.orderId)
        assertEquals("cf_new_order_456", retryResult.cfOrderId)
        assertEquals("session_new_789", retryResult.paymentSessionId)
    }

    @Test
    fun `retryPayment throws exception when unresolved payment attempt is PENDING`() {
        val order = createTestOrder(OrderPaymentStatus.PENDING)
        `when`(orderRepository.findByOrderId(testOrderId)).thenReturn(Optional.of(order))

        val pendingAttempt = CashfreePaymentResponse(
            cf_payment_id = 998877L,
            order_id = testOrderId,
            payment_amount = 500.0,
            payment_status = "PENDING"
        )
        doReturn(listOf(pendingAttempt)).`when`(paymentService).callCashfreeGetPayments(testCfOrderId)

        val exception = assertThrows<IllegalStateException> {
            paymentService.retryPayment(testOrderId)
        }
        assertTrue(exception.message!!.contains("currently pending"))
    }

    @Test
    fun `retryPayment throws exception when order is already PAID`() {
        val order = createTestOrder(OrderPaymentStatus.PAID)
        `when`(orderRepository.findByOrderId(testOrderId)).thenReturn(Optional.of(order))

        val exception = assertThrows<IllegalStateException> {
            paymentService.retryPayment(testOrderId)
        }
        assertTrue(exception.message!!.contains("already completed"))
    }

    @Test
    fun `delayed FAILED webhook never downgrades already PAID order`() {
        val order = createTestOrder(OrderPaymentStatus.PAID)
        `when`(orderRepository.findByOrderId(testOrderId)).thenReturn(Optional.of(order))

        val resultOrder = orderLifecycleService.markPaymentFromWebhook(
            orderId = testOrderId,
            targetPaymentStatus = OrderPaymentStatus.FAILED,
            paymentMessage = "Delayed webhook failure notification"
        )

        // Status must remain PAID!
        assertEquals(OrderPaymentStatus.PAID, resultOrder.paymentStatus)
        verify(orderRepository, never()).save(any(OrderEntity::class.java))
    }
}
