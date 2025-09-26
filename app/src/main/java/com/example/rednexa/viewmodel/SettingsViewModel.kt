package com.example.rednexa.viewmodel

import android.app.Application
import android.util.Log
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.example.rednexa.NexaApplication
import com.example.rednexa.background.ServiceManager
import com.example.rednexa.data.UserRepository
import com.example.rednexa.model.User
import com.example.rednexa.settings.SettingsManager
import com.example.rednexa.utils.MemoryManager
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import java.util.UUID

data class SettingsUiState(
    val currentUser: User? = null,
    val username: String = "",
    val profilePicture: String? = null,
    val isOnline: Boolean = true,
    val maxHops: Int = 10,
    val requirePinLock: Boolean = false,
    val autoDeleteOldMessages: Boolean = true,
    val messageRetentionDays: Int = 30,
    val enableNotifications: Boolean = true,
    val notificationSound: Boolean = true,
    val isLoading: Boolean = false,
    val error: String? = null
)

class SettingsViewModel(private val application: Application, private val userRepository: UserRepository, private val settingsManager: SettingsManager) : AndroidViewModel(application) {

    private val _uiState = MutableStateFlow(SettingsUiState())
    val uiState: StateFlow<SettingsUiState> = _uiState.asStateFlow()

    private val memoryManager: MemoryManager by lazy { (application as NexaApplication).memoryManager }
    private val serviceManager: ServiceManager by lazy { ServiceManager(application.applicationContext) }

    init {
        Log.d(TAG, "Initializing SettingsViewModel.")
        loadSettings()
    }

    private fun loadSettings() {
        Log.d(TAG, "loadSettings: Loading all settings from SettingsManager and user from UserRepository.")
        viewModelScope.launch {
            _uiState.value = _uiState.value.copy(isLoading = true, error = null)
            try {
                userRepository.getUserFlow().collect { user ->
                    _uiState.value = _uiState.value.copy(
                        currentUser = user,
                        username = user?.username ?: "",
                        profilePicture = user?.profilePicture,
                        isOnline = settingsManager.isOnline,
                        maxHops = settingsManager.maxHops,
                        requirePinLock = settingsManager.requirePinLock,
                        autoDeleteOldMessages = settingsManager.autoDeleteOldMessages,
                        messageRetentionDays = settingsManager.messageRetentionDays,
                        enableNotifications = settingsManager.enableNotifications,
                        notificationSound = settingsManager.notificationSound,
                        isLoading = false
                    )
                    Log.d(TAG, "loadSettings: Settings loaded successfully.")
                }
            } catch (e: Exception) {
                Log.e(TAG, "loadSettings: Error loading settings.", e)
                _uiState.value = _uiState.value.copy(isLoading = false, error = e.localizedMessage)
            }
        }
    }

    fun updateIsOnline(isOnline: Boolean) {
        Log.i(TAG, "updateIsOnline: Setting online status to: $isOnline")
        settingsManager.isOnline = isOnline
        _uiState.value = _uiState.value.copy(isOnline = isOnline)
        if (isOnline) {
            Log.d(TAG, "updateIsOnline: Starting background service.")
            serviceManager.startBackgroundService()
        } else {
            Log.d(TAG, "updateIsOnline: Stopping background service.")
            serviceManager.stopBackgroundService()
        }
    }

    fun updateUsername(newUsername: String) {
        Log.d(TAG, "updateUsername: Updating username to '$newUsername'")
        viewModelScope.launch {
            _uiState.value = _uiState.value.copy(username = newUsername)
            _uiState.value.currentUser?.let {
                userRepository.updateUser(it.copy(username = newUsername))
            }
            settingsManager.username = newUsername
        }
    }

    fun updateProfilePicture(imageData: ByteArray?) {
        Log.d(TAG, "updateProfilePicture: User updating profile picture.")
        viewModelScope.launch {
            val filePath = if (imageData != null) {
                val compressedImageData = memoryManager.compressImage(imageData, 30)
                val fileName = "profile_${UUID.randomUUID()}.jpg"
                Log.d(TAG, "updateProfilePicture: Saving new picture to $fileName")
                memoryManager.saveMediaFile(fileName, compressedImageData)
            } else {
                null
            }

            _uiState.value = _uiState.value.copy(profilePicture = filePath)
            _uiState.value.currentUser?.let {
                userRepository.updateUser(it.copy(profilePicture = filePath))
            }
            settingsManager.profilePicture = filePath
        }
    }

    fun updateMaxHops(hops: Int) {
        Log.d(TAG, "updateMaxHops: Setting to $hops")
        _uiState.value = _uiState.value.copy(maxHops = hops)
        settingsManager.maxHops = hops
    }

    fun updateRequirePinLock(required: Boolean) {
        Log.d(TAG, "updateRequirePinLock: Setting to $required")
        _uiState.value = _uiState.value.copy(requirePinLock = required)
        settingsManager.requirePinLock = required
    }

    fun updateAutoDeleteOldMessages(enabled: Boolean) {
        Log.d(TAG, "updateAutoDeleteOldMessages: Setting to $enabled")
        _uiState.value = _uiState.value.copy(autoDeleteOldMessages = enabled)
        settingsManager.autoDeleteOldMessages = enabled
    }

    fun updateMessageRetentionDays(days: Int) {
        Log.d(TAG, "updateMessageRetentionDays: Setting to $days")
        _uiState.value = _uiState.value.copy(messageRetentionDays = days)
        settingsManager.messageRetentionDays = days
    }

    fun updateEnableNotifications(enabled: Boolean) {
        Log.d(TAG, "updateEnableNotifications: Setting to $enabled")
        _uiState.value = _uiState.value.copy(enableNotifications = enabled)
        settingsManager.enableNotifications = enabled
    }

    fun updateNotificationSound(enabled: Boolean) {
        Log.d(TAG, "updateNotificationSound: Setting to $enabled")
        _uiState.value = _uiState.value.copy(notificationSound = enabled)
        settingsManager.notificationSound = enabled
    }

    companion object {
        private const val TAG = "SettingsViewModel"
        fun provideFactory(
            application: Application,
            userRepository: UserRepository,
            settingsManager: SettingsManager
        ): ViewModelProvider.Factory = object : ViewModelProvider.Factory {
            @Suppress("UNCHECKED_CAST")
            override fun <T : ViewModel> create(modelClass: Class<T>): T {
                return SettingsViewModel(application, userRepository, settingsManager) as T
            }
        }
    }
}