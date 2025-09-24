package com.example.rednexa.discovery

import android.content.Context
import androidx.room.Room
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.example.rednexa.crypto.CryptoManager
import com.example.rednexa.data.ChannelRepository
import com.example.rednexa.data.MessageRepository
import com.example.rednexa.messaging.MessageRouter
import com.example.rednexa.messaging.MessageSender
import com.example.rednexa.network.ConnectionManager
import com.example.rednexa.network.DataReceiver
import com.example.rednexa.network.NetworkMessage
import com.example.rednexa.storage.NexaDatabase
import com.example.rednexa.storage.UserEntity
import com.example.rednexa.utils.MemoryManager
import com.google.android.gms.nearby.connection.DiscoveredEndpointInfo
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.mockito.Mockito.mock

@ExperimentalCoroutinesApi
@RunWith(AndroidJUnit4::class)
class DiscoveryManagerTest {

    private lateinit var context: Context
    private val testDispatcher = StandardTestDispatcher()
    private val testScope = TestScope(testDispatcher)
    private lateinit var db: NexaDatabase
    private lateinit var discoveryManager: DiscoveryManager
    private lateinit var mockConnectionManager: MockConnectionManager
    private lateinit var messageRouter: MessageRouter

    class MockConnectionManager(context: Context, dataReceiver: DataReceiver) : ConnectionManager(context, dataReceiver) {
        val connectionRequests = mutableListOf<String>()
        var advertisingStarted = false
        var discoveryStarted = false

        override fun startAdvertising(username: String) {
            advertisingStarted = true
        }

        override fun startDiscovery() {
            discoveryStarted = true
        }

        override fun connectToPeer(endpointId: String, username: String) {
            connectionRequests.add(endpointId)
        }
    }

    @Before
    fun setup() = runTest {
        context = InstrumentationRegistry.getInstrumentation().targetContext
        db = Room.inMemoryDatabaseBuilder(context, NexaDatabase::class.java)
            .allowMainThreadQueries()
            .build()

        val dataReceiver = mock(DataReceiver::class.java)
        mockConnectionManager = MockConnectionManager(context, dataReceiver)

        val messageSender = object : MessageSender {
            override fun sendPacket(data: ByteArray, peerId: String) {}
            override fun getAvailablePeerIds(): List<String> = emptyList()
        }
        val cryptoManager = CryptoManager(context, "discovery_test_prefs")
        val channelManager = com.example.rednexa.channel.ChannelManager(context, db.userDao(), db.channelDao(), db.contactDao(), mockConnectionManager, cryptoManager, testScope)

        messageRouter = MessageRouter(
            userDao = db.userDao(),
            messageDao = db.messageDao(),
            contactDao = db.contactDao(),
            cryptoManager = cryptoManager,
            messageSender = messageSender,
            memoryManager = MemoryManager(context, MessageRepository(db.messageDao()), testScope),
            scope = testScope,
            channelManager = channelManager
        )

        channelManager.initMessageRouter(messageRouter)

        discoveryManager = DiscoveryManager(
            context = context,
            userDao = db.userDao(),
            contactDao = db.contactDao(),
            channelRepository = ChannelRepository(db.channelDao()),
            connectionManager = mockConnectionManager,
            messageRouter = messageRouter,
            dispatcher = testDispatcher
        )

        // Insert a dummy user for the tests
        db.userDao().insertUser(UserEntity("local_user_id", "LocalUser", null, "local_pk", "local_spk", 0L))
    }

    @After
    fun teardown() {
        db.close()
        discoveryManager.destroy()
    }

    @Test
    fun testStartDiscovery_startsAdvertisingAndDiscovery() = testScope.runTest {
        discoveryManager.startDiscovery()
        testDispatcher.scheduler.advanceUntilIdle()

        assertTrue("Advertising should have started", mockConnectionManager.advertisingStarted)
        assertTrue("Discovery should have started", mockConnectionManager.discoveryStarted)
    }

    @Test
    fun testOnEndpointFound_requestsConnection() = testScope.runTest {
        val endpointId = "endpoint-1"
        val endpointInfo = DiscoveredEndpointInfo("endpoint-name", "service-id")

        discoveryManager.onEndpointFound(endpointId, endpointInfo)
        testDispatcher.scheduler.advanceUntilIdle()

        assertTrue("A connection request should have been made", mockConnectionManager.connectionRequests.contains(endpointId))
    }

    @Test
    fun testOnEndpointLost_removesPeer() = testScope.runTest {
        val endpointId = "endpoint-to-lose"
        val peerInfo = PeerInfo(endpointId, "user-lost", "LostUser", "pk", "spk", System.currentTimeMillis())
        discoveryManager._nearbyPeers.value = mapOf(endpointId to peerInfo)

        discoveryManager.onEndpointLost(endpointId)
        testDispatcher.scheduler.advanceUntilIdle()

        val nearbyPeers = discoveryManager.nearbyPeers.first()
        assertFalse("Lost peer should be removed from the list", nearbyPeers.any { it.endpointId == endpointId })
    }

    @Test
    fun testHandleDiscoveryAnnouncement_addsNewContactAndPeer() = testScope.runTest {
        val announcement = NetworkMessage.DiscoveryAnnouncement(
            userId = "user-test-id",
            username = "TestUser",
            publicKey = "test-public-key",
            signingPublicKey = "test-signing-key",
            availableChannels = emptyList()
        )

        discoveryManager.handleDiscoveryAnnouncement(announcement, "endpoint-id-1")
        testDispatcher.scheduler.advanceUntilIdle()

        val contact = db.contactDao().getContactById("user-test-id")
        assertNotNull("Contact should be added to the database", contact)
        assertEquals("TestUser", contact?.username)

        val nearbyPeers = discoveryManager.nearbyPeers.first()
        assertTrue("Peer should be in the nearby peers list", nearbyPeers.any { it.userId == "user-test-id" })
    }
}
