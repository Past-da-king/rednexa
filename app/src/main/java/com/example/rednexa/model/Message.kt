package com.example.rednexa.model

import com.example.rednexa.storage.MessageEntity

enum class MessageType {
    TEXT, VOICE, IMAGE, VIDEO, FILE, CONTACT_SHARE, CHANNEL_INVITATION
}

data class Message(
    val id: String,
    val senderId: String,
    val recipientId: String,
    val content: String, // Decrypted content for UI
    val type: MessageType,
    val timestamp: Long,
    val hops: Int,
    val isDelivered: Boolean,
    val filePath: String?,
    val signature: String,
    val finalRecipientId: String
)

fun Message.toMessageEntity(): MessageEntity {
    return MessageEntity(
        id = id,
        senderId = senderId,
        recipientId = recipientId,
        content = content,
        type = type.name,
        timestamp = timestamp,
        hops = hops,
        isDelivered = isDelivered,
        filePath = filePath,
        signature = signature,
        finalRecipientId = finalRecipientId
    )
}