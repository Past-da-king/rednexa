package com.example.rednexa.model

import kotlinx.serialization.Serializable

@Serializable
data class Attachment(
    val type: String, // e.g., "image"
    val filePath: String
)
