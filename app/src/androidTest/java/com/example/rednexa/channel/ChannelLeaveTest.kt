package com.example.rednexa.channel

import android.content.Context
import androidx.room.Room
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.example.rednexa.crypto.CryptoManager
import com.example.rednexa.data.ChannelRepository
import com.example.rednexa.data.ContactRepository
import com.example.rednexa.data.MessageRepository
import com.example.rednexa.data.UserRepository
import com.example.rednexa.data.toUser
import com.example.rednexa.discovery.DiscoveryManager
import com.example.rednexa.discovery.DiscoveryManagerApi
import com.example.rednexa.messaging.MessageRouter
import com.example.rednexa.messaging.MessageSender
import com.example.rednexa.network.ConnectionManagerApi
import com.example.rednexa.network.DataReceiver
import com.example.rednexa.network.NetworkMessage
import com.example.rednexa.network.NetworkPacket
import com.example.rednexa.storage.ChannelEntity
import com.example.rednexa.storage.ContactEntity
import com.example.rednexa.storage.NexaDatabase
import com.example.rednexa.storage.UserEntity
import com.example.rednexa.utils.MemoryManager
import com.example.rednexa.viewmodel.ChannelDetailsViewModel
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import org.junit.After
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.mockito.kotlin.any
import org.mockito.kotlin.argumentCaptor
import org.mockito.kotlin.mock
import org.mockito.kotlin.verify
import org.mockito.kotlin.whenever
import java.nio.charset.StandardCharsets
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap

@RunWith(AndroidJUnit4::class)
class ChannelLeaveTest {

    private lateinit var context: Context
    private val testDispatcher = StandardTestDispatcher()
    private val testScope = TestScope(testDispatcher)
    private lateinit var db: NexaDatabase
    private lateinit var channelManager: ChannelManager
    private lateinit var userRepository: UserRepository
    private lateinit var channelRepository: ChannelRepository
    private lateinit var contactRepository: ContactRepository
    private lateinit var messageRouter: MessageRouter
    private lateinit var cryptoManager: CryptoManager
    private lateinit var mockConnectionManager: ConnectionManagerApi // Changed to interface
    private lateinit var mockDiscoveryManager: MockDiscoveryManager
    private lateinit var memoryManager: MemoryManager

    private lateinit var testUser: UserEntity
    private lateinit var testContact: ContactEntity
    private lateinit var testChannel: ChannelEntity

    class MockDataReceiver : DataReceiver {
        override fun onDataReceived(data: ByteArray, fromEndpointId: String) {}
        override fun onEndpointFound(endpointId: String, info: com.google.android.gms.nearby.connection.DiscoveredEndpointInfo) {}
        override fun onEndpointLost(endpointId: String) {}
        override fun onConnectionEstablished(endpointId: String, userId: String) {}
    }

    class MockDiscoveryManager : DiscoveryManagerApi {
        private val _nearbyPeers = MutableStateFlow<Map<String, com.example.rednexa.discovery.PeerInfo>>(ConcurrentHashMap())
        override val nearbyPeers: StateFlow<List<com.example.rednexa.discovery.PeerInfo>> = _nearbyPeers.map { it.values.toList() }
            .stateIn(CoroutineScope(Dispatchers.Unconfined), kotlinx.coroutines.flow.SharingStarted.Eagerly, emptyList())

        fun setEndpointForUser(userId: String, endpointId: String) {
            val peerInfo = com.example.rednexa.discovery.PeerInfo(endpointId, userId, "", "", "", System.currentTimeMillis())
            _nearbyPeers.value = _nearbyPeers.value + (endpointId to peerInfo)
        }

        override fun getEndpointIdForUser(userId: String): String? {
            return _nearbyPeers.value.values.find { it.userId == userId }?.endpointId
        }
    }

