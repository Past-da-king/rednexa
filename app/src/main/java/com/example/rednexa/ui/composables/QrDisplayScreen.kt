package com.example.rednexa.ui.composables

import android.graphics.Bitmap
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.navigation.NavController
import com.example.rednexa.NexaApplication
import com.example.rednexa.model.User
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

@Composable
fun QrDisplayScreen(navController: NavController) {
    var qrBitmap by remember { mutableStateOf<Bitmap?>(null) }
    val context = LocalContext.current
    val nexaApp = context.applicationContext as NexaApplication
    val userRepository = remember { nexaApp.userRepository }
    val discoveryManager = remember { nexaApp.discoveryManager }
    var currentUser by remember { mutableStateOf<User?>(null) }

    LaunchedEffect(Unit) {
        currentUser = userRepository.getUser()
        currentUser?.let {
            qrBitmap = withContext(Dispatchers.Default) {
                discoveryManager.generateConnectionQR(
                    userId = it.id,
                    username = it.username,
                    publicKey = it.publicKey,
                    signingPublicKey = it.signingPublicKey
                )
            }
        }
    }

    Column(
        modifier = Modifier.fillMaxSize().padding(16.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Text("Scan this QR code to connect", style = MaterialTheme.typography.headlineMedium)
        Spacer(modifier = Modifier.height(32.dp))

        qrBitmap?.let {
            Image(bitmap = it.asImageBitmap(), contentDescription = "My QR Code", modifier = Modifier.size(256.dp))
        } ?: run {
            Text("Generating QR Code...")
        }

        Spacer(modifier = Modifier.height(32.dp))

        Text("Your User ID: ${currentUser?.id ?: "Loading..."}", style = MaterialTheme.typography.bodyLarge)
        Text("Your Username: ${currentUser?.username ?: "Loading..."}", style = MaterialTheme.typography.bodyLarge)
    }
}