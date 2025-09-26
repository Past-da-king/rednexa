package com.example.rednexa.ui.composables

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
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
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.painter.BitmapPainter
import androidx.compose.ui.res.painterResource
import com.example.rednexa.R
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.navigation.NavController
import com.example.rednexa.NexaApplication
import com.example.rednexa.settings.SettingsManager
import com.example.rednexa.viewmodel.SettingsViewModel
import java.io.ByteArrayOutputStream
import java.io.File

@Composable
fun SettingsScreen(navController: NavController) {
    val context = LocalContext.current
    val nexaApp = context.applicationContext as NexaApplication
    val settingsManager = remember { SettingsManager(context) }
    val settingsViewModel: SettingsViewModel = viewModel(factory = SettingsViewModel.provideFactory(nexaApp, nexaApp.userRepository, settingsManager))
    val uiState by settingsViewModel.uiState.collectAsState()
    val memoryManager = remember { nexaApp.memoryManager }

    val pickImageLauncher = rememberLauncherForActivityResult(ActivityResultContracts.GetContent()) { uri: Uri? ->
        uri?.let {
            val inputStream = context.contentResolver.openInputStream(it)
            val bitmap = BitmapFactory.decodeStream(inputStream)
            val byteArrayOutputStream = ByteArrayOutputStream()
            bitmap.compress(Bitmap.CompressFormat.PNG, 100, byteArrayOutputStream)
            val byteArray = byteArrayOutputStream.toByteArray()
            settingsViewModel.updateProfilePicture(byteArray)
        }
    }

    Column(
        modifier = Modifier.fillMaxSize().padding(16.dp).verticalScroll(rememberScrollState())
    ) {
        Text("Profile Settings", style = MaterialTheme.typography.headlineMedium)
        Spacer(modifier = Modifier.height(8.dp))
        HorizontalDivider(modifier = Modifier.fillMaxWidth())
        Spacer(modifier = Modifier.height(16.dp))

        // Profile Picture Display
        val profileBitmap: Bitmap? = remember(uiState.profilePicture) {
            uiState.profilePicture?.let { filePath ->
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

        Image(
            painter = if (profileBitmap != null) {
                BitmapPainter(profileBitmap.asImageBitmap())
            } else {
                painterResource(id = R.drawable.ic_launcher_foreground)
            },
            contentDescription = "Profile Picture",
            modifier = Modifier
                .size(96.dp)
                .clip(CircleShape)
                .clickable { pickImageLauncher.launch("image/*") }
                .align(Alignment.CenterHorizontally),
            contentScale = ContentScale.Crop
        )
        Spacer(modifier = Modifier.height(16.dp))

        OutlinedTextField(
            value = uiState.username,
            onValueChange = { settingsViewModel.updateUsername(it) },
            label = { Text("Username") },
            modifier = Modifier.fillMaxWidth()
        )
        Spacer(modifier = Modifier.height(8.dp))
        OutlinedButton(onClick = { pickImageLauncher.launch("image/*") }) {
            Text("Change Profile Picture")
        }

        Spacer(modifier = Modifier.height(24.dp))

        Text("Network Settings", style = MaterialTheme.typography.headlineMedium)
        Spacer(modifier = Modifier.height(8.dp))
        HorizontalDivider(modifier = Modifier.fillMaxWidth())
        Spacer(modifier = Modifier.height(16.dp))

        Row(modifier = Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Text("Online Status")
            Spacer(modifier = Modifier.weight(1f))
            Switch(
                checked = uiState.isOnline,
                onCheckedChange = { settingsViewModel.updateIsOnline(it) }
            )
        }

        OutlinedTextField(
            value = uiState.maxHops.toString(),
            onValueChange = { newValue ->
                settingsViewModel.updateMaxHops(newValue.toIntOrNull() ?: uiState.maxHops)
            },
            label = { Text("Max Hops") },
            modifier = Modifier.fillMaxWidth()
        )

        Spacer(modifier = Modifier.height(24.dp))

        Text("Privacy Settings", style = MaterialTheme.typography.headlineMedium)
        Spacer(modifier = Modifier.height(8.dp))
        HorizontalDivider(modifier = Modifier.fillMaxWidth())
        Spacer(modifier = Modifier.height(16.dp))

        Row(modifier = Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Text("Require PIN Lock")
            Spacer(modifier = Modifier.weight(1f))
            Switch(
                checked = uiState.requirePinLock,
                onCheckedChange = { settingsViewModel.updateRequirePinLock(it) }
            )
        }
        Row(modifier = Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Text("Auto Delete Old Messages")
            Spacer(modifier = Modifier.weight(1f))
            Switch(
                checked = uiState.autoDeleteOldMessages,
                onCheckedChange = { settingsViewModel.updateAutoDeleteOldMessages(it) }
            )
        }
        OutlinedTextField(
            value = uiState.messageRetentionDays.toString(),
            onValueChange = { newValue ->
                settingsViewModel.updateMessageRetentionDays(newValue.toIntOrNull() ?: uiState.messageRetentionDays)
            },
            label = { Text("Message Retention Days") },
            modifier = Modifier.fillMaxWidth()
        )

        Spacer(modifier = Modifier.height(24.dp))

        Text("Notification Settings", style = MaterialTheme.typography.headlineMedium)
        Spacer(modifier = Modifier.height(8.dp))
        HorizontalDivider(modifier = Modifier.fillMaxWidth())
        Spacer(modifier = Modifier.height(16.dp))

        Row(modifier = Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Text("Enable Notifications")
            Spacer(modifier = Modifier.weight(1f))
            Switch(
                checked = uiState.enableNotifications,
                onCheckedChange = { settingsViewModel.updateEnableNotifications(it) }
            )
        }
        Row(modifier = Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Text("Notification Sound")
            Spacer(modifier = Modifier.weight(1f))
            Switch(
                checked = uiState.notificationSound,
                onCheckedChange = { settingsViewModel.updateNotificationSound(it) }
            )
        }

        Spacer(modifier = Modifier.height(24.dp))

        FilledTonalButton(onClick = { settingsManager.requestBatteryOptimizationExemption() }) {
            Text("Request Battery Optimization Exemption")
        }
    }
}
