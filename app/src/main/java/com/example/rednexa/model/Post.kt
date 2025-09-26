package com.example.rednexa.model

import kotlinx.serialization.Serializable

@Serializable
data class Post(
    val postId: String,
    val authorId: String,
    val content: String,
    val imagePath: String? = null,
    val timestamp: Long
)