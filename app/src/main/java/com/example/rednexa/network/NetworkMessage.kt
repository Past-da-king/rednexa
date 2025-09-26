package com.example.rednexa.network

import com.example.rednexa.model.Comment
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

    @Serializable
    data class ChannelInvitation(
        val channelId: String,
        val channelName: String,
        val description: String?,
        val adminId: String,
        val timestamp: Long,
        val signature: String // Signature from the admin for authenticity
    ) : NetworkMessage()

    @Serializable
    data class FeedSyncRequest(
        val knownPosts: Map<String, Long> // Map of postId to timestamp
    ) : NetworkMessage()

    @Serializable
    data class FeedSyncResponse(
        val missingPostIds: List<String>,
        val newPostsMetadata: Map<String, Long> // Metadata of posts the sender has that receiver might not
    ) : NetworkMessage()

    @Serializable
    data class PostContent(
        val post: com.example.rednexa.model.Post,
        val imageData: String? = null,
        val hops: Int = 0
    ) : NetworkMessage()

    @Serializable
    data class PostContentRequest(
        val postId: String
    ) : NetworkMessage()

    @Serializable
    data class NewComment(
        val comment: Comment
    ) : NetworkMessage()

    @Serializable
    data class LeaveChannel(
        val channelId: String,
        val userId: String,
        val timestamp: Long
    ) : NetworkMessage()
}
