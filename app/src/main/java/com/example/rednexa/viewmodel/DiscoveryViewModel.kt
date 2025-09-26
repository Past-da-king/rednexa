package com.example.rednexa.viewmodel

import android.util.Log
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.example.rednexa.data.ChannelRepository
import com.example.rednexa.discovery.DiscoveryManager
import com.example.rednexa.discovery.PeerInfo
import com.example.rednexa.model.Channel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.launch

data class DiscoveryUiState(
    val nearbyPeers: List<PeerInfo> = emptyList(),
    val discoverablePublicChannels: List<Channel> = emptyList(),
    val isLoading: Boolean = false,
    val error: String? = null
)

class DiscoveryViewModel(private val discoveryManager: DiscoveryManager, private val channelRepository: ChannelRepository) : ViewModel() {

    private val _uiState = MutableStateFlow(DiscoveryUiState())
    val uiState: StateFlow<DiscoveryUiState> = _uiState.asStateFlow()

    init {
        Log.d(TAG, "Initializing DiscoveryViewModel.")
        viewModelScope.launch {
            Log.d(TAG, "Setting up data collection from DiscoveryManager and ChannelRepository.")
            combine(
                discoveryManager.nearbyPeers,
                channelRepository.getAllChannels()
            ) { peers, allChannels ->
                Log.d(TAG, "Data updated: ${peers.size} peers, ${allChannels.size} total channels.")
                val publicChannels = allChannels.filter { it.isPublic }
                _uiState.value.copy(
                    nearbyPeers = peers,
                    discoverablePublicChannels = publicChannels,
                    isLoading = false
                )
            }.collect { newState ->
                _uiState.value = newState
            }
        }
        startDiscovery()
    }

    fun startDiscovery() {
        Log.i(TAG, "startDiscovery: User triggered discovery start.")
        viewModelScope.launch {
            _uiState.value = _uiState.value.copy(isLoading = true, error = null)
            try {
                discoveryManager.startDiscovery()
            } catch (e: Exception) {
                Log.e(TAG, "startDiscovery: Error starting discovery.", e)
                _uiState.value = _uiState.value.copy(isLoading = false, error = e.localizedMessage)
            }
        }
    }

    fun stopDiscovery() {
        Log.i(TAG, "stopDiscovery: User triggered discovery stop.")
        viewModelScope.launch {
            discoveryManager.stopDiscovery()
            _uiState.value = _uiState.value.copy(isLoading = false)
        }
    }

    override fun onCleared() {
        super.onCleared()
        Log.d(TAG, "onCleared: Stopping discovery as ViewModel is cleared.")
        stopDiscovery()
    }

    fun connectToPeer(peer: PeerInfo) {
        Log.i(TAG, "connectToPeer: User triggered connection to peer: ${peer.username} (${peer.endpointId})")
        viewModelScope.launch {
            discoveryManager.connectionManager.connectToPeer(peer.endpointId, peer.username)
        }
    }

    companion object {
        private const val TAG = "DiscoveryViewModel"
        fun provideFactory(
            discoveryManager: DiscoveryManager,
            channelRepository: ChannelRepository
        ): ViewModelProvider.Factory = object : ViewModelProvider.Factory {
            @Suppress("UNCHECKED_CAST")
            override fun <T : ViewModel> create(modelClass: Class<T>): T {
                return DiscoveryViewModel(discoveryManager, channelRepository) as T
            }
        }
    }
}