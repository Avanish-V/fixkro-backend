package com.iotabuild.zippyhand_Admin.jobotp.domain.model

enum class JobOtpPurpose {
    JOB_START,
    JOB_COMPLETION
}

enum class JobOtpStatus {
    ACTIVE,
    VERIFIED,
    EXPIRED,
    REVOKED,
    LOCKED
}

enum class DeliveryChannel {
    IN_APP,
    WHATSAPP
}

enum class DeliveryStatus {
    PENDING,
    SENT,
    DELIVERED,
    FAILED
}

enum class OutboxStatus {
    PENDING,
    PROCESSING,
    SENT,
    FAILED
}

enum class ActorType {
    CUSTOMER,
    TECHNICIAN,
    ADMIN,
    SYSTEM
}

enum class LifecycleEventType {
    TECHNICIAN_ARRIVED,
    JOB_START_OTP_CREATED,
    JOB_START_OTP_VERIFIED,
    JOB_START_OTP_FAILED,
    JOB_COMPLETION_REQUESTED,
    JOB_COMPLETION_OTP_CREATED,
    JOB_COMPLETION_OTP_VERIFIED,
    JOB_COMPLETION_OTP_FAILED,
    JOB_OTP_RESENT,
    JOB_OTP_REVOKED,
    JOB_OTP_LOCKED,
    BOOKING_CANCELLED,
    TECHNICIAN_REASSIGNED,
    CUSTOMER_DISPUTE_CREATED
}
