package com.iotabuild.zippyhand_Admin.jobotp.application

import com.fasterxml.jackson.databind.ObjectMapper
import com.iotabuild.zippyhand_Admin.common.time.ClockProvider
import com.iotabuild.zippyhand_Admin.jobotp.domain.model.JobOtpIdempotencyRecord
import com.iotabuild.zippyhand_Admin.jobotp.infrastructure.persistence.JobOtpIdempotencyRepository
import org.springframework.dao.DataIntegrityViolationException
import org.springframework.stereotype.Service

@Service
class JobOtpIdempotencyService(
    private val repository: JobOtpIdempotencyRepository,
    private val objectMapper: ObjectMapper,
    private val clockProvider: ClockProvider
) {
    fun <T> findExisting(
        actorUid: String,
        orderId: String,
        operation: String,
        idempotencyKey: String?,
        responseType: Class<T>
    ): Pair<Int, T>? {
        if (idempotencyKey.isNullOrBlank()) return null
        val record = repository.findByActorUidAndOrderIdAndOperationAndIdempotencyKey(
            actorUid = actorUid,
            orderId = orderId,
            operation = operation,
            idempotencyKey = idempotencyKey.trim()
        ) ?: return null
        val deserialized = objectMapper.readValue(record.responseBody, responseType)
        return record.responseStatus to deserialized
    }

    fun saveResult(
        actorUid: String,
        orderId: String,
        operation: String,
        idempotencyKey: String?,
        status: Int,
        body: Any
    ) {
        if (idempotencyKey.isNullOrBlank()) return
        try {
            repository.saveAndFlush(
                JobOtpIdempotencyRecord(
                    actorUid = actorUid,
                    orderId = orderId,
                    operation = operation,
                    idempotencyKey = idempotencyKey.trim(),
                    responseStatus = status,
                    responseBody = objectMapper.writeValueAsString(body),
                    createdAt = clockProvider.now()
                )
            )
        } catch (_: DataIntegrityViolationException) {
            // Concurrent duplicate already persisted the idempotent result
        }
    }
}
