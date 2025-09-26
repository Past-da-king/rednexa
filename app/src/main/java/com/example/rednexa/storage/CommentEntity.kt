package com.example.rednexa.storage

import androidx.room.Entity
import androidx.room.PrimaryKey

@Entity(tableName = "comments")
data class CommentEntity(
    @PrimaryKey val commentId: String,
    val postId: String,
    val authorId: String,
    val content: String,
    val timestamp: Long
)
