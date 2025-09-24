package com.example.rednexa.ui

import androidx.compose.runtime.Composable
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.rememberNavController
import com.example.rednexa.ui.composables.ChatScreen
import com.example.rednexa.ui.composables.CreateUserScreen
import com.example.rednexa.ui.composables.DiscoveryScreen
import com.example.rednexa.ui.composables.HomeScreen
import com.example.rednexa.ui.composables.QrDisplayScreen
import com.example.rednexa.ui.composables.QrScanScreen
import com.example.rednexa.ui.composables.SettingsScreen
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import com.example.rednexa.NexaApplication
import com.example.rednexa.data.UserRepository
import com.example.rednexa.ui.composables.FullScreenImageViewer
import com.example.rednexa.ui.composables.VideoPlayerScreen
import androidx.navigation.NavType
import androidx.navigation.navArgument

import com.example.rednexa.ui.composables.CreateChannelScreen

import com.example.rednexa.ui.composables.ChannelDetailsScreen

sealed class Screen(val route: String) {
    object Home : Screen("home")
    object Chat : Screen("chat/{chatId}") {
        fun createRoute(chatId: String) = "chat/$chatId"
    }
    object Discovery : Screen("discovery")
    object Settings : Screen("settings")
    object QrScan : Screen("qr_scan")
    object QrDisplay : Screen("qr_display")
    object CreateUser : Screen("create_user")
    object Loading : Screen("loading")
    object FullScreenImageViewer : Screen("image/{imagePath}") {
        fun createRoute(imagePath: String) = "image/$imagePath"
    }
    object VideoPlayer : Screen("video/{videoPath}") {
        fun createRoute(videoPath: String) = "video/$videoPath"
    }
    object CreateChannel : Screen("create_channel")
    object ChannelDetails : Screen("channel_details/{channelId}") {
        fun createRoute(channelId: String) = "channel_details/$channelId"
    }
}

@Composable
fun AppNavigation() {
    val navController = rememberNavController()
    var startDestination by remember { mutableStateOf(Screen.Loading.route) } // Initial loading state

    val userRepository = remember { NexaApplication.getUserRepository() }

    LaunchedEffect(Unit) {
        val currentUser = userRepository.getUser()
        startDestination = if (currentUser != null) {
            Screen.Home.route
        } else {
            Screen.CreateUser.route
        }
    }

    if (startDestination == Screen.Loading.route) {
        // Show a loading indicator or splash screen while determining the start destination
        // For now, we'll just show an empty screen or a simple text
        // You might want to replace this with a proper splash screen composable
        return
    }

    NavHost(navController = navController, startDestination = startDestination) {
        composable(Screen.CreateUser.route) {
            CreateUserScreen(navController = navController)
        }
        composable(Screen.Home.route) {
            HomeScreen(navController = navController)
        }
        composable(Screen.Chat.route) {
            val chatId = it.arguments?.getString("chatId")
            ChatScreen(navController = navController, chatId = chatId)
        }
        composable(Screen.Discovery.route) {
            DiscoveryScreen(navController = navController)
        }
        composable(Screen.Settings.route) {
            SettingsScreen(navController = navController)
        }
        composable(Screen.QrScan.route) {
            QrScanScreen(navController = navController)
        }
        composable(Screen.QrDisplay.route) {
            QrDisplayScreen(navController = navController)
        }
        composable(Screen.CreateChannel.route) {
            CreateChannelScreen(navController = navController)
        }
        composable(
            route = Screen.ChannelDetails.route,
            arguments = listOf(navArgument("channelId") { type = NavType.StringType })
        ) {
            val channelId = it.arguments?.getString("channelId")
            if (channelId != null) {
                ChannelDetailsScreen(navController = navController, channelId = channelId)
            }
        }
        composable(
            route = Screen.FullScreenImageViewer.route,
            arguments = listOf(navArgument("imagePath") { type = NavType.StringType })
        ) {
            val imagePath = it.arguments?.getString("imagePath")
            if (imagePath != null) {
                FullScreenImageViewer(imagePath = imagePath)
            }
        }
        composable(
            route = Screen.VideoPlayer.route,
            arguments = listOf(navArgument("videoPath") { type = NavType.StringType })
        ) {
            val videoPath = it.arguments?.getString("videoPath")
            if (videoPath != null) {
                VideoPlayerScreen(videoPath = videoPath)
            }
        }
    }
}