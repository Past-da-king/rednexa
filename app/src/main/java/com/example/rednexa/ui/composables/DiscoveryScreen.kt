package com.example.rednexa.ui.composables

import android.Manifest
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.asImageBitmap

import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.navigation.NavController
import androidx.navigation.compose.currentBackStackEntryAsState
import com.example.rednexa.NexaApplication
import com.example.rednexa.discovery.PeerInfo
import com.example.rednexa.ui.Screen
import com.example.rednexa.ui.composables.BottomNav
import com.example.rednexa.viewmodel.DiscoveryViewModel
import kotlinx.coroutines.launch
import java.io.File

import android.content.Intent
import android.provider.Settings
import android.widget.Toast

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun DiscoveryScreen(navController: NavController) {
    val context = LocalContext.current
    val nexaApp = context.applicationContext as NexaApplication
    val scope = rememberCoroutineScope()
    val discoveryViewModel: DiscoveryViewModel = viewModel(factory = DiscoveryViewModel.provideFactory(nexaApp.discoveryManager, nexaApp.channelRepository))
    val uiState by discoveryViewModel.uiState.collectAsState()

    var showQrCode by remember { mutableStateOf(false) }
    var qrBitmap by remember { mutableStateOf<Bitmap?>(null) }
    var showLocationDialog by remember { mutableStateOf(false) }

    val requiredPermissions = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
        arrayOf(
            Manifest.permission.BLUETOOTH_SCAN,
            Manifest.permission.BLUETOOTH_ADVERTISE,
            Manifest.permission.BLUETOOTH_CONNECT,
            Manifest.permission.ACCESS_FINE_LOCATION,
            Manifest.permission.NEARBY_WIFI_DEVICES
        )
    } else {
        arrayOf(
            Manifest.permission.BLUETOOTH,
            Manifest.permission.BLUETOOTH_ADMIN,
            Manifest.permission.ACCESS_FINE_LOCATION,
            Manifest.permission.ACCESS_COARSE_LOCATION,
            Manifest.permission.ACCESS_WIFI_STATE,
            Manifest.permission.CHANGE_WIFI_STATE
        )
    }

    val requestPermissionsLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { permissions ->
        if (permissions.all { it.value }) {
            if (!nexaApp.connectionManager.isLocationEnabled()) {
                showLocationDialog = true
            } else {
                discoveryViewModel.startDiscovery()
            }
        } else {
            Toast.makeText(context, "Permissions denied. Nearby Connections may not work.", Toast.LENGTH_LONG).show()
        }
    }

    LaunchedEffect(Unit) {
        val missingPermissions = requiredPermissions.filter {
            ContextCompat.checkSelfPermission(context, it) != PackageManager.PERMISSION_GRANTED
        }
        if (missingPermissions.isNotEmpty()) {
            requestPermissionsLauncher.launch(missingPermissions.toTypedArray())
        } else {
            if (!nexaApp.connectionManager.isLocationEnabled()) {
                showLocationDialog = true
            } else {
                discoveryViewModel.startDiscovery()
            }
        }
    }

    if (showLocationDialog) {
        LocationPermissionDialog(onDismiss = { showLocationDialog = false }) {
            val intent = Intent(Settings.ACTION_LOCATION_SOURCE_SETTINGS)
            context.startActivity(intent)
            showLocationDialog = false
        }
    }
    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("Discovery") },
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = MaterialTheme.colorScheme.primary,
                    titleContentColor = MaterialTheme.colorScheme.onPrimary
                )
            )
        },
        bottomBar = { BottomNav(navController) }
    ) { paddingValues ->
        Column(modifier = Modifier.fillMaxSize().padding(paddingValues).padding(16.dp)) {
            Text("Nearby Peers", style = MaterialTheme.typography.headlineMedium)
            Spacer(modifier = Modifier.height(8.dp))

            if (uiState.isLoading) {
                Text("Scanning for peers...")
            } else if (uiState.error != null) {
                Text("Error: ${uiState.error}")
            } else {
                LazyColumn() {
                    items(uiState.nearbyPeers) { peer ->
                        PeerItem(peer = peer) { selectedPeer ->
                            discoveryViewModel.connectToPeer(selectedPeer)
                        }
                    }
                }

                Spacer(modifier = Modifier.height(16.dp))

                Text("Discoverable Public Channels", style = MaterialTheme.typography.headlineMedium)
                Spacer(modifier = Modifier.height(8.dp))

                if (uiState.discoverablePublicChannels.isEmpty()) {
                    Text("No public channels discovered yet.")
                } else {
                    LazyColumn() {
                        items(uiState.discoverablePublicChannels) { channel ->
                            PublicChannelItem(channel = channel) { selectedChannel ->
                                navController.navigate(Screen.Chat.createRoute(selectedChannel.id, isChannel = true))
                            }
                        }
                    }
                }
            }

            if (showQrCode && qrBitmap != null) {
                QrCodeDisplay(qrBitmap!!) { showQrCode = false }
            }

            Spacer(modifier = Modifier.height(16.dp))
            Row(
                modifier = Modifier.fillMaxWidth().padding(horizontal = 8.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp), // Use spacedBy for consistent spacing
                verticalAlignment = Alignment.CenterVertically
            ) {
                DiscoveryButton(icon = Icons.Filled.Refresh, text = "Rescan") { discoveryViewModel.startDiscovery() }
                DiscoveryButton(icon = Icons.Filled.QrCode, text = "My QR") {
                    scope.launch {
                        val currentUser = nexaApp.userRepository.getUser()
                        if (currentUser != null) {
                            qrBitmap = nexaApp.discoveryManager.generateConnectionQR(
                                userId = currentUser.id,
                                username = currentUser.username,
                                publicKey = currentUser.publicKey,
                                signingPublicKey = currentUser.signingPublicKey
                            )
                            showQrCode = true
                        }
                    }
                }
                DiscoveryButton(icon = Icons.Filled.QrCodeScanner, text = "Scan QR") { navController.navigate(Screen.QrScan.route) }
            }
        }
    }
}



