package com.iotabuild.zippyhand_Admin.jobotp.application

import com.iotabuild.zippyhand_Admin.common.time.ClockProvider
import com.iotabuild.zippyhand_Admin.jobotp.domain.model.ActorType
import com.iotabuild.zippyhand_Admin.jobotp.domain.model.BookingLifecycleEvent
import com.iotabuild.zippyhand_Admin.jobotp.domain.model.LifecycleEventType
import com.iotabuild.zippyhand_Admin.jobotp.infrastructure.persistence.BookingLifecycleEventRepository
import org.springframework.stereotype.Service
import java.util.UUID

@Service
class JobOtpAuditService(
    private val repository: BookingLifecycleEventRepository,
    private val clockProvider: ClockProvider
) {
    fun record(
        orderId: String,
        actorUid: String,
        actorType: ActorType,
        eventType: LifecycleEventType,
        previousStatus: String? = null,
        newStatus: String? = null,
        challengeId: UUID? = null,
        metadata: String? = null
    ) {
        repository.save(
            BookingLifecycleEvent(
                orderId = orderId,
                actorUid = actorUid,
                actorType = actorType,
                eventType = eventType,
                previousStatus = previousStatus,
                newStatus = newStatus,
                challengeId = challengeId,
                metadata = metadata,
                createdAt = clockProvider.now()
            )
        )
    }
}
