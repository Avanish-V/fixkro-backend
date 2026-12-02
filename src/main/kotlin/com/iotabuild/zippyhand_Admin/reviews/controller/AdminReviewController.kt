package com.iotabuild.zippyhand_Admin.reviews.controller

import com.iotabuild.zippyhand_Admin.common.response.ApiResponse
import com.iotabuild.zippyhand_Admin.reviews.dto.CreateReviewRequest
import com.iotabuild.zippyhand_Admin.reviews.dto.ReviewResponse
import com.iotabuild.zippyhand_Admin.reviews.service.ReviewService
import jakarta.validation.Valid
import org.slf4j.LoggerFactory
import org.springframework.http.HttpStatus
import org.springframework.http.ResponseEntity
import org.springframework.web.bind.annotation.*

/**
 * Admin-facing review endpoints.
 * All routes require ADMIN authentication (enforced via SecurityConfig).
 */
@RestController
@RequestMapping("/api/v1/reviews")
class AdminReviewController(private val reviewService: ReviewService) {

    private val log = LoggerFactory.getLogger(AdminReviewController::class.java)

    @GetMapping
    fun getAllReviews(): ResponseEntity<ApiResponse<List<ReviewResponse>>> =
        ResponseEntity.ok(ApiResponse.success(reviewService.getAllReviews()))

    @GetMapping("/{id}")
    fun getReview(@PathVariable id: Long): ResponseEntity<ApiResponse<ReviewResponse>> =
        ResponseEntity.ok(ApiResponse.success(reviewService.getReview(id)))

    @GetMapping("/product/{productId}")
    fun getReviewsByProduct(@PathVariable productId: Long): ResponseEntity<ApiResponse<List<ReviewResponse>>> =
        ResponseEntity.ok(ApiResponse.success(reviewService.getReviewsByProduct(productId)))

    @PostMapping
    fun createReview(
        @Valid @RequestBody request: CreateReviewRequest
    ): ResponseEntity<ApiResponse<ReviewResponse>> {
        log.info("Admin: creating review for productId={}", request.productId)
        val created = reviewService.createReview(request)
        return ResponseEntity.status(HttpStatus.CREATED).body(ApiResponse.success(created))
    }

    @PutMapping("/{id}")
    fun updateReview(
        @PathVariable id: Long,
        @Valid @RequestBody request: CreateReviewRequest
    ): ResponseEntity<ApiResponse<ReviewResponse>> =
        ResponseEntity.ok(ApiResponse.success(reviewService.updateReview(id, request)))

    @DeleteMapping("/{id}")
    fun deleteReview(@PathVariable id: Long): ResponseEntity<Void> {
        reviewService.deleteReview(id)
        return ResponseEntity.noContent().build()
    }
}
