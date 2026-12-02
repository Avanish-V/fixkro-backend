package com.iotabuild.zippyhand_Admin.jobotp.api.controller

import com.google.firebase.auth.FirebaseToken
import com.iotabuild.zippyhand_Admin.common.response.ApiResponse
import com.iotabuild.zippyhand_Admin.jobotp.api.dto.*
import com.iotabuild.zippyhand_Admin.jobotp.application.*
import com.iotabuild.zippyhand_Admin.jobotp.domain.model.JobOtpPurpose
import jakarta.validation.Valid
import org.springframework.http.ResponseEntity
import org.springframework.security.core.annotation.AuthenticationPrincipal
import org.springframework.web.bind.annotation.*

@RestController
@RequestMapping("/api/v1/partner/jobs")
class PartnerJobOtpController(
    private val commandService: JobOtpCommandService,
    private val verificationService: JobOtpVerificationService,
    private val idempotencyService: JobOtpIdempotencyService
) {
    @PostMapping("/{orderId}/start-otp")
    fun requestStartOtp(
        @PathVariable orderId: String,
        @RequestHeader(value = "Idempotency-Key", required = false) idempotencyKey: String?,
        @AuthenticationPrincipal token: FirebaseToken
    ): ResponseEntity<ApiResponse<*>> {
        return handleInitiation(orderId, token.uid, "START_OTP_INIT", idempotencyKey) {
            commandService.initiateStartOtp(orderId, token.uid)
        }
    }

    @PostMapping("/{orderId}/verify-start-otp")
    fun verifyStartOtp(
        @PathVariable orderId: String,
        @RequestHeader(value = "Idempotency-Key", required = false) idempotencyKey: String?,
        @Valid @RequestBody request: VerifyJobOtpRequest,
        @AuthenticationPrincipal token: FirebaseToken
    ): ResponseEntity<ApiResponse<*>> {
        return handleVerification(
            orderId = orderId,
            technicianUid = token.uid,
            purpose = JobOtpPurpose.JOB_START,
            operation = "START_OTP_VERIFY",
            idempotencyKey = idempotencyKey,
            request = request
        )
    }

    @PostMapping("/{orderId}/completion-otp")
    fun requestCompletionOtp(
        @PathVariable orderId: String,
        @RequestHeader(value = "Idempotency-Key", required = false) idempotencyKey: String?,
        @AuthenticationPrincipal token: FirebaseToken
    ): ResponseEntity<ApiResponse<*>> {
        return handleInitiation(orderId, token.uid, "COMPLETION_OTP_INIT", idempotencyKey) {
            commandService.initiateCompletionOtp(orderId, token.uid)
        }
    }

    @PostMapping("/{orderId}/verify-completion-otp")
    fun verifyCompletionOtp(
        @PathVariable orderId: String,
        @RequestHeader(value = "Idempotency-Key", required = false) idempotencyKey: String?,
        @Valid @RequestBody request: VerifyJobOtpRequest,
        @AuthenticationPrincipal token: FirebaseToken
    ): ResponseEntity<ApiResponse<*>> {
        return handleVerification(
            orderId = orderId,
            technicianUid = token.uid,
            purpose = JobOtpPurpose.JOB_COMPLETION,
            operation = "COMPLETION_OTP_VERIFY",
            idempotencyKey = idempotencyKey,
            request = request
        )
    }

    private fun handleInitiation(
        orderId: String,
        technicianUid: String,
        operation: String,
        idempotencyKey: String?,
        action: () -> ChallengeInitiationResult
    ): ResponseEntity<ApiResponse<*>> {
        val existing = idempotencyService.findExisting(
            technicianUid, orderId, operation, idempotencyKey, OtpChallengeInitiationResponse::class.java
        )
        if (existing != null) {
            return ResponseEntity.status(existing.first).body(ApiResponse.success(existing.second))
        }

        return when (val result = action()) {
            is ChallengeInitiationResult.Success -> {
                val dto = OtpChallengeInitiationResponse(
                    challengeId = result.challengeId,
                    purpose = result.purpose,
                    status = result.status,
                    expiresAt = result.expiresAt,
                    created = result.created
                )
                idempotencyService.saveResult(technicianUid, orderId, operation, idempotencyKey, 200, dto)
                ResponseEntity.ok(ApiResponse.success(dto))
            }
            is ChallengeInitiationResult.Failure -> errorResponse(result.error)
        }
    }

    private fun handleVerification(
        orderId: String,
        technicianUid: String,
        purpose: JobOtpPurpose,
        operation: String,
        idempotencyKey: String?,
        request: VerifyJobOtpRequest
    ): ResponseEntity<ApiResponse<*>> {
        val existing = idempotencyService.findExisting(
            technicianUid, orderId, operation, idempotencyKey, OtpVerificationResponse::class.java
        )
        if (existing != null) {
            return ResponseEntity.status(existing.first).body(ApiResponse.success(existing.second))
        }

        return when (val result = verificationService.verifyOtp(
            orderId = orderId,
            technicianUid = technicianUid,
            purpose = purpose,
            challengeId = request.challengeId!!,
            otp = request.otp!!
        )) {
            is OtpVerificationResult.Success -> {
                val dto = OtpVerificationResponse(
                    orderId = result.orderId,
                    bookingStatus = result.bookingStatus,
                    challengeId = result.challengeId,
                    purpose = result.purpose,
                    verifiedAt = result.verifiedAt
                )
                idempotencyService.saveResult(technicianUid, orderId, operation, idempotencyKey, 200, dto)
                ResponseEntity.ok(ApiResponse.success(dto))
            }
            is OtpVerificationResult.Failure -> errorResponse(result.error)
        }
    }

    private fun errorResponse(error: JobOtpError): ResponseEntity<ApiResponse<*>> {
        return ResponseEntity.status(error.httpStatus)
            .body(ApiResponse.error(error.message, error.errorCode))
    }
}
