package com.example.rednexa.ui.composables

import android.Manifest
import android.content.pm.PackageManager
import android.media.MediaPlayer
import android.media.MediaRecorder
import android.os.Build
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AttachFile
import androidx.compose.material.icons.filled.Mic
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Send
import androidx.compose.material.icons.filled.Stop
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.navigation.NavController
import com.example.rednexa.NexaApplication
import com.example.rednexa.model.Message
import com.example.rednexa.model.MessageType
import com.example.rednexa.utils.VoicePlayer
import com.example.rednexa.utils.VoiceRecorder
import com.example.rednexa.viewmodel.ChatViewModel
import kotlinx.coroutines.launch
import java.io.File
import java.util.UUID

@OptIn(ExperimentalFoundationApi::class)
@Composable
fun ChatScreen(navController: NavController, chatId: String?) {
    requireNotNull(chatId) { "chatId is required" }

    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val messageRepository = remember { NexaApplication.getMessageRepository() } as com.example.rednexa.data.MessageRepository
    val userRepository = remember { NexaApplication.getUserRepository() } as com.example.rednexa.data.UserRepository
    val messageRouter = remember { NexaApplication.getMessageRouter() } as com.example.rednexa.messaging.MessageRouter

    val chatViewModel: ChatViewModel = viewModel(factory = ChatViewModel.provideFactory(messageRepository, userRepository, messageRouter, chatId))
    val uiState by chatViewModel.uiState.collectAsState()

    var messageInput by remember { mutableStateOf("") }
    
    // Voice recording state
    val voiceRecorder = remember { VoiceRecorder(context) }
    var isRecording by remember { mutableStateOf(false) }
    var recordedFilePath by remember { mutableStateOf<String?>(null) }
    var isPlaying by remember { mutableStateOf(false) }
    val voicePlayer = remember { VoicePlayer(context) }
    var currentPosition by remember { mutableStateOf(0) }
    var duration by remember { mutableStateOf(0) }
    
    // Permission launcher
    val requestPermissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions()
    ) { permissions ->
        val allGranted = permissions.values.all { it }
        if (!allGranted) {
            Toast.makeText(context, "Permissions required for voice messaging", Toast.LENGTH_LONG).show()
        }
    }
    
    // Check and request permissions
    DisposableEffect(Unit) {
        val permissions = mutableListOf(
            Manifest.permission.RECORD_AUDIO
        )
        
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            permissions.add(Manifest.permission.POST_NOTIFICATIONS)
        }
        
        val missingPermissions = permissions.filter {
            ContextCompat.checkSelfPermission(context, it) != PackageManager.PERMISSION_GRANTED
        }
        
        if (missingPermissions.isNotEmpty()) {
            requestPermissionLauncher.launch(missingPermissions.toTypedArray())
        }
        
        onDispose {
            voiceRecorder.release()
            voicePlayer.release()
        }
    }

    Column(modifier = Modifier.fillMaxSize()) {
        LazyColumn(
            modifier = Modifier.weight(1f).fillMaxWidth().padding(8.dp),
            reverseLayout = true // Show latest messages at the bottom
        ) {
            items(uiState.messages) { message ->
                MessageBubble(
                    message = message,
                    isCurrentUser = message.senderId == uiState.currentUserId,
                    voicePlayer = voicePlayer,
                    isPlaying = isPlaying,
                    currentPosition = currentPosition,
                    duration = duration,
                    onPlayPause = { filePath ->
                        if (isPlaying) {
                            voicePlayer.pausePlayback()
                            isPlaying = false
                        } else {
                            if (voicePlayer.playVoiceMessage(filePath)) {
                                isPlaying = true
                                // Update position periodically
                                scope.launch {
                                    while (isPlaying) {
                                        kotlinx.coroutines.delay(100)
                                        currentPosition = voicePlayer.getCurrentPosition()
                                        duration = voicePlayer.getDuration()
                                    }
                                }
                            }
                        }
                    }
                )
            }
        }

        // Voice recording indicator
        if (isRecording) {
            RecordingIndicator()
        }
        
        // Recorded voice message preview
        recordedFilePath?.let { filePath ->
            VoiceMessagePreview(
                filePath = filePath,
                onCancel = {
                    File(filePath).delete()
                    recordedFilePath = null
                },
                onSend = {
                    if (uiState.currentUserId != null) {
                        val message = Message(
                            id = UUID.randomUUID().toString(),
                            senderId = uiState.currentUserId!!,
                            recipientId = chatId,
                            content = "[Voice Message]",
                            type = MessageType.VOICE,
                            timestamp = System.currentTimeMillis(),
                            hops = 0,
                            isDelivered = false,
                            filePath = filePath,
                            signature = "" // Will be signed by MessageRouter
                        )
                        scope.launch {
                            chatViewModel.sendMessage(message)
                            recordedFilePath = null
                        }
                    }
                }
            )
        }

        Row(modifier = Modifier.fillMaxWidth().padding(8.dp)) {
            // Voice message button
            Button(
                onClick = {
                    if (!isRecording) {
                        // Check permission first
                        if (ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED) {
                            if (voiceRecorder.startRecording()) {
                                isRecording = true
                                recordedFilePath = null
                            } else {
                                Toast.makeText(context, "Failed to start recording", Toast.LENGTH_SHORT).show()
                            }
                        } else {
                            Toast.makeText(context, "Microphone permission required", Toast.LENGTH_LONG).show()
                        }
                    } else {
                        val filePath = voiceRecorder.stopRecording()
                        if (filePath != null) {
                            recordedFilePath = filePath
                        } else {
                            Toast.makeText(context, "Recording failed", Toast.LENGTH_SHORT).show()
                        }
                        isRecording = false
                    }
                },
                modifier = Modifier.padding(end = 8.dp),
                colors = if (isRecording) {
                    ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.error)
                } else {
                    ButtonDefaults.buttonColors()
                }
            ) {
                Icon(
                    imageVector = if (isRecording) Icons.Default.Stop else Icons.Default.Mic,
                    contentDescription = if (isRecording) "Stop recording" else "Record voice message"
                )
            }
            
            OutlinedTextField(
                value = messageInput,
                onValueChange = { messageInput = it },
                label = { Text("Message") },
                modifier = Modifier.weight(1f)
            )
            Button(
                onClick = {
                    if (messageInput.isNotBlank() && uiState.currentUserId != null) {
                        val message = Message(
                            id = UUID.randomUUID().toString(),
                            senderId = uiState.currentUserId!!,
                            recipientId = chatId,
                            content = messageInput,
                            type = MessageType.TEXT,
                            timestamp = System.currentTimeMillis(),
                            hops = 0,
                            isDelivered = false,
                            filePath = null,
                            signature = "" // Will be signed by MessageRouter
                        )
                        scope.launch {
                            chatViewModel.sendMessage(message)
                            messageInput = ""
                        }
                    }
                },
                modifier = Modifier.padding(start = 8.dp)
            ) {
                Icon(imageVector = Icons.Default.Send, contentDescription = "Send")
            }
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
fun MessageBubble(
    message: Message,
    isCurrentUser: Boolean,
    voicePlayer: VoicePlayer? = null,
    isPlaying: Boolean = false,
    currentPosition: Int = 0,
    duration: Int = 0,
    onPlayPause: ((String) -> Unit)? = null
) {
    val backgroundColor = if (isCurrentUser) {
        MaterialTheme.colorScheme.primary
    } else {
        MaterialTheme.colorScheme.secondaryContainer
    }
    
    val textColor = if (isCurrentUser) {
        MaterialTheme.colorScheme.onPrimary
    } else {
        MaterialTheme.colorScheme.onSecondaryContainer
    }

    Box(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 4.dp)
    ) {
        Card(
            modifier = Modifier
                .width(280.dp)
                .align(if (isCurrentUser) Alignment.CenterEnd else Alignment.CenterStart),
            colors = CardDefaults.cardColors(containerColor = backgroundColor)
        ) {
            Column(modifier = Modifier.padding(12.dp)) {
                when (message.type) {
                    MessageType.TEXT -> {
                        Text(
                            text = message.content,
                            color = textColor,
                            style = MaterialTheme.typography.bodyLarge
                        )
                    }
                    MessageType.VOICE -> {
                        VoiceMessagePlayer(
                            filePath = message.filePath ?: "",
                            isPlaying = isPlaying,
                            currentPosition = currentPosition,
                            duration = duration,
                            onPlayPause = { onPlayPause?.invoke(message.filePath ?: "") }
                        )
                    }
                    MessageType.IMAGE -> {
                        Text(
                            text = "[Image Message]",
                            color = textColor,
                            style = MaterialTheme.typography.bodyLarge
                        )
                    }
                    MessageType.VIDEO -> {
                        Text(
                            text = "[Video Message]",
                            color = textColor,
                            style = MaterialTheme.typography.bodyLarge
                        )
                    }
                    MessageType.FILE -> {
                        Text(
                            text = "[File Message]",
                            color = textColor,
                            style = MaterialTheme.typography.bodyLarge
                        )
                    }
                }
                Spacer(modifier = Modifier.height(4.dp))
                Box(modifier = Modifier.fillMaxWidth()) {
                    Text(
                        text = android.text.format.DateFormat.format("HH:mm", message.timestamp).toString(),
                        color = textColor.copy(alpha = 0.7f),
                        style = MaterialTheme.typography.bodySmall,
                        modifier = Modifier.align(Alignment.CenterEnd)
                    )
                }
            }
        }
    }
}

