package com.example.rednexa.network

import com.google.android.gms.nearby.connection.DiscoveredEndpointInfo

interface ConnectionManagerApi {
    fun isLocationEnabled(): Boolean
    fun startAdvertising(username: String)
    fun stopAdvertising()
    fun startDiscovery()
    fun stopDiscovery()
    fun connectToPeer(endpointId: String, username: String)
    fun sendToPeer(endpointId: String, data: ByteArray)
    fun broadcastToAllPeers(data: ByteArray)
    fun disconnectFromAll()
    fun getActiveConnections(): Map<String, String>
    var dataReceiver: DataReceiver // DataReceiver is part of the ConnectionManager's public API
}