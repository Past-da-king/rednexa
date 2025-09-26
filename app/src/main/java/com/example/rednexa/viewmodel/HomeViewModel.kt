package com.example.rednexa.viewmodel

import android.util.Log
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.example.rednexa.data.ChannelRepository
import com.example.rednexa.data.ContactRepository
import com.example.rednexa.data.UserRepository
import com.example.rednexa.model.Channel
import com.example.rednexa.model.Contact
import com.example.rednexa.model.User
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.launch

data class HomeUiState(
    val currentUser: User? = null,
    val contacts: List<Contact> = emptyList(),
    val channels: List<Channel> = emptyList(),
    val isLoading: Boolean = true,
    val error: String? = null
)

class HomeViewModel(private val userRepository: UserRepository, private val contactRepository: ContactRepository, private val channelRepository: ChannelRepository) : ViewModel() {

    private val _uiState = MutableStateFlow(HomeUiState())
    val uiState: StateFlow<HomeUiState> = _uiState.asStateFlow()

    init {
        Log.d(TAG, "Initializing HomeViewModel.")
        loadHomeData()
    }

    private fun loadHomeData() {
        Log.d(TAG, "loadHomeData: Loading user, contacts, and channels.")
        viewModelScope.launch {
            _uiState.value = _uiState.value.copy(isLoading = true, error = null)
            try {
                combine(
                    userRepository.getUserFlow(),
                    contactRepository.getAllContacts(),
                    channelRepository.getAllChannels()
                ) { user, contacts, channels ->
                    Log.d(TAG, "loadHomeData: Loaded user ${user?.username}, ${contacts.size} contacts, ${channels.size} channels.")
                    _uiState.value.copy(
                        currentUser = user,
                        contacts = contacts,
                        channels = channels,
                        isLoading = false
                    )
                }.collect { newState ->
                    _uiState.value = newState
                }
            } catch (e: Exception) {
                Log.e(TAG, "loadHomeData: Error loading home screen data.", e)
                _uiState.value = _uiState.value.copy(isLoading = false, error = e.localizedMessage)
            }
        }
    }

    companion object {
        private const val TAG = "HomeViewModel"
        fun provideFactory(
            userRepository: UserRepository,
            contactRepository: ContactRepository,
            channelRepository: ChannelRepository
        ): ViewModelProvider.Factory = object : ViewModelProvider.Factory {
            @Suppress("UNCHECKED_CAST")
            override fun <T : ViewModel> create(modelClass: Class<T>): T {
                return HomeViewModel(userRepository, contactRepository, channelRepository) as T
            }
        }
    }
}