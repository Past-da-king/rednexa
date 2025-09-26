package com.example.rednexa.viewmodel

import android.net.Uri
import android.util.Log
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.example.rednexa.data.MessageRepository
import com.example.rednexa.data.UserRepository
import com.example.rednexa.messaging.MessageRouter
import com.example.rednexa.model.Message
import com.example.rednexa.model.MessageType
import com.example.rednexa.model.toMessageEntity
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.launch
import java.util.UUID

data class ChatUiState(
    val messages: List<Message> = emptyList(),
    val currentUserId: String? = null,
    val isLoading: Boolean = true,
    val error: String? = null
)

class ChatViewModel(private val messageRepository: MessageRepository, private val userRepository: UserRepository, private val messageRouter: MessageRouter, private val memoryManager: com.example.rednexa.utils.MemoryManager, private val chatId: String, private val isChannel: Boolean) : ViewModel() {

    private val _uiState = MutableStateFlow(ChatUiState())
    val uiState: StateFlow<ChatUiState> = _uiState.asStateFlow()

    init {
        Log.d(TAG, "Initializing ChatViewModel for chatId: $chatId, isChannel: $isChannel")
        loadChatMessages()
    }

    private fun loadChatMessages() {
        Log.d(TAG, "loadChatMessages: Loading messages for chatId: $chatId")
        viewModelScope.launch {
            _uiState.value = _uiState.value.copy(isLoading = true, error = null)
            try {
                combine(
                    messageRepository.getMessagesForChat(chatId),
                    userRepository.getUserFlow()
                ) { messages, user ->
                    Log.d(TAG, "loadChatMessages: Loaded ${messages.size} messages and user ${user?.id}")
                    _uiState.value.copy(
                        messages = messages,
                        currentUserId = user?.id,
                        isLoading = false
                    )
                }.collect { newState ->
                    _uiState.value = newState
                }
            } catch (e: Exception) {
                Log.e(TAG, "loadChatMessages: Error loading chat messages for $chatId", e)
                _uiState.value = _uiState.value.copy(isLoading = false, error = e.localizedMessage)
            }
        }
    }

    private fun sendMessage(message: Message) {
        Log.d(TAG, "sendMessage: Sending message ${message.id} of type ${message.type} to ${message.recipientId}")
        viewModelScope.launch {
            try {
                messageRouter.sendMessage(message.toMessageEntity())
                Log.d(TAG, "sendMessage: Message ${message.id} passed to router.")
            } catch (e: Exception) {
                Log.e(TAG, "sendMessage: Error passing message ${message.id} to router", e)
            }
        }
    }

    fun sendTextMessage(content: String, recipientId: String) {
        Log.d(TAG, "sendTextMessage: User sending text message to $recipientId")
        val currentUserId = _uiState.value.currentUserId
        if (currentUserId == null) {
            Log.e(TAG, "sendTextMessage: Cannot send message, currentUserId is null.")
            return
        }
        val message = Message(
            id = UUID.randomUUID().toString(),
            senderId = currentUserId,
            recipientId = recipientId,
            content = content,
            type = MessageType.TEXT,
            timestamp = System.currentTimeMillis(),
            hops = 0,
            isDelivered = false,
            filePath = null,
            signature = "",
            finalRecipientId = recipientId
        )
        sendMessage(message)
    }

    fun sendVoiceMessage(filePath: String, recipientId: String) {
        Log.d(TAG, "sendVoiceMessage: User sending voice message from $filePath to $recipientId")
        val currentUserId = _uiState.value.currentUserId
        if (currentUserId == null) {
            Log.e(TAG, "sendVoiceMessage: Cannot send message, currentUserId is null.")
            return
        }
        val message = Message(
            id = UUID.randomUUID().toString(),
            senderId = currentUserId,
            recipientId = recipientId,
            content = "[Voice Message]",
            type = MessageType.VOICE,
            timestamp = System.currentTimeMillis(),
            hops = 0,
            isDelivered = false,
            filePath = filePath,
            signature = "",
            finalRecipientId = recipientId
        )
        sendMessage(message)
    }

    fun sendMediaMessage(uri: Uri, type: MessageType) {
        Log.d(TAG, "sendMediaMessage: User sending media of type $type from URI $uri")
        viewModelScope.launch {
            val currentUserId = _uiState.value.currentUserId
            if (currentUserId == null) {
                Log.e(TAG, "sendMediaMessage: Cannot send message, currentUserId is null.")
                return@launch
            }

            val copiedFile = memoryManager.copyFileFromUri(uri)
            if (copiedFile == null) {
                Log.e(TAG, "sendMediaMessage: Failed to copy file from URI: $uri")
                return@launch
            }
            Log.d(TAG, "sendMediaMessage: Copied file to ${copiedFile.absolutePath}")

            val message = Message(
                id = UUID.randomUUID().toString(),
                senderId = currentUserId,
                recipientId = chatId,
                content = "[${type.name.lowercase().replaceFirstChar { it.uppercase() }} Message]",
                type = type,
                timestamp = System.currentTimeMillis(),
                hops = 0,
                isDelivered = false,
                filePath = copiedFile.absolutePath,
                signature = "",
                finalRecipientId = chatId
            )
            sendMessage(message)
        }
    }

    companion object {
        private const val TAG = "ChatViewModel"
        fun provideFactory(
            messageRepository: MessageRepository,
            userRepository: UserRepository,
            messageRouter: MessageRouter,
            memoryManager: com.example.rednexa.utils.MemoryManager,
            chatId: String,
            isChannel: Boolean
        ): ViewModelProvider.Factory = object : ViewModelProvider.Factory {
            @Suppress("UNCHECKED_CAST")
            override fun <T : ViewModel> create(modelClass: Class<T>): T {
                return ChatViewModel(messageRepository, userRepository, messageRouter, memoryManager, chatId, isChannel) as T
            }
        }
    }
}