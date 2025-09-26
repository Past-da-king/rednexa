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
    fun onConnectionEstablished(endpointId: String, userId: String)
}

open class ConnectionManager(private val context: Context, override var dataReceiver: DataReceiver) : ConnectionManagerApi {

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

    override fun isLocationEnabled(): Boolean {
        val locationManager = context.getSystemService(Context.LOCATION_SERVICE) as LocationManager
        return LocationManagerCompat.isLocationEnabled(locationManager)
    }

    override fun startAdvertising(username: String) {
        if (!isLocationEnabled()) {
            Log.w(TAG, "Location Services are disabled. Advertising may not work.")
        }
        if (isAdvertising) {
            Log.d(TAG, "Advertising is already running.")
            return
        }
        this.localUsername = username
        val advertisingOptions = AdvertisingOptions.Builder().setStrategy(Strategy.P2P_CLUSTER).build()
        Log.i(TAG, "Starting advertising as '$username'")
        connectionsClient.startAdvertising(
            username,
            SERVICE_ID,
            connectionLifecycleCallback,
            advertisingOptions
        ).addOnSuccessListener {
            isAdvertising = true
            Log.i(TAG, "Advertising started successfully.")
        }.addOnFailureListener { e ->
            isAdvertising = false
            Log.e(TAG, "Advertising failed to start.", e)
        }
    }

    override fun stopAdvertising() {
        connectionsClient.stopAdvertising()
        isAdvertising = false
        Log.i(TAG, "Advertising stopped.")
    }

    override fun startDiscovery() {
        if (!isLocationEnabled()) {
            Log.w(TAG, "Location Services are disabled. Discovery may not work.")
        }
        if (isDiscovering) {
            Log.d(TAG, "Discovery is already running.")
            return
        }
        val discoveryOptions = DiscoveryOptions.Builder().setStrategy(Strategy.P2P_CLUSTER).build()
        Log.i(TAG, "Starting discovery for service ID: $SERVICE_ID")
        connectionsClient.startDiscovery(
            SERVICE_ID,
            endpointDiscoveryCallback,
            discoveryOptions
        ).addOnSuccessListener {
            isDiscovering = true
            Log.i(TAG, "Discovery started successfully.")
        }.addOnFailureListener { e ->
            isDiscovering = false
            Log.e(TAG, "Discovery failed to start.", e)
        }
    }

    override fun stopDiscovery() {
        connectionsClient.stopDiscovery()
        isDiscovering = false
        Log.i(TAG, "Discovery stopped.")
    }

    override fun connectToPeer(endpointId: String, username: String) {
        Log.d(TAG, "Requesting connection to endpoint '$endpointId' as user '$username'")
        connectionsClient.requestConnection(username, endpointId, connectionLifecycleCallback)
            .addOnSuccessListener {
                Log.i(TAG, "Connection request to $endpointId sent successfully.")
            }.addOnFailureListener { e ->
                Log.e(TAG, "Connection request to $endpointId failed.", e)
            }
    }

    override fun sendToPeer(endpointId: String, data: ByteArray) {
        Log.d(TAG, "Sending ${data.size} bytes to endpoint '$endpointId'")
        val payload = Payload.fromBytes(data)
        connectionsClient.sendPayload(endpointId, payload).addOnFailureListener { e ->
            Log.e(TAG, "Failed to send payload to $endpointId", e)
        }
    }

    override fun broadcastToAllPeers(data: ByteArray) {
        val payload = Payload.fromBytes(data)
        val endpointIds = activeConnections.keys.toList()
        if (endpointIds.isEmpty()) {
            Log.d(TAG, "No active connections to broadcast to.")
            return
        }
        Log.d(TAG, "Broadcasting ${data.size} bytes to ${endpointIds.size} peers: ${endpointIds.joinToString()}")
        connectionsClient.sendPayload(endpointIds, payload).addOnFailureListener { e ->
            Log.e(TAG, "Failed to broadcast payload to endpoints: ${endpointIds.joinToString()}", e)
        }
    }

