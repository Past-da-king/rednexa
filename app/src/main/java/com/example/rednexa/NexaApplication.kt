package com.example.rednexa

import android.app.Application
import android.util.Log
import com.example.rednexa.channel.ChannelManager
import com.example.rednexa.crypto.CryptoManager
import com.example.rednexa.data.ChannelRepository
import com.example.rednexa.data.CommentRepository
import com.example.rednexa.data.ContactRepository
import com.example.rednexa.data.MessageRepository
import com.example.rednexa.data.UserRepository
import com.example.rednexa.discovery.DiscoveryManager
import com.example.rednexa.messaging.MessageRouter
import com.example.rednexa.network.ConnectionManager
import com.example.rednexa.network.ConnectionManagerApi
import com.example.rednexa.network.ConnectionManagerMessageSender
import com.example.rednexa.network.DataReceiver
import com.example.rednexa.network.NetworkMessage
import com.example.rednexa.network.NetworkPacket
import com.example.rednexa.storage.NexaDatabase
import com.example.rednexa.utils.MemoryManager
import com.google.android.gms.nearby.connection.DiscoveredEndpointInfo
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.serialization.json.Json
import java.nio.charset.StandardCharsets

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow

class NexaApplication : Application(), DataReceiver {

    private val applicationScope = CoroutineScope(Dispatchers.IO + SupervisorJob())

    // Lazy initialization for all managers
    val database: NexaDatabase by lazy { NexaDatabase.getDatabase(this) }
    val cryptoManager: CryptoManager by lazy { CryptoManager(this) }
    val userRepository: UserRepository by lazy { UserRepository(database.userDao()) }
    val messageRepository: MessageRepository by lazy { MessageRepository(database.messageDao()) }
    val contactRepository: ContactRepository by lazy { ContactRepository(database.contactDao()) }
    val channelRepository: ChannelRepository by lazy { ChannelRepository(database.channelDao()) }
    val postRepository: com.example.rednexa.data.PostRepository by lazy { com.example.rednexa.data.PostRepository(database.postDao()) }
    val commentRepository: CommentRepository by lazy { CommentRepository(database.commentDao()) }
    val memoryManager: MemoryManager by lazy { MemoryManager(this, messageRepository, applicationScope) }

    val connectionManager: ConnectionManagerApi by lazy { ConnectionManager(this, this) }
    private val connectionManagerMessageSender: ConnectionManagerMessageSender by lazy { ConnectionManagerMessageSender(connectionManager) }

    // Declare as lateinit vars to allow for later initialization/injection
    lateinit var discoveryManager: DiscoveryManager
        private set
    lateinit var messageRouter: MessageRouter
        private set
    lateinit var channelManager: ChannelManager
        private set

    private val _isManagersInitialized = MutableStateFlow(false)
    val isManagersInitialized: StateFlow<Boolean> = _isManagersInitialized

    override fun onCreate() {
        super.onCreate()
        instance = this
        if (!isRunningTest()) {
            Log.d("NexaApplication", "Application onCreate - Initializing managers")

            // Initialize managers in an order that avoids circular constructor dependencies
            // and then inject dependencies using init methods.

            // 1. Initialize ChannelManager (least dependencies initially)
            channelManager = ChannelManager(
                context = this,
                userDao = database.userDao(),
                channelDao = database.channelDao(),
                contactDao = database.contactDao(),
                connectionManager = connectionManager,
                cryptoManager = cryptoManager,
                scope = applicationScope
            )

            // 2. Initialize MessageRouter (needs channelManager, postRepository)
            messageRouter = MessageRouter(
                userDao = database.userDao(),
                messageDao = database.messageDao(),
                contactDao = database.contactDao(),
                cryptoManager = cryptoManager,
                messageSender = connectionManagerMessageSender,
                memoryManager = memoryManager,
                scope = applicationScope,
                postRepository = postRepository,
                commentRepository = commentRepository
            )
            messageRouter.initChannelManager(channelManager)

            // 3. Initialize DiscoveryManager (needs messageRouter)
            discoveryManager = DiscoveryManager(
                context = this,
                userDao = database.userDao(),
                contactDao = database.contactDao(),
                channelRepository = channelRepository,
                connectionManager = connectionManager,
                memoryManager = memoryManager,
                dispatcher = Dispatchers.IO
            )
            discoveryManager.initMessageRouter(messageRouter)

            // ChannelManager also needs DiscoveryManager
            channelManager.initDiscoveryManager(discoveryManager)

            // MessageRouter also needs DiscoveryManager
            messageRouter.initDiscoveryManager(discoveryManager)

            _isManagersInitialized.value = true
        }
    }

    private fun isRunningTest(): Boolean {
        return try {
            Class.forName("androidx.test.espresso.Espresso")
            true
        } catch (e: ClassNotFoundException) {
            false
        }
    }

    override fun onDataReceived(data: ByteArray, fromEndpointId: String) {
        applicationScope.launch {
            try {
                val packetJson = String(data, StandardCharsets.UTF_8)
                val networkPacket = Json.decodeFromString<NetworkPacket>(packetJson)
                Log.d(TAG, "Received packet from $fromEndpointId of type ${networkPacket.type}")

                when (networkPacket.type) {
                    NetworkMessage.DiscoveryAnnouncement::class.simpleName -> {
                        val announcement = Json.decodeFromString<NetworkMessage.DiscoveryAnnouncement>(networkPacket.payload)
                        discoveryManager.handleDiscoveryAnnouncement(announcement, fromEndpointId)
                    }
                    NetworkMessage.ChannelAnnouncement::class.simpleName -> {
                        val announcement = Json.decodeFromString<NetworkMessage.ChannelAnnouncement>(networkPacket.payload)
                        channelManager.handleChannelAnnouncement(announcement, fromEndpointId)
                    }
                    NetworkMessage.JoinRequest::class.simpleName -> {
                        val request = Json.decodeFromString<NetworkMessage.JoinRequest>(networkPacket.payload)
                        channelManager.handleJoinRequest(request, fromEndpointId)
                    }
                    NetworkMessage.JoinResponse::class.simpleName -> {
                        val response = Json.decodeFromString<NetworkMessage.JoinResponse>(networkPacket.payload)
                        channelManager.handleJoinResponse(response)
                    }
                    else -> {
                        messageRouter.receiveMessage(networkPacket, fromEndpointId)
                    }
                }
            } catch (e: Exception) {
                Log.e(TAG, "Error processing received data: ${e.message}", e)
            }
        }
    }

    override fun onEndpointFound(endpointId: String, info: DiscoveredEndpointInfo) {
        discoveryManager.onEndpointFound(endpointId, info)
    }

    override fun onEndpointLost(endpointId: String) {
        discoveryManager.onEndpointLost(endpointId)
    }

    override fun onConnectionEstablished(endpointId: String, userId: String) {
        // Delegate to DiscoveryManager to handle the established connection, e.g., initiate feed sync
        discoveryManager.onConnectionEstablished(endpointId, userId)
    }

    companion object {
        private const val TAG = "NexaApplication"
        lateinit var instance: NexaApplication
            private set
    }
}