@Composable
fun RecordingIndicator() {
    Card(
        modifier = Modifier
            .fillMaxWidth()
            .padding(8.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.error)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(12.dp),
            horizontalArrangement = Arrangement.Center,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Icon(
                imageVector = Icons.Default.Mic,
                contentDescription = "Recording",
                tint = MaterialTheme.colorScheme.onError
            )
            Spacer(modifier = Modifier.width(8.dp))
            Text(
                text = "Recording...",
                color = MaterialTheme.colorScheme.onError,
                style = MaterialTheme.typography.bodyLarge
            )
        }
    }
}

@Composable
fun VoiceMessagePreview(
    filePath: String,
    onCancel: () -> Unit,
    onSend: () -> Unit
) {
    Card(
        modifier = Modifier
            .fillMaxWidth()
            .padding(8.dp)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(12.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = "Voice Message",
                style = MaterialTheme.typography.bodyLarge,
                modifier = Modifier.weight(1f)
            )
            
            Row {
                Button(
                    onClick = onCancel,
                    colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.error)
                ) {
                    Text("Cancel")
                }
                
                Spacer(modifier = Modifier.width(8.dp))
                
                Button(
                    onClick = onSend
                ) {
                    Text("Send")
                }
            }
        }
    }
}

@Composable
fun VoiceMessagePlayer(
    filePath: String,
    isPlaying: Boolean,
    currentPosition: Int,
    duration: Int,
    onPlayPause: () -> Unit
) {
    Column {
        Text(
            text = "[Voice Message]",
            style = MaterialTheme.typography.bodyLarge
        )
        
        Spacer(modifier = Modifier.height(8.dp))
        
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Button(
                onClick = onPlayPause,
                modifier = Modifier.size(48.dp),
                shape = RoundedCornerShape(24.dp),
                contentPadding = ButtonDefaults.ButtonWithIconContentPadding
            ) {
                Icon(
                    imageVector = if (isPlaying) Icons.Default.Stop else Icons.Default.PlayArrow,
                    contentDescription = if (isPlaying) "Pause" else "Play"
                )
            }
            
            Spacer(modifier = Modifier.width(8.dp))
            
            // Simple progress bar
            Box(
                modifier = Modifier
                    .weight(1f)
                    .height(40.dp)
                    .background(Color.Gray)
            ) {
                if (duration > 0) {
                    val progress = currentPosition.toFloat() / duration.toFloat()
                    Box(
                        modifier = Modifier
                            .fillMaxHeight()
                            .fillMaxWidth(progress)
                            .background(MaterialTheme.colorScheme.primary)
                    )
                }
            }
            
            Spacer(modifier = Modifier.width(8.dp))
            
            // Duration text
            Text(
                text = "${(currentPosition / 1000)}s/${(duration / 1000)}s",
                style = MaterialTheme.typography.bodySmall,
                fontSize = 12.sp
            )
        }
    }
}