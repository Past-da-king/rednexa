package com.example.rednexa.network

import android.content.Context
import android.util.Log
import com.google.android.gms.nearby.Nearby
import com.google.android.gms.nearby.connection.*
import java.nio.charset.StandardCharsets
import java.util.concurrent.ConcurrentHashMap

import androidx.core.location.LocationManagerCompat
import android.location.LocationManager
import android.provider.Settings

// Interface for handling incoming data and discovery events
interface DataReceiver {
    fun onDataReceived(data: ByteArray, fromEndpointId: String)
    fun onEndpointFound(endpointId: String, info: DiscoveredEndpointInfo)
    fun onEndpointLost(endpointId: String)
}

open class ConnectionManager(private val context: Context, private val dataReceiver: DataReceiver) {

    private val connectionsClient: ConnectionsClient = Nearby.getConnectionsClient(context)
    private val activeConnections = ConcurrentHashMap<String, String>() // Endpoint ID -> User ID
    private val pendingConnections = ConcurrentHashMap<String, String>() // Endpoint ID -> Endpoint Name (from connectionInfo)
    private val SERVICE_ID = "com.example.rednexa.SERVICE_ID"
    private var localUsername: String = "NexaUser"
    private var isAdvertising = false
    private var isDiscovering = false

    companion object {
        private const val TAG = "ConnectionManager"
    }

    public fun isLocationEnabled(): Boolean {
        val locationManager = context.getSystemService(Context.LOCATION_SERVICE) as LocationManager
        return LocationManagerCompat.isLocationEnabled(locationManager)
    }

    fun startAdvertising(username: String) {
        if (!isLocationEnabled()) {
            Log.w(TAG, "Location Services are disabled. Advertising may not work.")
            // Optionally, you could throw an exception or show a user-facing message
        }
        if (isAdvertising) {
            Log.d(TAG, "Advertising is already running.")
            return
        }
        this.localUsername = username
        val advertisingOptions = AdvertisingOptions.Builder().setStrategy(Strategy.P2P_CLUSTER).build()
        connectionsClient.startAdvertising(
            username,
            SERVICE_ID,
            connectionLifecycleCallback,
            advertisingOptions
        ).addOnSuccessListener {
            isAdvertising = true
            Log.d(TAG, "Advertising started successfully.")
        }.addOnFailureListener { e ->
            isAdvertising = false
            Log.e(TAG, "Advertising failed.", e)
        }
    }

    fun stopAdvertising() {
        connectionsClient.stopAdvertising()
        isAdvertising = false
        Log.d(TAG, "Advertising stopped.")
    }

    fun startDiscovery() {
        if (!isLocationEnabled()) {
            Log.w(TAG, "Location Services are disabled. Discovery may not work.")
            // Optionally, you could throw an exception or show a user-facing message
        }
        if (isDiscovering) {
            Log.d(TAG, "Discovery is already running.")
            return
        }
        val discoveryOptions = DiscoveryOptions.Builder().setStrategy(Strategy.P2P_CLUSTER).build()
        connectionsClient.startDiscovery(
            SERVICE_ID,
            endpointDiscoveryCallback,
            discoveryOptions
        ).addOnSuccessListener {
            isDiscovering = true
            Log.d(TAG, "Discovery started successfully.")
        }.addOnFailureListener { e ->
            isDiscovering = false
            Log.e(TAG, "Discovery failed.", e)
        }
    }

    fun stopDiscovery() {
        connectionsClient.stopDiscovery()
        isDiscovering = false
        Log.d(TAG, "Discovery stopped.")
    }

    open fun connectToPeer(endpointId: String, username: String) {
        connectionsClient.requestConnection(username, endpointId, connectionLifecycleCallback)
            .addOnSuccessListener {
                Log.d(TAG, "Connection requested to $endpointId.")
            }.addOnFailureListener { e ->
                Log.e(TAG, "Connection request to $endpointId failed.", e)
            }
    }

    fun sendToPeer(endpointId: String, data: ByteArray) {
        val payload = Payload.fromBytes(data)
        connectionsClient.sendPayload(endpointId, payload)
    }

    fun broadcastToAllPeers(data: ByteArray) {
        val payload = Payload.fromBytes(data)
        connectionsClient.sendPayload(activeConnections.keys.toList(), payload)
        Log.d(TAG, "Broadcasted data to ${activeConnections.size} peers.")
    }

    fun disconnectFromAll() {
        for (endpointId in activeConnections.keys) {
            connectionsClient.disconnectFromEndpoint(endpointId)
        }
        activeConnections.clear()
        Log.d(TAG, "Disconnected from all endpoints.")
    }

    fun getActiveConnections(): Map<String, String> {
        return activeConnections
    }

    private val endpointDiscoveryCallback = object : EndpointDiscoveryCallback() {
        override fun onEndpointFound(endpointId: String, discoveredEndpointInfo: DiscoveredEndpointInfo) {
            Log.d(TAG, "Endpoint found: $endpointId, info: ${discoveredEndpointInfo.endpointName}")
            dataReceiver.onEndpointFound(endpointId, discoveredEndpointInfo)
        }

        override fun onEndpointLost(endpointId: String) {
            Log.d(TAG, "Endpoint lost: $endpointId")
            dataReceiver.onEndpointLost(endpointId)
        }
    }

    private val connectionLifecycleCallback = object : ConnectionLifecycleCallback() {
        override fun onConnectionInitiated(endpointId: String, connectionInfo: ConnectionInfo) {
            Log.d(TAG, "Connection initiated from: $endpointId, name: ${connectionInfo.endpointName}")
            // Store pending connection info
            pendingConnections[endpointId] = connectionInfo.endpointName
            // Automatically accept connections
            connectionsClient.acceptConnection(endpointId, payloadCallback)
        }

        override fun onConnectionResult(endpointId: String, result: ConnectionResolution) {
            val endpointName = pendingConnections.remove(endpointId) // Remove from pending regardless of result
            when (result.status.statusCode) {
                ConnectionsStatusCodes.STATUS_OK -> {
                    Log.d(TAG, "Connection successful with $endpointId")
                    if (endpointName != null) {
                        activeConnections[endpointId] = endpointName
                    } else {
                        Log.e(TAG, "Endpoint name not found for successful connection $endpointId")
                    }
                }
                ConnectionsStatusCodes.STATUS_CONNECTION_REJECTED -> {
                    Log.w(TAG, "Connection rejected by $endpointId")
                    activeConnections.remove(endpointId)
                }
                ConnectionsStatusCodes.STATUS_ERROR -> {
                    Log.e(TAG, "Connection error with $endpointId")
                    activeConnections.remove(endpointId)
                }
                else -> {
                    Log.e(TAG, "Unknown connection result with $endpointId: ${result.status.statusCode}")
                    activeConnections.remove(endpointId)
                }
            }
        }

        override fun onDisconnected(endpointId: String) {
            Log.d(TAG, "Disconnected from $endpointId")
            activeConnections.remove(endpointId)
        }
    }

    private val payloadCallback = object : PayloadCallback() {
        override fun onPayloadReceived(endpointId: String, payload: Payload) {
            if (payload.type == Payload.Type.BYTES) {
                val receivedBytes = payload.asBytes()
                if (receivedBytes != null) {
                    Log.d(TAG, "Payload received from $endpointId")
                    dataReceiver.onDataReceived(receivedBytes, endpointId)
                }
            }
        }

        override fun onPayloadTransferUpdate(endpointId: String, update: PayloadTransferUpdate) {
            // Handle payload transfer updates (e.g., for files)
        }
    }
}
