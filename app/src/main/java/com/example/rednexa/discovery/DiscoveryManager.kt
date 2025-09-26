package com.example.rednexa.discovery

import android.content.Context
import android.graphics.Bitmap
import android.util.Log
import com.example.rednexa.data.ChannelRepository
import com.example.rednexa.messaging.MessageRouter
import com.example.rednexa.network.ConnectionManager
import com.example.rednexa.network.NetworkMessage
import com.example.rednexa.network.NetworkPacket
import com.example.rednexa.storage.ContactDao
import com.example.rednexa.storage.ContactEntity
import com.example.rednexa.storage.UserDao
import com.example.rednexa.utils.MemoryManager
import com.google.android.gms.nearby.connection.DiscoveredEndpointInfo
import com.google.zxing.BarcodeFormat
import com.google.zxing.qrcode.QRCodeWriter
import java.io.File
import com.example.rednexa.crypto.CryptoUtils
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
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
    val endpointId: String,
    val userId: String,
    val username: String,
    val publicKey: String,
    val signingPublicKey: String,
    val lastSeen: Long,
    val profilePicture: String? = null
)

class DiscoveryManager(
    private val context: Context,
    private val userDao: UserDao,
    private val contactDao: ContactDao,
    private val channelRepository: ChannelRepository,
    val connectionManager: ConnectionManager,
    private val memoryManager: MemoryManager,
    private val dispatcher: CoroutineDispatcher = Dispatchers.IO
) {
    private val scope = CoroutineScope(SupervisorJob() + dispatcher)
    private var discoveryJob: Job? = null

    private val _nearbyPeers = MutableStateFlow<Map<String, PeerInfo>>(ConcurrentHashMap())
    val nearbyPeers: StateFlow<List<PeerInfo>> = _nearbyPeers.map { it.values.toList() }.stateIn(scope, SharingStarted.WhileSubscribed(5000), emptyList())

    fun startDiscovery() {
        scope.launch {
            val user = userDao.getUser() ?: return@launch
            connectionManager.startAdvertising(user.username)
            connectionManager.startDiscovery()
            startPeriodicAnnouncement(TimeUnit.SECONDS.toMillis(5)) // Default fast announcement
        }
    }

    fun stopDiscovery() {
        connectionManager.stopAdvertising()
        connectionManager.stopDiscovery()
        stopPeriodicAnnouncement()
    }

    fun onEndpointFound(endpointId: String, info: DiscoveredEndpointInfo) {
        Log.d("DiscoveryManager", "Discovered endpoint: $endpointId (${info.endpointName})")
        // We can request a connection immediately or wait for user action.
        // For a seamless experience, we can try to connect automatically.
        scope.launch {
            val user = userDao.getUser() ?: return@launch
            connectionManager.connectToPeer(endpointId, user.username)
        }
    }

    fun onEndpointLost(endpointId: String) {
        Log.d("DiscoveryManager", "Endpoint lost: $endpointId")
        _nearbyPeers.value = _nearbyPeers.value - endpointId
    }

    fun startPeriodicAnnouncement(delayMillis: Long) {
        discoveryJob?.cancel()
        discoveryJob = scope.launch {
            while (true) {
                val currentUser = userDao.getUser()
                if (currentUser != null) {
                    val availableChannels = channelRepository.getAllChannels().first().map { it.id }
                    val profilePictureData: String? = currentUser.profilePicture?.let { path ->
                        Log.d("DiscoveryManager", "Preparing profile picture for announcement from path: $path")
                        val file = File(path)
                        if (file.exists()) {
                            val data = file.readBytes()
                            val base64Data = CryptoUtils.encodeBase64(data)
                            Log.d("DiscoveryManager", "Profile picture data size (bytes): ${data.size}, Base64 size: ${base64Data.length}")
                            base64Data
                        } else {
                            Log.w("DiscoveryManager", "Profile picture file not found at path: $path")
                            null
                        }
                    }
                    val announcement = NetworkMessage.DiscoveryAnnouncement(
                        userId = currentUser.id,
                        username = currentUser.username,
                        publicKey = currentUser.publicKey,
                        signingPublicKey = currentUser.signingPublicKey,
                        availableChannels = availableChannels,
                        profilePictureData = profilePictureData
                    )
                    val networkPacket = NetworkPacket(
                        type = NetworkMessage.DiscoveryAnnouncement::class.simpleName!!,
                        payload = Json.encodeToString(announcement),
                        senderId = currentUser.id,
                        timestamp = System.currentTimeMillis()
                    )
                    connectionManager.broadcastToAllPeers(Json.encodeToString(networkPacket).toByteArray(StandardCharsets.UTF_8))
                    Log.d("DiscoveryManager", "Sent periodic DiscoveryAnnouncement. Profile picture data included: ${profilePictureData != null}")
                }
                delay(delayMillis)
            }
        }
    }

    fun stopPeriodicAnnouncement() {
        discoveryJob?.cancel()
        discoveryJob = null
    }

    suspend fun handleDiscoveryAnnouncement(announcement: NetworkMessage.DiscoveryAnnouncement, fromEndpointId: String) {
        val currentUser = userDao.getUser()
        if (currentUser?.id == announcement.userId) {
            return // Don't process our own announcements
        }

        val existingContact = contactDao.getContactById(announcement.userId)

        var savedProfilePicturePath: String? = null
        announcement.profilePictureData?.let { base64Data ->
            Log.d("DiscoveryManager", "Received DiscoveryAnnouncement from ${announcement.username} with profile picture data.")
            try {
                val imageBytes = CryptoUtils.decodeBase64(base64Data)
                val fileName = "profile_${announcement.userId}.png" // Or derive from original filename if available
                savedProfilePicturePath = memoryManager.saveMediaFile(fileName, imageBytes)
                Log.d("DiscoveryManager", "Decoded and saved profile picture for ${announcement.username} to $savedProfilePicturePath")
            } catch (e: Exception) {
                Log.e("DiscoveryManager", "Error decoding or saving profile picture for ${announcement.username}: ${e.message}", e)
            }
        }

        if (existingContact == null) {
            val newContact = ContactEntity(
                userId = announcement.userId,
                username = announcement.username,
                publicKey = announcement.publicKey,
                signingPublicKey = announcement.signingPublicKey,
                lastSeen = System.currentTimeMillis(),
                isTrusted = false,
                profilePicture = savedProfilePicturePath
            )
            contactDao.insertContact(newContact)
            Log.d("DiscoveryManager", "Added new contact from discovery: ${announcement.username}")
        } else {
            contactDao.updateContact(existingContact.copy(
                username = announcement.username,
                publicKey = announcement.publicKey,
                signingPublicKey = announcement.signingPublicKey,
                lastSeen = System.currentTimeMillis(),
                profilePicture = savedProfilePicturePath ?: existingContact.profilePicture // Only update if new data is available
            ))
            Log.d("DiscoveryManager", "Updated existing contact from discovery: ${announcement.username}")
        }

        val peerInfo = PeerInfo(
            endpointId = fromEndpointId,
            userId = announcement.userId,
            username = announcement.username,
            publicKey = announcement.publicKey,
            signingPublicKey = announcement.signingPublicKey,
            lastSeen = System.currentTimeMillis(),
            profilePicture = savedProfilePicturePath ?: existingContact?.profilePicture // Use saved path or existing
        )
        _nearbyPeers.value = _nearbyPeers.value + (fromEndpointId to peerInfo)
    }

    fun getEndpointIdForUser(userId: String): String? {
        return _nearbyPeers.value.values.find { it.userId == userId }?.endpointId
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
            Log.d("DiscoveryManager", "Processed QR code and added trusted contact: $username")
            // After processing QR, we don't have an endpoint ID, so we can't connect directly.
            // The user will appear in the nearby list when discovered via the network.
            contact
        } catch (e: Exception) {
            Log.e("DiscoveryManager", "Error processing QR code: ${e.message}", e)
            null
        }
    }

    fun destroy() {
        scope.cancel()
        stopDiscovery()
    }
}
