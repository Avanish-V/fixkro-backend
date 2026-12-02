package com.iotabuild.zippyhand_Admin.order.entity

import jakarta.persistence.*
import java.time.LocalDateTime

@Entity
@Table(name = "orders_payment")
data class OrderPayment(
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    val id: Long = 0,

    @Column(nullable = false)
    val orderId: String,

    @Column(nullable = false)
    var amount: Int,

    @Column(nullable = false)
    var currency: String = "INR",

    var customerName: String? = null,
    var customerPhone: String? = null,
    var customerEmail: String? = null,

    var cfOrderId: String? = null,
    var paymentSessionId: String? = null,
    var cfPaymentId: String? = null,
    var bankReference: String? = null,
    var paymentMessage: String? = null,
    var paymentTime: LocalDateTime? = null,

    @Column(columnDefinition = "TEXT")
    var webhookData: String? = null,

    @Enumerated(EnumType.STRING)
    @Column(nullable = false)
    var paymentStatus: PaymentStatus = PaymentStatus.PENDING,

    @Enumerated(EnumType.STRING)
    var paymentMode: PaymentMode = PaymentMode.UPI,

    @Column(nullable = false)
    val createdAt: LocalDateTime = LocalDateTime.now(),

    @Column(nullable = false)
    var updatedAt: LocalDateTime = LocalDateTime.now()
)
