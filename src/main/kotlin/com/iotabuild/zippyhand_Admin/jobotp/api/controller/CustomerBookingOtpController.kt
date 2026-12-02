package com.iotabuild.zippyhand_Admin.jobotp.api.controller

import com.google.firebase.auth.FirebaseToken
import com.iotabuild.zippyhand_Admin.common.response.ApiResponse
import com.iotabuild.zippyhand_Admin.jobotp.api.dto.CustomerOtpResponse
import com.iotabuild.zippyhand_Admin.jobotp.api.dto.CustomerOtpStatusResponse
import com.iotabuild.zippyhand_Admin.jobotp.api.dto.ResendOtpResponse
import com.iotabuild.zippyhand_Admin.jobotp.application.*
import org.springframework.http.CacheControl
import org.springframework.http.HttpHeaders
import org.springframework.http.ResponseEntity
import org.springframework.security.core.annotation.AuthenticationPrincipal
import org.springframework.web.bind.annotation.*

@RestController
@RequestMapping("/api/v1/customer/bookings")
class CustomerBookingOtpController(
    private val queryService: JobOtpQueryService,
    private val commandService: JobOtpCommandService,
    private val idempotencyService: JobOtpIdempotencyService
) {
    @GetMapping("/{orderId}/otp")
    fun getActiveOtp(
        @PathVariable orderId: String,
        @AuthenticationPrincipal token: FirebaseToken
    ): ResponseEntity<ApiResponse<*>> {
        return when (val result = queryService.getActiveOtpForCustomer(orderId, token.uid)) {
            is CustomerOtpResult.Active -> noStoreOk(
                CustomerOtpResponse(
                    challengeId = result.challengeId,
                    purpose = result.purpose,
                    code = result.code,
                    expiresAt = result.expiresAt,
                    remainingSeconds = result.remainingSeconds
                )
            )
            is CustomerOtpResult.Failure -> errorResponse(result.error)
        }
    }

    @GetMapping("/{orderId}/otp-status")
    fun getOtpStatus(
        @PathVariable orderId: String,
        @AuthenticationPrincipal token: FirebaseToken
    ): ResponseEntity<ApiResponse<*>> {
        return when (val result = queryService.getOtpStatusForCustomer(orderId, token.uid)) {
            is CustomerOtpStatusResult.Status -> noStoreOk(
                CustomerOtpStatusResponse(
                    bookingStatus = result.bookingStatus,
                    hasActiveChallenge = result.hasActiveChallenge,
                    challengeId = result.challengeId,
                    purpose = result.purpose,
                    status = result.status,
                    expiresAt = result.expiresAt,
                    remainingSeconds = result.remainingSeconds,
                    resendCount = result.resendCount,
                    maxResends = result.maxResends,
                    canResend = result.canResend,
                    nextResendAvailableAt = result.nextResendAvailableAt,
                    lockedUntil = result.lockedUntil
                )
            )
            is CustomerOtpStatusResult.Failure -> errorResponse(result.error)
        }
    }

    @PostMapping("/{orderId}/otp/resend")
    fun resendOtp(
        @PathVariable orderId: String,
        @RequestHeader(value = "Idempotency-Key", required = false) idempotencyKey: String?,
        @AuthenticationPrincipal token: FirebaseToken
    ): ResponseEntity<ApiResponse<*>> {
        val existing = idempotencyService.findExisting(
            token.uid, orderId, "CUSTOMER_OTP_RESEND", idempotencyKey, ResendOtpResponse::class.java
        )
        if (existing != null) {
            return ResponseEntity.status(existing.first).body(ApiResponse.success(existing.second))
        }

        return when (val result = commandService.resendActiveOtp(orderId, token.uid)) {
            is ResendOtpResult.Success -> {
                val dto = ResendOtpResponse(
                    challengeId = result.challengeId,
                    purpose = result.purpose,
                    expiresAt = result.expiresAt,
                    resendCount = result.resendCount,
                    maxResends = result.maxResends,
                    nextResendAvailableAt = result.nextResendAvailableAt
                )
                idempotencyService.saveResult(token.uid, orderId, "CUSTOMER_OTP_RESEND", idempotencyKey, 200, dto)
                noStoreOk(dto)
            }
            is ResendOtpResult.Failure -> errorResponse(result.error)
        }
    }

    private fun <T> noStoreOk(body: T): ResponseEntity<ApiResponse<*>> {
        return ResponseEntity.ok()
            .cacheControl(CacheControl.noStore().mustRevalidate())
            .header(HttpHeaders.PRAGMA, "no-cache")
            .body(ApiResponse.success(body))
    }

    private fun errorResponse(error: JobOtpError): ResponseEntity<ApiResponse<*>> {
        return ResponseEntity.status(error.httpStatus)
            .cacheControl(CacheControl.noStore().mustRevalidate())
            .header(HttpHeaders.PRAGMA, "no-cache")
            .body(ApiResponse.error(error.message, error.errorCode))
    }
}
