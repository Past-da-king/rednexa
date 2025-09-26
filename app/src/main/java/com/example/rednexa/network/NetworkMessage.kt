package com.example.rednexa.network

import kotlinx.serialization.Serializable

@Serializable
sealed class NetworkMessage {

    @Serializable
    data class ChatMessage(
        val messageId: String,
        val senderId: String,
        val recipientId: String,
        val encryptedContent: String,
        val messageType: String,
        val timestamp: Long,
        val hops: Int,
        val signature: String
    ) : NetworkMessage()

    @Serializable
    data class DiscoveryAnnouncement(
        val userId: String,
        val username: String,
        val publicKey: String,
        val signingPublicKey: String,
        val availableChannels: List<String>,
        val profilePictureData: String? = null
    ) : NetworkMessage()

    @Serializable
    data class DeliveryReceipt(
        val messageId: String,
        val recipientId: String,
        val timestamp: Long
    ) : NetworkMessage()

    @Serializable
    data class ChannelAnnouncement(
        val channelId: String,
        val channelName: String,
        val description: String?,
        val adminId: String,
        val isPublic: Boolean,
        val members: List<String> // Added to include all members in the announcement
    ) : NetworkMessage()

    @Serializable
    data class JoinRequest(
        val channelId: String,
        val userId: String,
        val timestamp: Long,
        val publicKey: String,
        val signingPublicKey: String
    ) : NetworkMessage()

    @Serializable
    data class JoinResponse(
        val channelId: String,
        val userId: String,
        val approved: Boolean,
        val timestamp: Long
    ) : NetworkMessage()

    @Serializable
    data class UserInfoRequest(
        val userId: String
    ) : NetworkMessage()

    @Serializable
    data class UserInfoResponse(
        val userId: String,
        val username: String,
        val publicKey: String,
        val signingPublicKey: String,
        val timestamp: Long
    ) : NetworkMessage()

    @Serializable
    data class ContactShare(
        val contact: com.example.rednexa.storage.ContactEntity,
        val timestamp: Long
    ) : NetworkMessage()
}