    @Before
    fun setup() = runTest {
        context = InstrumentationRegistry.getInstrumentation().targetContext
        db = Room.inMemoryDatabaseBuilder(context, NexaDatabase::class.java)
            .allowMainThreadQueries()
            .build()

        userRepository = UserRepository(db.userDao())
        channelRepository = ChannelRepository(db.channelDao())
        contactRepository = ContactRepository(db.contactDao())
        cryptoManager = CryptoManager(context, "channel_leave_test_prefs")
        mockConnectionManager = mock(ConnectionManagerApi::class.java) // Mock the interface
        memoryManager = MemoryManager(context, MessageRepository(db.messageDao()), testScope)

        val messageSender = object : MessageSender {
            override fun sendPacket(data: ByteArray, peerId: String) {
                mockConnectionManager.sendToPeer(peerId, data)
            }
            override fun getAvailablePeerIds(): List<String> = mockConnectionManager.getActiveConnections().values.toList()
        }

        messageRouter = MessageRouter(
            userDao = db.userDao(),
            messageDao = db.messageDao(),
            contactDao = db.contactDao(),
            cryptoManager = cryptoManager,
            messageSender = messageSender,
            memoryManager = memoryManager,
            scope = testScope,
            postRepository = com.example.rednexa.data.PostRepository(db.postDao()),
            commentRepository = com.example.rednexa.data.CommentRepository(db.commentDao())
        )

        channelManager = ChannelManager(
            context = context,
            userDao = db.userDao(),
            channelDao = db.channelDao(),
            contactDao = db.contactDao(),
            connectionManager = mockConnectionManager,
            cryptoManager = cryptoManager,
            scope = testScope
        )

        mockDiscoveryManager = MockDiscoveryManager()

        // Initialize circular dependencies
        channelManager.initMessageRouter(messageRouter)
        channelManager.initDiscoveryManager(DiscoveryManager(context, db.userDao(), db.contactDao(), channelRepository, mockConnectionManager, memoryManager, testDispatcher))
        messageRouter.initChannelManager(channelManager)
        messageRouter.initDiscoveryManager(mockDiscoveryManager)

        // Create a test user
        testUser = UserEntity(
            id = "user1",
            username = "TestUser",
            profilePicture = null,
            publicKey = cryptoManager.getPublicKey(),
            signingPublicKey = cryptoManager.getSignPublicKey(),
            createdAt = System.currentTimeMillis()
        )
        userRepository.insertUser(testUser)

        // Create a test contact
        testContact = ContactEntity(
            userId = "contact1",
            username = "TestContact",
            publicKey = "contact-public-key",
            signingPublicKey = "contact-signing-key",
            lastSeen = System.currentTimeMillis(),
            isTrusted = true
        )
        contactRepository.insertContact(testContact)

        // Create a test channel
        testChannel = ChannelEntity(
            id = "channel1",
            name = "Test Channel",
            description = "A channel for testing leave logic",
            createdBy = testUser.id,
            members = Json.encodeToString(listOf(testUser.id, testContact.userId)),
            createdAt = System.currentTimeMillis(),
            isPublic = false
        )
        db.channelDao().insertChannel(testChannel)

        // Mock behavior for getActiveConnections
        whenever(mockConnectionManager.getActiveConnections()).thenReturn(mapOf("endpoint1" to testUser.id, "endpoint2" to testContact.userId))
    }

    @After
    fun teardown() {
        db.close()
        testScope.cancel()
    }

    @Test
    fun testRemoveMemberFromChannel_locally() = runTest {
        // Verify initial state
        var channel = channelRepository.getChannelById(testChannel.id)
        assertNotNull(channel)
        assertTrue(channel?.members?.contains(testUser.id) == true)

        // Remove member
        channelManager.removeMemberFromChannel(testChannel.id, testUser.id)
        testDispatcher.scheduler.advanceUntilIdle()

        // Verify member is removed
        channel = channelRepository.getChannelById(testChannel.id)
        assertNotNull(channel)
        assertFalse(channel?.members?.contains(testUser.id) == true)
    }

    @Test
    fun testSendLeaveChannelNotification() = runTest {
        // Send notification
        channelManager.sendLeaveChannelNotification(testChannel.id, testUser.id)
        testDispatcher.scheduler.advanceUntilIdle()

        // Verify a LeaveChannel message was broadcasted
        val captor = argumentCaptor<ByteArray>()
        verify(mockConnectionManager).broadcastToAllPeers(captor.capture())
        val networkPacket = Json.decodeFromString<NetworkPacket>(String(captor.firstValue, StandardCharsets.UTF_8))
        assertEquals(NetworkMessage.LeaveChannel::class.simpleName, networkPacket.type)

        val leaveChannelMessage = Json.decodeFromString<NetworkMessage.LeaveChannel>(networkPacket.payload)
        assertEquals(testChannel.id, leaveChannelMessage.channelId)
        assertEquals(testUser.id, leaveChannelMessage.userId)
    }

    @Test
    fun testHandleLeaveChannelNotification() = runTest {
        // Verify initial state
        var channel = channelRepository.getChannelById(testChannel.id)
        assertNotNull(channel)
        assertTrue(channel?.members?.contains(testContact.userId) == true)

        // Simulate receiving a notification that contact1 left
        val leaveNotification = NetworkMessage.LeaveChannel(testChannel.id, testContact.userId, System.currentTimeMillis())
        val networkPacket = NetworkPacket(NetworkMessage.LeaveChannel::class.simpleName!!, Json.encodeToString(leaveNotification), testContact.userId, System.currentTimeMillis())

        messageRouter.receiveMessage(networkPacket, "mock_endpoint_id")
        testDispatcher.scheduler.advanceUntilIdle()

        // Verify contact1 is removed from the channel locally
        channel = channelRepository.getChannelById(testChannel.id)
        assertNotNull(channel)
        assertFalse(channel?.members?.contains(testContact.userId) == true)
    }

    @Test
    fun testChannelDetailsViewModel_leaveChannel() = runTest {
        val viewModel = ChannelDetailsViewModel(
            channelRepository = channelRepository,
            channelManager = channelManager,
            contactRepository = contactRepository,
            userRepository = userRepository, // Pass userRepository
            channelId = testChannel.id
        )

        var channelLeft = false
        viewModel.leaveChannel { channelLeft = true }
        testDispatcher.scheduler.advanceUntilIdle()

        // Verify user is removed locally
        val updatedChannel = channelRepository.getChannelById(testChannel.id)
        assertNotNull(updatedChannel)
        assertFalse(updatedChannel?.members?.contains(testUser.id) == true)

        // Verify notification was sent
        val captor = argumentCaptor<ByteArray>()
        verify(mockConnectionManager).broadcastToAllPeers(captor.capture())
        val networkPacket = Json.decodeFromString<NetworkPacket>(String(captor.firstValue, StandardCharsets.UTF_8))
        assertEquals(NetworkMessage.LeaveChannel::class.simpleName, networkPacket.type)

        // Verify callback was invoked
        assertTrue(channelLeft)
    }
}