    override fun disconnectFromAll() {
        val endpointIds = activeConnections.keys.toList()
        if (endpointIds.isEmpty()) {
            Log.d(TAG, "No active connections to disconnect from.")
            return
        }
        Log.i(TAG, "Disconnecting from all ${endpointIds.size} endpoints.")
        for (endpointId in endpointIds) {
            connectionsClient.disconnectFromEndpoint(endpointId)
        }
        activeConnections.clear()
        Log.i(TAG, "Finished disconnecting from all endpoints.")
    }

    override fun getActiveConnections(): Map<String, String> {
        return activeConnections
    }

    private val endpointDiscoveryCallback = object : EndpointDiscoveryCallback() {
        override fun onEndpointFound(endpointId: String, discoveredEndpointInfo: DiscoveredEndpointInfo) {
            Log.i(TAG, "Endpoint found: id=$endpointId, name=${discoveredEndpointInfo.endpointName}")
            dataReceiver.onEndpointFound(endpointId, discoveredEndpointInfo)
        }

        override fun onEndpointLost(endpointId: String) {
            Log.i(TAG, "Endpoint lost: id=$endpointId")
            dataReceiver.onEndpointLost(endpointId)
        }
    }

    private val connectionLifecycleCallback = object : ConnectionLifecycleCallback() {
        override fun onConnectionInitiated(endpointId: String, connectionInfo: ConnectionInfo) {
            Log.i(TAG, "Connection initiated: id=$endpointId, name=${connectionInfo.endpointName}, auth=${connectionInfo.authenticationDigits}")
            pendingConnections[endpointId] = connectionInfo.endpointName
            connectionsClient.acceptConnection(endpointId, payloadCallback)
            Log.d(TAG, "Auto-accepting connection from $endpointId")
        }

        override fun onConnectionResult(endpointId: String, result: ConnectionResolution) {
            val endpointName = pendingConnections.remove(endpointId)
            when (result.status.statusCode) {
                ConnectionsStatusCodes.STATUS_OK -> {
                    Log.i(TAG, "Connection successful with $endpointId (name: $endpointName)")
                    if (endpointName != null) {
                        activeConnections[endpointId] = endpointName
                        dataReceiver.onConnectionEstablished(endpointId, endpointName)
                    } else {
                        Log.e(TAG, "Endpoint name not found for successful connection $endpointId. This should not happen.")
                    }
                }
                ConnectionsStatusCodes.STATUS_CONNECTION_REJECTED -> {
                    Log.w(TAG, "Connection rejected by $endpointId (name: $endpointName)")
                    activeConnections.remove(endpointId)
                }
                ConnectionsStatusCodes.STATUS_ERROR -> {
                    Log.e(TAG, "Connection error with $endpointId (name: $endpointName). Status: ${result.status}")
                    activeConnections.remove(endpointId)
                }
                else -> {
                    Log.e(TAG, "Unknown connection result with $endpointId (name: $endpointName). Status: ${result.status}")
                    activeConnections.remove(endpointId)
                }
            }
        }

        override fun onDisconnected(endpointId: String) {
            Log.i(TAG, "Disconnected from endpoint: $endpointId")
            activeConnections.remove(endpointId)
        }
    }

    private val payloadCallback = object : PayloadCallback() {
        override fun onPayloadReceived(endpointId: String, payload: Payload) {
            if (payload.type == Payload.Type.BYTES) {
                val receivedBytes = payload.asBytes()
                if (receivedBytes != null) {
                    Log.d(TAG, "Payload of ${receivedBytes.size} bytes received from $endpointId")
                    dataReceiver.onDataReceived(receivedBytes, endpointId)
                }
            } else {
                Log.w(TAG, "Received non-BYTES payload from $endpointId. Type: ${payload.type}")
            }
        }

        override fun onPayloadTransferUpdate(endpointId: String, update: PayloadTransferUpdate) {
            Log.d(TAG, "Payload transfer update from $endpointId: status=${update.status}, bytes=${update.bytesTransferred}/${update.totalBytes}")
        }
    }
}