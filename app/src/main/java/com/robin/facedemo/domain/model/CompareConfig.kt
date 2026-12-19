package com.robin.facedemo.domain.model

data class CompareConfig(
    val threshold: Float = 0.65f,
    val steepness: Float = 6.0f,
    val highCutoff: Float = 80f,
    val mediumCutoff: Float = 50f
)
