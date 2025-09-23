package com.example.rednexa.storage

import androidx.room.Entity
import androidx.room.PrimaryKey

@Entity(tableName = "channels")
data class ChannelEntity(
    @PrimaryKey val id: String,
    val name: String,
    val description: String?,
    val createdBy: String,
    val members: String, // JSON array of user IDs
    val createdAt: Long,
    val isPublic: Boolean
)