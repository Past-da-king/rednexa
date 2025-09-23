package com.example.rednexa.ui

import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.isDisplayed
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.example.rednexa.MainActivity
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class AppNavigationTest {

    @get:Rule
    val composeTestRule = createAndroidComposeRule<MainActivity>()

    @Test
    fun appNavigationWorkflow() {
        // Wait for the initial screen to appear
        composeTestRule.waitUntil(timeoutMillis = 5000) {
            composeTestRule.onNodeWithText("Create Your Nexa Profile").isDisplayed()
        }

        // Verify initial screen is CreateUserScreen
        composeTestRule.onNodeWithText("Create Your Nexa Profile").assertExists()

        // Create a user
        composeTestRule.onNodeWithText("Username").performTextInput("TestUser")
        composeTestRule.onNodeWithText("Create Profile").performClick()

        // Wait for navigation to HomeScreen and user data to load
        composeTestRule.waitUntil(timeoutMillis = 5000) {
            composeTestRule.onNodeWithText("Welcome, TestUser!").isDisplayed()
        }

        // Verify navigation to HomeScreen
        composeTestRule.onNodeWithText("Welcome, TestUser!").assertExists()
        composeTestRule.onNodeWithText("Contacts:").assertExists()
        composeTestRule.onNodeWithText("Channels:").assertExists()

        // Navigate to DiscoveryScreen
        composeTestRule.onNodeWithText("Discovery").performClick()
        composeTestRule.onNodeWithText("Nearby Peers").assertExists()

        // Navigate back to HomeScreen
        composeTestRule.onNodeWithText("Home").performClick()
        composeTestRule.onNodeWithText("Welcome, TestUser!").assertExists()
    }
}