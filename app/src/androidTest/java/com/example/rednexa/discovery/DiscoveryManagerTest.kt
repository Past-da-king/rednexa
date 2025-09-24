package com.example.rednexa.discovery

import android.content.Context
import androidx.room.Room
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.example.rednexa.crypto.CryptoManager
import com.example.rednexa.data.ChannelRepository
import com.example.rednexa.messaging.MessageRouter
import com.example.rednexa.messaging.MessageSender
import com.example.rednexa.network.ConnectionManager
import com.example.rednexa.network.ConnectionType
import com.example.rednexa.network.NetworkMessage
import com.example.rednexa.storage.NexaDatabase
import com.example.rednexa.utils.MemoryManager
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

@ExperimentalCoroutinesApi
@RunWith(AndroidJUnit4::class)
class DiscoveryManagerTest {

    private lateinit var context: Context
    private val testDispatcher = StandardTestDispatcher()
    private val testScope = TestScope(testDispatcher)
    private lateinit var db: NexaDatabase
    private lateinit var discoveryManager: DiscoveryManager
    private lateinit var mockConnectionManager: MockConnectionManager

    // Mock ConnectionManager to verify connection attempts
    class MockConnectionManager(context: Context) : ConnectionManager(context, MockDataReceiver()) {
        val connectionAttempts = mutableListOf<Pair<String, ConnectionType>>()
        override fun connectToPeer(peerId: String, connectionType: ConnectionType) {
            connectionAttempts.add(peerId to connectionType)
        }
    }
    class MockDataReceiver : com.example.rednexa.network.DataReceiver {
        override fun onDataReceived(data: ByteArray, fromPeerId: String, connectionType: ConnectionType) {}
    }

    @Before
    fun setup() {
        context = InstrumentationRegistry.getInstrumentation().targetContext
        db = Room.inMemoryDatabaseBuilder(context, NexaDatabase::class.java)
            .allowMainThreadQueries()
            .build()

        mockConnectionManager = MockConnectionManager(context)
        val messageSender = object : MessageSender {
            override fun sendPacket(data: ByteArray, peerId: String) {}
            override fun getAvailablePeerIds(): List<String> = emptyList()
        }
        val cryptoManager = CryptoManager(context, "discovery_test_prefs")
        val messageRouter = MessageRouter(db.userDao(), db.messageDao(), db.contactDao(), cryptoManager, messageSender, MemoryManager(context, com.example.rednexa.data.MessageRepository(db.messageDao()), testScope), testScope)

        discoveryManager = DiscoveryManager(
            context = context,
            userDao = db.userDao(),
            contactDao = db.contactDao(),
            channelRepository = ChannelRepository(db.channelDao()),
            connectionManager = mockConnectionManager,
            messageRouter = messageRouter,
            dispatcher = testDispatcher
        )
    }

    @After
    fun teardown() {
        db.close()
        discoveryManager.destroy()
    }

    @Test
    fun testHandleDiscoveryAnnouncement_addsNewContact() = testScope.runTest {
        val announcement = NetworkMessage.DiscoveryAnnouncement(
            userId = "user-test-id",
            username = "TestUser",
            publicKey = "test-public-key",
            signingPublicKey = "test-signing-key",
            availableChannels = emptyList()
        )

        // Action: Handle the announcement
        discoveryManager.handleDiscoveryAnnouncement(announcement, "peer-id-1", ConnectionType.BLUETOOTH)

        // Advance the dispatcher to allow the coroutine to execute
        testDispatcher.scheduler.advanceUntilIdle()

        // Verification: Check if contact was added to the database
        val contact = db.contactDao().getContactById("user-test-id")
        assertNotNull("Contact should be added to the database", contact)
        assertEquals("TestUser", contact?.username)

        // Verification: Check if peer was added to the nearby peers list
        val nearbyPeers = discoveryManager.nearbyPeers.value
        assertTrue("Peer should be in the nearby peers list", nearbyPeers.any { it.userId == "user-test-id" })
    }

    @Test
    fun testHandleDiscoveryAnnouncement_updatesExistingContact() = testScope.runTest {
        // Setup: Insert an initial contact
        val initialContact = com.example.rednexa.storage.ContactEntity(
            userId = "user-test-id",
            username = "OldName",
            publicKey = "old-key",
            signingPublicKey = "old-signing-key",
            lastSeen = 0L,
            isTrusted = false
        )
        db.contactDao().insertContact(initialContact)

        val announcement = NetworkMessage.DiscoveryAnnouncement(
            userId = "user-test-id",
            username = "NewName",
            publicKey = "new-public-key",
            signingPublicKey = "new-signing-key",
            availableChannels = emptyList()
        )

        // Action: Handle the announcement for the existing contact
        discoveryManager.handleDiscoveryAnnouncement(announcement, "peer-id-1", ConnectionType.WIFI_DIRECT)

        // Advance the dispatcher to allow the coroutine to execute
        testDispatcher.scheduler.advanceUntilIdle()

        // Verification: Check if the contact was updated
        val updatedContact = db.contactDao().getContactById("user-test-id")
        assertNotNull(updatedContact)
        assertEquals("NewName", updatedContact?.username)
        assertTrue("Last seen time should be updated", updatedContact?.lastSeen ?: 0L > 0L)
    }
}