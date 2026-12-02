package com.iotabuild.zippyhand_Admin.jobotp.application

import com.iotabuild.zippyhand_Admin.common.exception.ErrorCode
import com.iotabuild.zippyhand_Admin.jobs.entity.JobAssignment
import com.iotabuild.zippyhand_Admin.jobs.repository.JobAssignmentRepository
import com.iotabuild.zippyhand_Admin.order.entity.OrderEntity
import com.iotabuild.zippyhand_Admin.order.repository.OrderRepository
import org.springframework.http.HttpStatus
import org.springframework.stereotype.Service

@Service
class JobOtpAuthorizationService(
    private val orderRepository: OrderRepository,
    private val jobAssignmentRepository: JobAssignmentRepository
) {
    fun lockOrderForTechnician(orderId: String, technicianUid: String): EitherOrderOrError<Pair<OrderEntity, JobAssignment>> {
        val order = orderRepository.findByOrderIdForUpdate(orderId).orElse(null)
            ?: return EitherOrderOrError.Err(
                SimpleJobOtpError(HttpStatus.NOT_FOUND, ErrorCode.BOOKING_NOT_FOUND, "Booking not found")
            )

        val activeAssignment = jobAssignmentRepository.findAllByOrderId(orderId)
            .filter { it.status !in listOf("REJECTED", "CANCELLED") }
            .maxByOrNull { it.assignedAt }

        if (activeAssignment == null || activeAssignment.uid != technicianUid) {
            return EitherOrderOrError.Err(
                SimpleJobOtpError(HttpStatus.FORBIDDEN, ErrorCode.BOOKING_ACCESS_DENIED, "You are not the assigned technician for this booking")
            )
        }

        return EitherOrderOrError.Ok(order to activeAssignment)
    }

    fun findOrderForCustomer(orderId: String, customerUid: String): EitherOrderOrError<OrderEntity> {
        val order = orderRepository.findByOrderId(orderId).orElse(null)
            ?: return EitherOrderOrError.Err(
                SimpleJobOtpError(HttpStatus.NOT_FOUND, ErrorCode.BOOKING_NOT_FOUND, "Booking not found")
            )

        if (order.customerId != customerUid) {
            return EitherOrderOrError.Err(
                SimpleJobOtpError(HttpStatus.FORBIDDEN, ErrorCode.BOOKING_ACCESS_DENIED, "Access denied for this booking")
            )
        }

        return EitherOrderOrError.Ok(order)
    }

    fun lockOrderForCustomer(orderId: String, customerUid: String): EitherOrderOrError<OrderEntity> {
        val order = orderRepository.findByOrderIdForUpdate(orderId).orElse(null)
            ?: return EitherOrderOrError.Err(
                SimpleJobOtpError(HttpStatus.NOT_FOUND, ErrorCode.BOOKING_NOT_FOUND, "Booking not found")
            )

        if (order.customerId != customerUid) {
            return EitherOrderOrError.Err(
                SimpleJobOtpError(HttpStatus.FORBIDDEN, ErrorCode.BOOKING_ACCESS_DENIED, "Access denied for this booking")
            )
        }

        return EitherOrderOrError.Ok(order)
    }

    sealed interface EitherOrderOrError<out T> {
        data class Ok<T>(val value: T) : EitherOrderOrError<T>
        data class Err(val error: JobOtpError) : EitherOrderOrError<Nothing>
    }
}
