package com.example.rednexa.viewmodel

import android.util.Log
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.example.rednexa.channel.ChannelManager
import com.example.rednexa.data.ChannelRepository
import com.example.rednexa.data.ContactRepository
import com.example.rednexa.data.UserRepository
import com.example.rednexa.model.Channel
import com.example.rednexa.model.Contact
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

data class ChannelDetailsUiState(
    val channel: Channel? = null,
    val memberContacts: List<Contact> = emptyList(),
    val isLoading: Boolean = false,
    val error: String? = null
)

class ChannelDetailsViewModel(
    private val channelRepository: ChannelRepository,
    private val channelManager: ChannelManager,
    private val contactRepository: ContactRepository,
    private val userRepository: UserRepository,
    private val channelId: String
) : ViewModel() {

    private val _uiState = MutableStateFlow(ChannelDetailsUiState())
    val uiState: StateFlow<ChannelDetailsUiState> = _uiState.asStateFlow()

    init {
        Log.d(TAG, "Initializing ChannelDetailsViewModel for channelId: $channelId")
        loadChannelDetails()
    }

    private fun loadChannelDetails() {
        Log.d(TAG, "loadChannelDetails: Loading details for channel $channelId")
        viewModelScope.launch {
            _uiState.value = _uiState.value.copy(isLoading = true, error = null)
            try {
                val channel = channelRepository.getChannelById(channelId)
                if (channel != null) {
                    Log.d(TAG, "loadChannelDetails: Found channel '${channel.name}'. Loading ${channel.members.size} members.")
                    val memberContacts = channel.members.mapNotNull { memberId ->
                        contactRepository.getContactById(memberId)
                    }
                    _uiState.value = _uiState.value.copy(channel = channel, memberContacts = memberContacts, isLoading = false)
                    Log.d(TAG, "loadChannelDetails: Successfully loaded channel details and ${memberContacts.size} member contacts.")
                } else {
                    Log.e(TAG, "loadChannelDetails: Channel with id $channelId not found.")
                    _uiState.value = _uiState.value.copy(isLoading = false, error = "Channel not found")
                }
            } catch (e: Exception) {
                Log.e(TAG, "loadChannelDetails: Error loading channel details for $channelId", e)
                _uiState.value = _uiState.value.copy(isLoading = false, error = e.localizedMessage)
            }
        }
    }

    fun leaveChannel(onChannelLeft: () -> Unit) {
        Log.i(TAG, "leaveChannel: User triggered leave channel for $channelId.")
        viewModelScope.launch {
            _uiState.value = _uiState.value.copy(isLoading = true, error = null)
            try {
                val currentUser = userRepository.getUser()
                if (currentUser != null) {
                    channelManager.removeMemberFromChannel(channelId, currentUser.id)
                    channelManager.sendLeaveChannelNotification(channelId, currentUser.id)
                    Log.i(TAG, "leaveChannel: Successfully left channel $channelId.")
                    onChannelLeft()
                } else {
                    Log.e(TAG, "leaveChannel: Current user not found.")
                    _uiState.value = _uiState.value.copy(isLoading = false, error = "Current user not found.")
                }
            } catch (e: Exception) {
                Log.e(TAG, "leaveChannel: Error leaving channel $channelId.", e)
                _uiState.value = _uiState.value.copy(isLoading = false, error = e.localizedMessage)
            }
        }
    }

    companion object {
        private const val TAG = "ChannelDetailsViewModel"
        fun provideFactory(
            channelRepository: ChannelRepository,
            channelManager: ChannelManager,
            contactRepository: ContactRepository,
            userRepository: UserRepository,
            channelId: String
        ): ViewModelProvider.Factory = object : ViewModelProvider.Factory {
            @Suppress("UNCHECKED_CAST")
            override fun <T : ViewModel> create(modelClass: Class<T>): T {
                return ChannelDetailsViewModel(channelRepository, channelManager, contactRepository, userRepository, channelId) as T
            }
        }
    }
}