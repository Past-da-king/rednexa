package com.example.rednexa.data

import com.example.rednexa.model.Message
import com.example.rednexa.model.MessageType
import com.example.rednexa.storage.MessageDao
import com.example.rednexa.storage.MessageEntity
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

class MessageRepository(private val messageDao: MessageDao) {

    fun getMessagesForChat(chatId: String): Flow<List<Message>> {
        return messageDao.getMessagesForChat(chatId).map { entities ->
            entities.map { it.toMessage() }
        }
    }

    suspend fun insertMessage(message: Message) {
        messageDao.insertMessage(message.toMessageEntity())
    }

    suspend fun updateMessage(message: Message) {
        messageDao.updateMessage(message.toMessageEntity())
    }

    suspend fun getAllPendingMessages(): List<Message> {
        return messageDao.getAllPendingMessages().map { it.toMessage() }
    }

    suspend fun markMessageDelivered(messageId: String) {
        messageDao.markMessageDelivered(messageId)
    }

    suspend fun getMessageById(messageId: String): Message? {
        return messageDao.getMessageById(messageId)?.toMessage()
    }

    suspend fun deleteMessagesOlderThan(cutoffTime: Long) {
        messageDao.deleteMessagesOlderThan(cutoffTime)
    }
}

fun MessageEntity.toMessage(): Message {
    return Message(
        id = id,
        senderId = senderId,
        recipientId = recipientId,
        content = content,
        type = MessageType.valueOf(type),
        timestamp = timestamp,
        hops = hops,
        isDelivered = isDelivered,
        filePath = filePath,
        signature = signature,
        finalRecipientId = finalRecipientId
    )
}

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