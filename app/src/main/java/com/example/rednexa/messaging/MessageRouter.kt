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
import com.example.rednexa.model.User
import com.example.rednexa.model.Contact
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
    private val channelManager: com.example.rednexa.channel.ChannelManager
) {

    private val seenMessages = ConcurrentHashMap<String, Long>() // messageId to timestamp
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
            forwardMessage(chatMessage, currentUserId, fromPeerId)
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
                signature = chatMessage.signature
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

    private suspend fun forwardMessage(chatMessage: NetworkMessage.ChatMessage, currentUserId: String, fromPeerId: String) {
        Log.d("MessageRouter", "Attempting to forward message ${chatMessage.messageId} from ${chatMessage.senderId} to ${chatMessage.recipientId} with hop count ${chatMessage.hops + 1}")

        val nextHopMessage = chatMessage.copy(hops = chatMessage.hops + 1)

        // Get all currently connected peers (user IDs)
        val allConnectedPeers = messageSender.getAvailablePeerIds()

        // Filter out the immediate sender (fromPeerId) and the original sender
        val eligiblePeers = allConnectedPeers.filter { peerId ->
            peerId != fromPeerId && peerId != chatMessage.senderId
        }.toMutableList()

        // Try to send directly to the recipient if they are connected
        if (eligiblePeers.contains(chatMessage.recipientId)) {
            val networkPacket = NetworkPacket(
                type = NetworkMessage.ChatMessage::class.simpleName!!,
                payload = Json.encodeToString(nextHopMessage),
                senderId = currentUserId,
                timestamp = System.currentTimeMillis()
            )
            messageSender.sendPacket(Json.encodeToString(networkPacket).toByteArray(StandardCharsets.UTF_8), chatMessage.recipientId)
            Log.d("MessageRouter", "Message ${chatMessage.messageId} forwarded directly to recipient ${chatMessage.recipientId}.")
            return // Message delivered directly, no need for further forwarding
        }

        // If not delivered directly, forward to up to 3 random eligible intermediaries
        val peersToForwardTo = eligiblePeers.shuffled().take(3)

        if (peersToForwardTo.isEmpty()) {
            Log.d("MessageRouter", "No eligible peers to forward message ${chatMessage.messageId} to.")
            return
        }

        for (peerId in peersToForwardTo) {
            val networkPacket = NetworkPacket(
                type = NetworkMessage.ChatMessage::class.simpleName!!,
                payload = Json.encodeToString(nextHopMessage),
                senderId = currentUserId, // Our ID as the forwarder
                timestamp = System.currentTimeMillis()
            )
            messageSender.sendPacket(Json.encodeToString(networkPacket).toByteArray(StandardCharsets.UTF_8), peerId)
            Log.d("MessageRouter", "Message ${chatMessage.messageId} forwarded to intermediary $peerId.")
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

        messageDao.insertMessage(messageEntity.copy(isDelivered = false, signature = ""))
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
            recipientId = originalMessage.recipientId, // Use originalMessage.recipientId (channelId) for channel messages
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
            messageSender.sendPacket(Json.encodeToString(networkPacket).toByteArray(StandardCharsets.UTF_8), currentUser.id)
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
        val pendingMessages = messageDao.getAllPendingMessages()
        Log.d("MessageRouter", "Retrying ${pendingMessages.size} pending messages.")
        pendingMessages.forEach { messageEntity ->
            sendMessage(messageEntity)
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
            signature = ""
        )
        messageDao.insertMessage(localMessage)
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
            signature = ""
        )
        messageDao.insertMessage(localMessage)
    }
}
