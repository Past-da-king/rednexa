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

    Column(modifier = Modifier.fillMaxSize().padding(16.dp)) {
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

        Spacer(modifier = Modifier.height(16.dp))

        Row(modifier = Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Button(onClick = { discoveryViewModel.startDiscovery() }, modifier = Modifier.weight(1f)) {
                Text("Rescan")
            }
            Spacer(modifier = Modifier.padding(horizontal = 8.dp))
            Button(onClick = { 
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
            }, modifier = Modifier.weight(1f)) {
                Text("Show My QR")
            }
            Spacer(modifier = Modifier.padding(horizontal = 8.dp))
            Button(onClick = { navController.navigate(Screen.QrScan.route) }, modifier = Modifier.weight(1f)) {
                Text("Scan QR")
            }
        }

        if (showQrCode && qrBitmap != null) {
            Spacer(modifier = Modifier.height(16.dp))
            Card(modifier = Modifier.fillMaxWidth().padding(16.dp)) {
                Column(modifier = Modifier.padding(16.dp).fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally) {
                    Text("Scan this QR code to connect", style = MaterialTheme.typography.titleMedium)
                    Spacer(modifier = Modifier.height(8.dp))
                    Image(bitmap = qrBitmap!!.asImageBitmap(), contentDescription = "My QR Code", modifier = Modifier.size(200.dp))
                    Spacer(modifier = Modifier.height(8.dp))
                    Button(onClick = { showQrCode = false }) {
                        Text("Hide QR")
                    }
                }
            }
        }
    }
}

@Composable
fun PeerItem(peer: PeerInfo, onClick: (PeerInfo) -> Unit) {
    Card(
        modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp).clickable { onClick(peer) },
    ) {
        Column(modifier = Modifier.padding(16.dp)) {
            Text("Username: ${peer.username}", style = MaterialTheme.typography.titleSmall)
            Text("User ID: ${peer.userId}", style = MaterialTheme.typography.bodySmall)
            Text("Connection Type: ${peer.connectionType}", style = MaterialTheme.typography.bodySmall)
            Text("Last Seen: ${peer.lastSeen}", style = MaterialTheme.typography.bodySmall)
        }
    }
}