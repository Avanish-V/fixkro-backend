package com.iotabuild.zippyhand_Admin.reviews.dto

import jakarta.validation.constraints.Max
import jakarta.validation.constraints.Min
import jakarta.validation.constraints.NotBlank
import jakarta.validation.constraints.NotNull
import java.time.LocalDateTime

// ─────────────────────────────────────────────
// Admin-facing DTOs
// ─────────────────────────────────────────────

data class ReviewResponse(
    val id: Long,
    val productId: Long,
    val orderId: Long?,
    val productName: String,
    val customerName: String,
    val rating: Int,
    val technicianRating: Int,
    val isRecommended: Boolean,
    val impressions: Set<String>,
    val comment: String,
    val createdAt: LocalDateTime
)

data class CreateReviewRequest(
    @field:NotNull val productId: Long,
    @field:NotNull val orderId: Long,
    @field:NotBlank val customerName: String,
    @field:Min(1) @field:Max(5) val rating: Int,
    @field:Min(1) @field:Max(5) val technicianRating: Int,
    val technicianId: Long,
    val isRecommended: Boolean,
    val impressions: Set<String> = emptySet(),
    val comment: String = ""
)

data class ProductReviewSummary(
    val averageRating: Double,
    val reviewCount: Int
)

// ─────────────────────────────────────────────
// Client (mobile app) facing DTOs
// ─────────────────────────────────────────────

/** Matches the client's Review data class: id, userName, userImage, rating (Double), date, comment. */
data class CustomerReviewResponse(
    val id: String,
    val userName: String,
    val userImage: String,
    val rating: Double,
    val date: String,
    val comment: String
)
