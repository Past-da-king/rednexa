package com.example.rednexa.ui.composables

import android.Manifest
import android.content.pm.PackageManager
import android.graphics.Bitmap
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.navigation.NavController
import com.example.rednexa.NexaApplication
import com.example.rednexa.R
import com.example.rednexa.discovery.PeerInfo
import com.example.rednexa.ui.Screen
import com.example.rednexa.viewmodel.DiscoveryViewModel
import kotlinx.coroutines.launch
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.material.icons.filled.Bluetooth
import androidx.compose.material.icons.filled.Wifi
import androidx.compose.material.icons.filled.People
import androidx.compose.material3.Scaffold
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Icon
import com.example.rednexa.network.ConnectionType
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.Icons
import androidx.compose.material3.BottomAppBar
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.QrCode
import androidx.compose.material.icons.filled.QrCodeScanner
import androidx.compose.material3.IconButton


@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun DiscoveryScreen(navController: NavController) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val discoveryViewModel: DiscoveryViewModel = viewModel(factory = DiscoveryViewModel.provideFactory(NexaApplication.getDiscoveryManager()))
    val uiState by discoveryViewModel.uiState.collectAsState()

    var showQrCode by remember { mutableStateOf(false) }
    var qrBitmap by remember { mutableStateOf<Bitmap?>(null) }

    val requiredPermissions = arrayOf(
        Manifest.permission.BLUETOOTH_SCAN,
        Manifest.permission.BLUETOOTH_ADVERTISE,
        Manifest.permission.BLUETOOTH_CONNECT,
        Manifest.permission.ACCESS_FINE_LOCATION,
        Manifest.permission.ACCESS_COARSE_LOCATION,
        Manifest.permission.NEARBY_WIFI_DEVICES // For Android 13+
    )

    val requestPermissionsLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { permissions ->
        if (permissions.all { it.value }) {
            discoveryViewModel.startDiscovery()
        } else {
            // Handle permission denial - maybe show a message or disable functionality
        }
    }

    LaunchedEffect(Unit) {
        val missingPermissions = requiredPermissions.filter {
            ContextCompat.checkSelfPermission(context, it) != PackageManager.PERMISSION_GRANTED
        }
        if (missingPermissions.isNotEmpty()) {
            requestPermissionsLauncher.launch(missingPermissions.toTypedArray())
        } else {
            discoveryViewModel.startDiscovery()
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
        bottomBar = {
            BottomAppBar(
                containerColor = MaterialTheme.colorScheme.primary,
                contentColor = MaterialTheme.colorScheme.onPrimary
            ) {
                val navBackStackEntry by navController.currentBackStackEntryAsState()
                val currentRoute = navBackStackEntry?.destination?.route

                // Home Button
                Column(
                    modifier = Modifier
                        .weight(1f)
                        .clickable { navController.navigate(Screen.Home.route) { popUpTo(Screen.Home.route) { inclusive = true } } },
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.Center
                ) {
                    Icon(Icons.Filled.Home, contentDescription = "Home")
                    Text("Home", style = MaterialTheme.typography.labelSmall)
                }

                // Discovery Button
                Column(
                    modifier = Modifier
                        .weight(1f)
                        .clickable { navController.navigate(Screen.Discovery.route) },
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.Center
                ) {
                    Icon(Icons.Filled.Search, contentDescription = "Discovery")
                    Text("Discovery", style = MaterialTheme.typography.labelSmall)
                }

                // Settings Button
                Column(
                    modifier = Modifier
                        .weight(1f)
                        .clickable { navController.navigate(Screen.Settings.route) },
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.Center
                ) {
                    Icon(Icons.Filled.Settings, contentDescription = "Settings")
                    Text("Settings", style = MaterialTheme.typography.labelSmall)
                }
            }
        }
    ) { paddingValues ->
        Column(modifier = Modifier.fillMaxSize().padding(paddingValues).padding(16.dp)) {
            Text("Nearby Peers", style = MaterialTheme.typography.headlineMedium)
            Spacer(modifier = Modifier.height(8.dp))

            if (uiState.isLoading) {
                Text("Scanning for peers...")
            } else if (uiState.error != null) {
                Text("Error: ${uiState.error}")
            } else {
                LazyColumn(modifier = Modifier.weight(1f)) {
                    items(uiState.nearbyPeers) { peer ->
                        PeerItem(peer = peer) {
                            // Handle connection initiation
                            scope.launch { 
                                discoveryViewModel.connectToPeer(peer.deviceAddress, peer.connectionType)
                            }
                        }
                    }
                }
            }

            if (showQrCode && qrBitmap != null) {
                Spacer(modifier = Modifier.height(24.dp))
                Card(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 8.dp),
                    elevation = CardDefaults.cardElevation(4.dp)
                ) {
                    Column(
                        modifier = Modifier
                            .padding(24.dp)
                            .fillMaxWidth(),
                        horizontalAlignment = Alignment.CenterHorizontally
                    ) {
                        Text(
                            "Scan this QR code to connect",
                            style = MaterialTheme.typography.titleMedium,
                            modifier = Modifier.padding(bottom = 16.dp)
                        )
                        Image(
                            bitmap = qrBitmap!!.asImageBitmap(),
                            contentDescription = "My QR Code",
                            modifier = Modifier.size(250.dp)
                        )
                        Spacer(modifier = Modifier.height(16.dp))
                        Button(onClick = { showQrCode = false }) {
                            Text("Hide QR")
                        }
                    }
                }
            }

            Spacer(modifier = Modifier.height(16.dp)) // Add spacer before buttons
            Row(
                modifier = Modifier.fillMaxWidth().padding(horizontal = 8.dp),
                horizontalArrangement = Arrangement.SpaceEvenly,
                verticalAlignment = Alignment.CenterVertically
            ) {
                IconButton(onClick = { discoveryViewModel.startDiscovery() }) {
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        Icon(Icons.Filled.Refresh, contentDescription = "Rescan")
                        Text("Rescan", style = MaterialTheme.typography.labelSmall)
                    }
                }
                IconButton(onClick = { 
                    scope.launch {
                        val currentUser = NexaApplication.getUserRepository().getUser()
                        if (currentUser != null) {
                            qrBitmap = NexaApplication.getDiscoveryManager().generateConnectionQR(
                                userId = currentUser.id,
                                username = currentUser.username,
                                publicKey = currentUser.publicKey,
                                signingPublicKey = currentUser.signingPublicKey
                            )
                            showQrCode = true
                        }
                    }
                }) {
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        Icon(Icons.Filled.QrCode, contentDescription = "Show My QR")
                        Text("My QR", style = MaterialTheme.typography.labelSmall)
                    }
                }
                IconButton(onClick = { navController.navigate(Screen.QrScan.route) }) {
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        Icon(Icons.Filled.QrCodeScanner, contentDescription = "Scan QR")
                        Text("Scan QR", style = MaterialTheme.typography.labelSmall)
                    }
                }
            }
        }
    }
}

@Composable
fun PeerItem(peer: PeerInfo, onConnectClick: (PeerInfo) -> Unit) {
    Card(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 4.dp)
            .clickable { /* No direct click action on card, use button */ },
        elevation = CardDefaults.cardElevation(2.dp)
    ) {
        Row(
            modifier = Modifier
                .padding(16.dp)
                .fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Icon(
                imageVector = when (peer.connectionType) {
                    ConnectionType.BLUETOOTH -> Icons.Filled.Bluetooth
                    ConnectionType.WIFI_DIRECT -> Icons.Filled.Wifi
                    else -> Icons.Filled.People // Fallback for any other unexpected type
                },
                contentDescription = "${peer.connectionType} Icon",
                modifier = Modifier.padding(end = 12.dp).size(24.dp)
            )
            Column(modifier = Modifier.weight(1f)) {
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