package com.example.rednexa.messaging

import android.util.Log
import com.example.rednexa.crypto.CryptoManager
import com.example.rednexa.crypto.CryptoUtils
import com.example.rednexa.data.CommentRepository
import com.example.rednexa.data.ContactDao
import com.example.rednexa.data.MessageDao
import com.example.rednexa.data.PostRepository
import com.example.rednexa.data.UserDao
import com.example.rednexa.model.Comment
import com.example.rednexa.model.Message
import com.example.rednexa.model.MessageType
import com.example.rednexa.model.Post
import com.example.rednexa.model.User
import com.example.rednexa.network.NetworkMessage
import com.example.rednexa.network.NetworkPacket
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.first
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
    val postRepository: PostRepository,
    private val commentRepository: CommentRepository
) {

    lateinit var channelManager: com.example.rednexa.channel.ChannelManager
        private set
    lateinit var discoveryManager: com.example.rednexa.discovery.DiscoveryManager
        private set

    fun initChannelManager(manager: com.example.rednexa.channel.ChannelManager) {
        channelManager = manager
    }

    fun initDiscoveryManager(manager: com.example.rednexa.discovery.DiscoveryManager) {
        discoveryManager = manager
    }

    private val seenMessages = ConcurrentHashMap<String, Long>() // messageId to timestamp
    private val seenPosts = ConcurrentHashMap<String, Long>() // postId to timestamp
    private val MESSAGE_SEEN_DURATION_MS = TimeUnit.MINUTES.toMillis(30)
    private val MAX_HOPS = 10

    init {
        Log.d(TAG, "MessageRouter initialized.")
        scope.launch {
            while (true) {
                kotlinx.coroutines.delay(TimeUnit.MINUTES.toMillis(5))
                cleanupSeenMessages()
                cleanupSeenPosts()
            }
        }
    }

    private fun cleanupSeenMessages() {
        val initialSize = seenMessages.size
        val currentTime = System.currentTimeMillis()
        seenMessages.entries.removeIf { it.value < currentTime - MESSAGE_SEEN_DURATION_MS }
        val removedCount = initialSize - seenMessages.size
        if (removedCount > 0) {
            Log.d(TAG, "cleanupSeenMessages: Removed $removedCount expired message entries.")
        }
    }

    private fun cleanupSeenPosts() {
        val initialSize = seenPosts.size
        val currentTime = System.currentTimeMillis()
        seenPosts.entries.removeIf { it.value < currentTime - MESSAGE_SEEN_DURATION_MS }
        val removedCount = initialSize - seenPosts.size
        if (removedCount > 0) {
            Log.d(TAG, "cleanupSeenPosts: Removed $removedCount expired post entries.")
        }
    }

    fun clearSeenMessages() {
        Log.d(TAG, "clearSeenMessages: Clearing all seen message history.")
        seenMessages.clear()
    }

    suspend fun getUserId(): String? {
        return userDao.getUser()?.id
    }

    suspend fun receiveMessage(networkPacket: NetworkPacket, fromPeerId: String) {
        Log.d(TAG, "receiveMessage: Packet from $fromPeerId, type=${networkPacket.type}, sender=${networkPacket.senderId}, time=${networkPacket.timestamp}")
        val currentUser = userDao.getUser()
        if (currentUser == null) {
            Log.e(TAG, "receiveMessage: Cannot process packet, no local user found. Dropping packet.")
            return
        }

        val packetSignature = networkPacket.type + networkPacket.senderId + networkPacket.timestamp
        if (seenMessages.containsKey(packetSignature)) {
            Log.d(TAG, "receiveMessage: Duplicate packet received, ignoring. Signature: $packetSignature")
            return
        }
        seenMessages[packetSignature] = System.currentTimeMillis()

        try {
            when (networkPacket.type) {
                NetworkMessage.ChatMessage::class.simpleName -> {
                    Log.d(TAG, "receiveMessage: Routing as ChatMessage.")
                    val chatMessage = Json.decodeFromString<NetworkMessage.ChatMessage>(networkPacket.payload)
                    handleChatMessage(chatMessage, currentUser.id, fromPeerId)
                }
                NetworkMessage.DeliveryReceipt::class.simpleName -> {
                    Log.d(TAG, "receiveMessage: Routing as DeliveryReceipt.")
                    val receipt = Json.decodeFromString<NetworkMessage.DeliveryReceipt>(networkPacket.payload)
                    handleDeliveryReceipt(receipt, currentUser.id)
                }
                NetworkMessage.ChannelAnnouncement::class.simpleName -> {
                    Log.d(TAG, "receiveMessage: Routing as ChannelAnnouncement.")
                    val channelAnnouncement = Json.decodeFromString<NetworkMessage.ChannelAnnouncement>(networkPacket.payload)
                    channelManager.handleChannelAnnouncement(channelAnnouncement, fromPeerId)
                }
                NetworkMessage.JoinRequest::class.simpleName -> {
                    Log.d(TAG, "receiveMessage: Routing as JoinRequest.")
                    val joinRequest = Json.decodeFromString<NetworkMessage.JoinRequest>(networkPacket.payload)
                    channelManager.handleJoinRequest(joinRequest, fromPeerId)
                }
                NetworkMessage.JoinResponse::class.simpleName -> {
                    Log.d(TAG, "receiveMessage: Routing as JoinResponse.")
                    val joinResponse = Json.decodeFromString<NetworkMessage.JoinResponse>(networkPacket.payload)
                    channelManager.handleJoinResponse(joinResponse)
                }
                NetworkMessage.UserInfoRequest::class.simpleName -> {
                    Log.d(TAG, "receiveMessage: Routing as UserInfoRequest.")
                    val userInfoRequest = Json.decodeFromString<NetworkMessage.UserInfoRequest>(networkPacket.payload)
                    handleUserInfoRequest(userInfoRequest, currentUser.id, currentUser.username, currentUser.publicKey, currentUser.signingPublicKey, fromPeerId)
                }
                NetworkMessage.UserInfoResponse::class.simpleName -> {
                    Log.d(TAG, "receiveMessage: Routing as UserInfoResponse.")
                    // This is handled by DiscoveryManager, logging there is sufficient.
                }
                NetworkMessage.ContactShare::class.simpleName -> {
                    Log.d(TAG, "receiveMessage: Routing as ContactShare.")
                    val contactShare = Json.decodeFromString<NetworkMessage.ContactShare>(networkPacket.payload)
                    handleContactShare(contactShare, networkPacket.senderId, currentUser.id)
                }
                NetworkMessage.ChannelInvitation::class.simpleName -> {
                    Log.d(TAG, "receiveMessage: Routing as ChannelInvitation.")
                    val invitation = Json.decodeFromString<NetworkMessage.ChannelInvitation>(networkPacket.payload)
                    handleChannelInvitation(invitation, networkPacket.senderId, currentUser.id, fromPeerId)
                }
                NetworkMessage.FeedSyncRequest::class.simpleName -> {
                    Log.d(TAG, "receiveMessage: Routing as FeedSyncRequest.")
                    val request = Json.decodeFromString<NetworkMessage.FeedSyncRequest>(networkPacket.payload)
                    handleFeedSyncRequest(request, fromPeerId)
                }
                NetworkMessage.FeedSyncResponse::class.simpleName -> {
                    Log.d(TAG, "receiveMessage: Routing as FeedSyncResponse.")
                    val response = Json.decodeFromString<NetworkMessage.FeedSyncResponse>(networkPacket.payload)
                    handleFeedSyncResponse(response, fromPeerId)
                }
                NetworkMessage.PostContentRequest::class.simpleName -> {
                    Log.d(TAG, "receiveMessage: Routing as PostContentRequest.")
                    val request = Json.decodeFromString<NetworkMessage.PostContentRequest>(networkPacket.payload)
                    handlePostContentRequest(request, fromPeerId)
                }
                NetworkMessage.PostContent::class.simpleName -> {
                    Log.d(TAG, "receiveMessage: Routing as PostContent.")
                    val postContent = Json.decodeFromString<NetworkMessage.PostContent>(networkPacket.payload)
                    handlePostContent(postContent, fromPeerId)
                }
                NetworkMessage.NewComment::class.simpleName -> {
                    Log.d(TAG, "receiveMessage: Routing as NewComment.")
                    val newComment = Json.decodeFromString<NetworkMessage.NewComment>(networkPacket.payload)
                    handleNewComment(newComment)
                }
                else -> Log.w(TAG, "receiveMessage: Unknown or unhandled NetworkMessage type: ${networkPacket.type}")
            }
        } catch (e: Exception) {
            Log.e(TAG, "receiveMessage: Error processing network packet payload for type ${networkPacket.type}", e)
        }
    }

    private suspend fun handleChatMessage(chatMessage: NetworkMessage.ChatMessage, currentUserId: String, fromPeerId: String) {
        Log.d(TAG, "handleChatMessage: id=${chatMessage.messageId}, from=${chatMessage.senderId}, to=${chatMessage.recipientId}, hops=${chatMessage.hops}")

        if (seenMessages.containsKey(chatMessage.messageId)) {
            Log.d(TAG, "handleChatMessage: Duplicate chat message ID ${chatMessage.messageId} received, ignoring.")
            return
        }

        if (chatMessage.hops >= MAX_HOPS) {
            Log.w(TAG, "handleChatMessage: Chat message ${chatMessage.messageId} exceeded max hops. Dropping.")
            return
        }

        val senderContact = contactDao.getContactById(chatMessage.senderId)
        if (senderContact == null) {
            Log.w(TAG, "handleChatMessage: Could not find contact for senderId ${chatMessage.senderId}. Message ${chatMessage.messageId} cannot be verified.")
            return
        }

        if (!cryptoManager.verifySignature(chatMessage.encryptedContent, chatMessage.signature, senderContact.signingPublicKey)) {
            Log.e(TAG, "handleChatMessage: INVALID SIGNATURE for message ${chatMessage.messageId} from ${chatMessage.senderId}. Dropping message.")
            return
        }
        Log.d(TAG, "handleChatMessage: Signature VERIFIED for message ${chatMessage.messageId}")

        val isForMe = chatMessage.recipientId == currentUserId
        val isChannelMessage = !isForMe && channelManager.getChannelMembers(chatMessage.recipientId).contains(currentUserId)

        if (isForMe || isChannelMessage) {
            Log.i(TAG, "handleChatMessage: Message ${chatMessage.messageId} is for me (or a channel I'm in). Processing and saving.")
            saveAndProcessMessage(chatMessage, senderContact.publicKey)
            seenMessages[chatMessage.messageId] = System.currentTimeMillis()
        } else {
            Log.i(TAG, "handleChatMessage: Message ${chatMessage.messageId} is not for me. Storing and attempting to forward.")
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
                filePath = null,
                signature = chatMessage.signature
            )
            messageDao.insertMessage(forwardedMessageEntity)
            Log.d(TAG, "handleChatMessage: Message ${chatMessage.messageId} stored by intermediary ${currentUserId} for forwarding to ${chatMessage.recipientId}.")
            forwardMessage(forwardedMessageEntity, currentUserId, fromPeerId)
        }
    }

    private suspend fun saveAndProcessMessage(chatMessage: NetworkMessage.ChatMessage, senderPublicKey: String) {
        val decryptedContent = cryptoManager.decryptMessage(chatMessage.encryptedContent, senderPublicKey)
        if (decryptedContent == null) {
            Log.e(TAG, "saveAndProcessMessage: Failed to decrypt message ${chatMessage.messageId} from ${chatMessage.senderId}")
            return
        }
        Log.d(TAG, "saveAndProcessMessage: Message ${chatMessage.messageId} decrypted successfully.")

        val actualContent: String
        val actualFilePath: String?

        if (chatMessage.messageType != MessageType.TEXT.name && chatMessage.messageType != MessageType.CONTACT_SHARE.name) {
            try {
                val fileBytes = CryptoUtils.decodeBase64(decryptedContent)
                val fileName = "${chatMessage.messageId}.${getFileExtension(chatMessage.messageType)}"
                actualFilePath = memoryManager.saveMediaFile(fileName, fileBytes)
                actualContent = "[${chatMessage.messageType} Message]"
                Log.d(TAG, "saveAndProcessMessage: Saved media file for message ${chatMessage.messageId} to $actualFilePath")
            } catch (e: Exception) {
                Log.e(TAG, "saveAndProcessMessage: Failed to decode or save media for message ${chatMessage.messageId}", e)
                return
            }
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
        Log.i(TAG, "saveAndProcessMessage: Message ${chatMessage.messageId} delivered and saved to database.")

        sendDeliveryReceipt(chatMessage.messageId, chatMessage.senderId)
    }

    private suspend fun forwardMessage(messageEntity: MessageEntity, currentUserId: String, fromPeerId: String) {
        Log.d(TAG, "forwardMessage: Attempting to forward message ${messageEntity.id} from ${messageEntity.senderId} to ${messageEntity.finalRecipientId} with hop count ${messageEntity.hops + 1}")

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

        val allConnectedUserIds = messageSender.getAvailablePeerIds()
        val fromUserId = discoveryManager.nearbyPeers.value.find { it.endpointId == fromPeerId }?.userId

        val eligiblePeers = allConnectedUserIds.filter { it != fromUserId && it != messageEntity.senderId && it != currentUserId }

        if (eligiblePeers.contains(messageEntity.finalRecipientId)) {
            Log.d(TAG, "forwardMessage: Direct route found for message ${messageEntity.id} to ${messageEntity.finalRecipientId}.")
            val networkPacket = NetworkPacket(NetworkMessage.ChatMessage::class.simpleName!!, Json.encodeToString(nextHopChatMessage), currentUserId, System.currentTimeMillis())
            messageSender.sendPacket(Json.encodeToString(networkPacket).toByteArray(StandardCharsets.UTF_8), messageEntity.finalRecipientId)
            return
        }

        val numIntermediariesToForward = 5
        val peersToForwardTo = if (eligiblePeers.size > numIntermediariesToForward) eligiblePeers.shuffled().take(numIntermediariesToForward) else eligiblePeers

        if (peersToForwardTo.isEmpty()) {
            Log.d(TAG, "forwardMessage: No eligible peers to forward message ${messageEntity.id} to.")
            return
        }

        Log.d(TAG, "forwardMessage: Forwarding message ${messageEntity.id} to ${peersToForwardTo.size} intermediaries: ${peersToForwardTo.joinToString()}")
        for (peerId in peersToForwardTo) {
            val networkPacket = NetworkPacket(NetworkMessage.ChatMessage::class.simpleName!!, Json.encodeToString(nextHopChatMessage), currentUserId, System.currentTimeMillis())
            messageSender.sendPacket(Json.encodeToString(networkPacket).toByteArray(StandardCharsets.UTF_8), peerId)
        }
    }

    suspend fun sendMessage(messageEntity: MessageEntity) {
        val currentUser = userDao.getUser()
        if (currentUser == null) {
            Log.e(TAG, "sendMessage: Cannot send message, no local user.")
            return
        }
        Log.d(TAG, "sendMessage: Preparing to send message ${messageEntity.id} from ${currentUser.id} to ${messageEntity.recipientId}")

        val isChannelMessage = channelManager.getChannelMembers(messageEntity.recipientId).isNotEmpty()

        if (isChannelMessage) {
            val channelMembers = channelManager.getChannelMembers(messageEntity.recipientId)
            Log.d(TAG, "sendMessage: Message ${messageEntity.id} is a channel message for ${channelMembers.size} members.")
            for (memberId in channelMembers) {
                if (memberId == currentUser.id) continue
                val memberContact = contactDao.getContactById(memberId)
                if (memberContact != null) {
                    sendEncryptedMessageToRecipient(messageEntity, currentUser, memberContact)
                } else {
                    Log.e(TAG, "sendMessage: Channel member contact not found for ID: $memberId. Skipping message send.")
                }
            }
        } else {
            val recipientContact = contactDao.getContactById(messageEntity.recipientId)
            if (recipientContact == null) {
                Log.e(TAG, "sendMessage: Recipient contact not found for message ${messageEntity.id}. Message will be stored for retry.")
            } else {
                sendEncryptedMessageToRecipient(messageEntity, currentUser, recipientContact)
            }
        }

        messageDao.insertMessage(messageEntity.copy(isDelivered = false, signature = ""))
        Log.d(TAG, "sendMessage: Message ${messageEntity.id} saved locally as pending.")
    }

    private suspend fun sendEncryptedMessageToRecipient(originalMessage: MessageEntity, sender: User, recipientContact: com.example.rednexa.model.Contact) {
        Log.d(TAG, "sendEncryptedMessageToRecipient: Encrypting message ${originalMessage.id} for ${recipientContact.username}")
        val contentToEncrypt: String
        if (originalMessage.filePath != null) {
            val file = File(originalMessage.filePath)
            if (file.exists()) {
                contentToEncrypt = CryptoUtils.encodeBase64(file.readBytes())
                Log.d(TAG, "sendEncryptedMessageToRecipient: Encoded ${file.length()} byte file for message ${originalMessage.id}")
            } else {
                Log.e(TAG, "sendEncryptedMessageToRecipient: Local file not found for multimedia message: ${originalMessage.filePath}")
                return
            }
        } else {
            contentToEncrypt = originalMessage.content
        }

        val encryptedContent = cryptoManager.encryptMessage(contentToEncrypt, recipientContact.publicKey)
        val signature = cryptoManager.signMessage(encryptedContent)

        val chatMessage = NetworkMessage.ChatMessage(
            messageId = originalMessage.id,
            senderId = sender.id,
            recipientId = originalMessage.recipientId,
            encryptedContent = encryptedContent,
            messageType = originalMessage.type,
            timestamp = originalMessage.timestamp,
            hops = 0,
            signature = signature
        )

        val networkPacket = NetworkPacket(NetworkMessage.ChatMessage::class.simpleName!!, Json.encodeToString(chatMessage), sender.id, System.currentTimeMillis())
        messageSender.sendPacket(Json.encodeToString(networkPacket).toByteArray(StandardCharsets.UTF_8), recipientContact.userId)
        Log.i(TAG, "sendEncryptedMessageToRecipient: Message ${originalMessage.id} sent to network for recipient ${recipientContact.userId}")
    }

    private suspend fun sendDeliveryReceipt(messageId: String, originalSenderId: String) {
        val currentUser = userDao.getUser() ?: return
        Log.d(TAG, "sendDeliveryReceipt: Sending receipt for message $messageId to $originalSenderId")
        val receipt = NetworkMessage.DeliveryReceipt(messageId = messageId, recipientId = originalSenderId, timestamp = System.currentTimeMillis())
        val networkPacket = NetworkPacket(NetworkMessage.DeliveryReceipt::class.simpleName!!, Json.encodeToString(receipt), currentUser.id, System.currentTimeMillis())
        messageSender.sendPacket(Json.encodeToString(networkPacket).toByteArray(StandardCharsets.UTF_8), originalSenderId)
    }

    private suspend fun handleDeliveryReceipt(receipt: NetworkMessage.DeliveryReceipt, currentUserId: String) {
        Log.d(TAG, "handleDeliveryReceipt: for message ${receipt.messageId}, intended for ${receipt.recipientId}")
        if (receipt.recipientId == currentUserId) {
            messageDao.markMessageDelivered(receipt.messageId)
            Log.i(TAG, "handleDeliveryReceipt: Message ${receipt.messageId} marked as delivered locally.")
        } else {
            Log.d(TAG, "handleDeliveryReceipt: Forwarding delivery receipt for ${receipt.messageId} to ${receipt.recipientId}")
            val currentUser = userDao.getUser() ?: return
            val networkPacket = NetworkPacket(NetworkMessage.DeliveryReceipt::class.simpleName!!, Json.encodeToString(receipt), currentUser.id, System.currentTimeMillis())
            messageSender.sendPacket(Json.encodeToString(networkPacket).toByteArray(StandardCharsets.UTF_8), receipt.recipientId)
        }
    }

    private suspend fun handleUserInfoRequest(request: NetworkMessage.UserInfoRequest, currentUserId: String, currentUsername: String, currentUserPublicKey: String, currentUserSigningPublicKey: String, fromPeerId: String) {
        Log.d(TAG, "handleUserInfoRequest: for userId ${request.userId} from peer $fromPeerId")
        if (request.userId == currentUserId) {
            val response = NetworkMessage.UserInfoResponse(userId = currentUserId, username = currentUsername, publicKey = currentUserPublicKey, signingPublicKey = currentUserSigningPublicKey, timestamp = System.currentTimeMillis())
            val networkPacket = NetworkPacket(NetworkMessage.UserInfoResponse::class.simpleName!!, Json.encodeToString(response), currentUserId, System.currentTimeMillis())
            messageSender.sendPacket(Json.encodeToString(networkPacket).toByteArray(StandardCharsets.UTF_8), fromPeerId)
            Log.d(TAG, "handleUserInfoRequest: Sent our info back to $fromPeerId.")
        }
    }

    suspend fun retryPendingMessages() {
        val pendingMessages = messageDao.getAllPendingMessages()
        if (pendingMessages.isEmpty()) return
        Log.i(TAG, "retryPendingMessages: Found ${pendingMessages.size} pending messages to retry.")
        val allConnectedPeers = messageSender.getAvailablePeerIds()
        val currentUserId = userDao.getUser()?.id ?: return

        pendingMessages.forEach { messageEntity ->
            Log.d(TAG, "retryPendingMessages: Retrying message ${messageEntity.id} to ${messageEntity.finalRecipientId}")
            if (messageEntity.hops >= MAX_HOPS) {
                Log.w(TAG, "retryPendingMessages: Message ${messageEntity.id} exceeded max hops during retry. Deleting.")
                messageDao.deleteMessage(messageEntity.id)
                return@forEach
            }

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
            val networkPacket = NetworkPacket(NetworkMessage.ChatMessage::class.simpleName!!, Json.encodeToString(nextHopChatMessage), currentUserId, System.currentTimeMillis())
            val packetBytes = Json.encodeToString(networkPacket).toByteArray(StandardCharsets.UTF_8)

            if (allConnectedPeers.contains(messageEntity.finalRecipientId)) {
                Log.d(TAG, "retryPendingMessages: Direct delivery attempt for message ${messageEntity.id} to ${messageEntity.finalRecipientId}.")
                messageSender.sendPacket(packetBytes, messageEntity.finalRecipientId)
            } else {
                val eligiblePeers = allConnectedPeers.filter { it != currentUserId && it != messageEntity.senderId && it != messageEntity.finalRecipientId }
                if (eligiblePeers.isNotEmpty()) {
                    Log.d(TAG, "retryPendingMessages: Forwarding message ${messageEntity.id} to ${eligiblePeers.size} intermediaries.")
                    eligiblePeers.forEach { peerId -> messageSender.sendPacket(packetBytes, peerId) }
                } else {
                    Log.d(TAG, "retryPendingMessages: No eligible peers to forward message ${messageEntity.id} to.")
                }
            }
        }
    }

    private suspend fun handleFeedSyncRequest(request: NetworkMessage.FeedSyncRequest, fromPeerId: String) {
        Log.i(TAG, "handleFeedSyncRequest: Received from $fromPeerId with ${request.knownPosts.size} known posts.")
        val localPosts = postRepository.getAllPostsSortedByTimestampDesc().first()
        val localKnownPosts: Map<String, Long> = localPosts.associate { it.postId to it.timestamp }

        val missingFromMe = request.knownPosts.filter { (postId, timestamp) -> !localKnownPosts.containsKey(postId) || (localKnownPosts[postId]?.let { it < timestamp } ?: true) }.keys.toList()
        val newPostsMetadata: Map<String, Long> = localKnownPosts.filter { (postId, timestamp) -> !request.knownPosts.containsKey(postId) || (request.knownPosts[postId]?.let { it < timestamp } ?: true) }

        Log.d(TAG, "handleFeedSyncRequest: Peer is missing ${newPostsMetadata.size} posts. I am missing ${missingFromMe.size} posts.")

        val response = NetworkMessage.FeedSyncResponse(missingPostIds = missingFromMe, newPostsMetadata = newPostsMetadata)
        val networkPacket = NetworkPacket(NetworkMessage.FeedSyncResponse::class.simpleName!!, Json.encodeToString(response), getUserId()!!, System.currentTimeMillis())
        messageSender.sendPacket(Json.encodeToString(networkPacket).toByteArray(StandardCharsets.UTF_8), fromPeerId)
        Log.d(TAG, "handleFeedSyncRequest: Sent FeedSyncResponse to $fromPeerId.")
    }

    private suspend fun handleFeedSyncResponse(response: NetworkMessage.FeedSyncResponse, fromPeerId: String) {
        Log.i(TAG, "handleFeedSyncResponse: Received from $fromPeerId. They have ${response.newPostsMetadata.size} posts I might need. They are missing ${response.missingPostIds.size} of my posts.")

        response.missingPostIds.forEach { postId ->
            Log.d(TAG, "handleFeedSyncResponse: Requesting content for missing post $postId from $fromPeerId")
            val request = NetworkMessage.PostContentRequest(postId = postId)
            val networkPacket = NetworkPacket(NetworkMessage.PostContentRequest::class.simpleName!!, Json.encodeToString(request), getUserId()!!, System.currentTimeMillis())
            messageSender.sendPacket(Json.encodeToString(networkPacket).toByteArray(StandardCharsets.UTF_8), fromPeerId)
        }

        response.newPostsMetadata.forEach { (postId, _) ->
            scope.launch {
                val post = postRepository.getPostById(postId)
                if (post != null) {
                    Log.d(TAG, "handleFeedSyncResponse: Sending content for post $postId to $fromPeerId")
                    val postContent = NetworkMessage.PostContent(post = post)
                    val networkPacket = NetworkPacket(NetworkMessage.PostContent::class.simpleName!!, Json.encodeToString(postContent), getUserId()!!, System.currentTimeMillis())
                    messageSender.sendPacket(Json.encodeToString(networkPacket).toByteArray(StandardCharsets.UTF_8), fromPeerId)
                }
            }
        }
    }

    private suspend fun handlePostContentRequest(request: NetworkMessage.PostContentRequest, fromPeerId: String) {
        Log.i(TAG, "handlePostContentRequest: Received for postId '${request.postId}' from $fromPeerId")
        val post = postRepository.getPostById(request.postId)
        if (post != null) {
            val imageData = post.imagePath?.let { try { File(it).readBytes().let { bytes -> CryptoUtils.encodeBase64(bytes) } } catch (e: Exception) { null } }
            val postContent = NetworkMessage.PostContent(post = post, imageData = imageData)
            val networkPacket = NetworkPacket(NetworkMessage.PostContent::class.simpleName!!, Json.encodeToString(postContent), getUserId()!!, System.currentTimeMillis())
            messageSender.sendPacket(Json.encodeToString(networkPacket).toByteArray(StandardCharsets.UTF_8), fromPeerId)
            Log.d(TAG, "handlePostContentRequest: Sent content for post ${request.postId} to $fromPeerId")
        } else {
            Log.w(TAG, "handlePostContentRequest: Post ${request.postId} not found for request from $fromPeerId")
        }
    }

    private suspend fun handlePostContent(postContent: NetworkMessage.PostContent, fromPeerId: String) {
        Log.d(TAG, "handlePostContent: Received post '${postContent.post.postId}' from peer $fromPeerId with hops ${postContent.hops}")
        val postId = postContent.post.postId
        if (seenPosts.containsKey(postId)) {
            Log.d(TAG, "handlePostContent: Post $postId already processed. Ignoring.")
            return
        }

        val postToSave = if (postContent.imageData != null) {
            try {
                val imageBytes = CryptoUtils.decodeBase64(postContent.imageData)
                val fileName = "post_image_${postContent.post.postId}.jpg"
                val newPath = memoryManager.saveMediaFile(fileName, imageBytes)
                Log.d(TAG, "handlePostContent: Saved image for post $postId to $newPath")
                postContent.post.copy(imagePath = newPath)
            } catch (e: Exception) {
                Log.e(TAG, "handlePostContent: Error decoding or saving image for post $postId", e)
                postContent.post.copy(imagePath = null)
            }
        } else {
            postContent.post
        }
        postRepository.insertPost(postToSave)
        seenPosts[postId] = System.currentTimeMillis()
        Log.i(TAG, "handlePostContent: Saved new post ${postToSave.postId} from $fromPeerId.")

        if (postContent.hops < MAX_HOPS) {
            val currentUser = userDao.getUser() ?: return
            val fromUserId = discoveryManager.nearbyPeers.value.find { it.endpointId == fromPeerId }?.userId
            Log.d(TAG, "handlePostContent: Forwarding post $postId. Hops: ${postContent.hops + 1}")

            val nextHopPostContent = postContent.copy(hops = postContent.hops + 1)
            val networkPacket = NetworkPacket(NetworkMessage.PostContent::class.simpleName!!, Json.encodeToString(nextHopPostContent), currentUser.id, System.currentTimeMillis())
            val packetBytes = Json.encodeToString(networkPacket).toByteArray(StandardCharsets.UTF_8)

            val allConnectedUserIds = messageSender.getAvailablePeerIds()
            val peersToForwardTo = allConnectedUserIds.filter { it != fromUserId && it != postContent.post.authorId && it != currentUser.id }

            if (peersToForwardTo.isNotEmpty()) {
                Log.d(TAG, "handlePostContent: Forwarding post $postId to ${peersToForwardTo.size} peers: ${peersToForwardTo.joinToString()}")
                peersToForwardTo.forEach { peerUserId ->
                    messageSender.sendPacket(packetBytes, peerUserId)
                }
            }
        } else {
            Log.d(TAG, "handlePostContent: Post ${postContent.post.postId} reached max hops. Not forwarding.")
        }
    }

    private suspend fun handleChannelInvitation(invitation: NetworkMessage.ChannelInvitation, senderId: String, currentUserId: String, fromPeerId: String) {
        Log.d(TAG, "handleChannelInvitation: for channel '${invitation.channelName}' from sender $senderId")
        val adminContact = contactDao.getContactById(invitation.adminId)
        if (adminContact == null || !cryptoManager.verifySignature(Json.encodeToString(invitation.copy(signature = "")), invitation.signature, adminContact.signingPublicKey)) {
            Log.w(TAG, "handleChannelInvitation: Invalid signature for channel invitation from ${invitation.adminId}")
            return
        }

        Log.d(TAG, "handleChannelInvitation: Received valid channel invitation for channel: ${invitation.channelName}")
        channelManager.handleChannelInvitation(invitation, fromPeerId)
        val localMessage = MessageEntity(id = UUID.randomUUID().toString(), senderId = senderId, recipientId = currentUserId, content = Json.encodeToString(invitation), type = MessageType.CHANNEL_INVITATION.name, timestamp = invitation.timestamp, hops = 0, isDelivered = true, filePath = invitation.channelId, signature = "", finalRecipientId = currentUserId)
        messageDao.insertMessage(localMessage)
    }

    private suspend fun handleContactShare(contactShare: NetworkMessage.ContactShare, senderId: String, currentUserId: String) {
        Log.i(TAG, "handleContactShare: Received contact share for '${contactShare.contact.username}' from sender $senderId")
        contactDao.insertContact(contactShare.contact)
        val localMessage = MessageEntity(id = UUID.randomUUID().toString(), senderId = senderId, recipientId = currentUserId, content = "Received contact: ${contactShare.contact.username}", type = MessageType.CONTACT_SHARE.name, timestamp = contactShare.timestamp, hops = 0, isDelivered = true, filePath = contactShare.contact.userId, signature = "", finalRecipientId = currentUserId)
        messageDao.insertMessage(localMessage)
    }

    private suspend fun handleNewComment(newComment: NetworkMessage.NewComment) {
        Log.i(TAG, "handleNewComment: Received new comment '${newComment.comment.commentId}' for post '${newComment.comment.postId}'")
        commentRepository.insertComment(newComment.comment)
    }

    suspend fun broadcastNewPost(post: Post) {
        Log.i(TAG, "broadcastNewPost: Broadcasting new post '${post.postId}' to all peers.")
        val currentUser = userDao.getUser() ?: return
        val imageData = post.imagePath?.let { path ->
            try {
                File(path).readBytes().let { bytes -> CryptoUtils.encodeBase64(bytes) }
            } catch (e: Exception) {
                Log.e(TAG, "broadcastNewPost: Error reading image file for post ${post.postId}", e)
                null
            }
        }
        val postContent = NetworkMessage.PostContent(post = post, imageData = imageData)
        val networkPacket = NetworkPacket(NetworkMessage.PostContent::class.simpleName!!, Json.encodeToString(postContent), currentUser.id, System.currentTimeMillis())
        val packetBytes = Json.encodeToString(networkPacket).toByteArray(StandardCharsets.UTF_8)
        val peerIds = messageSender.getAvailablePeerIds()
        peerIds.forEach { peerId ->
            messageSender.sendPacket(packetBytes, peerId)
        }
        Log.d(TAG, "broadcastNewPost: Broadcasted post ${post.postId} to ${peerIds.size} peers.")
    }

    suspend fun broadcastNewComment(comment: Comment) {
        Log.i(TAG, "broadcastNewComment: Broadcasting new comment '${comment.commentId}' for post '${comment.postId}' to all peers.")
        val currentUser = userDao.getUser() ?: return
        val newCommentMessage = NetworkMessage.NewComment(comment = comment)
        val networkPacket = NetworkPacket(NetworkMessage.NewComment::class.simpleName!!, Json.encodeToString(newCommentMessage), currentUser.id, System.currentTimeMillis())
        val packetBytes = Json.encodeToString(networkPacket).toByteArray(StandardCharsets.UTF_8)
        val peerIds = messageSender.getAvailablePeerIds()
        peerIds.forEach { peerId ->
            messageSender.sendPacket(packetBytes, peerId)
        }
        Log.d(TAG, "broadcastNewComment: Broadcasted comment ${comment.commentId} to ${peerIds.size} peers.")
    }

    companion object {
        private const val TAG = "MessageRouter"
    }
}