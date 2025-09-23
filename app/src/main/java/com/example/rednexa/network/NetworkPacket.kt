package com.example.rednexa.network

import kotlinx.serialization.Serializable

@Serializable
data class NetworkPacket(
    val type: String,         // MESSAGE, DISCOVERY, ACK, etc.
    val payload: String,      // JSON payload specific to type
    val senderId: String,     // Who sent this packet
    val timestamp: Long       // When it was sent
)