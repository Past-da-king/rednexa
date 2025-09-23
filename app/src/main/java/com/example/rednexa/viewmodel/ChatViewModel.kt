package com.example.rednexa.viewmodel

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.example.rednexa.data.MessageRepository
import com.example.rednexa.data.UserRepository
import com.example.rednexa.messaging.MessageRouter
import com.example.rednexa.model.Message
import com.example.rednexa.model.toMessageEntity
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.launch

data class ChatUiState(
    val messages: List<Message> = emptyList(),
    val currentUserId: String? = null,
    val isLoading: Boolean = true,
    val error: String? = null
)

class ChatViewModel(private val messageRepository: MessageRepository, private val userRepository: UserRepository, private val messageRouter: MessageRouter, private val chatId: String) : ViewModel() {

    private val _uiState = MutableStateFlow(ChatUiState())
    val uiState: StateFlow<ChatUiState> = _uiState.asStateFlow()

    init {
        loadChatMessages()
    }

    private fun loadChatMessages() {
        viewModelScope.launch {
            _uiState.value = _uiState.value.copy(isLoading = true, error = null)
            try {
                combine(
                    messageRepository.getMessagesForChat(chatId),
                    userRepository.getUserFlow()
                ) { messages, user ->
                    _uiState.value.copy(
                        messages = messages,
                        currentUserId = user?.id,
                        isLoading = false
                    )
                }.collect { newState ->
                    _uiState.value = newState
                }
            } catch (e: Exception) {
                _uiState.value = _uiState.value.copy(isLoading = false, error = e.localizedMessage)
            }
        }
    }

    fun sendMessage(message: Message) {
        viewModelScope.launch {
            messageRouter.sendMessage(message.toMessageEntity())
        }
    }

    companion object {
        fun provideFactory(
            messageRepository: MessageRepository,
            userRepository: UserRepository,
            messageRouter: MessageRouter,
            chatId: String
        ): ViewModelProvider.Factory = object : ViewModelProvider.Factory {
            @Suppress("UNCHECKED_CAST")
            override fun <T : ViewModel> create(modelClass: Class<T>): T {
                return ChatViewModel(messageRepository, userRepository, messageRouter, chatId) as T
            }
        }
    }
}