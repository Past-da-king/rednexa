package com.example.rednexa.network

import com.example.rednexa.messaging.MessageSender

class ConnectionManagerMessageSender(private val connectionManager: ConnectionManager) : MessageSender {
    override fun sendPacket(data: ByteArray, peerId: String) {
        // For now, we'll broadcast to all peers. In a real scenario, you might use peerId to send to a specific peer.
        connectionManager.broadcastToAllPeers(data)
    }

    override fun getAvailablePeerIds(): List<String> {
        return connectionManager.getActiveConnections().keys.toList()
    }
}