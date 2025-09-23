package com.example.rednexa.network

import android.content.Context
import android.net.wifi.p2p.WifiP2pManager
import android.net.wifi.p2p.nsd.WifiP2pDnsSdServiceInfo
import android.net.wifi.p2p.nsd.WifiP2pDnsSdServiceRequest
import android.net.wifi.p2p.WifiP2pConfig
import android.net.wifi.p2p.WifiP2pDevice
import android.net.wifi.WpsInfo
import android.bluetooth.BluetoothAdapter
import android.bluetooth.BluetoothDevice
import android.bluetooth.BluetoothServerSocket
import android.bluetooth.BluetoothSocket
import android.bluetooth.BluetoothManager
import android.content.IntentFilter
import android.content.BroadcastReceiver
import android.content.Intent
import android.os.Handler
import android.os.Looper
import android.os.Build
import android.util.Log
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import androidx.core.content.ContextCompat
import android.Manifest
import android.content.pm.PackageManager

enum class ConnectionType {
    BLUETOOTH, WIFI_DIRECT
}

// Interface for handling incoming data
interface DataReceiver {
    fun onDataReceived(data: ByteArray, fromPeerId: String, connectionType: ConnectionType)
}

class ConnectionManager(private val context: Context, private val dataReceiver: DataReceiver) {

    private val bluetoothAdapter: BluetoothAdapter? = BluetoothAdapter.getDefaultAdapter()
    private val wifiP2pManager: WifiP2pManager? = context.getSystemService(Context.WIFI_P2P_SERVICE) as WifiP2pManager
    private val wifiP2pChannel: WifiP2pManager.Channel? = wifiP2pManager?.initialize(context, Looper.getMainLooper(), null)

    private val activeConnections = ConcurrentHashMap<String, Connection>()
    private val serviceUUID: UUID = UUID.fromString("00001101-0000-1000-8000-00805F9B34FB") // Standard SPP UUID

    private var bluetoothAcceptThread: AcceptThread? = null
    private var wifiP2pDiscoveryJob: Job? = null

