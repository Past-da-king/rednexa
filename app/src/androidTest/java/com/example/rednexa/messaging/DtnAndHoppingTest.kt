package com.example.rednexa.messaging

import android.content.Context
import androidx.room.Room
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.example.rednexa.crypto.CryptoManager
import com.example.rednexa.data.MessageRepository
import com.example.rednexa.data.UserRepository
import com.example.rednexa.data.toUserEntity
import com.example.rednexa.model.Message
import com.example.rednexa.model.MessageType
import com.example.rednexa.model.User
import com.example.rednexa.model.toMessageEntity
import com.example.rednexa.network.NetworkPacket
import com.example.rednexa.storage.NexaDatabase
import com.example.rednexa.utils.MemoryManager
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.decodeFromString
import kotlinx.serialization.json.Json
import org.junit.After
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import java.util.UUID

@RunWith(AndroidJUnit4::class)
class DtnAndHoppingTest {

    private lateinit var context: Context
    private lateinit var scope: CoroutineScope

    // User components
    private lateinit var dbA: NexaDatabase
    private lateinit var dbB: NexaDatabase
    private lateinit var dbI: NexaDatabase // Intermediary

    private lateinit var userA: User
    private lateinit var userB: User
    private lateinit var userI: User

    private lateinit var messageRouterA: MessageRouter
    private lateinit var messageRouterB: MessageRouter
    private lateinit var messageRouterI: MessageRouter

    private lateinit var messageSenderA: MockMessageSender
    private lateinit var messageSenderB: MockMessageSender
    private lateinit var messageSenderI: MockMessageSender

    class MockMessageSender : MessageSender {
        lateinit var ownRouter: MessageRouter
        var otherRouters: MutableList<MessageRouter> = mutableListOf()

        override fun sendPacket(data: ByteArray, peerId: String) {
            otherRouters.filter { it != ownRouter }.forEach {
                runBlocking {
                    it.receiveMessage(Json.decodeFromString<NetworkPacket>(String(data)), "mock_peer_id")
                }
            }
        }

        override fun getAvailablePeerIds(): List<String> {
            return otherRouters.mapNotNull { runBlocking { it.getUserId() } }
        }
    }

    private suspend fun setupUser(username: String, db: NexaDatabase, prefsName: String): Triple<User, MessageRouter, MockMessageSender> {
        val cryptoManager = CryptoManager(context, prefsName)
        val messageRepository = MessageRepository(db.messageDao())
        val memoryManager = MemoryManager(context, messageRepository, scope)
        val messageSender = MockMessageSender()
        val messageRouter = MessageRouter(db.userDao(), db.messageDao(), db.contactDao(), cryptoManager, messageSender, memoryManager, scope)
        messageSender.ownRouter = messageRouter
        
        val keys = cryptoManager.generateEncryptionKeyPair() to cryptoManager.generateSigningKeyPair()
        val user = User(UUID.randomUUID().toString(), username, null, keys.first.first, keys.second.first, System.currentTimeMillis())
        db.userDao().insertUser(user.toUserEntity())
        return Triple(user, messageRouter, messageSender)
    }

