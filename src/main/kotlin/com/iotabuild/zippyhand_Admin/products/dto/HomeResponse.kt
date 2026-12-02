package com.iotabuild.zippyhand_Admin.products.dto

data class HomeResponse(
    val banner: String,
    val categories: List<CategoryResponse>,
    val services: List<ProductResponse>
)
