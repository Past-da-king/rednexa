package com.example.rednexa.discovery

import android.content.Context
import androidx.room.Room
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.example.rednexa.crypto.CryptoManager
import com.example.rednexa.data.ChannelRepository
import com.example.rednexa.data.ContactRepository
import com.example.rednexa.data.UserRepository
import com.example.rednexa.messaging.MessageRouter
import com.example.rednexa.messaging.MessageSender
import com.example.rednexa.model.User
import com.example.rednexa.network.ConnectionManager
import com.example.rednexa.storage.NexaDatabase
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class ContactManagementTest {

    private lateinit var context: Context
    private lateinit var scope: CoroutineScope

    // User B components (the one scanning the QR code)
    private lateinit var dbB: NexaDatabase
    private lateinit var discoveryManagerB: DiscoveryManager

    @Before
    fun setup() = runBlocking {
        context = InstrumentationRegistry.getInstrumentation().targetContext
        scope = CoroutineScope(Dispatchers.IO + SupervisorJob())

        // Initialize User B's database
        dbB = Room.inMemoryDatabaseBuilder(context, NexaDatabase::class.java).build()

        // Dummy MessageRouter and ConnectionManager for DiscoveryManager initialization
        val cryptoManager = CryptoManager(context, "discovery_test_prefs")
        val messageSender = object : MessageSender {
            override fun sendPacket(data: ByteArray, peerId: String) {}
            override fun getAvailablePeerIds(): List<String> = emptyList()
        }
        val messageRouter = MessageRouter(dbB.userDao(), dbB.messageDao(), dbB.contactDao(), cryptoManager, messageSender, com.example.rednexa.utils.MemoryManager(context, com.example.rednexa.data.MessageRepository(dbB.messageDao()), scope), scope)
        val connectionManager = ConnectionManager(context, messageRouter)

        // Initialize DiscoveryManager for User B
        discoveryManagerB = DiscoveryManager(
            context = context,
            userDao = dbB.userDao(),
            contactDao = dbB.contactDao(),
            channelRepository = ChannelRepository(dbB.channelDao()),
            connectionManager = connectionManager,
            messageRouter = messageRouter,
            scope = scope
        )
    }

    @After
    fun teardown() {
        dbB.close()
        scope.cancel()
    }

    @Test
    fun testQrCodeConnectionAndContactCreation() = runBlocking {
        // 1. Define User A's data (the user whose QR code is being scanned)
        val userA_Id = "user-a-id"
        val userA_Username = "UserA"
        val userA_PublicKey = "user-a-public-key"
        val userA_SigningPublicKey = "user-a-signing-public-key"

        // 2. Simulate User A generating a QR code string
        val qrContent = """
            {
                "userId": "$userA_Id",
                "username": "$userA_Username",
                "publicKey": "$userA_PublicKey",
                "signingPublicKey": "$userA_SigningPublicKey",
                "timestamp": "${System.currentTimeMillis()}"
            }
        """.trimIndent()

        // 3. User B's DiscoveryManager processes the QR code
        val createdContact = discoveryManagerB.processQRCode(qrContent)

        // 4. Assertions
        assertNotNull("Processing the QR code should create a contact", createdContact)
        assertEquals("Contact's userId does not match QR code data", userA_Id, createdContact?.userId)
        assertEquals("Contact's username does not match QR code data", userA_Username, createdContact?.username)
        assertEquals("Contact's publicKey does not match QR code data", userA_PublicKey, createdContact?.publicKey)
        assertEquals("Contact's signingPublicKey does not match QR code data", userA_SigningPublicKey, createdContact?.signingPublicKey)
        assertTrue("Contact created from QR code should be marked as trusted", createdContact?.isTrusted == true)

        // 5. Verify that the contact was saved to User B's database
        val contactFromDb = dbB.contactDao().getContactById(userA_Id)
        assertNotNull("Contact should be saved in the database", contactFromDb)
        assertEquals("Saved contact's username does not match", userA_Username, contactFromDb?.username)
        assertTrue("Saved contact should be marked as trusted", contactFromDb?.isTrusted == true)
    }
}