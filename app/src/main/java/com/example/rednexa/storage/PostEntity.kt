package com.example.rednexa.storage

import androidx.room.Entity
import androidx.room.PrimaryKey

@Entity(tableName = "posts")
data class PostEntity(
    @PrimaryKey val postId: String,
    val authorId: String,
    val content: String,
    val imagePath: String? = null,
    val timestamp: Long
)
