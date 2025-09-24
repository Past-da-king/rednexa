package com.example.rednexa.ui.composables

import android.widget.Toast
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Check
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.navigation.NavController
import com.example.rednexa.NexaApplication
import com.example.rednexa.model.Contact
import com.example.rednexa.ui.Screen
import com.example.rednexa.viewmodel.CreateChannelViewModel
import kotlinx.coroutines.launch

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun CreateChannelScreen(navController: NavController) {
    val context = LocalContext.current
    val nexaApp = context.applicationContext as NexaApplication
    val createChannelViewModel: CreateChannelViewModel = viewModel(factory = CreateChannelViewModel.provideFactory(nexaApp.channelManager, nexaApp.contactRepository))
    val uiState by createChannelViewModel.uiState.collectAsState()

    var channelName by remember { mutableStateOf("") }
    var channelDescription by remember { mutableStateOf("") }
    var isPublic by remember { mutableStateOf(true) }
    val selectedMembers = remember { mutableStateListOf<String>() }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("Create New Channel") },
                navigationIcon = {
                    IconButton(onClick = { navController.popBackStack() }) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back")
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = MaterialTheme.colorScheme.primary,
                    titleContentColor = MaterialTheme.colorScheme.onPrimary,
                    navigationIconContentColor = MaterialTheme.colorScheme.onPrimary
                )
            )
        }
    ) { paddingValues ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(paddingValues)
                .padding(16.dp)
        ) {
            OutlinedTextField(
                value = channelName,
                onValueChange = { channelName = it },
                label = { Text("Channel Name") },
                modifier = Modifier.fillMaxWidth()
            )
            Spacer(modifier = Modifier.height(8.dp))
            OutlinedTextField(
                value = channelDescription,
                onValueChange = { channelDescription = it },
                label = { Text("Description (Optional)") },
                modifier = Modifier.fillMaxWidth()
            )
            Spacer(modifier = Modifier.height(8.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("Public Channel")
                Spacer(modifier = Modifier.weight(1f))
                Switch(checked = isPublic, onCheckedChange = { isPublic = it })
            }
            Spacer(modifier = Modifier.height(16.dp))

            Text("Invite Members:", style = MaterialTheme.typography.titleMedium)
            Spacer(modifier = Modifier.height(8.dp))

            LazyColumn(modifier = Modifier.weight(1f)) {
                items(uiState.contacts) { contact ->
                    MemberSelectionItem(contact = contact, isSelected = selectedMembers.contains(contact.userId)) {
                        if (selectedMembers.contains(contact.userId)) {
                            selectedMembers.remove(contact.userId)
                        } else {
                            selectedMembers.add(contact.userId)
                        }
                    }
                }
            }

            Spacer(modifier = Modifier.height(16.dp))

            Button(
                onClick = {
                    if (channelName.isNotBlank()) {
                        createChannelViewModel.createChannel(
                            channelName,
                            channelDescription.ifBlank { null },
                            selectedMembers.toList(),
                            isPublic
                        ) {
                            navController.popBackStack(Screen.Home.route, false)
                        }
                    } else {
                        Toast.makeText(context, "Channel name cannot be empty", Toast.LENGTH_SHORT).show()
                    }
                },
                modifier = Modifier.fillMaxWidth()
            ) {
                Text("Create Channel")
            }
        }
    }
}

@Composable
fun MemberSelectionItem(contact: Contact, isSelected: Boolean, onToggle: () -> Unit) {
    Card(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 4.dp)
            .clickable { onToggle() },
        colors = CardDefaults.cardColors(containerColor = if (isSelected) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surfaceVariant)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(16.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Text(contact.username, style = MaterialTheme.typography.bodyLarge)
            if (isSelected) {
                Icon(Icons.Default.Check, contentDescription = "Selected", tint = MaterialTheme.colorScheme.onPrimaryContainer)
            }
        }
    }
}