package com.example.rednexa.channel

import android.content.Context
import android.util.Log
import com.example.rednexa.crypto.CryptoManager
import com.example.rednexa.data.toChannel
import com.example.rednexa.discovery.DiscoveryManager
import com.example.rednexa.messaging.MessageRouter
import com.example.rednexa.network.ConnectionManager
import com.example.rednexa.network.NetworkMessage
import com.example.rednexa.network.NetworkPacket
import com.example.rednexa.storage.ChannelDao
import com.example.rednexa.storage.ContactDao
import com.example.rednexa.storage.UserDao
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
    private val connectionManager: com.example.rednexa.network.ConnectionManagerApi,
    private val cryptoManager: CryptoManager,
    private val scope: CoroutineScope
) {

    lateinit var discoveryManager: DiscoveryManager
        private set

    lateinit var messageRouter: com.example.rednexa.messaging.MessageRouter
        private set

    fun initDiscoveryManager(manager: DiscoveryManager) {
        discoveryManager = manager
    }

    fun initMessageRouter(router: com.example.rednexa.messaging.MessageRouter) {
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

        if (isPublic) {
            broadcastChannelAnnouncement(newChannel.id, newChannel.name, newChannel.description, newChannel.createdBy, Json.decodeFromString(newChannel.members), newChannel.isPublic)
        }

        return newChannel.toChannel()
    }

    private suspend fun broadcastChannelAnnouncement(
        channelId: String,
        channelName: String,
        description: String?,
        adminId: String,
        members: List<String>,
        isPublic: Boolean
    ) {
        val currentUser = userDao.getUser() ?: return
        val announcement = NetworkMessage.ChannelAnnouncement(channelId, channelName, description, adminId, isPublic, members)
        val networkPacket = NetworkPacket(NetworkMessage.ChannelAnnouncement::class.simpleName!!, Json.encodeToString(announcement), currentUser.id, System.currentTimeMillis())
        connectionManager.broadcastToAllPeers(Json.encodeToString(networkPacket).toByteArray(StandardCharsets.UTF_8))
        Log.d("ChannelManager", "Broadcasted ChannelAnnouncement for channel: $channelName")
    }

    suspend fun handleChannelAnnouncement(announcement: NetworkMessage.ChannelAnnouncement, fromPeerId: String) {
        val existingChannel = channelDao.getChannelById(announcement.channelId)
        if (existingChannel == null && announcement.isPublic) {
            val newChannel = com.example.rednexa.storage.ChannelEntity(
                id = announcement.channelId,
                name = announcement.channelName,
                description = announcement.description,
                createdBy = announcement.adminId,
                members = Json.encodeToString(announcement.members),
                createdAt = System.currentTimeMillis(),
                isPublic = announcement.isPublic
            )
            channelDao.insertChannel(newChannel)
            Log.d("ChannelManager", "Discovered and added new public channel: ${newChannel.name}")

            // Ensure all members are in the contact list
            for (memberId in announcement.members) {
                if (contactDao.getContactById(memberId) == null) {
                    // For now, create a basic contact. A more robust solution would request user info.
                    val newContact = com.example.rednexa.storage.ContactEntity(
                        userId = memberId,
                        username = "Unknown User", // Placeholder
                        publicKey = "", // Placeholder
                        signingPublicKey = "", // Placeholder
                        lastSeen = System.currentTimeMillis(),
                        isTrusted = false
                    )
                    contactDao.insertContact(newContact)
                    Log.d("ChannelManager", "Added new contact (placeholder) for channel member: $memberId")
                }
            }
        } else if (existingChannel != null) {
            channelDao.updateChannel(existingChannel.copy(name = announcement.channelName, description = announcement.description, isPublic = announcement.isPublic))
            Log.d("ChannelManager", "Updated existing channel: ${existingChannel.name}")
        }
    }

    suspend fun sendJoinRequest(channelId: String, targetUserId: String) {
        val currentUser = userDao.getUser() ?: return
        val endpointId = discoveryManager.getEndpointIdForUser(targetUserId)
        if (endpointId == null) {
            Log.e("ChannelManager", "Cannot send join request, user $targetUserId not found nearby.")
            return
        }
        val request = NetworkMessage.JoinRequest(channelId, currentUser.id, System.currentTimeMillis(), currentUser.publicKey, currentUser.signingPublicKey)
        val networkPacket = NetworkPacket(NetworkMessage.JoinRequest::class.simpleName!!, Json.encodeToString(request), currentUser.id, System.currentTimeMillis())
        connectionManager.sendToPeer(endpointId, Json.encodeToString(networkPacket).toByteArray(StandardCharsets.UTF_8))
        Log.d("ChannelManager", "Sent JoinRequest to $targetUserId for channel $channelId")
    }

    suspend fun handleJoinRequest(request: NetworkMessage.JoinRequest, fromEndpointId: String) {
        val currentUser = userDao.getUser() ?: return
        val channel = channelDao.getChannelById(request.channelId)

        if (channel != null && channel.createdBy == currentUser.id) {
            addMemberToChannel(request.channelId, request.userId)
            sendJoinResponse(request.channelId, request.userId, true, fromEndpointId)
            Log.d("ChannelManager", "Auto-approved join request for ${request.userId} to channel ${request.channelId}")
        } else {
            Log.d("ChannelManager", "Received join request for channel ${request.channelId} but not admin or channel not found.")
            sendJoinResponse(request.channelId, request.userId, false, fromEndpointId)
        }
    }

    private suspend fun sendJoinResponse(channelId: String, targetUserId: String, approved: Boolean, targetEndpointId: String) {
        val currentUser = userDao.getUser() ?: return
        val response = NetworkMessage.JoinResponse(channelId, targetUserId, approved, System.currentTimeMillis())
        val networkPacket = NetworkPacket(NetworkMessage.JoinResponse::class.simpleName!!, Json.encodeToString(response), currentUser.id, System.currentTimeMillis())
        connectionManager.sendToPeer(targetEndpointId, Json.encodeToString(networkPacket).toByteArray(StandardCharsets.UTF_8))
        Log.d("ChannelManager", "Sent JoinResponse to $targetUserId for channel $channelId (approved: $approved)")
    }

    suspend fun handleJoinResponse(response: NetworkMessage.JoinResponse) {
        val currentUser = userDao.getUser() ?: return
        if (response.userId == currentUser.id && response.approved) {
            addMemberToChannel(response.channelId, currentUser.id)
            Log.d("ChannelManager", "Join request for channel ${response.channelId} approved.")
        } else {
            Log.d("ChannelManager", "Join request for channel ${response.channelId} denied.")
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

    suspend fun sendLeaveChannelNotification(channelId: String, userId: String) {
        val currentUser = userDao.getUser() ?: return
        val leaveChannelMessage = NetworkMessage.LeaveChannel(channelId, userId, System.currentTimeMillis())
        val networkPacket = NetworkPacket(NetworkMessage.LeaveChannel::class.simpleName!!, Json.encodeToString(leaveChannelMessage), currentUser.id, System.currentTimeMillis())
        connectionManager.broadcastToAllPeers(Json.encodeToString(networkPacket).toByteArray(StandardCharsets.UTF_8))
        Log.d("ChannelManager", "Broadcasted LeaveChannel notification for channel: $channelId by user: $userId")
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

    suspend fun handleChannelInvitation(invitation: NetworkMessage.ChannelInvitation, fromPeerId: String) {
        val existingChannel = channelDao.getChannelById(invitation.channelId)
        if (existingChannel == null) {
            // Invitations are for private channels, so isPublic should be false
            val newChannel = com.example.rednexa.storage.ChannelEntity(
                id = invitation.channelId,
                name = invitation.channelName,
                description = invitation.description,
                createdBy = invitation.adminId,
                members = Json.encodeToString(emptyList<String>()), // Members will be added upon acceptance
                createdAt = invitation.timestamp,
                isPublic = false // Private channel
            )
            channelDao.insertChannel(newChannel)
            Log.d("ChannelManager", "Received and added new private channel invitation: ${newChannel.name}")

            // Ensure the admin is in the contact list
            if (contactDao.getContactById(invitation.adminId) == null) {
                val newContact = com.example.rednexa.storage.ContactEntity(
                    userId = invitation.adminId,
                    username = "Unknown Admin", // Placeholder
                    publicKey = "", // Placeholder
                    signingPublicKey = "", // Placeholder
                    lastSeen = System.currentTimeMillis(),
                    isTrusted = false
                )
                contactDao.insertContact(newContact)
                Log.d("ChannelManager", "Added new contact (placeholder) for channel admin: ${invitation.adminId}")
            }
        } else {
            Log.d("ChannelManager", "Received invitation for existing channel: ${existingChannel.name}. No action taken.")
        }
    }

    suspend fun handleLeaveChannelNotification(notification: NetworkMessage.LeaveChannel) {
        Log.d("ChannelManager", "Received LeaveChannel notification for channel: ${notification.channelId} from user: ${notification.userId}")
        removeMemberFromChannel(notification.channelId, notification.userId)
    }
}
