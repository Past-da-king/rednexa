package com.example.rednexa.viewmodel

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.example.rednexa.discovery.DiscoveryManager
import com.example.rednexa.discovery.PeerInfo
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.launch

data class DiscoveryUiState(
    val nearbyPeers: List<PeerInfo> = emptyList(),
    val discoverablePublicChannels: List<com.example.rednexa.model.Channel> = emptyList(),
    val isLoading: Boolean = false,
    val error: String? = null
)

class DiscoveryViewModel(private val discoveryManager: DiscoveryManager, private val channelRepository: com.example.rednexa.data.ChannelRepository) : ViewModel() {

    private val _uiState = MutableStateFlow(DiscoveryUiState())
    val uiState: StateFlow<DiscoveryUiState> = _uiState.asStateFlow()

    init {
        viewModelScope.launch {
            combine(
                discoveryManager.nearbyPeers,
                channelRepository.getAllChannels()
            ) { peers: List<PeerInfo>, allChannels: List<com.example.rednexa.model.Channel> ->
                val publicChannels = allChannels.filter { channel: com.example.rednexa.model.Channel -> channel.isPublic }
                _uiState.value.copy(
                    nearbyPeers = peers,
                    discoverablePublicChannels = publicChannels,
                    isLoading = false
                )
            }.collect { newState: DiscoveryUiState ->
                _uiState.value = newState
            }
        }
        startDiscovery()
    }

    fun startDiscovery() {
        viewModelScope.launch {
            _uiState.value = _uiState.value.copy(isLoading = true, error = null)
            try {
                discoveryManager.startDiscovery()
            } catch (e: Exception) {
                _uiState.value = _uiState.value.copy(isLoading = false, error = e.localizedMessage)
            }
        }
    }

    fun stopDiscovery() {
        viewModelScope.launch {
            discoveryManager.stopDiscovery()
            _uiState.value = _uiState.value.copy(isLoading = false)
        }
    }

    override fun onCleared() {
        super.onCleared()
        stopDiscovery()
    }

    fun connectToPeer(peer: PeerInfo) {
        viewModelScope.launch {
            discoveryManager.connectionManager.connectToPeer(peer.endpointId, peer.username)
        }
    }

    companion object {
        fun provideFactory(
            discoveryManager: DiscoveryManager,
            channelRepository: com.example.rednexa.data.ChannelRepository
        ): ViewModelProvider.Factory = object : ViewModelProvider.Factory {
            @Suppress("UNCHECKED_CAST")
            override fun <T : ViewModel> create(modelClass: Class<T>): T {
                return DiscoveryViewModel(discoveryManager, channelRepository) as T
            }
        }
    }
}