    @Before
    fun setup() = runBlocking {
        context = InstrumentationRegistry.getInstrumentation().targetContext
        scope = CoroutineScope(Dispatchers.IO + SupervisorJob())

        dbA = Room.inMemoryDatabaseBuilder(context, NexaDatabase::class.java).build()
        dbB = Room.inMemoryDatabaseBuilder(context, NexaDatabase::class.java).build()
        dbI = Room.inMemoryDatabaseBuilder(context, NexaDatabase::class.java).build()

        // Setup User A
        val (user_A, router_A, sender_A) = setupUser("UserA", dbA, "secure_prefs_A")
        userA = user_A
        messageRouterA = router_A
        messageSenderA = sender_A

        // Setup User B
        val (user_B, router_B, sender_B) = setupUser("UserB", dbB, "secure_prefs_B")
        userB = user_B
        messageRouterB = router_B
        messageSenderB = sender_B

        // Setup User I (Intermediary)
        val (user_I, router_I, sender_I) = setupUser("UserI", dbI, "secure_prefs_I")
        userI = user_I
        messageRouterI = router_I
        messageSenderI = sender_I

        // Establish contacts
        // A knows B
        dbA.contactDao().insertContact(com.example.rednexa.storage.ContactEntity(userB.id, userB.username, userB.publicKey, userB.signingPublicKey, System.currentTimeMillis(), true))
        // B knows A
        dbB.contactDao().insertContact(com.example.rednexa.storage.ContactEntity(userA.id, userA.username, userA.publicKey, userA.signingPublicKey, System.currentTimeMillis(), true))
        // A knows I
        dbA.contactDao().insertContact(com.example.rednexa.storage.ContactEntity(userI.id, userI.username, userI.publicKey, userI.signingPublicKey, System.currentTimeMillis(), true))
        // I knows A
        dbI.contactDao().insertContact(com.example.rednexa.storage.ContactEntity(userA.id, userA.username, userA.publicKey, userA.signingPublicKey, System.currentTimeMillis(), true))
        // I knows B
        dbI.contactDao().insertContact(com.example.rednexa.storage.ContactEntity(userB.id, userB.username, userB.publicKey, userB.signingPublicKey, System.currentTimeMillis(), true))
        // B knows I
        dbB.contactDao().insertContact(com.example.rednexa.storage.ContactEntity(userI.id, userI.username, userI.publicKey, userI.signingPublicKey, System.currentTimeMillis(), true))
    }


    @After
    fun teardown() {
        dbA.close()
        dbB.close()
        dbI.close()
        scope.cancel()
    }

    @Test
    fun testMessageStoreAndForward() = runBlocking {
        // A is connected to I, and I is connected back to A
        messageSenderA.otherRouters.add(messageRouterI)
        messageSenderI.otherRouters.add(messageRouterA)

        val messageContent = "Store and forward test!"
        val message = Message(UUID.randomUUID().toString(), userA.id, userB.id, messageContent, MessageType.TEXT, System.currentTimeMillis(), 0, false, null, "")

        // A sends the message. It should be stored as pending.
        messageRouterA.sendMessage(message.toMessageEntity())
        delay(1000)

        val pendingMessages = dbA.messageDao().getAllPendingMessages()
        assertTrue("Message should be stored as pending in sender's DB", pendingMessages.any { it.id == message.id })

        // Now, connect I to B, and B back to I
        messageSenderI.otherRouters.add(messageRouterB)
        messageSenderB.otherRouters.add(messageRouterI)

        // Trigger A to retry sending pending messages. This will go to I.
        messageRouterA.retryPendingMessages()
        delay(2000) // Allow time for forwarding and receipt propagation

        // Check that the message was received at B
        val receivedMessagesAtB = dbB.messageDao().getMessagesForChat(userA.id).first()
        assertTrue("Message should be received by User B after forwarding", receivedMessagesAtB.any { it.id == message.id && it.isDelivered })

        // Check that the original message is marked as delivered in A's database
        val originalMessageInA = dbA.messageDao().getMessageById(message.id)
        assertTrue("Original message in sender's DB should be marked as delivered", originalMessageInA?.isDelivered == true)
    }

    @Test
    fun testMessageHopping() = runBlocking {
        // A -> I -> B (and back)
        messageSenderA.otherRouters.add(messageRouterI)
        messageSenderI.otherRouters.add(messageRouterA)
        messageSenderI.otherRouters.add(messageRouterB)
        messageSenderB.otherRouters.add(messageRouterI)

        val messageContent = "Multi-hop test!"
        val message = Message(UUID.randomUUID().toString(), userA.id, userB.id, messageContent, MessageType.TEXT, System.currentTimeMillis(), 0, false, null, "")

        messageRouterA.sendMessage(message.toMessageEntity())
        delay(2000) // Allow time for hopping

        val receivedMessages = dbB.messageDao().getMessagesForChat(userA.id).first()
        val receivedMessage = receivedMessages.firstOrNull { it.id == message.id }

        assertNotNull("Message should be received by User B", receivedMessage)
        assertEquals("Hop count should be 1 after reaching the destination via one intermediary", 1, receivedMessage?.hops)
    }}