@Composable
fun DiscoveryButton(icon: ImageVector, text: String, onClick: () -> Unit) {
    OutlinedButton(
        onClick = onClick,
        modifier = Modifier.height(48.dp), // Make buttons take equal width
        contentPadding = PaddingValues(horizontal = 8.dp)
    ) {
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Icon(icon, contentDescription = text, modifier = Modifier.size(24.dp))
            Text(text, style = MaterialTheme.typography.labelSmall, maxLines = 1)
        }
    }
}

@Composable
fun QrCodeDisplay(bitmap: Bitmap, onDismiss: () -> Unit) {
    Spacer(modifier = Modifier.height(24.dp))
    Card(
        modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp),
        elevation = CardDefaults.cardElevation(4.dp)
    ) {
        Column(
            modifier = Modifier.padding(24.dp).fillMaxWidth(),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Text("Scan this QR code to connect", style = MaterialTheme.typography.titleMedium, modifier = Modifier.padding(bottom = 16.dp))
            Image(bitmap = bitmap.asImageBitmap(), contentDescription = "My QR Code", modifier = Modifier.size(250.dp))
            Spacer(modifier = Modifier.height(16.dp))
            Button(onClick = onDismiss) {
                Text("Hide QR")
            }
        }
    }
}

@Composable
fun PeerItem(peer: PeerInfo, onConnectClick: (PeerInfo) -> Unit) {
    val context = LocalContext.current
    val nexaApp = context.applicationContext as NexaApplication
    val memoryManager = remember { nexaApp.memoryManager }

    val profileBitmap: Bitmap? = remember(peer.profilePicture) {
        peer.profilePicture?.let { filePath ->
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
        modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp),
        elevation = CardDefaults.cardElevation(2.dp)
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
                    contentScale = ContentScale.Crop
                )
            } else {
                Icon(
                    imageVector = Icons.Filled.People, // Generic peer icon
                    contentDescription = "Peer Icon",
                    modifier = Modifier.padding(end = 12.dp).size(24.dp)
                )
            }
            Spacer(modifier = Modifier.width(12.dp))
            Column() {
                Text(peer.username, style = MaterialTheme.typography.titleMedium)
                Text("ID: ${peer.userId.take(8)}...", style = MaterialTheme.typography.bodySmall)
                Text("Last seen: ${formatTimestamp(peer.lastSeen)}", style = MaterialTheme.typography.bodySmall)
            }
            Button(onClick = { onConnectClick(peer) }) {
                Text("Connect")
            }
        }
    }
}

@Composable
fun LocationPermissionDialog(onDismiss: () -> Unit, onEnableLocation: () -> Unit) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Location Services Required") },
        text = { Text("Nearby Connections requires Location Services to be enabled for peer discovery. Please enable them in your device settings.") },
        confirmButton = {
            Button(onClick = onEnableLocation) {
                Text("Enable Location Services")
            }
        },
        dismissButton = {
            Button(onClick = onDismiss) {
                Text("Dismiss")
            }
        }
    )
}

@Composable
fun formatTimestamp(timestamp: Long): String {
    val now = System.currentTimeMillis()
    val diff = now - timestamp

    return when {
        diff < 60 * 1000 -> "Just now"
        diff < 60 * 60 * 1000 -> "${diff / (60 * 1000)} minutes ago"
        diff < 24 * 60 * 60 * 1000 -> "${diff / (60 * 60 * 1000)} hours ago"
        else -> "${diff / (24 * 60 * 60 * 1000)} days ago"
    }
}

@Composable
fun PublicChannelItem(channel: com.example.rednexa.model.Channel, onClick: (com.example.rednexa.model.Channel) -> Unit) {
    Card(
        modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp).clickable { onClick(channel) },
        elevation = CardDefaults.cardElevation(2.dp)
    ) {
        Row(
            modifier = Modifier.padding(16.dp).fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Icon(
                imageVector = Icons.Filled.Public, // Public channel icon
                contentDescription = "Public Channel Icon",
                modifier = Modifier.padding(end = 12.dp).size(24.dp)
            )
            Spacer(modifier = Modifier.width(12.dp))
            Column() {
                Text(channel.name, style = MaterialTheme.typography.titleMedium)
                Text(channel.description ?: "No description", style = MaterialTheme.typography.bodySmall)
            }
            Button(onClick = { onClick(channel) }) {
                Text("View")
            }
        }
    }
}