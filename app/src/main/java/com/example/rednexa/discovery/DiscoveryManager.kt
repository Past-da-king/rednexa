package com.example.rednexa.discovery

import android.Manifest
import android.bluetooth.BluetoothManager
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.net.wifi.p2p.WifiP2pDevice
import android.net.wifi.p2p.WifiP2pManager
import android.net.wifi.p2p.WifiP2pManager.PeerListListener
import android.bluetooth.BluetoothAdapter
import android.bluetooth.BluetoothDevice
import android.graphics.Bitmap
import android.os.Build
import android.util.Log
import com.example.rednexa.data.ChannelRepository
import com.example.rednexa.messaging.MessageRouter
import com.example.rednexa.network.ConnectionManager
import com.example.rednexa.network.ConnectionType
import com.example.rednexa.network.NetworkMessage
import com.example.rednexa.network.NetworkPacket
import com.example.rednexa.storage.ContactDao
import com.example.rednexa.storage.ContactEntity
import com.example.rednexa.storage.UserDao
import com.google.zxing.BarcodeFormat
import com.google.zxing.qrcode.QRCodeWriter
import androidx.core.content.ContextCompat
import android.net.wifi.p2p.nsd.WifiP2pDnsSdServiceRequest
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.nio.charset.StandardCharsets
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit

data class PeerInfo(
    val userId: String,
    val username: String,
    val publicKey: String,
    val signingPublicKey: String,
    val connectionType: ConnectionType,
    val signal: Int = 0, // Signal strength, if available
    val lastSeen: Long,
    val deviceAddress: String // Bluetooth MAC or Wi-Fi P2P Device Address
)

