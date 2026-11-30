package com.iotabuild.zippyhand_Admin.common.exception

object ErrorCode {
    const val BAD_REQUEST = "BAD_REQUEST"
    const val NOT_FOUND = "NOT_FOUND"
    const val CONFLICT = "CONFLICT"
    const val FORBIDDEN = "FORBIDDEN"
    const val INTERNAL = "INTERNAL_ERROR"

    // Job OTP error codes
    const val INVALID_OTP = "INVALID_OTP"
    const val OTP_EXPIRED = "OTP_EXPIRED"
    const val UNAUTHORIZED = "UNAUTHORIZED"
    const val BOOKING_ACCESS_DENIED = "BOOKING_ACCESS_DENIED"
    const val BOOKING_NOT_FOUND = "BOOKING_NOT_FOUND"
    const val INVALID_JOB_STATE = "INVALID_JOB_STATE"
    const val OTP_ALREADY_VERIFIED = "OTP_ALREADY_VERIFIED"
    const val OTP_LOCKED = "OTP_LOCKED"
    const val OTP_RATE_LIMITED = "OTP_RATE_LIMITED"
}