package com.example.rednexa.ui.composables

import android.Manifest
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import android.os.Build
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Send
import androidx.compose.material.icons.filled.AttachFile
import androidx.compose.material.icons.filled.Mic
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.People
import androidx.compose.material.icons.filled.Stop
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.navigation.NavController
import coil.compose.AsyncImage
import com.example.rednexa.NexaApplication
import com.example.rednexa.data.ContactRepository
import com.example.rednexa.model.Contact
import com.example.rednexa.model.Message
import com.example.rednexa.model.MessageType
import com.example.rednexa.ui.Screen
import com.example.rednexa.utils.VoicePlayer
import com.example.rednexa.utils.VoiceRecorder
import com.example.rednexa.viewmodel.ChatViewModel
import kotlinx.coroutines.launch
import java.io.File
import java.net.URLEncoder
import java.nio.charset.StandardCharsets

@OptIn(ExperimentalFoundationApi::class)
@Composable
fun ChatScreen(navController: NavController, chatId: String?) {
    requireNotNull(chatId) { "chatId is required" }

    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val nexaApp = context.applicationContext as NexaApplication
    val messageRepository = remember { nexaApp.messageRepository }
    val userRepository = remember { nexaApp.userRepository }
    val messageRouter = remember { nexaApp.messageRouter }
    val contactRepository = remember { nexaApp.contactRepository }

    val chatViewModel: ChatViewModel = viewModel(factory = ChatViewModel.provideFactory(messageRepository, userRepository, messageRouter, chatId))
    val uiState by chatViewModel.uiState.collectAsState()

    var messageInput by remember { mutableStateOf("") }
    var showAttachmentDialog by remember { mutableStateOf(false) }

    val voiceRecorder = remember { VoiceRecorder(context) }
    var isRecording by remember { mutableStateOf(false) }
    var recordedFilePath by remember { mutableStateOf<String?>(null) }
    var isPlaying by remember { mutableStateOf(false) }
    val voicePlayer = remember { VoicePlayer(context) }
    var currentPosition by remember { mutableStateOf(0) }
    var duration by remember { mutableStateOf(0) }

    val filePickerLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.GetContent()
    ) { uri: Uri? ->
        uri?.let {
            val mimeType = context.contentResolver.getType(it)
            val type = when {
                mimeType?.startsWith("image/") == true -> MessageType.IMAGE
                mimeType?.startsWith("video/") == true -> MessageType.VIDEO
                else -> MessageType.FILE
            }
            chatViewModel.sendMediaMessage(it, type)
        }
    }

    val requestPermissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions()
    ) { permissions ->
        val allGranted = permissions.values.all { it }
        if (!allGranted) {
            Toast.makeText(context, "Permissions required for this feature", Toast.LENGTH_LONG).show()
        }
    }

    DisposableEffect(Unit) {
        val permissions = mutableListOf(Manifest.permission.RECORD_AUDIO)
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
            reverseLayout = true
        ) {
            items(uiState.messages.reversed()) { message ->
                val senderContact by produceState<Contact?>(initialValue = null, message.senderId) {
                    value = contactRepository.getContactById(message.senderId)
                }
                MessageBubble(
                    message = message,
                    isCurrentUser = message.senderId == uiState.currentUserId,
                    senderProfilePicture = senderContact?.profilePicture,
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
                                scope.launch {
                                    while (isPlaying) {
                                        kotlinx.coroutines.delay(100)
                                        currentPosition = voicePlayer.getCurrentPosition()
                                        duration = voicePlayer.getDuration()
                                    }
                                }
                            }
                        }
                    },
                    navController = navController
                )
            }
        }

        if (isRecording) {
            RecordingIndicator()
        }

        recordedFilePath?.let { filePath ->
            VoiceMessagePreview(
                filePath = filePath,
                onCancel = {
                    File(filePath).delete()
                    recordedFilePath = null
                },
                onSend = {
                    chatViewModel.sendVoiceMessage(filePath, chatId)
                    recordedFilePath = null
                }
            )
        }

        if (showAttachmentDialog) {
            AttachmentTypeDialog(
                onDismiss = { showAttachmentDialog = false },
                onSelect = { type ->
                    showAttachmentDialog = false
                    filePickerLauncher.launch(type)
                }
            )
        }

        Row(modifier = Modifier.fillMaxWidth().padding(8.dp), verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = { showAttachmentDialog = true }) {
                Icon(Icons.Default.AttachFile, contentDescription = "Attach File")
            }

            IconButton(
                onClick = {
                    if (!isRecording) {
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
                colors = if (isRecording) {
                    IconButtonDefaults.iconButtonColors(containerColor = MaterialTheme.colorScheme.error) 
                } else {
                    IconButtonDefaults.iconButtonColors()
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
            IconButton(onClick = {
                if (messageInput.isNotBlank()) {
                    chatViewModel.sendTextMessage(messageInput, chatId)
                    messageInput = ""
                }
            }) {
                Icon(Icons.AutoMirrored.Filled.Send, contentDescription = "Send")
            }
        }
    }
}

@Composable
fun AttachmentTypeDialog(onDismiss: () -> Unit, onSelect: (String) -> Unit) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Select Attachment Type") },
        text = {
            Column {
                Text("Choose the type of file to send.", style = MaterialTheme.typography.bodyMedium)
            }
        },
        confirmButton = {
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceEvenly) {
                Button(onClick = { onSelect("image/*,video/*") }) {
                    Text("Image/Video")
                }
                Button(onClick = { onSelect("*/*") }) {
                    Text("File")
                }
            }
        },
        dismissButton = {
            Button(onClick = onDismiss) {
                Text("Cancel")
            }
        }
    )
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
fun MessageBubble(
    message: Message,
    isCurrentUser: Boolean,
    senderProfilePicture: String? = null,
    voicePlayer: VoicePlayer? = null,
    isPlaying: Boolean = false,
    currentPosition: Int = 0,
    duration: Int = 0,
    onPlayPause: ((String) -> Unit)? = null,
    navController: NavController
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

    val context = LocalContext.current
    val nexaApp = context.applicationContext as NexaApplication
    val memoryManager = remember { nexaApp.memoryManager }

    val profileBitmap: Bitmap? = remember(senderProfilePicture) {
        senderProfilePicture?.let { filePath ->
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

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 4.dp),
        horizontalArrangement = if (isCurrentUser) Arrangement.End else Arrangement.Start,
        verticalAlignment = Alignment.Bottom
    ) {
        if (!isCurrentUser) {
            if (profileBitmap != null) {
                Image(
                    bitmap = profileBitmap.asImageBitmap(),
                    contentDescription = "Sender Profile Picture",
                    modifier = Modifier.size(40.dp).clip(CircleShape),
                )
            } else {
                Icon(
                    imageVector = Icons.Filled.People, // Generic sender icon
                    contentDescription = "Sender Icon",
                    modifier = Modifier.size(40.dp).clip(CircleShape),
                )
            }
            Spacer(modifier = Modifier.width(8.dp))
        }

        Card(
            modifier = Modifier
                .widthIn(max = 280.dp),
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
                        AsyncImage(
                            model = message.filePath,
                            contentDescription = "Image Message",
                            modifier = Modifier.fillMaxWidth().height(150.dp).clickable { 
                                val encodedPath = URLEncoder.encode(message.filePath, StandardCharsets.UTF_8.toString())
                                navController.navigate(Screen.FullScreenImageViewer.createRoute(encodedPath))
                             }
                        )
                    }
                    MessageType.VIDEO -> {
                        Box(modifier = Modifier.fillMaxWidth().height(150.dp).background(Color.Black).clickable { 
                            val encodedPath = URLEncoder.encode(message.filePath, StandardCharsets.UTF_8.toString())
                            navController.navigate(Screen.VideoPlayer.createRoute(encodedPath))
                         }) {
                            Icon(Icons.Default.PlayArrow, contentDescription = "Play Video", tint = Color.White, modifier = Modifier.align(Alignment.Center))
                        }
                    }
                    MessageType.FILE -> {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Icon(Icons.Default.AttachFile, contentDescription = "File Message")
                            Spacer(modifier = Modifier.width(8.dp))
                            Text(
                                text = message.content,
                                color = textColor,
                                style = MaterialTheme.typography.bodyLarge
                            )
                        }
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