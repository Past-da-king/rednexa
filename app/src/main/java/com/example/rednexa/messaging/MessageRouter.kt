package com.example.rednexa.messaging

import android.util.Log
import com.example.rednexa.crypto.CryptoManager
import com.example.rednexa.crypto.CryptoUtils
import com.example.rednexa.model.MessageType
import com.example.rednexa.network.ConnectionManager
import com.example.rednexa.network.NetworkMessage
import com.example.rednexa.network.NetworkPacket
import com.example.rednexa.storage.MessageDao
import com.example.rednexa.storage.MessageEntity
import com.example.rednexa.storage.UserDao
import com.example.rednexa.storage.ContactDao
import com.example.rednexa.data.toUser
import com.example.rednexa.data.toContact
import com.example.rednexa.data.toUser
import com.example.rednexa.data.toContact
import com.example.rednexa.data.PostRepository
import com.example.rednexa.model.User
import com.example.rednexa.model.Contact
import com.example.rednexa.model.Post
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.io.File
import java.nio.charset.StandardCharsets
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit

interface MessageSender {
    fun sendPacket(data: ByteArray, peerId: String)
    fun getAvailablePeerIds(): List<String>
}

class MessageRouter(
    private val userDao: UserDao,
    private val messageDao: MessageDao,
    private val contactDao: ContactDao,
    private val cryptoManager: CryptoManager,
    private val messageSender: MessageSender,
    private val memoryManager: com.example.rednexa.utils.MemoryManager,
    private val scope: CoroutineScope,
    val postRepository: com.example.rednexa.data.PostRepository,
    private val commentRepository: com.example.rednexa.data.CommentRepository
) {

    lateinit var channelManager: com.example.rednexa.channel.ChannelManager
        private set

    fun initChannelManager(manager: com.example.rednexa.channel.ChannelManager) {
        channelManager = manager
    }

    lateinit var discoveryManager: com.example.rednexa.discovery.DiscoveryManagerApi
        private set

    fun initDiscoveryManager(manager: com.example.rednexa.discovery.DiscoveryManagerApi) {
        discoveryManager = manager
    }

    private val seenMessages = ConcurrentHashMap<String, Long>() // messageId to timestamp
    private val seenPosts = ConcurrentHashMap<String, Long>() // postId to timestamp
    private val MESSAGE_SEEN_DURATION_MS = TimeUnit.MINUTES.toMillis(30)
    private val MAX_HOPS = 10

    init {
        scope.launch {
            while (true) {
                kotlinx.coroutines.delay(TimeUnit.MINUTES.toMillis(5))
                cleanupSeenMessages()
            }
        }
    }

    private fun cleanupSeenMessages() {
        val currentTime = System.currentTimeMillis()
        seenMessages.entries.removeIf { it.value < currentTime - MESSAGE_SEEN_DURATION_MS }
    }

    fun clearSeenMessages() {
        seenMessages.clear()
    }

    suspend fun getUserId(): String? {
        return userDao.getUser()?.id
    }

    suspend fun receiveMessage(networkPacket: NetworkPacket, fromPeerId: String) {
        val currentUser = userDao.getUser() ?: return // Cannot process without a user

        if (seenMessages.containsKey(networkPacket.type + networkPacket.senderId + networkPacket.timestamp)) {
            Log.d("MessageRouter", "Duplicate packet received, ignoring.")
            return
        }
        seenMessages[networkPacket.type + networkPacket.senderId + networkPacket.timestamp] = System.currentTimeMillis()

        try {
            when (networkPacket.type) {
                NetworkMessage.ChatMessage::class.simpleName -> {
                    val chatMessage = Json.decodeFromString<NetworkMessage.ChatMessage>(networkPacket.payload)
                    handleChatMessage(chatMessage, currentUser.id, fromPeerId)
                }
                NetworkMessage.DeliveryReceipt::class.simpleName -> {
                    val receipt = Json.decodeFromString<NetworkMessage.DeliveryReceipt>(networkPacket.payload)
                    handleDeliveryReceipt(receipt, currentUser.id)
                }
                NetworkMessage.ChannelAnnouncement::class.simpleName -> {
                    val channelAnnouncement = Json.decodeFromString<NetworkMessage.ChannelAnnouncement>(networkPacket.payload)
                    channelManager.handleChannelAnnouncement(channelAnnouncement, fromPeerId)
                }
                NetworkMessage.JoinRequest::class.simpleName -> {
                    val joinRequest = Json.decodeFromString<NetworkMessage.JoinRequest>(networkPacket.payload)
                    channelManager.handleJoinRequest(joinRequest, fromPeerId)
                }
                NetworkMessage.JoinResponse::class.simpleName -> {
                    val joinResponse = Json.decodeFromString<NetworkMessage.JoinResponse>(networkPacket.payload)
                    channelManager.handleJoinResponse(joinResponse)
                }
                NetworkMessage.UserInfoRequest::class.simpleName -> {
                    val userInfoRequest = Json.decodeFromString<NetworkMessage.UserInfoRequest>(networkPacket.payload)
                    handleUserInfoRequest(userInfoRequest, currentUser.id, currentUser.username, currentUser.publicKey, currentUser.signingPublicKey, fromPeerId)
                }
                NetworkMessage.UserInfoResponse::class.simpleName -> {
                    val userInfoResponse = Json.decodeFromString<NetworkMessage.UserInfoResponse>(networkPacket.payload)
                    Log.d("MessageRouter", "UserInfoResponse received, deferring to DiscoveryManager.")
                }
                NetworkMessage.ContactShare::class.simpleName -> {
                    val contactShare = Json.decodeFromString<NetworkMessage.ContactShare>(networkPacket.payload)
                    handleContactShare(contactShare, networkPacket.senderId, currentUser.id)
                }
                NetworkMessage.ChannelInvitation::class.simpleName -> {
                    val invitation = Json.decodeFromString<NetworkMessage.ChannelInvitation>(networkPacket.payload)

                    val adminContact = contactDao.getContactById(invitation.adminId)
                    if (adminContact == null || !cryptoManager.verifySignature(
                            Json.encodeToString(invitation.copy(signature = "")),
                            invitation.signature,
                            adminContact.signingPublicKey
                        )) {
                        Log.w("MessageRouter", "Invalid signature for channel invitation from ${invitation.adminId}")
                        return
                    }

                    Log.d("MessageRouter", "Received valid channel invitation for channel: ${invitation.channelName}")

                    // Delegate to ChannelManager for processing the invitation
                    channelManager.handleChannelInvitation(invitation, fromPeerId)
                    // Then, save a local message indicating the invitation was received
                    val localMessage = MessageEntity(
                        id = UUID.randomUUID().toString(),
                        senderId = networkPacket.senderId,
                        recipientId = currentUser.id, // Recipient is current user
                        content = Json.encodeToString(invitation), // Store full invitation as JSON
                        type = MessageType.CHANNEL_INVITATION.name,
                        timestamp = invitation.timestamp,
                        hops = 0,
                        isDelivered = true,
                        filePath = invitation.channelId, // Store channelId for UI to act on
                        signature = "",
                        finalRecipientId = currentUser.id
                    )
                    messageDao.insertMessage(localMessage)
                }
                NetworkMessage.FeedSyncRequest::class.simpleName -> {
                    val request = Json.decodeFromString<NetworkMessage.FeedSyncRequest>(networkPacket.payload)
                    handleFeedSyncRequest(request, fromPeerId)
                }
                NetworkMessage.FeedSyncResponse::class.simpleName -> {
                    val response = Json.decodeFromString<NetworkMessage.FeedSyncResponse>(networkPacket.payload)
                    handleFeedSyncResponse(response, fromPeerId)
                }
                NetworkMessage.PostContentRequest::class.simpleName -> {
                    val request = Json.decodeFromString<NetworkMessage.PostContentRequest>(networkPacket.payload)
                    handlePostContentRequest(request, fromPeerId)
                }
                NetworkMessage.PostContent::class.simpleName -> {
                    val postContent = Json.decodeFromString<NetworkMessage.PostContent>(networkPacket.payload)
                    handlePostContent(postContent, fromPeerId)
                }
                NetworkMessage.NewComment::class.simpleName -> {
                    val newComment = Json.decodeFromString<NetworkMessage.NewComment>(networkPacket.payload)
                    handleNewComment(newComment)
                }
                NetworkMessage.LeaveChannel::class.simpleName -> {
                    val leaveChannel = Json.decodeFromString<NetworkMessage.LeaveChannel>(networkPacket.payload)
                    channelManager.handleLeaveChannelNotification(leaveChannel)
                }
                else -> Log.w("MessageRouter", "Unknown NetworkMessage type: ${networkPacket.type}")
            }
        } catch (e: Exception) {
            Log.e("MessageRouter", "Error processing network packet: ${e.message}", e)
        }
    }

    private suspend fun handleChatMessage(chatMessage: NetworkMessage.ChatMessage, currentUserId: String, fromPeerId: String) {
        // Check if this specific chat message has been processed before
        if (seenMessages.containsKey(chatMessage.messageId)) {
            Log.d("MessageRouter", "Duplicate chat message ${chatMessage.messageId} received. Checking if it's for me.")
            // If it's for me, send a delivery receipt again in case the previous one was lost
            if (chatMessage.recipientId == currentUserId) {
                sendDeliveryReceipt(chatMessage.messageId, chatMessage.senderId)
            }
            return // Already processed, or not for me and already forwarded
        }
        seenMessages[chatMessage.messageId] = System.currentTimeMillis()

        if (chatMessage.hops >= MAX_HOPS) {
            Log.w("MessageRouter", "Chat message ${chatMessage.messageId} exceeded max hops.")
            return
        }

        val senderContact = contactDao.getContactById(chatMessage.senderId)
        if (senderContact == null || !cryptoManager.verifySignature(
                chatMessage.encryptedContent,
                chatMessage.signature,
                senderContact.signingPublicKey
            )) {
            Log.w("MessageRouter", "Invalid signature for message ${chatMessage.messageId} from ${chatMessage.senderId}")
            return
        }

        val isChannelMessage = channelManager.getChannelMembers(chatMessage.recipientId).isNotEmpty()

        if (isChannelMessage) {
            val channelMembers = channelManager.getChannelMembers(chatMessage.recipientId)
            Log.d("MessageRouter", "handleChatMessage: Channel message for channel ${chatMessage.recipientId}. Current user ${currentUserId}. Is member: ${channelMembers.contains(currentUserId)}")
            if (channelMembers.contains(currentUserId)) {
                // Message is for a channel I am a member of
                saveAndProcessMessage(chatMessage, senderContact.publicKey)
            }
        } else if (chatMessage.recipientId == currentUserId) {
            // Direct message for me
            saveAndProcessMessage(chatMessage, senderContact.publicKey)
        } else {
            // Not for me, forward it
            // Store the message in this intermediary's database for retry
            val forwardedMessageEntity = MessageEntity(
                id = chatMessage.messageId,
                senderId = chatMessage.senderId,
                recipientId = currentUserId, // This node is the current recipient for forwarding purposes
                finalRecipientId = chatMessage.recipientId, // The ultimate recipient
                content = chatMessage.encryptedContent, // Store encrypted content
                type = chatMessage.messageType,
                timestamp = chatMessage.timestamp,
                hops = chatMessage.hops,
                isDelivered = false, // Mark as not delivered yet by this intermediary
                filePath = null, // File path is handled by the original sender
                signature = chatMessage.signature
            )
            messageDao.insertMessage(forwardedMessageEntity)
            Log.d("MessageRouter", "Message ${chatMessage.messageId} stored by intermediary ${currentUserId} for forwarding to ${chatMessage.recipientId}.")

            forwardMessage(forwardedMessageEntity, currentUserId, fromPeerId)
        }
    }

    private suspend fun saveAndProcessMessage(chatMessage: NetworkMessage.ChatMessage, senderPublicKey: String) {
        val decryptedContent = cryptoManager.decryptMessage(
            chatMessage.encryptedContent,
            senderPublicKey
        )
        if (decryptedContent != null) {
            val actualContent: String
            val actualFilePath: String?

            if (chatMessage.messageType != MessageType.TEXT.name && chatMessage.messageType != MessageType.CONTACT_SHARE.name) {
                val fileBytes = CryptoUtils.decodeBase64(decryptedContent)
                val fileName = "${chatMessage.messageId}.${getFileExtension(chatMessage.messageType)}"
                actualFilePath = memoryManager.saveMediaFile(fileName, fileBytes)
                actualContent = "[${chatMessage.messageType} Message]"
            } else {
                actualContent = decryptedContent
                actualFilePath = null
            }

            val messageEntity = MessageEntity(
                id = chatMessage.messageId,
                senderId = chatMessage.senderId,
                recipientId = chatMessage.recipientId,
                content = actualContent,
                type = chatMessage.messageType,
                timestamp = chatMessage.timestamp,
                hops = chatMessage.hops,
                isDelivered = true,
                filePath = actualFilePath,
                signature = chatMessage.signature,
                finalRecipientId = chatMessage.recipientId
            )
            messageDao.insertMessage(messageEntity)
            Log.d("MessageRouter", "Message ${chatMessage.messageId} delivered and saved.")

            sendDeliveryReceipt(chatMessage.messageId, chatMessage.senderId)
        } else {
            Log.e("MessageRouter", "Failed to decrypt message ${chatMessage.messageId} for recipient ${chatMessage.recipientId}")
        }
    }

    private suspend fun forwardMessageToChannel(chatMessage: NetworkMessage.ChatMessage, currentUserId: String, channelMembers: List<String>) {
        for (memberId in channelMembers) {
            if (memberId != currentUserId && memberId != chatMessage.senderId) {
                val memberContact = contactDao.getContactById(memberId)
                if (memberContact != null) {
                    val networkPacket = NetworkPacket(
                        type = NetworkMessage.ChatMessage::class.simpleName!!,
                        payload = Json.encodeToString(chatMessage.copy(hops = chatMessage.hops + 1)),
                        senderId = currentUserId,
                        timestamp = System.currentTimeMillis()
                    )
                    messageSender.sendPacket(Json.encodeToString(networkPacket).toByteArray(StandardCharsets.UTF_8), memberId)
                    Log.d("MessageRouter", "Forwarded channel message ${chatMessage.messageId} to member $memberId")
                }
            }
        }
    }

    private fun getFileExtension(messageType: String): String {
        return when (messageType) {
            MessageType.VOICE.name -> "aac"
            MessageType.IMAGE.name -> "jpg"
            MessageType.VIDEO.name -> "mp4"
            MessageType.FILE.name -> "bin"
            else -> "dat"
        }
    }

    @Suppress("ConstantConditionIf")
    private suspend fun forwardMessage(messageEntity: MessageEntity, currentUserId: String, fromPeerId: String) {
        Log.d("MessageRouter", "Attempting to forward message ${messageEntity.id} from ${messageEntity.senderId} to ${messageEntity.finalRecipientId} with hop count ${messageEntity.hops + 1}")

        val nextHopChatMessage = NetworkMessage.ChatMessage(
            messageId = messageEntity.id,
            senderId = messageEntity.senderId,
            recipientId = messageEntity.finalRecipientId, // The ultimate recipient
            encryptedContent = messageEntity.content,
            messageType = messageEntity.type,
            timestamp = messageEntity.timestamp,
            hops = messageEntity.hops + 1,
            signature = messageEntity.signature
        )

        // Get all currently connected peers (user IDs)
        val allConnectedPeers = messageSender.getAvailablePeerIds()

        // 1. Try to send directly to the final recipient if they are connected
        if (allConnectedPeers.contains(messageEntity.finalRecipientId)) {
            val networkPacket = NetworkPacket(
                type = NetworkMessage.ChatMessage::class.simpleName!!,
                payload = Json.encodeToString(nextHopChatMessage),
                senderId = currentUserId,
                timestamp = System.currentTimeMillis()
            )
            messageSender.sendPacket(Json.encodeToString(networkPacket).toByteArray(StandardCharsets.UTF_8), messageEntity.finalRecipientId)
            Log.d("MessageRouter", "Message ${messageEntity.id} forwarded directly to final recipient ${messageEntity.finalRecipientId}.")
            // Update the stored message as delivered if sent directly
            messageDao.updateMessage(messageEntity.copy(isDelivered = true))
            return
        }

        // 2. If not delivered directly, forward to intermediaries
        // Filter out the immediate sender (fromPeerId), the original sender, and the final recipient
        val eligiblePeers = allConnectedPeers.filter { peerId ->
            peerId != fromPeerId && peerId != messageEntity.senderId && peerId != messageEntity.finalRecipientId
        }.toMutableList()

        // If not delivered directly, forward to at least 5 random eligible intermediaries
        val numIntermediariesToForward = 5
        val peersToForwardTo = if (eligiblePeers.size > numIntermediariesToForward) {
            eligiblePeers.shuffled().take(numIntermediariesToForward)
        } else {
            eligiblePeers
        }

        if (peersToForwardTo.isEmpty()) {
            Log.d("MessageRouter", "No eligible peers to forward message ${messageEntity.id} to.")
            return
        }

        for (peerId in peersToForwardTo) {
            val networkPacket = NetworkPacket(
                type = NetworkMessage.ChatMessage::class.simpleName!!,
                payload = Json.encodeToString(nextHopChatMessage),
                senderId = currentUserId, // Our ID as the forwarder
                timestamp = System.currentTimeMillis()
            )
            messageSender.sendPacket(Json.encodeToString(networkPacket).toByteArray(StandardCharsets.UTF_8), peerId)
            Log.d("MessageRouter", "Message ${messageEntity.id} forwarded to intermediary $peerId.")
        }
    }

    suspend fun sendMessage(messageEntity: MessageEntity) {
        val currentUser = userDao.getUser() ?: return

        val isChannelMessage = channelManager.getChannelMembers(messageEntity.recipientId).isNotEmpty()

        if (isChannelMessage) {
            val channelMembers = channelManager.getChannelMembers(messageEntity.recipientId)
            for (memberId in channelMembers) {
                if (memberId == currentUser.id) continue // Don't send to self

                val memberContact = contactDao.getContactById(memberId)
                if (memberContact == null) {
                    Log.e("MessageRouter", "Channel member contact not found for ID: $memberId. Skipping message.")
                    continue
                }
                Log.d("MessageRouter", "Sending channel message ${messageEntity.id} to member $memberId (contact found: ${memberContact != null})")
                sendEncryptedMessageToRecipient(messageEntity, currentUser.toUser(), memberContact.toContact())
            }
        } else {
            val recipientContact = contactDao.getContactById(messageEntity.recipientId)
            if (recipientContact == null) {
                Log.e("MessageRouter", "Recipient contact not found for message ${messageEntity.id}")
                return
            }
            sendEncryptedMessageToRecipient(messageEntity, currentUser.toUser(), recipientContact.toContact())
        }

        messageDao.insertMessage(messageEntity.copy(isDelivered = false, signature = "", finalRecipientId = messageEntity.recipientId))
        Log.d("MessageRouter", "Message ${messageEntity.id} sent to network.")
    }

    private suspend fun sendEncryptedMessageToRecipient(originalMessage: MessageEntity, sender: com.example.rednexa.model.User, recipientContact: com.example.rednexa.model.Contact) {
        Log.d("MessageRouter", "sendEncryptedMessageToRecipient received filePath: ${originalMessage.filePath}")
        var finalMessageEntity = originalMessage
        val contentToEncrypt: String

        if (originalMessage.filePath != null) {
            // File should already be copied to local storage by ChatViewModel
            val file = File(originalMessage.filePath)

            if (file.exists()) {
                finalMessageEntity = originalMessage.copy(filePath = file.absolutePath)
                contentToEncrypt = CryptoUtils.encodeBase64(file.readBytes())
            } else {
                Log.e("MessageRouter", "Local file not found for multimedia message: ${originalMessage.filePath}")
                return
            }
        } else {
            contentToEncrypt = originalMessage.content
        }

        val encryptedContent = cryptoManager.encryptMessage(contentToEncrypt, recipientContact.publicKey)
        val signature = cryptoManager.signMessage(encryptedContent)

        Log.d("MessageRouter", "sendEncryptedMessageToRecipient: Sending message ${originalMessage.id} to recipientContact.userId: ${recipientContact.userId}, chatMessage.recipientId (channelId): ${originalMessage.recipientId}")
        val chatMessage = NetworkMessage.ChatMessage(
            messageId = finalMessageEntity.id,
            senderId = sender.id,
            recipientId = originalMessage.finalRecipientId, // Use finalRecipientId as the ultimate recipient
            encryptedContent = encryptedContent,
            messageType = finalMessageEntity.type,
            timestamp = finalMessageEntity.timestamp,
            hops = 0,
            signature = signature
        )

        val networkPacket = NetworkPacket(
            type = NetworkMessage.ChatMessage::class.simpleName!!,
            payload = Json.encodeToString(chatMessage),
            senderId = sender.id,
            timestamp = System.currentTimeMillis()
        )

        messageSender.sendPacket(Json.encodeToString(networkPacket).toByteArray(StandardCharsets.UTF_8), recipientContact.userId)
        Log.d("MessageRouter", "Message ${finalMessageEntity.id} sent to ${recipientContact.username} via network.")
    }

    private suspend fun sendDeliveryReceipt(messageId: String, originalSenderId: String) {
        val currentUser = userDao.getUser() ?: return
        val receipt = NetworkMessage.DeliveryReceipt(
            messageId = messageId,
            recipientId = originalSenderId,
            timestamp = System.currentTimeMillis()
        )
        val networkPacket = NetworkPacket(
            type = NetworkMessage.DeliveryReceipt::class.simpleName!!,
            payload = Json.encodeToString(receipt),
            senderId = currentUser.id,
            timestamp = System.currentTimeMillis()
        )
        messageSender.sendPacket(Json.encodeToString(networkPacket).toByteArray(StandardCharsets.UTF_8), currentUser.id)
        Log.d("MessageRouter", "Delivery receipt for $messageId sent to $originalSenderId.")
    }

    private suspend fun handleDeliveryReceipt(receipt: NetworkMessage.DeliveryReceipt, currentUserId: String) {
        Log.d("MessageRouter", "Handling delivery receipt for message ${receipt.messageId}. Current user: $currentUserId, Receipt recipient: ${receipt.recipientId}")
        if (receipt.recipientId == currentUserId) {
            messageDao.markMessageDelivered(receipt.messageId)
            Log.d("MessageRouter", "Message ${receipt.messageId} marked as delivered for user $currentUserId.")
        } else {
            Log.d("MessageRouter", "Forwarding delivery receipt for message ${receipt.messageId} from $currentUserId to ${receipt.recipientId}")
            val currentUser = userDao.getUser() ?: run {
                Log.e("MessageRouter", "Cannot forward receipt, current user is null.")
                return
            }
            val networkPacket = NetworkPacket(
                type = NetworkMessage.DeliveryReceipt::class.simpleName!!,
                payload = Json.encodeToString(receipt),
                senderId = currentUser.id,
                timestamp = System.currentTimeMillis()
            )
            messageSender.sendPacket(Json.encodeToString(networkPacket).toByteArray(StandardCharsets.UTF_8), receipt.recipientId)
            Log.d("MessageRouter", "Delivery receipt for ${receipt.messageId} forwarded to network by $currentUserId.")
        }
    }

    private suspend fun handleUserInfoRequest(request: NetworkMessage.UserInfoRequest, currentUserId: String, currentUsername: String, currentUserPublicKey: String, currentUserSigningPublicKey: String, fromPeerId: String) {
        if (request.userId == currentUserId) {
            val response = NetworkMessage.UserInfoResponse(
                userId = currentUserId,
                username = currentUsername,
                publicKey = currentUserPublicKey,
                signingPublicKey = currentUserSigningPublicKey,
                timestamp = System.currentTimeMillis()
            )
            val networkPacket = NetworkPacket(
                type = NetworkMessage.UserInfoResponse::class.simpleName!!,
                payload = Json.encodeToString(response),
                senderId = currentUserId,
                timestamp = System.currentTimeMillis()
            )
            messageSender.sendPacket(Json.encodeToString(networkPacket).toByteArray(StandardCharsets.UTF_8), fromPeerId)
            Log.d("MessageRouter", "Sent UserInfoResponse to $fromPeerId.")
        }
    }

    suspend fun retryPendingMessages() {
        val currentUser = userDao.getUser() ?: return
        val currentUserId = currentUser.id

        val pendingMessages = messageDao.getAllPendingMessages()
        Log.d("MessageRouter", "Retrying ${pendingMessages.size} pending messages.")

        val allConnectedPeers = messageSender.getAvailablePeerIds()

        pendingMessages.forEach { messageEntity ->
            if (messageEntity.hops >= MAX_HOPS) {
                Log.w("MessageRouter", "Message ${messageEntity.id} exceeded max hops during retry. Deleting.")
                messageDao.deleteMessage(messageEntity.id) // Assuming a deleteMessage function exists
                return@forEach
            }

            // 1. Prioritize Direct Delivery to finalRecipientId
            if (allConnectedPeers.contains(messageEntity.finalRecipientId)) {
                Log.d("MessageRouter", "Retrying: Direct delivery attempt for message ${messageEntity.id} to ${messageEntity.finalRecipientId}.")
                val nextHopChatMessage = NetworkMessage.ChatMessage(
                    messageId = messageEntity.id,
                    senderId = messageEntity.senderId,
                    recipientId = messageEntity.finalRecipientId,
                    encryptedContent = messageEntity.content,
                    messageType = messageEntity.type,
                    timestamp = messageEntity.timestamp,
                    hops = messageEntity.hops + 1,
                    signature = messageEntity.signature
                )
                val networkPacket = NetworkPacket(
                    type = NetworkMessage.ChatMessage::class.simpleName!!,
                    payload = Json.encodeToString(nextHopChatMessage),
                    senderId = currentUserId,
                    timestamp = System.currentTimeMillis()
                )
                messageSender.sendPacket(Json.encodeToString(networkPacket).toByteArray(StandardCharsets.UTF_8), messageEntity.finalRecipientId)
                // Do NOT mark as delivered here. Wait for DeliveryReceipt.
                return@forEach // Move to next pending message
            }

            // 2. If not directly connected, forward to multiple intermediaries
            val eligiblePeers = allConnectedPeers.filter { peerId ->
                peerId != currentUserId && peerId != messageEntity.senderId && peerId != messageEntity.finalRecipientId
            }.toMutableList()

            val numIntermediariesToForward = 5
            val peersToForwardTo = if (eligiblePeers.size > numIntermediariesToForward) {
                eligiblePeers.shuffled().take(numIntermediariesToForward)
            } else {
                eligiblePeers
            }

            if (peersToForwardTo.isEmpty()) {
                Log.d("MessageRouter", "Retrying: No eligible peers to forward message ${messageEntity.id} to.")
                return@forEach
            }

            val nextHopChatMessage = NetworkMessage.ChatMessage(
                messageId = messageEntity.id,
                senderId = messageEntity.senderId,
                recipientId = messageEntity.finalRecipientId, // The ultimate recipient
                encryptedContent = messageEntity.content,
                messageType = messageEntity.type,
                timestamp = messageEntity.timestamp,
                hops = messageEntity.hops + 1,
                signature = messageEntity.signature
            )

            for (peerId in peersToForwardTo) {
                val networkPacket = NetworkPacket(
                    type = NetworkMessage.ChatMessage::class.simpleName!!,
                    payload = Json.encodeToString(nextHopChatMessage),
                    senderId = currentUserId, // Our ID as the forwarder
                    timestamp = System.currentTimeMillis()
                )
                messageSender.sendPacket(Json.encodeToString(networkPacket).toByteArray(StandardCharsets.UTF_8), peerId)
                Log.d("MessageRouter", "Retrying: Message ${messageEntity.id} forwarded to intermediary $peerId.")
            }
        }
    }

    private suspend fun handleFeedSyncRequest(request: NetworkMessage.FeedSyncRequest, fromPeerId: String) {
        Log.d("MessageRouter", "Received FeedSyncRequest from $fromPeerId")
        val localPosts = postRepository.getAllPostsSortedByTimestampDesc().first() as List<com.example.rednexa.model.Post> // Get all local posts
        val localKnownPosts: Map<String, Long> = localPosts.associate { it.postId to it.timestamp }

        val missingFromMe = request.knownPosts.filter { (postId, timestamp) ->
            !localKnownPosts.containsKey(postId) || (localKnownPosts[postId]?.let { it < timestamp } ?: true)
        }.keys.toList()

        val newPostsMetadata: Map<String, Long> = localKnownPosts.filter { (postId, timestamp) ->
            !request.knownPosts.containsKey(postId) || (request.knownPosts[postId]?.let { it < timestamp } ?: true)
        }

        val response = NetworkMessage.FeedSyncResponse(
            missingPostIds = missingFromMe,
            newPostsMetadata = newPostsMetadata
        )

        val networkPacket = NetworkPacket(
            type = NetworkMessage.FeedSyncResponse::class.simpleName!!,
            payload = Json.encodeToString(response),
            senderId = getUserId()!!,
            timestamp = System.currentTimeMillis()
        )
        messageSender.sendPacket(Json.encodeToString(networkPacket).toByteArray(StandardCharsets.UTF_8), fromPeerId)
        Log.d("MessageRouter", "Sent FeedSyncResponse to $fromPeerId. Missing from me: ${missingFromMe.size}, New posts metadata: ${newPostsMetadata.size}")
    }

    private suspend fun handleFeedSyncResponse(response: NetworkMessage.FeedSyncResponse, fromPeerId: String) {
        Log.d("MessageRouter", "Received FeedSyncResponse from $fromPeerId. Missing posts: ${response.missingPostIds.size}, New posts metadata: ${response.newPostsMetadata.size}")

        // Request missing posts from the peer
        response.missingPostIds.forEach { postId ->
            val request = NetworkMessage.PostContentRequest(postId = postId)
            val networkPacket = NetworkPacket(
                type = NetworkMessage.PostContentRequest::class.simpleName!!,
                payload = Json.encodeToString(request),
                senderId = getUserId()!!,
                timestamp = System.currentTimeMillis()
            )
            messageSender.sendPacket(Json.encodeToString(networkPacket).toByteArray(StandardCharsets.UTF_8), fromPeerId)
            Log.d("MessageRouter", "Requested PostContent for $postId from $fromPeerId")
        }

        // Send posts that the peer is missing
        response.newPostsMetadata.forEach { (postId, _) ->
            scope.launch {
                val post = postRepository.getPostById(postId)
                if (post != null) {
                    val postContent = NetworkMessage.PostContent(post = post)
                    val networkPacket = NetworkPacket(
                        type = NetworkMessage.PostContent::class.simpleName!!,
                        payload = Json.encodeToString(postContent),
                        senderId = getUserId()!!,
                        timestamp = System.currentTimeMillis()
                    )
                    messageSender.sendPacket(Json.encodeToString(networkPacket).toByteArray(StandardCharsets.UTF_8), fromPeerId)
                    Log.d("MessageRouter", "Sent PostContent for $postId to $fromPeerId")
                }
            }
        }
    }

    private suspend fun handlePostContentRequest(request: NetworkMessage.PostContentRequest, fromPeerId: String) {
        Log.d("MessageRouter", "Received PostContentRequest for ${request.postId} from $fromPeerId")
        val post = postRepository.getPostById(request.postId)
        if (post != null) {
            val imageData = post.imagePath?.let {
                try {
                    val file = File(it)
                    if (file.exists()) {
                        CryptoUtils.encodeBase64(file.readBytes())
                    } else {
                        null
                    }
                } catch (e: Exception) {
                    Log.e("MessageRouter", "Error reading image file for post ${post.postId}", e)
                    null
                }
            }

            val postContent = NetworkMessage.PostContent(post = post, imageData = imageData)
            val networkPacket = NetworkPacket(
                type = NetworkMessage.PostContent::class.simpleName!!,
                payload = Json.encodeToString(postContent),
                senderId = getUserId()!!,
                timestamp = System.currentTimeMillis()
            )
            messageSender.sendPacket(Json.encodeToString(networkPacket).toByteArray(StandardCharsets.UTF_8), fromPeerId)
            Log.d("MessageRouter", "Sent PostContent for ${request.postId} to $fromPeerId")
        } else {
            Log.w("MessageRouter", "Post ${request.postId} not found for PostContentRequest from $fromPeerId")
        }
    }

    private suspend fun handlePostContent(postContent: NetworkMessage.PostContent, fromPeerId: String) {
        Log.d("MessageRouter", "Received PostContent for ${postContent.post.postId} from $fromPeerId with hops: ${postContent.hops}")

        // 1. Check if post has been seen before to prevent processing loops
        val postId = postContent.post.postId
        if (seenPosts.containsKey(postId)) {
            Log.d("MessageRouter", "Post $postId already processed. Ignoring.")
            return
        }

        // 2. Save the post locally (and mark as seen)
        val postToSave = if (postContent.imageData != null) {
            try {
                val imageBytes = CryptoUtils.decodeBase64(postContent.imageData)
                val fileName = "post_image_${postContent.post.postId}.jpg"
                val newPath = memoryManager.saveMediaFile(fileName, imageBytes)
                postContent.post.copy(imagePath = newPath)
            } catch (e: Exception) {
                Log.e("MessageRouter", "Error decoding or saving image for post ${postContent.post.postId}", e)
                postContent.post.copy(imagePath = null)
            }
        } else {
            postContent.post
        }
        postRepository.insertPost(postToSave)
        seenPosts[postId] = System.currentTimeMillis() // Mark as seen after successful save
        Log.d("MessageRouter", "Saved post ${postToSave.postId} from $fromPeerId with image path: ${postToSave.imagePath}")

        // 3. Forward the post to other peers (Gossip)
        if (postContent.hops < MAX_HOPS) {
            val currentUser = userDao.getUser() ?: return
            val fromUserId = this.discoveryManager.nearbyPeers.value.find { it.endpointId == fromPeerId }?.userId

            val nextHopPostContent = postContent.copy(hops = postContent.hops + 1)
            val networkPacket = NetworkPacket(
                type = NetworkMessage.PostContent::class.simpleName!!,
                payload = Json.encodeToString(nextHopPostContent),
                senderId = currentUser.id, // This node is the new sender for the next hop
                timestamp = System.currentTimeMillis()
            )
            val packetBytes = Json.encodeToString(networkPacket).toByteArray(StandardCharsets.UTF_8)

            // Get all connected peers (as userIds)
            val allConnectedUserIds = messageSender.getAvailablePeerIds()

            // Exclude the user we received it from, the original author, and ourselves
            val peersToForwardTo = allConnectedUserIds.filter { it != fromUserId && it != postContent.post.authorId && it != currentUser.id }

            if (peersToForwardTo.isNotEmpty()) {
                Log.d("MessageRouter", "Forwarding post ${postContent.post.postId} to ${peersToForwardTo.size} peers.")
                peersToForwardTo.forEach { peerUserId ->
                    // sendPacket takes userId
                    messageSender.sendPacket(packetBytes, peerUserId)
                    Log.d("MessageRouter", "-> Forwarded post to peer $peerUserId")
                }
            }
        } else {
            Log.d("MessageRouter", "Post ${postContent.post.postId} reached max hops. Not forwarding.")
        }
    }
    suspend fun sendContactShare(contactToShare: com.example.rednexa.storage.ContactEntity, recipientId: String) {
        val currentUser = userDao.getUser() ?: return
        val contactShareMessage = NetworkMessage.ContactShare(contact = contactToShare, timestamp = System.currentTimeMillis())
        val networkPacket = NetworkPacket(
            type = NetworkMessage.ContactShare::class.simpleName!!,
            payload = Json.encodeToString(contactShareMessage),
            senderId = currentUser.id,
            timestamp = System.currentTimeMillis()
        )
        messageSender.sendPacket(Json.encodeToString(networkPacket).toByteArray(StandardCharsets.UTF_8), recipientId)
        Log.d("MessageRouter", "Contact ${contactToShare.username} shared with $recipientId.")

        // Also save a local message indicating the share
        val localMessage = MessageEntity(
            id = UUID.randomUUID().toString(),
            senderId = currentUser.id,
            recipientId = recipientId,
            content = "Shared contact: ${contactToShare.username}",
            type = MessageType.CONTACT_SHARE.name,
            timestamp = System.currentTimeMillis(),
            hops = 0,
            isDelivered = true, // Mark as delivered locally
            filePath = contactToShare.userId, // Store the userId here for robust lookup
            signature = "",
            finalRecipientId = recipientId
        )
        messageDao.insertMessage(localMessage)
    }

    suspend fun sendChannelInvitation(channelId: String, channelName: String, description: String?, adminId: String, recipientId: String) {
        val currentUser = userDao.getUser() ?: return
        val invitationPayload = Json.encodeToString(NetworkMessage.ChannelInvitation(
            channelId = channelId,
            channelName = channelName,
            description = description,
            adminId = adminId,
            timestamp = System.currentTimeMillis(),
            signature = "" // Will be signed below
        ))
        val signature = cryptoManager.signMessage(invitationPayload)

        val channelInvitation = NetworkMessage.ChannelInvitation(
            channelId = channelId,
            channelName = channelName,
            description = description,
            adminId = adminId,
            timestamp = System.currentTimeMillis(),
            signature = signature
        )
        val networkPacket = NetworkPacket(
            type = NetworkMessage.ChannelInvitation::class.simpleName!!,
            payload = Json.encodeToString(channelInvitation),
            senderId = currentUser.id,
            timestamp = System.currentTimeMillis()
        )
        messageSender.sendPacket(Json.encodeToString(networkPacket).toByteArray(StandardCharsets.UTF_8), recipientId)
        Log.d("MessageRouter", "Channel invitation for ${channelName} sent to $recipientId.")

        // Optionally, save a local message indicating the invitation was sent
        val localMessage = MessageEntity(
            id = UUID.randomUUID().toString(),
            senderId = currentUser.id,
            recipientId = recipientId,
            content = Json.encodeToString(channelInvitation), // Store full invitation as JSON
            type = MessageType.CHANNEL_INVITATION.name,
            timestamp = System.currentTimeMillis(),
            hops = 0,
            isDelivered = true,
            filePath = channelInvitation.channelId, // Store channelId for UI to act on
            signature = "",
            finalRecipientId = recipientId
        )
        messageDao.insertMessage(localMessage)
    }

    suspend fun broadcastNewPost(post: Post) {
        val currentUser = userDao.getUser() ?: return
        Log.d("MessageRouter", "Broadcasting new post ${post.postId}")

        val imageData = post.imagePath?.let {
            try {
                val file = File(it)
                if (file.exists()) {
                    CryptoUtils.encodeBase64(file.readBytes())
                } else {
                    null
                }
            } catch (e: Exception) {
                Log.e("MessageRouter", "Error reading image file for broadcast post ${post.postId}", e)
                null
            }
        }

        val postContent = NetworkMessage.PostContent(post = post, imageData = imageData)
        val networkPacket = NetworkPacket(
            type = NetworkMessage.PostContent::class.simpleName!!,
            payload = Json.encodeToString(postContent),
            senderId = currentUser.id,
            timestamp = System.currentTimeMillis()
        )
        // Broadcast to all peers
        val peerIds = messageSender.getAvailablePeerIds()
        peerIds.forEach { peerId ->
            messageSender.sendPacket(Json.encodeToString(networkPacket).toByteArray(StandardCharsets.UTF_8), peerId)
        }
        Log.d("MessageRouter", "Broadcasted post ${post.postId} to ${peerIds.size} peers.")
    }

    private suspend fun handleContactShare(contactShare: NetworkMessage.ContactShare, senderId: String, currentUserId: String) {
        // Add/update the shared contact in the recipient's contact list
        contactDao.insertContact(contactShare.contact)
        Log.d("MessageRouter", "Received and saved shared contact: ${contactShare.contact.username}")

        // Create a local message to display in the chat
        val localMessage = MessageEntity(
            id = UUID.randomUUID().toString(),
            senderId = senderId,
            recipientId = currentUserId, // The current user is the recipient of this message
            content = "Received contact: ${contactShare.contact.username}",
            type = MessageType.CONTACT_SHARE.name,
            timestamp = contactShare.timestamp,
            hops = 0,
            isDelivered = true,
            filePath = contactShare.contact.userId, // Store the userId here for robust lookup
            signature = "",
            finalRecipientId = currentUserId
        )
        messageDao.insertMessage(localMessage)
    }

    private suspend fun handleNewComment(newComment: NetworkMessage.NewComment) {
        Log.d("MessageRouter", "Received new comment for post ${newComment.comment.postId}")
        commentRepository.insertComment(newComment.comment)
    }

    suspend fun broadcastNewComment(comment: com.example.rednexa.model.Comment) {
        val currentUser = userDao.getUser() ?: return
        Log.d("MessageRouter", "Broadcasting new comment ${comment.commentId}")

        val newCommentMessage = NetworkMessage.NewComment(comment = comment)
        val networkPacket = NetworkPacket(
            type = NetworkMessage.NewComment::class.simpleName!!,
            payload = Json.encodeToString(newCommentMessage),
            senderId = currentUser.id,
            timestamp = System.currentTimeMillis()
        )

        val peerIds = messageSender.getAvailablePeerIds()
        peerIds.forEach { peerId ->
            messageSender.sendPacket(Json.encodeToString(networkPacket).toByteArray(StandardCharsets.UTF_8), peerId)
        }
        Log.d("MessageRouter", "Broadcasted comment ${comment.commentId} to ${peerIds.size} peers.")
    }

    companion object {
        private const val TAG = "MessageRouter"
    }
}