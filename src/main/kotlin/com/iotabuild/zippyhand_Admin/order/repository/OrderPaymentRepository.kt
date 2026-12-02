package com.iotabuild.zippyhand_Admin.order.repository

import com.iotabuild.zippyhand_Admin.order.entity.OrderPayment
import org.springframework.data.jpa.repository.JpaRepository
import org.springframework.stereotype.Repository
import java.util.Optional

@Repository
interface OrderPaymentRepository : JpaRepository<OrderPayment, Long> {
    fun findByOrderId(orderId: String): Optional<OrderPayment>
    fun findByCfOrderId(cfOrderId: String): Optional<OrderPayment>
    fun findByPaymentSessionId(paymentSessionId: String): Optional<OrderPayment>
}
