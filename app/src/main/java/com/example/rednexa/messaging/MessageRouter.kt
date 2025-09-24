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
import java.nio.charset.StandardCharsets
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit

import com.example.rednexa.network.DataReceiver

interface MessageSender {
    fun sendPacket(data: ByteArray, peerId: String)
    fun getAvailablePeerIds(): List<String>
}

class MessageRouter(
    private val userDao: UserDao,
    private val messageDao: MessageDao,
    private val contactDao: ContactDao,
    private val cryptoManager: CryptoManager,
    private val messageSender: MessageSender, // Changed from ConnectionManager
    private val memoryManager: com.example.rednexa.utils.MemoryManager,
    private val scope: CoroutineScope,
    private val channelManager: com.example.rednexa.channel.ChannelManager
) : DataReceiver { // Implement DataReceiver

    private val seenMessages = ConcurrentHashMap<String, Long>() // messageId to timestamp
    private val MESSAGE_SEEN_DURATION_MS = TimeUnit.MINUTES.toMillis(30)
    private val MAX_HOPS = 10

    init {
        scope.launch {
            // Periodically clean up seenMessages map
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

    override fun onDataReceived(data: ByteArray, fromPeerId: String, connectionType: com.example.rednexa.network.ConnectionType) {
        scope.launch {
            val networkPacket = Json.decodeFromString<NetworkPacket>(String(data))
            receiveMessage(networkPacket, fromPeerId)
        }
    }

    suspend fun receiveMessage(networkPacket: NetworkPacket, fromPeerId: String) {
        val currentUser = userDao.getUser() ?: return // Cannot process without a user

        // Prevent message loops and re-processing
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
                    channelManager.handleJoinRequest(joinRequest)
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
                    // DiscoveryManager will handle this
                    Log.d("MessageRouter", "UserInfoResponse received, deferring to DiscoveryManager.")
                }
                else -> Log.w("MessageRouter", "Unknown NetworkMessage type: \${networkPacket.type}")
            }
        } catch (e: Exception) {
            Log.e("MessageRouter", "Error processing network packet: \${e.message}", e)
        }
    }

    private suspend fun handleChatMessage(chatMessage: NetworkMessage.ChatMessage, currentUserId: String, fromPeerId: String) {
        // Prevent message loops
        if (seenMessages.containsKey(chatMessage.messageId)) {
            Log.d("MessageRouter", "Duplicate chat message received, ignoring.")
            return
        }
        seenMessages[chatMessage.messageId] = System.currentTimeMillis()

        // Check hop limit
        if (chatMessage.hops >= MAX_HOPS) {
            Log.w("MessageRouter", "Chat message ${chatMessage.messageId} exceeded max hops.")
            return
        }

        // Verify signature
        val senderContact = contactDao.getContactById(chatMessage.senderId)
        if (senderContact == null || !cryptoManager.verifySignature(
                chatMessage.encryptedContent, // Verify content, not full message object
                chatMessage.signature,
                senderContact.signingPublicKey
            )) {
            Log.w("MessageRouter", "Invalid signature for message ${chatMessage.messageId} from ${chatMessage.senderId}")
            return
        }

        // Is this message for us?
        if (chatMessage.recipientId == currentUserId) {
            // Decrypt and save locally
            val decryptedContent = cryptoManager.decryptMessage(
                chatMessage.encryptedContent,
                senderContact.publicKey
            )
            if (decryptedContent != null) {
                val actualContent: String
                val actualFilePath: String?

                if (chatMessage.messageType != MessageType.TEXT.name) {
                    // Assuming encryptedContent is Base64 encoded file data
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
                Log.d("MessageRouter", "Message ${chatMessage.messageId} delivered to current user.")

                sendDeliveryReceipt(chatMessage.messageId, chatMessage.senderId)
            } else {
                Log.e("MessageRouter", "Failed to decrypt message ${chatMessage.messageId}")
            }
        } else {
            forwardMessage(chatMessage, currentUserId)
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

    private suspend fun forwardMessage(chatMessage: NetworkMessage.ChatMessage, currentUserId: String) {
        Log.d("MessageRouter", "Forwarding message ${chatMessage.messageId} from ${chatMessage.senderId} to ${chatMessage.recipientId} with hop count ${chatMessage.hops + 1}")
        val nextHopMessage = chatMessage.copy(hops = chatMessage.hops + 1)
        val networkPacket = NetworkPacket(
            type = NetworkMessage.ChatMessage::class.simpleName!!,
            payload = Json.encodeToString(nextHopMessage),
            senderId = currentUserId, // Our ID as the forwarder
            timestamp = System.currentTimeMillis()
        )
        messageSender.sendPacket(Json.encodeToString(networkPacket).toByteArray(StandardCharsets.UTF_8), currentUserId)
        Log.d("MessageRouter", "Message \${chatMessage.messageId} forwarded.")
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

        // Save to local database (mark as not delivered yet)
        messageDao.insertMessage(messageEntity.copy(isDelivered = false, signature = "")) // Signature will be added by sendEncryptedMessageToRecipient
        Log.d("MessageRouter", "Message ${messageEntity.id} sent to network.")
    }

    private suspend fun sendEncryptedMessageToRecipient(originalMessage: MessageEntity, sender: com.example.rednexa.model.User, recipientContact: com.example.rednexa.model.Contact) {
        var finalMessageEntity = originalMessage
        val contentToEncrypt: String

        if (originalMessage.filePath != null) {
            val file = if (originalMessage.filePath.startsWith("content://")) {
                memoryManager.copyFileFromUri(android.net.Uri.parse(originalMessage.filePath))
            } else {
                memoryManager.getMediaFile(originalMessage.filePath)
            }

            if (file != null && file.exists()) {
                finalMessageEntity = originalMessage.copy(filePath = file.absolutePath)
                contentToEncrypt = CryptoUtils.encodeBase64(file.readBytes())
            } else {
                Log.e("MessageRouter", "File not found for multimedia message: ${originalMessage.filePath}")
                return
            }
        } else {
            contentToEncrypt = originalMessage.content
        }

        // Encrypt message
        val encryptedContent = cryptoManager.encryptMessage(contentToEncrypt, recipientContact.publicKey)

        // Sign message
        val signature = cryptoManager.signMessage(encryptedContent)

        val chatMessage = NetworkMessage.ChatMessage(
            messageId = finalMessageEntity.id,
            senderId = sender.id,
            recipientId = recipientContact.userId,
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

        messageSender.sendPacket(Json.encodeToString(networkPacket).toByteArray(StandardCharsets.UTF_8), sender.id)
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
        Log.d("MessageRouter", "Delivery receipt for \$messageId sent to \$originalSenderId.")
    }

    private suspend fun handleDeliveryReceipt(receipt: NetworkMessage.DeliveryReceipt, currentUserId: String) {
        Log.d("MessageRouter", "Handling delivery receipt for message ${receipt.messageId}. Current user: $currentUserId, Receipt recipient: ${receipt.recipientId}")
        if (receipt.recipientId == currentUserId) {
            messageDao.markMessageDelivered(receipt.messageId)
            Log.d("MessageRouter", "Message \${receipt.messageId} marked as delivered for user $currentUserId.")
        } else {
            // Forward the delivery receipt if it's not for us
            Log.d("MessageRouter", "Forwarding delivery receipt for message ${receipt.messageId} from $currentUserId to ${receipt.recipientId}")
            val currentUser = userDao.getUser() ?: run {
                Log.e("MessageRouter", "Cannot forward receipt, current user is null.")
                return
            }
            val networkPacket = NetworkPacket(
                type = NetworkMessage.DeliveryReceipt::class.simpleName!!,
                payload = Json.encodeToString(receipt),
                senderId = currentUser.id, // Our ID as the forwarder
                timestamp = System.currentTimeMillis()
            )
            messageSender.sendPacket(Json.encodeToString(networkPacket).toByteArray(StandardCharsets.UTF_8), currentUser.id)
            Log.d("MessageRouter", "Delivery receipt for \${receipt.messageId} forwarded to network by $currentUserId.")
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
            // Send directly back to the peer who requested it
            messageSender.sendPacket(Json.encodeToString(networkPacket).toByteArray(StandardCharsets.UTF_8), fromPeerId)
            Log.d("MessageRouter", "Sent UserInfoResponse to \$fromPeerId.")
        }
    }

    suspend fun retryPendingMessages() {
        val pendingMessages = messageDao.getAllPendingMessages()
        Log.d("MessageRouter", "Retrying ${pendingMessages.size} pending messages.")
        pendingMessages.forEach { messageEntity ->
            // Re-send the message. The sendMessage function will handle re-encryption and re-signing.
            // It will also update the message in the database if successful.
            sendMessage(messageEntity)
        }
    }
}