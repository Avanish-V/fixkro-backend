package com.iotabuild.zippyhand_Admin.reviews.service

import com.iotabuild.zippyhand_Admin.common.exception.ApiException
import com.iotabuild.zippyhand_Admin.products.service.ProductQueryService
import com.iotabuild.zippyhand_Admin.reviews.dto.CreateReviewRequest
import com.iotabuild.zippyhand_Admin.reviews.dto.CustomerReviewResponse
import com.iotabuild.zippyhand_Admin.reviews.dto.ProductReviewSummary
import com.iotabuild.zippyhand_Admin.reviews.dto.ReviewResponse
import com.iotabuild.zippyhand_Admin.reviews.entity.Review
import com.iotabuild.zippyhand_Admin.reviews.repository.ReviewRepository
import org.slf4j.LoggerFactory
import org.springframework.context.annotation.Lazy
import org.springframework.stereotype.Service
import org.springframework.transaction.annotation.Transactional

@Service
class ReviewService(
    private val reviewRepository: ReviewRepository,
    @Lazy private val productQueryService: ProductQueryService
) {
    private val log = LoggerFactory.getLogger(ReviewService::class.java)

    // ─────────────────────────────────────────────
    // Admin-facing operations
    // ─────────────────────────────────────────────

    @Transactional(readOnly = true)
    fun getAllReviews(): List<ReviewResponse> =
        reviewRepository.findAll().map { it.toReviewResponse(getProductName(it.productId)) }

    @Transactional(readOnly = true)
    fun getReviewsByProduct(productId: Long): List<ReviewResponse> {
        val productName = getProductName(productId)
        return reviewRepository.findByProductId(productId).map { it.toReviewResponse(productName) }
    }

    @Transactional(readOnly = true)
    fun getReview(id: Long): ReviewResponse {
        val review = reviewRepository.findById(id)
            .orElseThrow { ApiException.notFound("Review not found with id: $id") }
        return review.toReviewResponse(getProductName(review.productId))
    }

    @Transactional
    fun createReview(request: CreateReviewRequest): ReviewResponse {
        log.info("Creating review for productId={}, orderId={}", request.productId, request.orderId)
        val saved = reviewRepository.save(
            Review(
                productId = request.productId,
                orderId = request.orderId,
                customerName = request.customerName,
                rating = request.rating,
                technicianRating = request.technicianRating,
                technicianId = request.technicianId,
                isRecommended = request.isRecommended,
                impressions = request.impressions,
                comment = request.comment
            )
        )
        log.info("Review created with id={}", saved.id)
        return saved.toReviewResponse(getProductName(saved.productId))
    }

    @Transactional
    fun updateReview(id: Long, request: CreateReviewRequest): ReviewResponse {
        val existing = reviewRepository.findById(id)
            .orElseThrow { ApiException.notFound("Review not found with id: $id") }
        val saved = reviewRepository.save(
            existing.copy(
                productId = request.productId,
                orderId = request.orderId,
                customerName = request.customerName,
                rating = request.rating,
                technicianRating = request.technicianRating,
                isRecommended = request.isRecommended,
                impressions = request.impressions,
                comment = request.comment
            )
        )
        return saved.toReviewResponse(getProductName(saved.productId))
    }

    @Transactional
    fun deleteReview(id: Long) {
        if (!reviewRepository.existsById(id)) {
            throw ApiException.notFound("Review not found with id: $id")
        }
        reviewRepository.deleteById(id)
    }

    // ─────────────────────────────────────────────
    // Client (mobile app) facing operations
    // ─────────────────────────────────────────────

    /**
     * Returns reviews in the mobile client format for a given product.
     * Maps customerName to userName and generates a ui-avatars URL for userImage.
     */
    @Transactional(readOnly = true)
    fun getCustomerReviewsByProduct(productId: Long): List<CustomerReviewResponse> =
        reviewRepository.findByProductId(productId).map { it.toCustomerReviewResponse() }

    /**
     * Application-level contract to fetch rating summary without exposing ReviewRepository directly.
     */
    @Transactional(readOnly = true)
    fun getReviewSummary(productId: Long): ProductReviewSummary {
        val reviews = reviewRepository.findByProductId(productId)
        val avgRating = if (reviews.isEmpty()) 0.0 else reviews.map { it.rating }.average()
        return ProductReviewSummary(averageRating = avgRating, reviewCount = reviews.size)
    }

    // ─────────────────────────────────────────────
    // Private helpers
    // ─────────────────────────────────────────────

    private fun Review.toReviewResponse(productName: String) = ReviewResponse(
        id = id,
        productId = productId,
        orderId = orderId,
        productName = productName,
        customerName = customerName,
        rating = rating,
        technicianRating = technicianRating,
        isRecommended = isRecommended,
        impressions = impressions,
        comment = comment,
        createdAt = createdAt
    )

    private fun Review.toCustomerReviewResponse(): CustomerReviewResponse {
        val encodedName = customerName.trim().replace(" ", "+")
        return CustomerReviewResponse(
            id = id.toString(),
            userName = customerName,
            userImage = "https://ui-avatars.com/api/?name=$encodedName&background=2563EB&color=fff&size=128",
            rating = rating.toDouble(),
            date = createdAt.toLocalDate().toString(),
            comment = comment
        )
    }

    private fun getProductName(productId: Long): String =
        try {
            productQueryService.getProduct(productId).title
        } catch (e: Exception) {
            log.warn("Could not fetch product name for productId={}: {}", productId, e.message)
            "Unknown Product"
        }
}
