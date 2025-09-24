package com.example.rednexa.channel

import android.content.Context
import android.util.Log
import com.example.rednexa.crypto.CryptoManager
import com.example.rednexa.data.ChannelRepository
import com.example.rednexa.messaging.MessageRouter
import com.example.rednexa.network.ConnectionManager
import com.example.rednexa.network.NetworkMessage
import com.example.rednexa.network.NetworkPacket
import com.example.rednexa.storage.ChannelDao
import com.example.rednexa.storage.ContactDao
import com.example.rednexa.storage.UserDao
import com.example.rednexa.data.toChannel
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.nio.charset.StandardCharsets
import java.util.UUID

class ChannelManager(
    private val context: Context,
    private val userDao: UserDao,
    private val channelDao: ChannelDao,
    private val contactDao: ContactDao,
    private val connectionManager: ConnectionManager,
    private val cryptoManager: CryptoManager,
    private val scope: CoroutineScope
) {

    lateinit var messageRouter: MessageRouter
        private set

    fun initMessageRouter(router: MessageRouter) {
        messageRouter = router
    }

    suspend fun createChannel(
        name: String,
        description: String?,
        initialMemberIds: List<String>,
        isPublic: Boolean
    ): com.example.rednexa.model.Channel? {
        val currentUser = userDao.getUser() ?: return null
        val channelId = UUID.randomUUID().toString()
        val membersJson = Json.encodeToString(initialMemberIds + currentUser.id)

        val newChannel = com.example.rednexa.storage.ChannelEntity(
            id = channelId,
            name = name,
            description = description,
            createdBy = currentUser.id,
            members = membersJson,
            createdAt = System.currentTimeMillis(),
            isPublic = isPublic
        )
        channelDao.insertChannel(newChannel)
        Log.d("ChannelManager", "Channel created: ${newChannel.name}")

        // Announce the new channel to the network
        if (isPublic) {
            broadcastChannelAnnouncement(newChannel.id, newChannel.name, newChannel.description, newChannel.createdBy, newChannel.isPublic)
        }

        return newChannel.toChannel()
    }

    private suspend fun broadcastChannelAnnouncement(
        channelId: String,
        channelName: String,
        description: String?,
        adminId: String,
        isPublic: Boolean
    ) {
        val currentUser = userDao.getUser() ?: return
        val announcement = NetworkMessage.ChannelAnnouncement(
            channelId = channelId,
            channelName = channelName,
            description = description,
            adminId = adminId,
            isPublic = isPublic
        )
        val networkPacket = NetworkPacket(
            type = NetworkMessage.ChannelAnnouncement::class.simpleName!!,
            payload = Json.encodeToString(announcement),
            senderId = currentUser.id,
            timestamp = System.currentTimeMillis()
        )
        connectionManager.broadcastToAllPeers(Json.encodeToString(networkPacket).toByteArray(StandardCharsets.UTF_8))
        Log.d("ChannelManager", "Broadcasted ChannelAnnouncement for channel: $channelName")
    }

    suspend fun handleChannelAnnouncement(announcement: NetworkMessage.ChannelAnnouncement, fromPeerId: String) {
        val existingChannel = channelDao.getChannelById(announcement.channelId)
        if (existingChannel == null) {
            // Only add public channels or if we are explicitly invited (not yet implemented)
            if (announcement.isPublic) {
                val newChannel = com.example.rednexa.storage.ChannelEntity(
                    id = announcement.channelId,
                    name = announcement.channelName,
                    description = announcement.description,
                    createdBy = announcement.adminId,
                    members = Json.encodeToString(listOf(announcement.adminId)), // Initial member is just the admin
                    createdAt = System.currentTimeMillis(),
                    isPublic = announcement.isPublic
                )
                channelDao.insertChannel(newChannel)
                Log.d("ChannelManager", "Discovered and added new public channel: ${newChannel.name}")
            }
        } else {
            // Update existing channel info if necessary (e.g., description, public status)
            // Members are managed separately via join requests/responses
            channelDao.updateChannel(existingChannel.copy(
                name = announcement.channelName,
                description = announcement.description,
                isPublic = announcement.isPublic
            ))
            Log.d("ChannelManager", "Updated existing channel: ${existingChannel.name}")
        }
    }

    suspend fun sendJoinRequest(channelId: String, targetUserId: String) {
        val currentUser = userDao.getUser() ?: return
        val request = NetworkMessage.JoinRequest(
            channelId = channelId,
            userId = currentUser.id,
            timestamp = System.currentTimeMillis(),
            publicKey = currentUser.publicKey,
            signingPublicKey = currentUser.signingPublicKey
        )
        val networkPacket = NetworkPacket(
            type = NetworkMessage.JoinRequest::class.simpleName!!,
            payload = Json.encodeToString(request),
            senderId = currentUser.id,
            timestamp = System.currentTimeMillis()
        )
        // Send directly to the target user
        connectionManager.sendToPeer(targetUserId, Json.encodeToString(networkPacket).toByteArray(StandardCharsets.UTF_8))
        Log.d("ChannelManager", "Sent JoinRequest to $targetUserId for channel $channelId")
    }

    suspend fun handleJoinRequest(request: NetworkMessage.JoinRequest) {
        val currentUser = userDao.getUser() ?: return
        val channel = channelDao.getChannelById(request.channelId)

        if (channel != null && channel.createdBy == currentUser.id) {
            // This user is the admin of the channel, they can approve/deny
            // For now, auto-approve for simplicity
            addMemberToChannel(request.channelId, request.userId)
            sendJoinResponse(request.channelId, request.userId, true)
            Log.d("ChannelManager", "Auto-approved join request for ${request.userId} to channel ${request.channelId}")
        } else {
            Log.d("ChannelManager", "Received join request for channel ${request.channelId} but not admin or channel not found.")
            // Optionally send a denial response
            sendJoinResponse(request.channelId, request.userId, false)
        }
    }

    suspend fun sendJoinResponse(channelId: String, targetUserId: String, approved: Boolean) {
        val currentUser = userDao.getUser() ?: return
        val response = NetworkMessage.JoinResponse(
            channelId = channelId,
            userId = targetUserId,
            approved = approved,
            timestamp = System.currentTimeMillis()
        )
        val networkPacket = NetworkPacket(
            type = NetworkMessage.JoinResponse::class.simpleName!!,
            payload = Json.encodeToString(response),
            senderId = currentUser.id,
            timestamp = System.currentTimeMillis()
        )
        connectionManager.sendToPeer(targetUserId, Json.encodeToString(networkPacket).toByteArray(StandardCharsets.UTF_8))
        Log.d("ChannelManager", "Sent JoinResponse to $targetUserId for channel $channelId (approved: $approved)")
    }

    suspend fun handleJoinResponse(response: NetworkMessage.JoinResponse) {
        val currentUser = userDao.getUser() ?: return
        if (response.userId == currentUser.id) {
            if (response.approved) {
                // Add current user to the channel members list
                addMemberToChannel(response.channelId, currentUser.id)
                Log.d("ChannelManager", "Join request for channel ${response.channelId} approved.")
            } else {
                Log.d("ChannelManager", "Join request for channel ${response.channelId} denied.")
            }
        }
    }

    suspend fun addMemberToChannel(channelId: String, userId: String) {
        val channel = channelDao.getChannelById(channelId)
        if (channel != null) {
            val currentMembers = Json.decodeFromString<MutableList<String>>(channel.members)
            if (!currentMembers.contains(userId)) {
                currentMembers.add(userId)
                channelDao.updateChannel(channel.copy(members = Json.encodeToString(currentMembers)))
                Log.d("ChannelManager", "Added $userId to channel $channelId")
            }
        }
    }

    suspend fun removeMemberFromChannel(channelId: String, userId: String) {
        val channel = channelDao.getChannelById(channelId)
        if (channel != null) {
            val currentMembers = Json.decodeFromString<MutableList<String>>(channel.members)
            if (currentMembers.remove(userId)) {
                channelDao.updateChannel(channel.copy(members = Json.encodeToString(currentMembers)))
                Log.d("ChannelManager", "Removed $userId from channel $channelId")
            }
        }
    }

    suspend fun getChannelMembers(channelId: String): List<String> {
        val channel = channelDao.getChannelById(channelId)
        return if (channel != null) {
            Json.decodeFromString(channel.members)
        } else {
            emptyList()
        }
    }

    suspend fun isUserChannelAdmin(channelId: String, userId: String): Boolean {
        val channel = channelDao.getChannelById(channelId)
        return channel?.createdBy == userId
    }
}
