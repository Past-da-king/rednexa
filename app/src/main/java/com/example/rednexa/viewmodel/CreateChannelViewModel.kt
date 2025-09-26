package com.example.rednexa.viewmodel

import android.util.Log
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.example.rednexa.channel.ChannelManager
import com.example.rednexa.data.ContactRepository
import com.example.rednexa.model.Contact
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

data class CreateChannelUiState(
    val contacts: List<Contact> = emptyList(),
    val isLoading: Boolean = false,
    val error: String? = null
)

class CreateChannelViewModel(private val channelManager: ChannelManager, private val contactRepository: ContactRepository) : ViewModel() {

    private val _uiState = MutableStateFlow(CreateChannelUiState())
    val uiState: StateFlow<CreateChannelUiState> = _uiState.asStateFlow()

    init {
        Log.d(TAG, "Initializing CreateChannelViewModel.")
        loadContacts()
    }

    private fun loadContacts() {
        Log.d(TAG, "loadContacts: Loading all contacts.")
        viewModelScope.launch {
            _uiState.value = _uiState.value.copy(isLoading = true, error = null)
            try {
                contactRepository.getAllContacts().collect { contacts ->
                    Log.d(TAG, "loadContacts: Loaded ${contacts.size} contacts.")
                    _uiState.value = _uiState.value.copy(contacts = contacts, isLoading = false)
                }
            } catch (e: Exception) {
                Log.e(TAG, "loadContacts: Error loading contacts.", e)
                _uiState.value = _uiState.value.copy(isLoading = false, error = e.localizedMessage)
            }
        }
    }

    fun createChannel(name: String, description: String?, initialMemberIds: List<String>, isPublic: Boolean, onChannelCreated: () -> Unit) {
        Log.i(TAG, "createChannel: Attempting to create channel '$name' with ${initialMemberIds.size} members. Public: $isPublic")
        viewModelScope.launch {
            _uiState.value = _uiState.value.copy(isLoading = true, error = null)
            try {
                val channel = channelManager.createChannel(name, description, initialMemberIds, isPublic)
                if (channel != null) {
                    Log.i(TAG, "createChannel: Successfully created channel ${channel.id}")
                    onChannelCreated()
                } else {
                    Log.e(TAG, "createChannel: channelManager.createChannel returned null.")
                    _uiState.value = _uiState.value.copy(isLoading = false, error = "Failed to create channel")
                }
            } catch (e: Exception) {
                Log.e(TAG, "createChannel: Error creating channel.", e)
                _uiState.value = _uiState.value.copy(isLoading = false, error = e.localizedMessage)
            }
        }
    }

    companion object {
        private const val TAG = "CreateChannelViewModel"
        fun provideFactory(
            channelManager: ChannelManager,
            contactRepository: ContactRepository
        ): ViewModelProvider.Factory = object : ViewModelProvider.Factory {
            @Suppress("UNCHECKED_CAST")
            override fun <T : ViewModel> create(modelClass: Class<T>): T {
                return CreateChannelViewModel(channelManager, contactRepository) as T
            }
        }
    }
}