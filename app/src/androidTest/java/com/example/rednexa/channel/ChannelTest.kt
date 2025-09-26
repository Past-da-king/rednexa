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
import com.example.rednexa.messaging.MessageRouter
import com.example.rednexa.messaging.MessageSender
import com.example.rednexa.network.ConnectionManager
import com.example.rednexa.network.ConnectionType
import com.example.rednexa.network.NetworkMessage
import com.example.rednexa.storage.ContactEntity
import com.example.rednexa.storage.NexaDatabase
import com.example.rednexa.storage.UserEntity
import com.example.rednexa.utils.MemoryManager
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import java.util.UUID

@RunWith(AndroidJUnit4::class)
class ChannelTest {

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
    private lateinit var mockConnectionManager: MockConnectionManager

    class MockConnectionManager(context: Context) : ConnectionManager(context, MockDataReceiver()) {
        val sentData = mutableListOf<Pair<ByteArray, String>>()
        override fun sendToPeer(peerId: String, data: ByteArray) {
            sentData.add(data to peerId)
        }
        override fun broadcastToAllPeers(data: ByteArray) {
            sentData.add(data to "BROADCAST")
        }
    }

    class MockDataReceiver : com.example.rednexa.network.DataReceiver {
        override fun onDataReceived(data: ByteArray, fromPeerId: String, connectionType: ConnectionType) {}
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
        cryptoManager = CryptoManager(context, "channel_test_prefs")
        mockConnectionManager = MockConnectionManager(context)

        val messageSender = object : MessageSender {
            override fun sendPacket(data: ByteArray, peerId: String) {
                mockConnectionManager.sendToPeer(peerId, data)
            }
            override fun getAvailablePeerIds(): List<String> = mockConnectionManager.getActiveConnections().keys.toList()
        }
        messageRouter = MessageRouter(
            userDao = db.userDao(),
            messageDao = db.messageDao(),
            contactDao = db.contactDao(),
            cryptoManager = cryptoManager,
            messageSender = messageSender,
            memoryManager = MemoryManager(context, MessageRepository(db.messageDao())),
            scope = testScope,
            channelManager = channelManager // This will be initialized later
        )

        channelManager = ChannelManager(
            context = context,
            userDao = db.userDao(),
            channelDao = db.channelDao(),
            contactDao = db.contactDao(),
            messageRouter = messageRouter,
            connectionManager = mockConnectionManager,
            cryptoManager = cryptoManager,
            scope = testScope
        )

        // Re-initialize messageRouter with channelManager
        messageRouter = MessageRouter(
            userDao = db.userDao(),
            messageDao = db.messageDao(),
            contactDao = db.contactDao(),
            cryptoManager = cryptoManager,
            messageSender = messageSender,
            memoryManager = MemoryManager(context, MessageRepository(db.messageDao())),
            scope = testScope,
            channelManager = channelManager
        )

        // Create a test user
        val user = UserEntity(
            id = "user1",
            username = "TestUser",
            profilePicture = null,
            publicKey = cryptoManager.getPublicKey(),
            signingPublicKey = cryptoManager.getSignPublicKey(),
            createdAt = System.currentTimeMillis()
        )
        userRepository.insertUser(user)

        // Create a test contact
        val contact = ContactEntity(
            userId = "contact1",
            username = "TestContact",
            publicKey = "contact-public-key",
            signingPublicKey = "contact-signing-key",
            lastSeen = System.currentTimeMillis(),
            isTrusted = true
        )
        contactRepository.insertContact(contact)
    }

    @After
    fun teardown() {
        db.close()
        testScope.cancel()
    }

    @Test
    fun testCreateChannel() = runTest {
        val channelName = "Test Channel"
        val channelDescription = "A channel for testing"
        val initialMembers = listOf("contact1")
        val isPublic = true

        val createdChannel = channelManager.createChannel(channelName, channelDescription, initialMembers, isPublic)

        assertNotNull(createdChannel)
        assertEquals(channelName, createdChannel?.name)
        assertEquals(channelDescription, createdChannel?.description)
        assertTrue(createdChannel?.members?.contains("user1") == true)
        assertTrue(createdChannel?.members?.contains("contact1") == true)
        assertTrue(createdChannel?.isPublic == true)

        // Verify it's in the database
        val channelFromDb = channelRepository.getChannelById(createdChannel!!.id)
        assertNotNull(channelFromDb)
        assertEquals(channelName, channelFromDb?.name)

        // Verify ChannelAnnouncement was broadcasted
        assertTrue(mockConnectionManager.sentData.any { it.second == "BROADCAST" && String(it.first).contains("ChannelAnnouncement") })
    }

    @Test
    fun testHandleChannelAnnouncement_addsPublicChannel() = runTest {
        val announcement = NetworkMessage.ChannelAnnouncement(
            channelId = "new-channel-id",
            channelName = "New Public Channel",
            description = "A newly announced public channel",
            adminId = "admin-id",
            isPublic = true
        )

        channelManager.handleChannelAnnouncement(announcement, "peer-id")
        testDispatcher.scheduler.advanceUntilIdle()

        val channel = channelRepository.getChannelById("new-channel-id")
        assertNotNull(channel)
        assertEquals("New Public Channel", channel?.name)
        assertTrue(channel?.isPublic == true)
    }

    @Test
    fun testSendJoinRequest() = runTest {
        val channelId = "some-channel-id"
        val targetUserId = "contact1"

        channelManager.sendJoinRequest(channelId, targetUserId)
        testDispatcher.scheduler.advanceUntilIdle()

        // Verify JoinRequest was sent to the target user
        assertTrue(mockConnectionManager.sentData.any { it.second == targetUserId && String(it.first).contains("JoinRequest") })
    }

    @Test
    fun testHandleJoinRequest_adminApproves() = runTest {
        // Setup: Create a channel where current user is admin
        val channel = com.example.rednexa.storage.ChannelEntity(
            id = "admin-channel",
            name = "Admin Channel",
            description = null,
            createdBy = "user1",
            members = Json.encodeToString(listOf("user1")),
            createdAt = System.currentTimeMillis(),
            isPublic = false
        )
        db.channelDao().insertChannel(channel)

        val joinRequest = NetworkMessage.JoinRequest(
            channelId = "admin-channel",
            userId = "requester-id",
            timestamp = System.currentTimeMillis(),
            publicKey = "requester-public-key",
            signingPublicKey = "requester-signing-key"
        )

        channelManager.handleJoinRequest(joinRequest)
        testDispatcher.scheduler.advanceUntilIdle()

        // Verify member was added to channel
        val updatedChannel = channelRepository.getChannelById("admin-channel")
        assertTrue(updatedChannel?.members?.contains("requester-id") == true)

        // Verify JoinResponse (approved) was sent back to requester
        assertTrue(mockConnectionManager.sentData.any { it.second == "requester-id" && String(it.first).contains("JoinResponse") && String(it.first).contains("\"approved\":true") })
    }

    @Test
    fun testHandleJoinResponse_approved() = runTest {
        // Setup: Current user is the one who sent the join request
        val response = NetworkMessage.JoinResponse(
            channelId = "response-channel",
            userId = "user1", // Current user
            approved = true,
            timestamp = System.currentTimeMillis()
        )

        channelManager.handleJoinResponse(response)
        testDispatcher.scheduler.advanceUntilIdle()

        // Verify current user was added to the channel members list
        val updatedChannel = channelRepository.getChannelById("response-channel")
        assertTrue(updatedChannel?.members?.contains("user1") == true)
    }
}