class DiscoveryManager(
    private val context: Context,
    private val userDao: UserDao,
    private val contactDao: ContactDao,
    private val channelRepository: ChannelRepository,
    val connectionManager: ConnectionManager,
    private val messageRouter: MessageRouter,
    private val dispatcher: CoroutineDispatcher = Dispatchers.IO
) {
    private val scope = CoroutineScope(SupervisorJob() + dispatcher)

    fun destroy() {
        scope.cancel()
    }

    private val bluetoothAdapter: BluetoothAdapter? by lazy {
        context.getSystemService(BluetoothManager::class.java)?.adapter
    }
    private val wifiP2pManager: WifiP2pManager? = context.getSystemService(Context.WIFI_P2P_SERVICE) as WifiP2pManager
    private val wifiP2pChannel: WifiP2pManager.Channel? = wifiP2pManager?.initialize(context, context.mainLooper, null)
    private var bluetoothDiscoveryJob: Job? = null
    private var isWifiDirectDiscoveryRunning = false

    private val dnsSdServiceResponseListener = WifiP2pManager.DnsSdServiceResponseListener {
            instanceName, registrationType, srcDevice ->
        // A service has been discovered.
        if (instanceName.startsWith("nexa_")) { // Our custom service instance name prefix
            Log.d("DiscoveryManager", "Discovered Nexa Wi-Fi Direct service: $instanceName (${srcDevice.deviceAddress})")
            
            // For now, we'll just add the device to our peers list with basic info
            scope.launch(dispatcher) {
                val peerInfo = PeerInfo(
                    userId = srcDevice.deviceAddress, // Using device address as userId for now
                    username = instanceName.replace("nexa_", ""), // Simple username from instance name
                    publicKey = "", // Will be populated later through direct communication
                    signingPublicKey = "", // Will be populated later through direct communication
                    connectionType = ConnectionType.WIFI_DIRECT,
                    signal = 0, // Not available from this callback
                    lastSeen = System.currentTimeMillis(),
                    deviceAddress = srcDevice.deviceAddress
                )
                _nearbyPeers.value = _nearbyPeers.value + (srcDevice.deviceAddress to peerInfo)
                
                // Attempt to connect to the discovered peer
                connectionManager.connectToPeer(srcDevice.deviceAddress, ConnectionType.WIFI_DIRECT)
            }
        }
    }

    private val dnsSdTxtRecordListener = WifiP2pManager.DnsSdTxtRecordListener { fullDomainName, txtRecordMap, srcDevice ->
        Log.d("DiscoveryManager", "DnsSdTxtRecordListener received: ${srcDevice.deviceName}")

        val userId = txtRecordMap["userId"]
        val username = txtRecordMap["username"]
        val publicKey = txtRecordMap["publicKey"]
        val signingPublicKey = txtRecordMap["signingPublicKey"]

        if (userId != null && username != null && publicKey != null && signingPublicKey != null) {
            scope.launch(dispatcher) {
                val peerInfo = PeerInfo(
                    userId = userId,
                    username = username,
                    publicKey = publicKey,
                    signingPublicKey = signingPublicKey,
                    connectionType = ConnectionType.WIFI_DIRECT,
                    deviceAddress = srcDevice.deviceAddress,
                    lastSeen = System.currentTimeMillis()
                )
                _nearbyPeers.value = _nearbyPeers.value + (srcDevice.deviceAddress to peerInfo)
                Log.d("DiscoveryManager", "Discovered Nexa Wi-Fi Direct service from TXT record: $username (${srcDevice.deviceAddress})")

                // Attempt to connect to the discovered peer
                connectionManager.connectToPeer(srcDevice.deviceAddress, ConnectionType.WIFI_DIRECT)
            }
        }
    }

    private val _nearbyPeers = MutableStateFlow<Map<String, PeerInfo>>(ConcurrentHashMap())
    val nearbyPeers: StateFlow<List<PeerInfo>> = _nearbyPeers.map { it.values.toList() }.flowOn(dispatcher).stateIn(scope, SharingStarted.WhileSubscribed(), emptyList())

    private var discoveryJob: Job? = null

    private val intentFilter = IntentFilter().apply {
        addAction(WifiP2pManager.WIFI_P2P_STATE_CHANGED_ACTION)
        addAction(WifiP2pManager.WIFI_P2P_PEERS_CHANGED_ACTION)
        addAction(WifiP2pManager.WIFI_P2P_CONNECTION_CHANGED_ACTION)
        addAction(WifiP2pManager.WIFI_P2P_THIS_DEVICE_CHANGED_ACTION)
        addAction(BluetoothDevice.ACTION_FOUND)
        addAction(BluetoothAdapter.ACTION_DISCOVERY_FINISHED)
        addAction(BluetoothDevice.ACTION_UUID) // For SDP results
    }

    private val wifiP2pReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) {
            when (intent?.action) {
                WifiP2pManager.WIFI_P2P_PEERS_CHANGED_ACTION -> {
                    try {
                        wifiP2pManager?.requestPeers(wifiP2pChannel, peerListListener)
                    } catch (e: SecurityException) {
                        Log.e("DiscoveryManager", "Insufficient permissions to request Wi-Fi Direct peers", e)
                    }
                }
            }
        }
    }

    private val bluetoothReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) {
            when (intent?.action) {
                BluetoothDevice.ACTION_FOUND -> {
                    val device: BluetoothDevice? = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                        intent.getParcelableExtra(BluetoothDevice.EXTRA_DEVICE, BluetoothDevice::class.java)
                    } else {
                        @Suppress("DEPRECATION")
                        intent.getParcelableExtra(BluetoothDevice.EXTRA_DEVICE)
                    }
                    device?.let { btDevice ->
                        try {
                            if (context?.checkSelfPermission(Manifest.permission.BLUETOOTH_CONNECT) == PackageManager.PERMISSION_GRANTED) {
                                Log.d("DiscoveryManager", "Found BT device: ${btDevice.name} (${btDevice.address})")
                                // Fetch services to see if it's a Nexa peer
                                btDevice.fetchUuidsWithSdp()
                            }
                        } catch (e: SecurityException) {
                            Log.e("DiscoveryManager", "Permission error on ACTION_FOUND: ${e.message}")
                        }
                    }
                }
                BluetoothDevice.ACTION_UUID -> {
                    val device: BluetoothDevice? = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                        intent.getParcelableExtra(BluetoothDevice.EXTRA_DEVICE, BluetoothDevice::class.java)
                    } else {
                        @Suppress("DEPRECATION")
                        intent.getParcelableExtra(BluetoothDevice.EXTRA_DEVICE)
                    }
                    val uuids = intent.getParcelableArrayExtra(BluetoothDevice.EXTRA_UUID)
                    device?.let { btDevice ->
                        uuids?.let { parcelableUuids ->
                            for (parcelableUuid in parcelableUuids) {
                                if ((parcelableUuid as android.os.ParcelUuid).uuid == com.example.rednexa.network.ConnectionManager.NEXA_SERVICE_UUID) {
                                    Log.d("DiscoveryManager", "Found Nexa peer with service: ${btDevice.address}. Attempting to connect.")
                                    connectionManager.connectToPeer(btDevice.address, ConnectionType.BLUETOOTH)
                                    break // Found our service, no need to check other UUIDs
                                }
                            }
                        }
                    }
                }
                BluetoothAdapter.ACTION_DISCOVERY_FINISHED -> {
                    Log.d("DiscoveryManager", "Bluetooth discovery cycle finished.")
                }
            }
        }
    }

    init {
        context.registerReceiver(wifiP2pReceiver, intentFilter)
        context.registerReceiver(bluetoothReceiver, intentFilter)
        wifiP2pManager?.setDnsSdResponseListeners(wifiP2pChannel, dnsSdServiceResponseListener, dnsSdTxtRecordListener)
    }

    fun startDiscovery() {
        startContinuousBluetoothDiscovery()
        startWifiDirectDiscovery()
        startPeriodicAnnouncement()
    }

    fun stopDiscovery() {
        stopBluetoothDiscovery()
        stopWifiDirectDiscovery()
        discoveryJob?.cancel()
    }

    private fun startContinuousBluetoothDiscovery() {
        bluetoothDiscoveryJob?.cancel()
        bluetoothDiscoveryJob = scope.launch(dispatcher) {
            val scanDurationMillis = 60_000L
            val startTime = System.currentTimeMillis()
            Log.d("DiscoveryManager", "Starting 1-minute Bluetooth scan session.")

            while (System.currentTimeMillis() - startTime < scanDurationMillis) {
                startBluetoothDiscovery()
                delay(15_000) // Wait for cycle to complete + a buffer
            }
            Log.d("DiscoveryManager", "1-minute Bluetooth scan session finished.")
        }
    }

    private fun startBluetoothDiscovery() {
        bluetoothAdapter?.let {
            adapter ->
            if (!adapter.isEnabled) {
                Log.w("DiscoveryManager", "Bluetooth is not enabled.")
                return
            }
            try {
                if (adapter.isDiscovering) {
                    adapter.cancelDiscovery()
                }
                adapter.startDiscovery()
                Log.d("DiscoveryManager", "Bluetooth discovery cycle started.")
            } catch (e: SecurityException) {
                Log.e("DiscoveryManager", "Insufficient permissions to start Bluetooth discovery", e)
            }
        }
    }

    private fun stopBluetoothDiscovery() {
        bluetoothDiscoveryJob?.cancel()
        try {
            bluetoothAdapter?.cancelDiscovery()
            Log.d("DiscoveryManager", "Bluetooth scanning stopped.")
        } catch (e: SecurityException) {
            Log.e("DiscoveryManager", "Insufficient permissions to stop Bluetooth discovery", e)
        }
    }

    private fun startWifiDirectDiscovery() {
        if (isWifiDirectDiscoveryRunning) {
            Log.d("DiscoveryManager", "Wi-Fi Direct discovery is already running.")
            return
        }

        wifiP2pManager?.let { manager ->
            wifiP2pChannel?.let { channel ->
                if (ContextCompat.checkSelfPermission(context, Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED ||
                    ContextCompat.checkSelfPermission(context, Manifest.permission.ACCESS_COARSE_LOCATION) == PackageManager.PERMISSION_GRANTED) {

                    isWifiDirectDiscoveryRunning = true
                    manager.clearServiceRequests(channel, object : WifiP2pManager.ActionListener {
                        override fun onSuccess() {
                            Log.d("DiscoveryManager", "Cleared Wi-Fi Direct service requests.")
                            val serviceRequest = WifiP2pDnsSdServiceRequest.newInstance()
                            manager.addServiceRequest(channel, serviceRequest, object : WifiP2pManager.ActionListener {
                                override fun onSuccess() {
                                    Log.d("DiscoveryManager", "Added Wi-Fi Direct service request.")
                                    if (ContextCompat.checkSelfPermission(context, Manifest.permission.ACCESS_FINE_LOCATION) != PackageManager.PERMISSION_GRANTED) {
                                        Log.w("DiscoveryManager", "ACCESS_FINE_LOCATION permission not granted, cannot start service discovery.")
                                        isWifiDirectDiscoveryRunning = false
                                        return
                                    }
                                    manager.discoverServices(channel, object : WifiP2pManager.ActionListener {
                                        override fun onSuccess() {
                                            Log.d("DiscoveryManager", "Wi-Fi Direct service discovery initiated.")
                                        }

                                        override fun onFailure(reasonCode: Int) {
                                            Log.e("DiscoveryManager", "Wi-Fi Direct service discovery failed: $reasonCode")
                                            isWifiDirectDiscoveryRunning = false
                                        }
                                    })
                                }

                                override fun onFailure(reasonCode: Int) {
                                    Log.e("DiscoveryManager", "Failed to add Wi-Fi Direct service request: $reasonCode")
                                    isWifiDirectDiscoveryRunning = false
                                }
                            })
                        }

                        override fun onFailure(reasonCode: Int) {
                            Log.e("DiscoveryManager", "Failed to clear Wi-Fi Direct service requests: $reasonCode")
                            isWifiDirectDiscoveryRunning = false
                        }
                    })
                } else {
                    Log.w("DiscoveryManager", "Location permission not granted, cannot start Wi-Fi Direct discovery.")
                }
            }
        }
    }

    private fun stopWifiDirectDiscovery() {
        isWifiDirectDiscoveryRunning = false
        wifiP2pManager?.let { manager ->
            wifiP2pChannel?.let { channel ->
                manager.stopPeerDiscovery(channel, object : WifiP2pManager.ActionListener {
                    override fun onSuccess() {
                        Log.d("DiscoveryManager", "Wi-Fi Direct discovery stopped.")
                    }

                    override fun onFailure(reasonCode: Int) {
                        Log.e("DiscoveryManager", "Wi-Fi Direct stop discovery failed: $reasonCode")
                    }
                })
                manager.clearServiceRequests(channel, object : WifiP2pManager.ActionListener {
                    override fun onSuccess() {
                        Log.d("DiscoveryManager", "Cleared Wi-Fi Direct service requests.")
                    }

                    override fun onFailure(reasonCode: Int) {
                        Log.e("DiscoveryManager", "Failed to clear Wi-Fi Direct service requests: $reasonCode")
                    }
                })
            }
        }
    }

    private val peerListListener = PeerListListener {
        peers ->
        peers.deviceList.forEach { device ->
            Log.d("DiscoveryManager", "Found Wi-Fi Direct device: ${device.deviceName} (${device.deviceAddress})")
        }
    }

    private fun startPeriodicAnnouncement() {
        discoveryJob = scope.launch(dispatcher) {
            while (true) {
                val currentUser = userDao.getUser()
                if (currentUser != null) {
                    val availableChannels = channelRepository.getAllChannels().first().map { it.id }
                    val announcement = NetworkMessage.DiscoveryAnnouncement(
                        userId = currentUser.id,
                        username = currentUser.username,
                        publicKey = currentUser.publicKey,
                        signingPublicKey = currentUser.signingPublicKey,
                        availableChannels = availableChannels
                    )
                    val networkPacket = NetworkPacket(
                        type = NetworkMessage.DiscoveryAnnouncement::class.simpleName!!,
                        payload = Json.encodeToString(announcement),
                        senderId = currentUser.id,
                        timestamp = System.currentTimeMillis()
                    )
                    Log.d("DiscoveryManager", "Broadcasting announcement: ${Json.encodeToString(networkPacket)}")
                    connectionManager.broadcastToAllPeers(Json.encodeToString(networkPacket).toByteArray(StandardCharsets.UTF_8))
                    Log.d("DiscoveryManager", "Sent periodic DiscoveryAnnouncement.")
                }
                delay(TimeUnit.SECONDS.toMillis(13)) // Announce every 13 seconds
            }
        }
    }

    suspend fun handleDiscoveryAnnouncement(announcement: NetworkMessage.DiscoveryAnnouncement, fromPeerId: String, connectionType: ConnectionType) {
            val existingContact = contactDao.getContactById(announcement.userId)
            if (existingContact == null) {
                val newContact = ContactEntity(
                    userId = announcement.userId,
                    username = announcement.username,
                    publicKey = announcement.publicKey,
                    signingPublicKey = announcement.signingPublicKey,
                    lastSeen = System.currentTimeMillis(),
                    isTrusted = false // Newly discovered, not yet trusted via QR
                )
                contactDao.insertContact(newContact)
                Log.d("DiscoveryManager", "Added new contact from discovery: ${announcement.username}")
            } else {
                // Update last seen and potentially other info
                contactDao.updateContact(existingContact.copy(
                    username = announcement.username,
                    publicKey = announcement.publicKey,
                    signingPublicKey = announcement.signingPublicKey,
                    lastSeen = System.currentTimeMillis()
                ))
                Log.d("DiscoveryManager", "Updated existing contact from discovery: ${announcement.username}")
            }
            // Update nearby peers list
            val peerInfo = PeerInfo(
                userId = announcement.userId,
                username = announcement.username,
                publicKey = announcement.publicKey,
                signingPublicKey = announcement.signingPublicKey,
                connectionType = connectionType,
                signal = 0, // Signal strength is not available here
                lastSeen = System.currentTimeMillis(),
                deviceAddress = fromPeerId
            )
            _nearbyPeers.value = _nearbyPeers.value + (fromPeerId to peerInfo)
    }

    fun getNearbyPeersCount(): Int {
        return _nearbyPeers.value.size
    }

    fun getNearbyPeers(): List<PeerInfo> {
        return _nearbyPeers.value.values.toList()
    }

    // --- QR Code Functionality ---

    fun generateConnectionQR(userId: String, username: String, publicKey: String, signingPublicKey: String, size: Int = 512): Bitmap {
        val connectionInfo = Json.encodeToString(
            mapOf(
                "userId" to userId,
                "username" to username,
                "publicKey" to publicKey,
                "signingPublicKey" to signingPublicKey,
                "timestamp" to System.currentTimeMillis().toString()
            )
        )
        return generateQRCodeBitmap(connectionInfo, size)
    }

    private fun generateQRCodeBitmap(content: String, size: Int): Bitmap {
        val writer = QRCodeWriter()
        val bitMatrix = writer.encode(content, BarcodeFormat.QR_CODE, size, size)
        val width = bitMatrix.width
        val height = bitMatrix.height
        val bitmap = Bitmap.createBitmap(width, height, Bitmap.Config.RGB_565)

        for (x in 0 until width) {
            for (y in 0 until height) {
                bitmap.setPixel(x, y, if (bitMatrix[x, y]) android.graphics.Color.BLACK else android.graphics.Color.WHITE)
            }
        }
        return bitmap
    }

    suspend fun processQRCode(qrContent: String): ContactEntity? {
        return try {
            val connectionData = Json.decodeFromString<Map<String, String>>(qrContent)

            val userId = connectionData["userId"] ?: return null
            val username = connectionData["username"] ?: return null
            val publicKey = connectionData["publicKey"] ?: return null
            val signingPublicKey = connectionData["signingPublicKey"] ?: return null

            val contact = ContactEntity(
                userId = userId,
                username = username,
                publicKey = publicKey,
                signingPublicKey = signingPublicKey,
                lastSeen = System.currentTimeMillis(),
                isTrusted = true // QR codes create trusted connections
            )
            contactDao.insertContact(contact)
            contact
        } catch (e: Exception) {
            Log.e("DiscoveryManager", "Error processing QR code: ${e.message}", e)
            null
        }
    }
}