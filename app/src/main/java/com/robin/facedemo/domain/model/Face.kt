package com.robin.facedemo.domain.model

data class Face(
    val id: String, // Unique ID (e.g., file path or UUID)
    val name: String,
    val imagePath: String,
    val label: Int // OpenCV label
)
