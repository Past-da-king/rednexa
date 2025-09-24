package com.example.rednexa

import android.app.Application
import android.util.Log
import com.example.rednexa.background.ServiceManager
import com.example.rednexa.crypto.CryptoManager
import com.example.rednexa.data.ChannelRepository
import com.example.rednexa.data.ContactRepository
import com.example.rednexa.data.MessageRepository
import com.example.rednexa.data.UserRepository
import com.example.rednexa.messaging.MessageRouter
import com.example.rednexa.network.ConnectionManager
import com.example.rednexa.network.ConnectionType
import com.example.rednexa.network.DataReceiver
import com.example.rednexa.network.NetworkMessage
import com.example.rednexa.network.NetworkPacket
import com.example.rednexa.storage.NexaDatabase
import com.example.rednexa.utils.MemoryManager
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.serialization.json.Json
import java.nio.charset.StandardCharsets

import com.example.rednexa.discovery.DiscoveryManager
import com.example.rednexa.network.ConnectionManagerMessageSender
import com.example.rednexa.channel.ChannelManager

class NexaApplication : Application(), DataReceiver {

    private val applicationScope = CoroutineScope(Dispatchers.IO + SupervisorJob())

    private lateinit var database: NexaDatabase
    private lateinit var cryptoManager: CryptoManager
    private lateinit var userRepository: UserRepository
    private lateinit var messageRepository: MessageRepository
    private lateinit var contactRepository: ContactRepository
    private lateinit var channelRepository: ChannelRepository

    private lateinit var connectionManager: ConnectionManager
    private lateinit var messageRouter: MessageRouter
    private lateinit var memoryManager: MemoryManager
    private lateinit var discoveryManager: DiscoveryManager
    private lateinit var channelManager: ChannelManager

    override fun onCreate() {
        super.onCreate()
        if (isRunningTest()) {
            Log.d("NexaApplication", "Running in test mode. Skipping singleton initialization.")
            instance = this // Still set instance for context access
            return
        }
        Log.d("NexaApplication", "Application onCreate")

        database = NexaDatabase.getDatabase(this)
        cryptoManager = CryptoManager(this)
        userRepository = UserRepository(database.userDao())
        messageRepository = MessageRepository(database.messageDao())
        contactRepository = ContactRepository(database.contactDao())
        channelRepository = ChannelRepository(database.channelDao())
        memoryManager = MemoryManager(this, messageRepository, applicationScope)

        connectionManager = ConnectionManager(this, this)
        val connectionManagerMessageSender = ConnectionManagerMessageSender(connectionManager)

        channelManager = ChannelManager(
            context = this,
            userDao = database.userDao(),
            channelDao = database.channelDao(),
            contactDao = database.contactDao(),
            connectionManager = connectionManager,
            cryptoManager = cryptoManager,
            scope = applicationScope
        )

        messageRouter = MessageRouter(
            userDao = database.userDao(),
            messageDao = database.messageDao(),
            contactDao = database.contactDao(),
            cryptoManager = cryptoManager,
            messageSender = connectionManagerMessageSender,
            memoryManager = memoryManager,
            scope = applicationScope,
            channelManager = channelManager
        )

        // Now that messageRouter is initialized, set it in channelManager
        channelManager.initMessageRouter(messageRouter)

        discoveryManager = DiscoveryManager(
            context = this,
            userDao = database.userDao(),
            contactDao = database.contactDao(),
            channelRepository = channelRepository,
            connectionManager = connectionManager,
            messageRouter = messageRouter,
            dispatcher = Dispatchers.IO
        )

        instance = this
    }

    private fun isRunningTest(): Boolean {
        return try {
            Class.forName("androidx.test.espresso.Espresso")
            true
        } catch (e: ClassNotFoundException) {
            false
        }
    }

    override fun onDataReceived(data: ByteArray, fromPeerId: String, connectionType: ConnectionType) {
        applicationScope.launch {
            try {
                val packetJson = String(data, StandardCharsets.UTF_8)
                val networkPacket = Json.decodeFromString<NetworkPacket>(packetJson)
                Log.d("NexaApplication", "Received packet from $fromPeerId of type ${networkPacket.type}")

                if (networkPacket.type == NetworkMessage.DiscoveryAnnouncement::class.simpleName) {
                    val announcement = Json.decodeFromString<NetworkMessage.DiscoveryAnnouncement>(networkPacket.payload)
                    discoveryManager.handleDiscoveryAnnouncement(announcement, fromPeerId, connectionType)
                } else if (networkPacket.type == NetworkMessage.ChannelAnnouncement::class.simpleName) {
                    val announcement = Json.decodeFromString<NetworkMessage.ChannelAnnouncement>(networkPacket.payload)
                    channelManager.handleChannelAnnouncement(announcement, fromPeerId)
                } else if (networkPacket.type == NetworkMessage.JoinRequest::class.simpleName) {
                    val request = Json.decodeFromString<NetworkMessage.JoinRequest>(networkPacket.payload)
                    channelManager.handleJoinRequest(request)
                } else if (networkPacket.type == NetworkMessage.JoinResponse::class.simpleName) {
                    val response = Json.decodeFromString<NetworkMessage.JoinResponse>(networkPacket.payload)
                    channelManager.handleJoinResponse(response)
                } else {
                    messageRouter.receiveMessage(networkPacket, fromPeerId)
                }
            } catch (e: Exception) {
                Log.e("NexaApplication", "Error processing received data: ${e.message}", e)
            }
        }
    }

    companion object {
        lateinit var instance: NexaApplication
            private set

        fun getConnectionManager(): ConnectionManager {
            return instance.connectionManager
        }

        fun getMessageRouter(): MessageRouter {
            return instance.messageRouter
        }

        fun getMessageRepository(): MessageRepository {
            return instance.messageRepository
        }

        fun getUserRepository(): UserRepository {
            return instance.userRepository
        }

        fun getContactRepository(): ContactRepository {
            return instance.contactRepository
        }

        fun getChannelRepository(): ChannelRepository {
            return instance.channelRepository
        }

        fun getCryptoManager(): CryptoManager {
            return instance.cryptoManager
        }

        fun getMemoryManager(): MemoryManager {
            return instance.memoryManager
        }

        fun getDiscoveryManager(): DiscoveryManager {
            return instance.discoveryManager
        }

        fun getChannelManager(): ChannelManager {
            return instance.channelManager
        }
    }

    init {
        instance = this
    }
}