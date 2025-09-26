package com.example.rednexa.storage

import androidx.room.Entity
import androidx.room.PrimaryKey

@Entity(tableName = "messages")
data class MessageEntity(
    @PrimaryKey val id: String,
    val senderId: String,
    val recipientId: String,
    val content: String, // Always encrypted
    val type: String,
    val timestamp: Long,
    val hops: Int,
    val isDelivered: Boolean,
    val filePath: String?,
    val signature: String, // Add signature for message integrity
    val finalRecipientId: String
)