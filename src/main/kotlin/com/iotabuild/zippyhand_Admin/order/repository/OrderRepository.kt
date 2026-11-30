package com.iotabuild.zippyhand_Admin.order.repository

import com.iotabuild.zippyhand_Admin.order.entity.OrderEntity
import jakarta.persistence.LockModeType
import org.springframework.data.domain.Page
import org.springframework.data.domain.Pageable
import org.springframework.data.jpa.repository.JpaRepository
import org.springframework.data.jpa.repository.Lock
import org.springframework.data.jpa.repository.Query
import org.springframework.data.repository.query.Param
import org.springframework.stereotype.Repository
import java.util.Optional

@Repository
interface OrderRepository : JpaRepository<OrderEntity, Long> {
    fun findByCustomerId(customerId: String, pageable: Pageable): Page<OrderEntity>
    fun findByOrderId(orderId: String): Optional<OrderEntity>

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("SELECT o FROM OrderEntity o WHERE o.orderId = :orderId")
    fun findByOrderIdForUpdate(@Param("orderId") orderId: String): Optional<OrderEntity>
}
