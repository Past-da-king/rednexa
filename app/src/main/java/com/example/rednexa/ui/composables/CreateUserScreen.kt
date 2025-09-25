package com.example.rednexa.ui.composables
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Scaffold
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.navigation.NavController
import com.example.rednexa.crypto.CryptoManager
import com.example.rednexa.storage.NexaDatabase
import com.example.rednexa.storage.UserEntity
import com.example.rednexa.ui.Screen
import kotlinx.coroutines.launch
import java.util.UUID

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun CreateUserScreen(navController: NavController) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val userDao = remember { NexaDatabase.getDatabase(context).userDao() }
    val cryptoManager = remember { CryptoManager(context) }

    var username by remember { mutableStateOf("") }
    var errorMessage by remember { mutableStateOf<String?>(null) }

    Column(
        modifier = Modifier.fillMaxSize().padding(16.dp),
        verticalArrangement = Arrangement.Center,
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Text("Create Your Nexa Profile", style = MaterialTheme.typography.headlineMedium)
        OutlinedTextField(
            value = username,
            onValueChange = { username = it },
            label = { Text("Username") },
            modifier = Modifier.fillMaxWidth().padding(vertical = 8.dp)
        )
        Button(
            onClick = {
                if (username.isNotBlank()) {
                    scope.launch {
                        try {
                            val userId = UUID.randomUUID().toString()
                            val encryptionKeyPair = cryptoManager.generateEncryptionKeyPair()
                            val signingKeyPair = cryptoManager.generateSigningKeyPair()

                            val user = UserEntity(
                                id = userId,
                                username = username,
                                profilePicture = null,
                                publicKey = encryptionKeyPair.first,
                                signingPublicKey = signingKeyPair.first,
                                createdAt = System.currentTimeMillis()
                            )
                            userDao.insertUser(user)
                            cryptoManager.ensureKeysExist() // Ensure keys are saved to EncryptedSharedPreferences
                            navController.navigate(Screen.Friends.route) {
                                popUpTo(Screen.CreateUser.route) { inclusive = true }
                            }
                        } catch (e: Exception) {
                            errorMessage = "Error creating user: ${e.localizedMessage}"
                        }
                    }
                } else {
                    errorMessage = "Username cannot be empty."
                }
            },
            modifier = Modifier.fillMaxWidth().padding(vertical = 8.dp)
        ) {
            Text("Create Profile")
        }
        errorMessage?.let { message ->
            Text(message, color = MaterialTheme.colorScheme.error)
        }
    }
}