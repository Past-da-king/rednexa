package com.example.rednexa.viewmodel

import android.util.Log
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.example.rednexa.channel.ChannelManager
import com.example.rednexa.data.ChannelRepository
import com.example.rednexa.model.Channel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

data class ChannelDetailsUiState(
    val channel: Channel? = null,
    val isLoading: Boolean = false,
    val error: String? = null
)

class ChannelDetailsViewModel(private val channelRepository: ChannelRepository, private val channelManager: ChannelManager, private val channelId: String) : ViewModel() {

    private val _uiState = MutableStateFlow(ChannelDetailsUiState())
    val uiState: StateFlow<ChannelDetailsUiState> = _uiState.asStateFlow()

    init {
        loadChannelDetails()
    }

    private fun loadChannelDetails() {
        viewModelScope.launch {
            _uiState.value = _uiState.value.copy(isLoading = true, error = null)
            try {
                val channel = channelRepository.getChannelById(channelId)
                _uiState.value = _uiState.value.copy(channel = channel, isLoading = false)
            } catch (e: Exception) {
                _uiState.value = _uiState.value.copy(isLoading = false, error = e.localizedMessage)
                Log.e("ChannelDetailsViewModel", "Error loading channel details: ${e.message}", e)
            }
        }
    }

    // TODO: Implement leave channel logic
    fun leaveChannel() {
        viewModelScope.launch {
            // Logic to remove current user from channel members
            // And potentially send a network message to other members
            Log.d("ChannelDetailsViewModel", "Leave channel logic not yet implemented.")
        }
    }

    companion object {
        fun provideFactory(
            channelRepository: ChannelRepository,
            channelManager: ChannelManager,
            channelId: String
        ): ViewModelProvider.Factory = object : ViewModelProvider.Factory {
            @Suppress("UNCHECKED_CAST")
            override fun <T : ViewModel> create(modelClass: Class<T>): T {
                return ChannelDetailsViewModel(channelRepository, channelManager, channelId) as T
            }
        }
    }
}