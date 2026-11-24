package com.libre.metabolic.data.remote.dto

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

@Serializable
data class HealthConnectReadingDto(
    val time: String,
    val level: Double,
    @SerialName("trend_arrow") val trendArrow: String? = null
)
