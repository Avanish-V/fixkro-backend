package com.iotabuild.zippyhand_Admin.reviews.repository

import com.iotabuild.zippyhand_Admin.reviews.entity.Review
import org.springframework.data.jpa.repository.JpaRepository
import org.springframework.stereotype.Repository

@Repository
interface ReviewRepository : JpaRepository<Review, Long> {
    fun findByProductId(productId: Long): List<Review>
}
