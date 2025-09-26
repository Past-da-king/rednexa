package com.example.rednexa.ui

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.navigation.NavType
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.rememberNavController
import androidx.navigation.navArgument
import com.example.rednexa.NexaApplication
import com.example.rednexa.ui.composables.*
import com.example.rednexa.ui.composables.FeedScreen

sealed class Screen(val route: String) {
    object Friends : Screen("friends")
    object Chat : Screen("chat/{chatId}/{isChannel}") {
        fun createRoute(chatId: String, isChannel: Boolean) = "chat/$chatId/$isChannel"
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
    object Groups : Screen("groups")
    object Channels : Screen("channels")
    object Feed : Screen("feed")
    object PostDetails : Screen("post_details/{postId}") {
        fun createRoute(postId: String) = "post_details/$postId"
    }
    object ContactSelection : Screen("contact_selection/{chatId}") {
        fun createRoute(chatId: String) = "contact_selection/$chatId"
    }
}

@Composable
fun AppNavigation() {
    val navController = rememberNavController()
    var startDestination by remember { mutableStateOf(Screen.Loading.route) } // Initial loading state

    val context = LocalContext.current
    val userRepository = remember { (context.applicationContext as NexaApplication).userRepository }

    LaunchedEffect(Unit) {
        val currentUser = userRepository.getUser()
        startDestination = if (currentUser != null) {
            Screen.Friends.route
        } else {
            Screen.CreateUser.route
        }
    }

    if (startDestination == Screen.Loading.route) {
        // Show a loading indicator or splash screen while determining the start destination
        return
    }

    NavHost(navController = navController, startDestination = startDestination) {
        composable(Screen.CreateUser.route) {
            CreateUserScreen(navController = navController)
        }
        composable(Screen.Friends.route) {
            FriendsScreen(navController = navController)
        }
        composable(
            route = Screen.Chat.route,
            arguments = listOf(
                navArgument("chatId") { type = NavType.StringType },
                navArgument("isChannel") { type = NavType.BoolType }
            )
        ) {
            val chatId = it.arguments?.getString("chatId")
            val isChannel = it.arguments?.getBoolean("isChannel") ?: false
            ChatScreen(navController = navController, chatId = chatId, isChannel = isChannel)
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
        composable(Screen.Groups.route) {
            // Assuming GroupsScreen will be created next
            GroupsScreen(navController = navController)
        }
        composable(Screen.Channels.route) {
            // Assuming ChannelsScreen will be created next
            ChannelsScreen(navController = navController)
        }
        composable(Screen.Feed.route) {
            FeedScreen(navController = navController)
        }
        composable(
            route = Screen.PostDetails.route,
            arguments = listOf(navArgument("postId") { type = NavType.StringType })
        ) {
            val postId = it.arguments?.getString("postId")
            if (postId != null) {
                PostDetailsScreen(navController = navController, postId = postId)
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
        composable(
            route = Screen.ContactSelection.route,
            arguments = listOf(navArgument("chatId") { type = NavType.StringType })
        ) {
            val chatId = it.arguments?.getString("chatId")
            if (chatId != null) {
                ContactSelectionScreen(navController = navController, chatId = chatId)
            }
        }
    }
}