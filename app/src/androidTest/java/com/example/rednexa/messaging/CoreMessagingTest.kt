package com.example.rednexa.messaging

import android.content.Context
import androidx.room.Room
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.example.rednexa.crypto.CryptoManager
import com.example.rednexa.data.MessageRepository
import com.example.rednexa.data.UserRepository
import com.example.rednexa.model.Message
import com.example.rednexa.model.MessageType
import com.example.rednexa.model.User
import com.example.rednexa.model.toMessageEntity
import com.example.rednexa.data.toUserEntity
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
class CoreMessagingTest {

    private lateinit var context: Context
    private lateinit var scope: CoroutineScope

    // User A components
    private lateinit var dbA: NexaDatabase
    private lateinit var userA: User
    private lateinit var cryptoManagerA: CryptoManager
    private lateinit var messageRouterA: MessageRouter

    // User B components
    private lateinit var dbB: NexaDatabase
    private lateinit var userB: User
    private lateinit var cryptoManagerB: CryptoManager
    private lateinit var messageRouterB: MessageRouter

    // Mock MessageSender for testing
    class MockMessageSender : MessageSender {
        var otherMessageRouter: MessageRouter? = null

        override fun sendPacket(data: ByteArray, peerId: String) {
            otherMessageRouter?.let {
                runBlocking {
                    it.receiveMessage(Json.decodeFromString<NetworkPacket>(String(data)), peerId)
                }
            }
        }

        override fun getAvailablePeerIds(): List<String> {
            return otherMessageRouter?.let { router ->
                runBlocking { router.getUserId()?.let { listOf(it) } ?: emptyList() }
            } ?: emptyList()
        }
    }

    @Before
    fun setup() = runBlocking {
        context = InstrumentationRegistry.getInstrumentation().targetContext
        scope = CoroutineScope(Dispatchers.IO + SupervisorJob())

        // Use in-memory databases for complete isolation
        dbA = Room.inMemoryDatabaseBuilder(context, NexaDatabase::class.java).build()
        dbB = Room.inMemoryDatabaseBuilder(context, NexaDatabase::class.java).build()

        // Setup User A
        cryptoManagerA = CryptoManager(context, "secure_prefs_A")
        val messageRepositoryA = MessageRepository(dbA.messageDao())
        val memoryManagerA = MemoryManager(context, messageRepositoryA, scope)
        val messageSenderA = MockMessageSender()
        messageRouterA = MessageRouter(
            userDao = dbA.userDao(),
            messageDao = dbA.messageDao(),
            contactDao = dbA.contactDao(),
            cryptoManager = cryptoManagerA,
            messageSender = messageSenderA,
            memoryManager = memoryManagerA,
            scope = scope
        )
        val userA_keys = cryptoManagerA.generateEncryptionKeyPair() to cryptoManagerA.generateSigningKeyPair()
        userA = User(
            id = "user-a-id",
            username = "UserA",
            profilePicture = null,
            publicKey = userA_keys.first.first,
            signingPublicKey = userA_keys.second.first,
            createdAt = System.currentTimeMillis()
        )
        dbA.userDao().insertUser(userA.toUserEntity())

        // Setup User B
        cryptoManagerB = CryptoManager(context, "secure_prefs_B")
        val messageRepositoryB = MessageRepository(dbB.messageDao())
        val memoryManagerB = MemoryManager(context, messageRepositoryB, scope)
        val messageSenderB = MockMessageSender()
        messageRouterB = MessageRouter(
            userDao = dbB.userDao(),
            messageDao = dbB.messageDao(),
            contactDao = dbB.contactDao(),
            cryptoManager = cryptoManagerB,
            messageSender = messageSenderB,
            memoryManager = memoryManagerB,
            scope = scope
        )
        val userB_keys = cryptoManagerB.generateEncryptionKeyPair() to cryptoManagerB.generateSigningKeyPair()
        userB = User(
            id = "user-b-id",
            username = "UserB",
            profilePicture = null,
            publicKey = userB_keys.first.first,
            signingPublicKey = userB_keys.second.first,
            createdAt = System.currentTimeMillis()
        )
        dbB.userDao().insertUser(userB.toUserEntity())

        // Link the mock message senders
        messageSenderA.otherMessageRouter = messageRouterB
        messageSenderB.otherMessageRouter = messageRouterA

        // Add User B as a contact for User A, and vice-versa
        dbA.contactDao().insertContact(com.example.rednexa.storage.ContactEntity(
            userId = userB.id,
            username = userB.username,
            publicKey = userB.publicKey,
            signingPublicKey = userB.signingPublicKey,
            lastSeen = System.currentTimeMillis(),
            isTrusted = true
        ))
        dbB.contactDao().insertContact(com.example.rednexa.storage.ContactEntity(
            userId = userA.id,
            username = userA.username,
            publicKey = userA.publicKey,
            signingPublicKey = userA.signingPublicKey,
            lastSeen = System.currentTimeMillis(),
            isTrusted = true
        ))
    }

    @After
    fun teardown() {
        dbA.close()
        dbB.close()
        scope.cancel()
    }

    @Test
    fun testSendMessageAndReceiveDirectly() = runBlocking {
        val messageContent = "Hello UserB!"
        val message = Message(
            id = UUID.randomUUID().toString(),
            senderId = userA.id,
            recipientId = userB.id,
            content = messageContent,
            type = MessageType.TEXT,
            timestamp = System.currentTimeMillis(),
            hops = 0,
            isDelivered = false,
            filePath = null,
            signature = "" // Will be signed by MessageRouter
        )

        messageRouterA.sendMessage(message.toMessageEntity())

        delay(1000) // Give time for processing

        val receivedMessages = dbB.messageDao().getMessagesForChat(userA.id).first()
        assertTrue("Message was not received or not marked as delivered", receivedMessages.any { it.content == messageContent && it.senderId == userA.id && it.isDelivered })
    }

    @Test
    fun testMessageEncryptionAndDecryption() = runBlocking {
        val messageContent = "Secret message for UserB!"
        val message = Message(
            id = UUID.randomUUID().toString(),
            senderId = userA.id,
            recipientId = userB.id,
            content = messageContent,
            type = MessageType.TEXT,
            timestamp = System.currentTimeMillis(),
            hops = 0,
            isDelivered = false,
            filePath = null,
            signature = "" // Will be signed by MessageRouter
        )

        messageRouterA.sendMessage(message.toMessageEntity())

        delay(1000)

        val receivedMessages = dbB.messageDao().getMessagesForChat(userA.id).first()
        val receivedMessage = receivedMessages.firstOrNull { it.senderId == userA.id }
        assertNotNull("Received message should not be null", receivedMessage)
        assertEquals("Decrypted content does not match original", messageContent, receivedMessage?.content)
    }

    @Test
    fun testMessageSigningAndVerification() = runBlocking {
        val messageContent = "Message to be signed!"
        val message = Message(
            id = UUID.randomUUID().toString(),
            senderId = userA.id,
            recipientId = userB.id,
            content = messageContent,
            type = MessageType.TEXT,
            timestamp = System.currentTimeMillis(),
            hops = 0,
            isDelivered = false,
            filePath = null,
            signature = "" // Will be signed by MessageRouter
        )

        messageRouterA.sendMessage(message.toMessageEntity())

        delay(1000)

        val receivedMessages = dbB.messageDao().getMessagesForChat(userA.id).first()
        val receivedMessage = receivedMessages.firstOrNull { it.senderId == userA.id }
        assertNotNull("Received message should not be null", receivedMessage)
        assertTrue("Signature should not be empty", receivedMessage?.signature?.isNotEmpty() == true)
    }
}