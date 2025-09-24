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
import kotlinx.coroutines.launch

data class DiscoveryUiState(
    val nearbyPeers: List<PeerInfo> = emptyList(),
    val isLoading: Boolean = false,
    val error: String? = null
)

class DiscoveryViewModel(private val discoveryManager: DiscoveryManager) : ViewModel() {

    private val _uiState = MutableStateFlow(DiscoveryUiState())
    val uiState: StateFlow<DiscoveryUiState> = _uiState.asStateFlow()

    init {
        viewModelScope.launch {
            discoveryManager.nearbyPeers.collectLatest { peers: List<PeerInfo> ->
                _uiState.value = _uiState.value.copy(nearbyPeers = peers, isLoading = false)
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
            discoveryManager: DiscoveryManager
        ): ViewModelProvider.Factory = object : ViewModelProvider.Factory {
            @Suppress("UNCHECKED_CAST")
            override fun <T : ViewModel> create(modelClass: Class<T>): T {
                return DiscoveryViewModel(discoveryManager) as T
            }
        }
    }
}
