package com.example.rednexa.model

import kotlinx.serialization.Serializable

@Serializable
data class Comment(
    val commentId: String,
    val postId: String,
    val authorId: String,
    val content: String,
    val timestamp: Long
)
