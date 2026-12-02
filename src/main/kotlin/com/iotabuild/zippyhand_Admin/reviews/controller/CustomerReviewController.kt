package com.iotabuild.zippyhand_Admin.reviews.controller

import com.iotabuild.zippyhand_Admin.common.response.ApiResponse
import com.iotabuild.zippyhand_Admin.reviews.dto.CreateReviewRequest
import com.iotabuild.zippyhand_Admin.reviews.dto.CustomerReviewResponse
import com.iotabuild.zippyhand_Admin.reviews.service.ReviewService
import jakarta.validation.Valid
import org.slf4j.LoggerFactory
import org.springframework.http.HttpStatus
import org.springframework.http.ResponseEntity
import org.springframework.web.bind.annotation.*


@RestController
@RequestMapping("/api/v1/client/reviews")
class CustomerReviewController(private val reviewService: ReviewService) {

    private val log = LoggerFactory.getLogger(CustomerReviewController::class.java)


    @GetMapping("/product/{productId}")
    fun getReviewsByProduct(
        @PathVariable productId: Long
    ): ResponseEntity<List<CustomerReviewResponse>> =
        ResponseEntity.ok(reviewService.getCustomerReviewsByProduct(productId))


    @PostMapping
    fun submitReview(
        @Valid @RequestBody request: CreateReviewRequest
    ): ResponseEntity<ApiResponse<CustomerReviewResponse>> {
        log.info("Customer: submitting review for productId={}", request.productId)
        val saved = reviewService.createReview(request)
        val encodedName = saved.customerName.trim().replace(" ", "+")
        val response = CustomerReviewResponse(
            id = saved.id.toString(),
            userName = saved.customerName,
            userImage = "https://ui-avatars.com/api/?name=$encodedName&background=2563EB&color=fff&size=128",
            rating = saved.rating.toDouble(),
            date = saved.createdAt.toLocalDate().toString(),
            comment = saved.comment
        )
        return ResponseEntity.status(HttpStatus.CREATED).body(ApiResponse.success(response))
    }
}
