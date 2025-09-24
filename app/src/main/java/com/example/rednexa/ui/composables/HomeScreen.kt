package com.example.rednexa.ui.composables

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import androidx.compose.foundation.Image
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Group
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.People
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.navigation.NavController
import androidx.navigation.compose.currentBackStackEntryAsState
import com.example.rednexa.NexaApplication
import com.example.rednexa.viewmodel.HomeViewModel
import com.example.rednexa.ui.Screen
import java.io.File

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun HomeScreen(navController: NavController) {
    val context = LocalContext.current
    val nexaApp = context.applicationContext as NexaApplication
    val userRepository = remember { nexaApp.userRepository }
    val contactRepository = remember { nexaApp.contactRepository }
    val channelRepository = remember { nexaApp.channelRepository }
    val memoryManager = remember { nexaApp.memoryManager }

    val homeViewModel: HomeViewModel = viewModel(factory = HomeViewModel.provideFactory(userRepository, contactRepository, channelRepository))
    val uiState by homeViewModel.uiState.collectAsState()

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("Nexa") },
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = MaterialTheme.colorScheme.primary,
                    titleContentColor = MaterialTheme.colorScheme.onPrimary
                )
            )
        },
        bottomBar = { BottomNav(navController) },
        floatingActionButton = {
            Column(horizontalAlignment = Alignment.End) {
                FloatingActionButton(onClick = { navController.navigate(Screen.CreateChannel.route) }, modifier = Modifier.padding(bottom = 8.dp)) {
                    Icon(Icons.Filled.Add, "Create Channel")
                }
                FloatingActionButton(onClick = { navController.navigate(Screen.Discovery.route) }) {
                    Icon(Icons.Filled.People, "New Chat")
                }
            }
        }
    ) { paddingValues ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(paddingValues)
                .padding(16.dp)
        ) {
            if (uiState.isLoading) {
                Text("Loading...", style = MaterialTheme.typography.bodyLarge)
            } else if (uiState.error != null) {
                Text("Error: ${uiState.error}", color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodyLarge)
            } else {
                uiState.currentUser?.let { user ->
                    Text("Welcome, ${user.username}!", style = MaterialTheme.typography.headlineMedium)
                    Spacer(modifier = Modifier.height(16.dp))
                } ?: run {
                    Text("Welcome!", style = MaterialTheme.typography.headlineMedium)
                    Spacer(modifier = Modifier.height(16.dp))
                }

                Text("Contacts:", style = MaterialTheme.typography.titleMedium)
                Spacer(modifier = Modifier.height(8.dp))
                if (uiState.contacts.isEmpty()) {
                    Text("No contacts yet. Go to Discovery to find new peers!", style = MaterialTheme.typography.bodyMedium)
                } else {
                    LazyColumn(
                        modifier = Modifier.fillMaxWidth().weight(1f),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        items(uiState.contacts) { contact ->
                            val profileBitmap: Bitmap? = remember(contact.profilePicture) {
                                contact.profilePicture?.let { filePath ->
                                    try {
                                        val file = memoryManager.getMediaFile(File(filePath).name)
                                        if (file != null && file.exists()) {
                                            BitmapFactory.decodeFile(file.absolutePath)
                                        } else {
                                            null
                                        }
                                    } catch (e: Exception) {
                                        null
                                    }
                                }
                            }
                            Card(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clickable { navController.navigate(Screen.Chat.createRoute(contact.userId)) }
                            ) {
                                Row(
                                    modifier = Modifier.padding(16.dp).fillMaxWidth(),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    if (profileBitmap != null) {
                                        Image(
                                            bitmap = profileBitmap.asImageBitmap(),
                                            contentDescription = "Profile Picture",
                                            modifier = Modifier.size(40.dp).clip(CircleShape),
                                        )
                                    } else {
                                        Icon(Icons.Filled.People, contentDescription = "Contact Icon", modifier = Modifier.padding(end = 8.dp))
                                    }
                                    Spacer(modifier = Modifier.width(12.dp))
                                    Column {
                                        Text(contact.username, style = MaterialTheme.typography.titleSmall)
                                        Text("Last seen: ${contact.lastSeen}", style = MaterialTheme.typography.bodySmall)
                                    }
                                }
                            }
                        }
                    }
                }

                Spacer(modifier = Modifier.height(16.dp))
                HorizontalDivider()
                Spacer(modifier = Modifier.height(16.dp))

                Text("Channels:", style = MaterialTheme.typography.titleMedium)
                Spacer(modifier = Modifier.height(8.dp))
                if (uiState.channels.isEmpty()) {
                    Text("No channels yet. Create or join one!", style = MaterialTheme.typography.bodyMedium)
                } else {
                    LazyColumn(
                        modifier = Modifier.fillMaxWidth().weight(1f),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        items(uiState.channels) { channel ->
                            Card(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clickable { navController.navigate(Screen.ChannelDetails.createRoute(channel.id)) }
                            ) {
                                Row(
                                    modifier = Modifier.padding(16.dp).fillMaxWidth(),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Icon(Icons.Filled.Group, contentDescription = "Channel Icon", modifier = Modifier.padding(end = 8.dp))
                                    Column {
                                        Text(channel.name, style = MaterialTheme.typography.titleSmall)
                                        Text(channel.description ?: "No description", style = MaterialTheme.typography.bodySmall)
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}