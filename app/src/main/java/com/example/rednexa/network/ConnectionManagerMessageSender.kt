package com.example.rednexa.network

import com.example.rednexa.NexaApplication
import com.example.rednexa.discovery.DiscoveryManager
import com.example.rednexa.messaging.MessageSender

class ConnectionManagerMessageSender(private val connectionManager: ConnectionManagerApi) : MessageSender {

    private val discoveryManager: DiscoveryManager by lazy { NexaApplication.instance.discoveryManager }

    override fun sendPacket(data: ByteArray, peerId: String) { // peerId is the recipient's userId
        val endpointId = discoveryManager.getEndpointIdForUser(peerId)
        if (endpointId != null) {
            // If we have a direct connection, send to them
            connectionManager.sendToPeer(endpointId, data)
        } else {
            // Otherwise, broadcast to everyone hoping someone can forward it
            connectionManager.broadcastToAllPeers(data)
        }
    }

    override fun getAvailablePeerIds(): List<String> {
        // This should return user IDs, not endpoint IDs
        return connectionManager.getActiveConnections().values.toList()
    }
}
