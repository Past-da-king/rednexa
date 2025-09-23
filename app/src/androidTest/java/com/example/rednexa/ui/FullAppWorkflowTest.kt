package com.example.rednexa.ui

import androidx.compose.ui.test.assertTextContains
import androidx.compose.ui.test.isDisplayed
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextInput
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.example.rednexa.MainActivity
import com.example.rednexa.storage.NexaDatabase
import kotlinx.coroutines.runBlocking
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import com.example.rednexa.storage.ContactEntity
import com.example.rednexa.storage.ContactDao
import com.example.rednexa.storage.MessageDao
import com.example.rednexa.storage.ChannelDao
import com.example.rednexa.storage.UserDao
import com.example.rednexa.model.MessageType
import com.example.rednexa.model.Message
import java.util.UUID

@RunWith(AndroidJUnit4::class)
class FullAppWorkflowTest {

    @get:Rule
    val composeTestRule = createAndroidComposeRule<MainActivity>()

    private lateinit var userDao: UserDao
    private lateinit var contactDao: ContactDao
    private lateinit var channelDao: ChannelDao
    private lateinit var messageDao: MessageDao

    @Before
    fun setup() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val db = NexaDatabase.getDatabase(context)
        userDao = db.userDao()
        contactDao = db.contactDao()
        channelDao = db.channelDao()
        messageDao = db.messageDao()

        runBlocking {
            userDao.deleteAllUsers()
            contactDao.deleteAllContacts()
            channelDao.deleteAllChannels()
            messageDao.deleteAllMessages()
        }
    }

    @Test
    fun appFullWorkflowTest() {
        // 1. Test CreateUserScreen and navigation to HomeScreen
        composeTestRule.waitUntil(timeoutMillis = 5000) {
            composeTestRule.onNodeWithText("Create Your Nexa Profile").isDisplayed()
        }
        composeTestRule.onNodeWithText("Username").performTextInput("TestUser")
        composeTestRule.onNodeWithText("Create Profile").performClick()

        composeTestRule.waitUntil(timeoutMillis = 5000) {
            composeTestRule.onNodeWithText("Welcome, TestUser!").isDisplayed()
        }
        composeTestRule.onNodeWithText("Contacts:").assertExists()
        composeTestRule.onNodeWithText("Channels:").assertExists()

        // Insert a dummy contact for chat testing
        val dummyContactId = UUID.randomUUID().toString()
        runBlocking {
            contactDao.insertContact(ContactEntity(
                userId = dummyContactId,
                username = "DummyContact",
                publicKey = "dummy_public_key",
                signingPublicKey = "dummy_signing_public_key",
                lastSeen = System.currentTimeMillis(),
                isTrusted = true
            ))
        }
        // Refresh the UI to show the new contact
        composeTestRule.onNodeWithText("Home").performClick() // Navigate away and back to refresh
        composeTestRule.onNodeWithText("Discovery").performClick()
        composeTestRule.onNodeWithText("Home").performClick()
        composeTestRule.waitUntil(timeoutMillis = 5000) {
            composeTestRule.onNodeWithText("DummyContact").isDisplayed()
        }

        // 2. Test navigation to DiscoveryScreen
        composeTestRule.onNodeWithText("Discovery").performClick()
        composeTestRule.waitUntil(timeoutMillis = 5000) {
            composeTestRule.onNodeWithText("Nearby Peers").isDisplayed()
        }
        composeTestRule.onNodeWithText("Rescan").assertExists()
        composeTestRule.onNodeWithText("Show My QR").assertExists()
        composeTestRule.onNodeWithText("Scan QR").assertExists()

        // Test Show My QR
        composeTestRule.onNodeWithText("Show My QR").performClick()
        composeTestRule.waitUntil(timeoutMillis = 5000) {
            composeTestRule.onNodeWithText("Scan this QR code to connect").isDisplayed()
        }
        composeTestRule.onNodeWithText("Hide QR").performClick()
        composeTestRule.waitUntil(timeoutMillis = 5000) {
            !composeTestRule.onNodeWithText("Scan this QR code to connect").isDisplayed()
        }

        // Test navigation to QrScanScreen
        composeTestRule.onNodeWithText("Scan QR").performClick()
        composeTestRule.waitUntil(timeoutMillis = 5000) {
            composeTestRule.onNodeWithText("Camera permission not granted").isDisplayed() ||
            composeTestRule.onNodeWithText("QR Code scanned:").isDisplayed() // If permission is granted and camera starts
        }
        composeTestRule.activityRule.scenario.onActivity { activity: MainActivity ->
            activity.onBackPressed() // Go back from QrScanScreen
        }
        composeTestRule.waitUntil(timeoutMillis = 5000) {
            composeTestRule.onNodeWithText("Nearby Peers").isDisplayed()
        }

        // 3. Test navigation to SettingsScreen
        composeTestRule.onNodeWithText("Home").performClick() // Navigate back to Home first
        composeTestRule.waitUntil(timeoutMillis = 5000) {
            composeTestRule.onNodeWithText("Welcome, TestUser!").isDisplayed()
        }
        composeTestRule.onNodeWithText("Settings").performClick()
        composeTestRule.waitUntil(timeoutMillis = 5000) {
            composeTestRule.onNodeWithText("Profile Settings").isDisplayed()
        }

        // Test updating username
        composeTestRule.onNodeWithText("Username").performTextInput("UpdatedUser")
        composeTestRule.onNodeWithText("Username").assertTextContains("UpdatedUser")

        // Test toggling switches
        composeTestRule.onNodeWithText("Enable Bluetooth").performClick()
        composeTestRule.onNodeWithText("Enable Wi-Fi Direct").performClick()
        composeTestRule.onNodeWithText("Require PIN Lock").performClick()
        composeTestRule.onNodeWithText("Auto Delete Old Messages").performClick()
        composeTestRule.onNodeWithText("Enable Notifications").performClick()
        composeTestRule.onNodeWithText("Notification Sound").performClick()

        // Test updating numeric fields
        composeTestRule.onNodeWithText("Max Hops").performTextInput("15")
        composeTestRule.onNodeWithText("Max Hops").assertTextContains("15")
        composeTestRule.onNodeWithText("Message Retention Days").performTextInput("60")
        composeTestRule.onNodeWithText("Message Retention Days").assertTextContains("60")

        // 4. Test navigation back to Home
        composeTestRule.onNodeWithText("Home").performClick()
        composeTestRule.waitUntil(timeoutMillis = 5000) {
            composeTestRule.onNodeWithText("Welcome, UpdatedUser!").isDisplayed()
        }

        // 5. Test ChatScreen functionality
        composeTestRule.onNodeWithText("DummyContact").performClick()
        composeTestRule.waitUntil(timeoutMillis = 5000) {
            composeTestRule.onNodeWithText("Message").isDisplayed()
        }
        val testMessage = "Hello, DummyContact!"
        composeTestRule.onNodeWithText("Message").performTextInput(testMessage)
        composeTestRule.onNodeWithText("Send").performClick()

        composeTestRule.waitUntil(timeoutMillis = 5000) {
            composeTestRule.onNodeWithText(testMessage).isDisplayed()
        }

        // 6. Navigate back to Home from ChatScreen
        composeTestRule.activityRule.scenario.onActivity { activity: MainActivity ->
            activity.onBackPressed() // Go back from ChatScreen
        }
        composeTestRule.waitUntil(timeoutMillis = 5000) {
            composeTestRule.onNodeWithText("Welcome, UpdatedUser!").isDisplayed()
        }
    }
}