    private val bluetoothReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) {
            when (intent?.action) {
                BluetoothDevice.ACTION_FOUND -> {
                    val device: BluetoothDevice? = intent.getParcelableExtra(BluetoothDevice.EXTRA_DEVICE)
                    device?.let {
                        if (ContextCompat.checkSelfPermission(context!!, Manifest.permission.BLUETOOTH_CONNECT) == PackageManager.PERMISSION_GRANTED) {
                            Log.d("ConnectionManager", "Found BT device: ${it.name} (${it.address})")
                        } else {
                            Log.d("ConnectionManager", "Found BT device: ${it.name} (Address hidden due to missing BLUETOOTH_CONNECT permission)")
                        }
                    }
                    // Handle found device, potentially initiate connection
                }
                BluetoothAdapter.ACTION_DISCOVERY_FINISHED -> {
                    Log.d("ConnectionManager", "Bluetooth discovery finished")
                }
            }
        }
    }

    init {
        val filter = IntentFilter(BluetoothDevice.ACTION_FOUND)
        filter.addAction(BluetoothAdapter.ACTION_DISCOVERY_FINISHED)
        context.registerReceiver(bluetoothReceiver, filter)
    }

    fun startAdvertising() {
        startBluetoothAdvertising()
        startWifiDirectAdvertising()
    }

    fun stopAdvertising() {
        stopBluetoothAdvertising()
        stopWifiDirectAdvertising()
    }

    fun startScanning() {
        startBluetoothScanning()
        startWifiDirectScanning()
    }

    fun stopScanning() {
        stopBluetoothScanning()
        stopWifiDirectScanning()
    }

    fun connectToPeer(peerId: String, connectionType: ConnectionType) {
        when (connectionType) {
            ConnectionType.BLUETOOTH -> connectBluetoothDevice(peerId)
            ConnectionType.WIFI_DIRECT -> connectWifiDirectDevice(peerId)
        }
    }

    fun sendToPeer(peerId: String, data: ByteArray) {
        activeConnections[peerId]?.write(data)
    }

    fun broadcastToAllPeers(data: ByteArray) {
        activeConnections.values.forEach { connection ->
            connection.write(data)
        }
    }

    fun hasActiveConnections(): Boolean {
        return activeConnections.isNotEmpty()
    }

    fun getActiveConnections(): Map<String, Connection> {
        return activeConnections
    }

    // --- Bluetooth Specifics ---

    private fun startBluetoothAdvertising() {
        bluetoothAdapter?.let {
            adapter ->
            if (!adapter.isEnabled) {
                Log.w("ConnectionManager", "Bluetooth is not enabled.")
                return
            }
            if (ContextCompat.checkSelfPermission(context, Manifest.permission.BLUETOOTH_CONNECT) == PackageManager.PERMISSION_GRANTED) {
                bluetoothAcceptThread?.cancel()
                bluetoothAcceptThread = AcceptThread(adapter)
                bluetoothAcceptThread?.start()
                Log.d("ConnectionManager", "Bluetooth advertising started.")
            } else {
                Log.w("ConnectionManager", "BLUETOOTH_CONNECT permission not granted, cannot start Bluetooth advertising.")
            }
        }
    }

    private fun stopBluetoothAdvertising() {
        bluetoothAcceptThread?.cancel()
        bluetoothAcceptThread = null
        Log.d("ConnectionManager", "Bluetooth advertising stopped.")
    }

    private fun startBluetoothScanning() {
        bluetoothAdapter?.let {
            adapter ->
            if (!adapter.isEnabled) {
                Log.w("ConnectionManager", "Bluetooth is not enabled.")
                return
            }
            if (ContextCompat.checkSelfPermission(context, Manifest.permission.BLUETOOTH_CONNECT) == PackageManager.PERMISSION_GRANTED) {
                if (adapter.isDiscovering) {
                    adapter.cancelDiscovery()
                }
                adapter.startDiscovery()
                Log.d("ConnectionManager", "Bluetooth scanning started.")
            } else {
                Log.w("ConnectionManager", "BLUETOOTH_CONNECT permission not granted, cannot start Bluetooth scanning.")
            }
        }
    }

    private fun stopBluetoothScanning() {
        bluetoothAdapter?.let { adapter ->
            if (ContextCompat.checkSelfPermission(context, Manifest.permission.BLUETOOTH_SCAN) == PackageManager.PERMISSION_GRANTED) {
                adapter.cancelDiscovery()
                Log.d("ConnectionManager", "Bluetooth scanning stopped.")
            } else {
                Log.w("ConnectionManager", "BLUETOOTH_SCAN permission not granted, cannot stop Bluetooth scanning.")
            }
        }
    }

    private fun connectBluetoothDevice(deviceAddress: String) {
        bluetoothAdapter?.let {
            adapter ->
            if (ContextCompat.checkSelfPermission(context, Manifest.permission.BLUETOOTH_CONNECT) == PackageManager.PERMISSION_GRANTED) {
                val device = adapter.getRemoteDevice(deviceAddress)
                ConnectThread(device).start()
            } else {
                Log.w("ConnectionManager", "BLUETOOTH_CONNECT permission not granted, cannot connect to Bluetooth device.")
            }
        }
    }

    // --- Wi-Fi Direct Specifics ---

    private fun startWifiDirectAdvertising() {
        wifiP2pManager?.let { manager ->
            wifiP2pChannel?.let { channel ->
                if (ContextCompat.checkSelfPermission(context, Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED ||
                    ContextCompat.checkSelfPermission(context, Manifest.permission.ACCESS_COARSE_LOCATION) == PackageManager.PERMISSION_GRANTED) {
                    val serviceInfo = WifiP2pDnsSdServiceInfo.newInstance(
                        "_nexa", "_presence._tcp", mapOf("listenport" to "8888")
                    )
                    manager.addLocalService(channel, serviceInfo, object : WifiP2pManager.ActionListener {
                        override fun onSuccess() {
                            Log.d("ConnectionManager", "Wi-Fi Direct advertising started.")
                        }

                        override fun onFailure(reasonCode: Int) {
                            Log.e("ConnectionManager", "Wi-Fi Direct advertising failed: $reasonCode")
                        }
                    })
                } else {
                    Log.w("ConnectionManager", "Location permission not granted, cannot start Wi-Fi Direct advertising.")
                }
            }
        }
    }

    private fun stopWifiDirectAdvertising() {
        wifiP2pManager?.let { manager ->
            wifiP2pChannel?.let { channel ->
                manager.clearLocalServices(channel, object : WifiP2pManager.ActionListener {
                    override fun onSuccess() {
                        Log.d("ConnectionManager", "Wi-Fi Direct advertising stopped.")
                    }

                    override fun onFailure(reasonCode: Int) {
                        Log.e("ConnectionManager", "Wi-Fi Direct stop advertising failed: $reasonCode")
                    }
                })
            }
        }
    }

    private fun startWifiDirectScanning() {
        wifiP2pManager?.let {
            manager ->
            wifiP2pChannel?.let {
                channel ->
                if (ContextCompat.checkSelfPermission(context, Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED ||
                    ContextCompat.checkSelfPermission(context, Manifest.permission.ACCESS_COARSE_LOCATION) == PackageManager.PERMISSION_GRANTED) {
                    wifiP2pDiscoveryJob = CoroutineScope(Dispatchers.IO).launch {
                        manager.discoverPeers(channel, object : WifiP2pManager.ActionListener {
                            override fun onSuccess() {
                                Log.d("ConnectionManager", "Wi-Fi Direct discovery initiated.")
                            }

                            override fun onFailure(reasonCode: Int) {
                                Log.e("ConnectionManager", "Wi-Fi Direct discovery failed: $reasonCode")
                            }
                        })
                    }
                } else {
                    Log.w("ConnectionManager", "Location permission not granted, cannot start Wi-Fi Direct scanning.")
                }
            }
        }
    }

    private fun stopWifiDirectScanning() {
        wifiP2pDiscoveryJob?.cancel()
        wifiP2pManager?.let {
            manager ->
            wifiP2pChannel?.let {
                channel ->
                manager.stopPeerDiscovery(channel, object : WifiP2pManager.ActionListener {
                    override fun onSuccess() {
                        Log.d("ConnectionManager", "Wi-Fi Direct discovery stopped.")
                    }

                    override fun onFailure(reasonCode: Int) {
                        Log.e("ConnectionManager", "Wi-Fi Direct stop discovery failed: $reasonCode")
                    }
                })
            }
        }
    }

    private fun connectWifiDirectDevice(deviceAddress: String) {
        wifiP2pManager?.let { manager ->
            wifiP2pChannel?.let { channel ->
                if (ContextCompat.checkSelfPermission(context, Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED ||
                    ContextCompat.checkSelfPermission(context, Manifest.permission.ACCESS_COARSE_LOCATION) == PackageManager.PERMISSION_GRANTED) {
                    val config = WifiP2pConfig().apply {
                        this.deviceAddress = deviceAddress
                        wps.setup = WpsInfo.PBC
                    }
                    manager.connect(channel, config, object : WifiP2pManager.ActionListener {
                        override fun onSuccess() {
                            Log.d("ConnectionManager", "Wi-Fi Direct connection initiated with $deviceAddress.")
                        }

                        override fun onFailure(reason: Int) {
                            Log.e("ConnectionManager", "Wi-Fi Direct connection failed with $deviceAddress: $reason")
                        }
                    })
                } else {
                    Log.w("ConnectionManager", "Location permission not granted, cannot connect to Wi-Fi Direct device.")
                }
            }
        }
    }

    // --- Connection Threads ---

    private inner class AcceptThread(private val bluetoothAdapter: BluetoothAdapter) : Thread() {
        private val mmServerSocket: BluetoothServerSocket? by lazy(LazyThreadSafetyMode.NONE) {
            try {
                bluetoothAdapter.listenUsingRfcommWithServiceRecord("NexaApp", serviceUUID)
            } catch (e: SecurityException) {
                Log.e("ConnectionManager", "Insufficient permissions to create Bluetooth server socket", e)
                null
            }
        }

        override fun run() {
            var socket: BluetoothSocket?
            while (true) {
                socket = try {
                    mmServerSocket?.accept()
                } catch (e: IOException) {
                    Log.e("ConnectionManager", "Socket's accept() method failed", e)
                    break
                }

                socket?.also {
                    bluetoothSocket ->
                    Log.d("ConnectionManager", "Bluetooth connection accepted from ${bluetoothSocket.remoteDevice.address}")
                    connected(bluetoothSocket, bluetoothSocket.remoteDevice.address, ConnectionType.BLUETOOTH)
                }
            }
        }

        fun cancel() {
            try {
                mmServerSocket?.close()
            } catch (e: IOException) {
                Log.e("ConnectionManager", "Could not close the connect socket", e)
            }
        }
    }

    private inner class ConnectThread(private val device: BluetoothDevice) : Thread() {
        private val mmSocket: BluetoothSocket? by lazy(LazyThreadSafetyMode.NONE) {
            try {
                device.createRfcommSocketToServiceRecord(serviceUUID)
            } catch (e: SecurityException) {
                Log.e("ConnectionManager", "Insufficient permissions to create Bluetooth socket", e)
                null
            }
        }

        override fun run() {
            try {
                bluetoothAdapter?.cancelDiscovery()
            } catch (e: SecurityException) {
                Log.e("ConnectionManager", "Insufficient permissions to cancel Bluetooth discovery", e)
            }

            mmSocket?.let {
                socket ->
                try {
                    socket.connect()
                    Log.d("ConnectionManager", "Bluetooth connection established with ${device.address}")
                    connected(socket, device.address, ConnectionType.BLUETOOTH)
                } catch (e: IOException) {
                    Log.e("ConnectionManager", "Could not connect to the remote device", e)
                    try {
                        socket.close()
                    } catch (e2: IOException) {
                        Log.e("ConnectionManager", "Could not close the client socket", e2)
                    }
                }
            }
        }

        fun cancel() {
            try {
                mmSocket?.close()
            } catch (e: IOException) {
                Log.e("ConnectionManager", "Could not close the client socket", e)
            }
        }
    }

    private fun connected(socket: BluetoothSocket, peerId: String, connectionType: ConnectionType) {
        val connection = Connection(socket, peerId, connectionType, dataReceiver) {
            disconnectedPeerId ->
            activeConnections.remove(disconnectedPeerId)
            Log.d("ConnectionManager", "Connection to $disconnectedPeerId removed.")
        }
        activeConnections[peerId] = connection
        connection.start()
    }

    // --- Generic Connection Class ---

    class Connection(private val socket: BluetoothSocket, private val peerId: String, private val connectionType: ConnectionType, private val dataReceiver: DataReceiver, private val onDisconnected: (String) -> Unit) : Thread() {
        private val inputStream: InputStream = socket.inputStream
        private val outputStream: OutputStream = socket.outputStream
        private val buffer: ByteArray = ByteArray(1024)

        override fun run() {
            var bytes: Int
            while (true) {
                try {
                    bytes = inputStream.read(buffer)
                    if (bytes > 0) {
                        val receivedData = buffer.copyOfRange(0, bytes)
                        dataReceiver.onDataReceived(receivedData, peerId, connectionType)
                    }
                } catch (e: IOException) {
                    Log.e("ConnectionManager", "Input stream was disconnected", e)
                    onDisconnected(peerId)
                    break
                }
            }
        }

        fun write(bytes: ByteArray) {
            try {
                outputStream.write(bytes)
            } catch (e: IOException) {
                Log.e("ConnectionManager", "Error during write", e)
            }
        }

        fun cancel() {
            try {
                socket.close()
            } catch (e: IOException) {
                Log.e("ConnectionManager", "Could not close the connect socket", e)
            }
        }
    }
}