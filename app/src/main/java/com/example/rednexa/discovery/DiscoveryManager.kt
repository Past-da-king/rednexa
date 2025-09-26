package com.example.rednexa.discovery

import android.content.Context
import android.graphics.Bitmap
import android.util.Log
import com.example.rednexa.data.ChannelRepository
import com.example.rednexa.messaging.MessageRouter
import com.example.rednexa.network.ConnectionManager
import com.example.rednexa.network.NetworkMessage
import com.example.rednexa.network.NetworkPacket
import com.example.rednexa.network.DataReceiver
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
    val connectionManager: com.example.rednexa.network.ConnectionManagerApi,
    private val memoryManager: MemoryManager,
    private val dispatcher: CoroutineDispatcher = Dispatchers.IO
) : DataReceiver, DiscoveryManagerApi {
    private val discoveryScope = CoroutineScope(SupervisorJob() + dispatcher)
    private var periodicAnnouncementJob: Job? = null

    lateinit var messageRouter: MessageRouter
        private set

    fun initMessageRouter(router: MessageRouter) {
        messageRouter = router
    }

    private val _nearbyPeers = MutableStateFlow<Map<String, PeerInfo>>(ConcurrentHashMap())
    override val nearbyPeers: StateFlow<List<PeerInfo>> = _nearbyPeers.map { it.values.toList() }.stateIn(discoveryScope, SharingStarted.WhileSubscribed(5000), emptyList())

    init {
        connectionManager.dataReceiver = this
        Log.d(TAG, "DiscoveryManager initialized.")
    }

    fun startDiscovery() {
        Log.i(TAG, "Starting discovery process...")
        discoveryScope.launch {
            val user = userDao.getUser()
            if (user == null) {
                Log.e(TAG, "Cannot start discovery, no local user found.")
                return@launch
            }
            connectionManager.startAdvertising(user.username)
            connectionManager.startDiscovery()
            startPeriodicAnnouncement(TimeUnit.SECONDS.toMillis(15))
        }
    }

    fun stopDiscovery() {
        Log.i(TAG, "Stopping discovery process...")
        connectionManager.stopAdvertising()
        connectionManager.stopDiscovery()
        stopPeriodicAnnouncement()
    }

    override fun onEndpointFound(endpointId: String, info: DiscoveredEndpointInfo) {
        Log.d(TAG, "onEndpointFound: id=$endpointId, name=${info.endpointName}")
        discoveryScope.launch {
            val user = userDao.getUser()
            if (user == null) {
                Log.e(TAG, "Cannot connect to peer, no local user found.")
                return@launch
            }
            connectionManager.connectToPeer(endpointId, user.username)
        }
    }

    override fun onEndpointLost(endpointId: String) {
        Log.i(TAG, "onEndpointLost: id=$endpointId. Removing from nearby peers.")
        _nearbyPeers.value = _nearbyPeers.value - endpointId
    }

    override fun onDataReceived(data: ByteArray, fromEndpointId: String) {
        Log.d(TAG, "onDataReceived: ${data.size} bytes from $fromEndpointId. Passing to MessageRouter.")
        discoveryScope.launch {
            try {
                val networkPacket = Json.decodeFromString<NetworkPacket>(String(data, StandardCharsets.UTF_8))
                messageRouter.receiveMessage(networkPacket, fromEndpointId)
            } catch (e: Exception) {
                Log.e(TAG, "onDataReceived: Error decoding or routing received data", e)
            }
        }
    }

    override fun onConnectionEstablished(endpointId: String, userId: String) {
        Log.i(TAG, "onConnectionEstablished: endpoint=$endpointId, userId=$userId. Initiating feed sync.")
        discoveryScope.launch {
            initiateFeedSync(endpointId)
        }
    }

    private suspend fun initiateFeedSync(endpointId: String) {
        Log.d(TAG, "initiateFeedSync: Preparing to send known posts to endpoint $endpointId")
        val localPosts = messageRouter.postRepository.getAllPostsSortedByTimestampDesc().first()
        val knownPosts = localPosts.associate { it.postId to it.timestamp }
        val feedSyncRequest = NetworkMessage.FeedSyncRequest(knownPosts = knownPosts)
        val currentUser = userDao.getUser()
        if (currentUser == null) {
            Log.e(TAG, "initiateFeedSync: Cannot send sync request, no local user.")
            return
        }
        val networkPacket = NetworkPacket(
            type = NetworkMessage.FeedSyncRequest::class.simpleName!!,
            payload = Json.encodeToString(feedSyncRequest),
            senderId = currentUser.id,
            timestamp = System.currentTimeMillis()
        )
        connectionManager.sendToPeer(endpointId, Json.encodeToString(networkPacket).toByteArray(StandardCharsets.UTF_8))
        Log.i(TAG, "Sent FeedSyncRequest to $endpointId with ${knownPosts.size} known posts.")
    }

    fun startPeriodicAnnouncement(delayMillis: Long) {
        Log.i(TAG, "Starting periodic announcements every $delayMillis ms.")
        periodicAnnouncementJob?.cancel()
        periodicAnnouncementJob = discoveryScope.launch {
            while (true) {
                val currentUser = userDao.getUser()
                if (currentUser != null) {
                    val availableChannels = channelRepository.getAllChannels().first().filter { it.isPublic }.map { it.id }
                    val profilePictureData: String? = currentUser.profilePicture?.let {
                        val file = File(it)
                        if (file.exists()) CryptoUtils.encodeBase64(file.readBytes()) else null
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
                    Log.d(TAG, "Broadcasted periodic DiscoveryAnnouncement.")
                } else {
                    Log.w(TAG, "Skipping periodic announcement, no current user found.")
                }
                delay(delayMillis)
            }
        }
    }

    fun stopPeriodicAnnouncement() {
        Log.i(TAG, "Stopping periodic announcements.")
        periodicAnnouncementJob?.cancel()
        periodicAnnouncementJob = null
    }

    suspend fun handleDiscoveryAnnouncement(announcement: NetworkMessage.DiscoveryAnnouncement, fromEndpointId: String) {
        Log.d(TAG, "handleDiscoveryAnnouncement from ${announcement.username} (id: ${announcement.userId}) on endpoint $fromEndpointId")
        val currentUser = userDao.getUser()
        if (currentUser?.id == announcement.userId) {
            Log.d(TAG, "Ignoring our own discovery announcement.")
            return
        }

        val existingContact = contactDao.getContactById(announcement.userId)
        var savedProfilePicturePath: String? = null
        announcement.profilePictureData?.let {
            try {
                val imageBytes = CryptoUtils.decodeBase64(it)
                val fileName = "profile_${announcement.userId}.png"
                savedProfilePicturePath = memoryManager.saveMediaFile(fileName, imageBytes)
                Log.d(TAG, "Decoded and saved profile picture for ${announcement.username} to $savedProfilePicturePath")
            } catch (e: Exception) {
                Log.e(TAG, "Error decoding or saving profile picture for ${announcement.username}", e)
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
            Log.i(TAG, "Added new contact from discovery: ${announcement.username} (id: ${announcement.userId})")
        } else {
            contactDao.updateContact(existingContact.copy(
                username = announcement.username,
                publicKey = announcement.publicKey,
                signingPublicKey = announcement.signingPublicKey,
                lastSeen = System.currentTimeMillis(),
                profilePicture = savedProfilePicturePath ?: existingContact.profilePicture
            ))
            Log.d(TAG, "Updated existing contact from discovery: ${announcement.username}")
        }

        val peerInfo = PeerInfo(
            endpointId = fromEndpointId,
            userId = announcement.userId,
            username = announcement.username,
            publicKey = announcement.publicKey,
            signingPublicKey = announcement.signingPublicKey,
            lastSeen = System.currentTimeMillis(),
            profilePicture = savedProfilePicturePath ?: existingContact?.profilePicture
        )
        _nearbyPeers.value = _nearbyPeers.value + (fromEndpointId to peerInfo)
        Log.d(TAG, "Updated nearbyPeers map with info for ${peerInfo.username}")
    }

    fun getEndpointIdForUser(userId: String): String? {
        val endpointId = _nearbyPeers.value.values.find { it.userId == userId }?.endpointId
        Log.d(TAG, "getEndpointIdForUser: Mapped userId '$userId' to endpointId '$endpointId'")
        return endpointId
    }

    fun generateConnectionQR(userId: String, username: String, publicKey: String, signingPublicKey: String, size: Int = 512): Bitmap {
        Log.d(TAG, "Generating QR code for user $username (id: $userId)")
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
        Log.d(TAG, "Processing QR code content: $qrContent")
        return try {
            val connectionData = Json.decodeFromString<Map<String, String>>(qrContent)

            val userId = connectionData["userId"] ?: throw IllegalArgumentException("QR code missing userId")
            val username = connectionData["username"] ?: throw IllegalArgumentException("QR code missing username")
            val publicKey = connectionData["publicKey"] ?: throw IllegalArgumentException("QR code missing publicKey")
            val signingPublicKey = connectionData["signingPublicKey"] ?: throw IllegalArgumentException("QR code missing signingPublicKey")

            val contact = ContactEntity(
                userId = userId,
                username = username,
                publicKey = publicKey,
                signingPublicKey = signingPublicKey,
                lastSeen = System.currentTimeMillis(),
                isTrusted = true
            )
            contactDao.insertContact(contact)
            Log.i(TAG, "Processed QR code and added trusted contact: $username (id: $userId)")
            contact
        } catch (e: Exception) {
            Log.e(TAG, "Error processing QR code: ${e.message}", e)
            null
        }
    }

    fun destroy() {
        Log.i(TAG, "Destroying DiscoveryManager and stopping discovery.")
        discoveryScope.cancel()
        stopDiscovery()
    }

    companion object {
        private const val TAG = "DiscoveryManager"
    }
}