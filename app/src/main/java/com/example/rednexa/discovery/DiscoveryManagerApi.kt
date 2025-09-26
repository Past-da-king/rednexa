package com.example.rednexa.discovery

import kotlinx.coroutines.flow.StateFlow

interface DiscoveryManagerApi {
    val nearbyPeers: StateFlow<List<PeerInfo>>
}