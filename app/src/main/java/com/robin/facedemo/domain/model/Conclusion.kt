package com.robin.facedemo.domain.model

enum class Conclusion(val label: String) {
    HIGH_MATCH("高度疑似为同一人"),
    POSSIBLE_MATCH("疑似为同一人"),
    DIFFERENT("疑似不同人")
}
