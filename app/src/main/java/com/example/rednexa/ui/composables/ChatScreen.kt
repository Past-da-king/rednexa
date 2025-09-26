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
import android.content.Intent
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.animation.animateContentSize
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Send
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.InsertDriveFile
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color

//import androidx.compose.ui.graphics.GenericShape
import androidx.compose.foundation.shape.GenericShape
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size

import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.graphics.Outline
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.painter.Painter
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.graphics.Path
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.core.content.ContextCompat
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.navigation.NavController
import coil.compose.AsyncImage
import com.example.rednexa.NexaApplication
import com.example.rednexa.R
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
import kotlinx.serialization.json.Json
import com.example.rednexa.network.NetworkMessage

@OptIn(ExperimentalFoundationApi::class, ExperimentalMaterial3Api::class)
@Composable
fun ChatScreen(navController: NavController, chatId: String?, isChannel: Boolean) {
    requireNotNull(chatId) { "chatId is required" }

    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val nexaApp = context.applicationContext as NexaApplication
    val messageRepository = remember { nexaApp.messageRepository }
    val userRepository = remember { nexaApp.userRepository }
    val messageRouter = remember { nexaApp.messageRouter }
    val contactRepository = remember { nexaApp.contactRepository }
    val channelRepository = remember { nexaApp.channelRepository }
    val memoryManager = remember { nexaApp.memoryManager }

    val chatViewModel: ChatViewModel = viewModel(factory = ChatViewModel.provideFactory(messageRepository, userRepository, messageRouter, memoryManager, chatId, isChannel))
    val uiState by chatViewModel.uiState.collectAsState()
    
    val contact by produceState<Contact?>(initialValue = null, chatId) {
        value = contactRepository.getContactById(chatId)
    }

    var messageInput by remember { mutableStateOf("") }
    var showAttachmentDialog by remember { mutableStateOf(false) }

    val voiceRecorder = remember { VoiceRecorder(context) }
    var isRecording by remember { mutableStateOf(false) }
    var recordedFilePath by remember { mutableStateOf<String?>(null) }
    var isPlaying by remember { mutableStateOf(false) }
    val voicePlayer = remember { VoicePlayer(context) }
    var currentPosition by remember { mutableStateOf(0) }
    var duration by remember { mutableStateOf(0) }
    
    val listState = rememberLazyListState()
    LaunchedEffect(uiState.messages.size) {
        if (uiState.messages.isNotEmpty()) {
            listState.animateScrollToItem(uiState.messages.lastIndex)
        }
    }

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
            permissions.add(Manifest.permission.READ_MEDIA_VIDEO)
            permissions.add(Manifest.permission.READ_MEDIA_IMAGES)
            permissions.add(Manifest.permission.READ_MEDIA_AUDIO)
        } else {
            permissions.add(Manifest.permission.READ_EXTERNAL_STORAGE)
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

    val profileBitmap: Bitmap? = remember(contact?.profilePicture) {
        contact?.profilePicture?.let { filePath ->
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

    val chatTitle by produceState(initialValue = "", chatId, isChannel) {
        value = if (isChannel) {
            channelRepository.getChannelById(chatId)?.name ?: "Channel"
        } else {
            contactRepository.getContactById(chatId)?.username ?: "Contact"
        }
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(
                brush = androidx.compose.ui.graphics.Brush.verticalGradient(
                    colors = listOf(
                        MaterialTheme.colorScheme.surface,
                        MaterialTheme.colorScheme.surfaceVariant
                    )
                )
            )
    ) {
        Column(modifier = Modifier.fillMaxSize()) {
            TopAppBar(
                title = {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        if (!isChannel) {
                            Box {
                                if (profileBitmap != null) {
                                    Image(
                                        bitmap = profileBitmap.asImageBitmap(),
                                        contentDescription = "Contact Profile Picture",
                                        modifier = Modifier
                                            .size(40.dp)
                                            .clip(CircleShape)
                                    )
                                } else {
                                    Box(
                                        modifier = Modifier
                                            .size(40.dp)
                                            .clip(CircleShape)
                                            .background(MaterialTheme.colorScheme.primary),
                                        contentAlignment = Alignment.Center
                                    ) {
                                        Icon(
                                            imageVector = Icons.Default.People,
                                            contentDescription = "Contact Icon",
                                            modifier = Modifier.size(24.dp),
                                            tint = MaterialTheme.colorScheme.onPrimary
                                        )
                                    }
                                }
                                Box(
                                    modifier = Modifier
                                        .size(12.dp)
                                        .clip(CircleShape)
                                        .background(
                                            if (System.currentTimeMillis() - (contact?.lastSeen ?: 0) < 300000) {
                                                MaterialTheme.colorScheme.tertiary
                                            } else {
                                                MaterialTheme.colorScheme.surfaceVariant
                                            }
                                        )
                                        .align(Alignment.BottomEnd)
                                        .border(
                                            1.5.dp,
                                            MaterialTheme.colorScheme.surface,
                                            CircleShape
                                        )
                                )
                            }
                            Spacer(modifier = Modifier.width(12.dp))
                        }
                        Text(
                            text = chatTitle,
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.SemiBold,
                            color = MaterialTheme.colorScheme.onSurface
                        )
                    }
                },
                navigationIcon = {
                    IconButton(onClick = { navController.popBackStack() }) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                            contentDescription = "Back",
                            tint = MaterialTheme.colorScheme.onPrimary
                        )
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = MaterialTheme.colorScheme.primary,
                    titleContentColor = MaterialTheme.colorScheme.onPrimary
                ),
                actions = {
                    if (isChannel) {
                        IconButton(onClick = { navController.navigate(Screen.ChannelDetails.createRoute(chatId)) }) {
                            Icon(Icons.Default.Info, contentDescription = "Channel Info", tint = MaterialTheme.colorScheme.onPrimary)
                        }
                    }
                }
            )

            LazyColumn(
                state = listState,
                modifier = Modifier.weight(1f).fillMaxWidth(),
                contentPadding = PaddingValues(bottom = 8.dp, top = 8.dp)
            ) {
                items(uiState.messages.size) { index ->
                    val message = uiState.messages[index]
                    val prevMessage = uiState.messages.getOrNull(index - 1)
                    val showDate = prevMessage == null || !isSameDay(prevMessage.timestamp, message.timestamp)

                    if (showDate) {
                        DateSeparator(timestamp = message.timestamp)
                    }

                    val senderContact by produceState<Contact?>(initialValue = null, message.senderId) {
                        value = contactRepository.getContactById(message.senderId)
                    }
                    MessageBubble(
                        message = message,
                        isCurrentUser = message.senderId == uiState.currentUserId,
                        contact = senderContact,
                        isChannel = isChannel,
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

            val sheetState = rememberModalBottomSheetState()

            if (showAttachmentDialog) {
                ModalBottomSheet(
                    onDismissRequest = { showAttachmentDialog = false },
                    sheetState = sheetState
                ) {
                    AttachmentSheetContent(
                        onSelect = { type ->
                            scope.launch {
                                sheetState.hide()
                                showAttachmentDialog = false
                                when (type) {
                                    "contact_share" -> {
                                        navController.navigate(Screen.ContactSelection.createRoute(chatId))
                                    }
                                    else -> {
                                        filePickerLauncher.launch(type)
                                    }
                                }
                            }
                        }
                    )
                }
            }

            InputArea(
                messageInput = messageInput,
                onMessageInputChange = { messageInput = it },
                onSendClick = {
                    chatViewModel.sendTextMessage(messageInput, chatId)
                    messageInput = ""
                },
                onAttachClick = { showAttachmentDialog = true },
                onRecordClick = {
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
                isRecording = isRecording
            )
        }
    }
}

@Composable
fun InputArea(
    messageInput: String,
    onMessageInputChange: (String) -> Unit,
    onSendClick: () -> Unit,
    onAttachClick: () -> Unit,
    onRecordClick: () -> Unit,
    isRecording: Boolean
) {
    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 8.dp, vertical = 4.dp),
        shape = RoundedCornerShape(24.dp),
        color = MaterialTheme.colorScheme.surface,
        shadowElevation = 8.dp
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 8.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            IconButton(
                onClick = onAttachClick,
                modifier = Modifier.size(48.dp)
            ) {
                Icon(
                    Icons.Default.Add,
                    contentDescription = "Attach File",
                    tint = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }

            Spacer(modifier = Modifier.width(4.dp))

            OutlinedTextField(
                value = messageInput,
                onValueChange = onMessageInputChange,
                placeholder = { Text(text = "Type a message...") },
                modifier = Modifier
                    .weight(1f)
                    .padding(horizontal = 4.dp),
                colors = OutlinedTextFieldDefaults.colors(
                    focusedBorderColor = Color.Transparent,
                    unfocusedBorderColor = Color.Transparent,
                    disabledBorderColor = Color.Transparent
                ),
                shape = RoundedCornerShape(20.dp),
                singleLine = true
            )

            Spacer(modifier = Modifier.width(4.dp))

            if (messageInput.isNotBlank()) {
                IconButton(
                    onClick = onSendClick,
                    modifier = Modifier.size(48.dp)
                ) {
                    Icon(
                        imageVector = Icons.AutoMirrored.Filled.Send,
                        contentDescription = "Send Message",
                        tint = MaterialTheme.colorScheme.primary
                    )
                }
            } else {
                IconButton(
                    onClick = onRecordClick,
                    modifier = Modifier.size(48.dp)
                ) {
                    Icon(
                        imageVector = if (!isRecording) Icons.Default.Mic else Icons.Default.Stop,
                        contentDescription = if (!isRecording) "Record Voice Message" else "Stop Recording",
                        tint = if (!isRecording) MaterialTheme.colorScheme.onSurfaceVariant else MaterialTheme.colorScheme.error
                    )
                }
            }
        }
    }
}

@Composable
fun AttachmentSheetContent(onSelect: (String) -> Unit) {
    Column(modifier = Modifier.padding(16.dp)) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceEvenly
        ) {
            AttachmentOption(
                icon = Icons.Default.PhotoLibrary,
                label = "Image/Video",
                onClick = { onSelect("image/*,video/*") }
            )
            AttachmentOption(
                icon = Icons.Default.AttachFile,
                label = "File",
                onClick = { onSelect("*/*") }
            )
            AttachmentOption(
                icon = Icons.Default.PersonAdd,
                label = "Contact",
                onClick = { onSelect("contact_share") }
            )
        }
    }
}

@Composable
fun AttachmentOption(icon: androidx.compose.ui.graphics.vector.ImageVector, label: String, onClick: () -> Unit) {
    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        modifier = Modifier.clickable(onClick = onClick).padding(8.dp)
    ) {
        Icon(icon, contentDescription = label, modifier = Modifier.size(40.dp))
        Spacer(modifier = Modifier.height(8.dp))
        Text(label, style = MaterialTheme.typography.labelMedium)
    }
}

@Composable
fun AttachmentTypeDialog(
    onDismiss: () -> Unit, 
    onSelect: (String) -> Unit
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Select Attachment Type") },
        text = {
            Column {
                Text("Choose the type of file to send.", style = MaterialTheme.typography.bodyMedium)
            }
        },
        confirmButton = {
            Column(modifier = Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally) {
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceEvenly) {
                    Button(onClick = { onSelect("image/*,video/*") }) {
                        Text(text = "Image/Video")
                    }
                    Button(onClick = { onSelect("*/*") }) {
                        Text(text = "File")
                    }
                }
                Spacer(modifier = Modifier.height(8.dp))
                Button(onClick = { onSelect("contact_share") }) { // Use a special string to indicate contact share
                    Text(text = "Share Contact")
                }
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text("Cancel")
            }
        }
    )
}

@OptIn(ExperimentalFoundationApi::class, ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun MessageBubble(
    message: Message,
    isCurrentUser: Boolean,
    contact: Contact?,
    isChannel: Boolean,
    voicePlayer: VoicePlayer? = null,
    isPlaying: Boolean = false,
    currentPosition: Int = 0,
    duration: Int = 0,
    onPlayPause: ((String) -> Unit)? = null,
    navController: NavController
) {
    val backgroundColor = if (isCurrentUser) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.surfaceVariant
    val textColor = if (isCurrentUser) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurfaceVariant

    val context = LocalContext.current
    val nexaApp = context.applicationContext as NexaApplication
    val memoryManager = remember { nexaApp.memoryManager }
    val scope = rememberCoroutineScope()

    val alignment = if (isCurrentUser) Alignment.End else Alignment.Start

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 4.dp, horizontal = 8.dp),
        horizontalArrangement = if (isCurrentUser) Arrangement.End else Arrangement.Start
    ) {
        Card(
            modifier = Modifier
                .wrapContentWidth(align = Alignment.Start, unbounded = false)
                .widthIn(min = 48.dp, max = 300.dp)
                .animateContentSize(),
            colors = CardDefaults.cardColors(containerColor = backgroundColor),
            elevation = CardDefaults.cardElevation(defaultElevation = 2.dp),
            shape = if (isCurrentUser) {
                RoundedCornerShape(topStart = 16.dp, topEnd = 16.dp, bottomStart = 16.dp, bottomEnd = 4.dp)
            } else {
                RoundedCornerShape(topStart = 16.dp, topEnd = 16.dp, bottomStart = 4.dp, bottomEnd = 16.dp)
            }
        ) {
            Column(modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp)) {
                if (isChannel && !isCurrentUser) {
                    Text(
                        text = contact?.username ?: "Unknown",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.padding(bottom = 4.dp)
                    )
                }

                when (message.type) {
                    MessageType.TEXT -> {
                        Text(
                            text = message.content,
                            color = textColor,
                            style = MaterialTheme.typography.bodyLarge,
                        )
                    }
                    MessageType.IMAGE -> {
                        val imageFile = remember(message.filePath) {
                            message.filePath?.let { path ->
                                memoryManager.getMediaFile(File(path).name)
                            }
                        }
                        AsyncImage(
                            model = imageFile,
                            contentDescription = "Image message",
                            modifier = Modifier
                                .fillMaxWidth()
                                .heightIn(max = 250.dp)
                                .clip(RoundedCornerShape(12.dp))
                                .clickable {
                                    val encodedPath = URLEncoder.encode(
                                        imageFile?.absolutePath ?: "",
                                        StandardCharsets.UTF_8.toString()
                                    )
                                    if (encodedPath.isNotEmpty()) {
                                        navController.navigate(Screen.FullScreenImageViewer.createRoute(encodedPath))
                                    }
                                },
                            contentScale = ContentScale.Crop,
                            placeholder = painterResource(id = R.drawable.ic_launcher_background), // Add a placeholder
                            error = painterResource(id = R.drawable.ic_launcher_background) // Add an error placeholder
                        )
                    }
                    MessageType.VIDEO -> {
                        Box(
                            contentAlignment = Alignment.Center,
                            modifier = Modifier
                                .height(150.dp)
                                .fillMaxWidth()
                                .background(Color.Black)
                                .clickable {
                                    val encodedPath = URLEncoder.encode(
                                        message.content,
                                        StandardCharsets.UTF_8.toString()
                                    )
                                    navController.navigate(Screen.VideoPlayer.createRoute(encodedPath))
                                }
                        ) {
                            Icon(Icons.Default.Videocam, "Video", tint = Color.White, modifier = Modifier.size(48.dp))
                        }
                    }
                    MessageType.VOICE -> {
                        if (onPlayPause != null) {
                            VoiceMessagePlayer(
                                filePath = message.content,
                                isPlaying = isPlaying, // This is a simplification
                                currentPosition = currentPosition,
                                duration = duration,
                                onPlayPause = { onPlayPause(message.content) }
                            )
                        }
                    }
                    MessageType.FILE -> {
                        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.clickable {
                            message.filePath?.let { path ->
                                val file = File(path)
                                if (file.exists()) {
                                    val uri = androidx.core.content.FileProvider.getUriForFile(
                                        context,
                                        context.applicationContext.packageName + ".provider",
                                        file
                                    )
                                    val intent = Intent(Intent.ACTION_VIEW).apply {
                                        setDataAndType(uri, context.contentResolver.getType(uri))
                                        addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                                    }
                                    try {
                                        context.startActivity(intent)
                                    } catch (e: Exception) {
                                        Toast.makeText(context, "No app found to open this file.", Toast.LENGTH_SHORT).show()
                                    }
                                } else {
                                    Toast.makeText(context, "File not found.", Toast.LENGTH_SHORT).show()
                                }
                            }
                        }) {
                            Icon(Icons.AutoMirrored.Filled.InsertDriveFile, "File", tint = textColor)
                            Spacer(Modifier.width(8.dp))
                            Text(File(message.content).name, color = textColor, maxLines = 2, overflow = TextOverflow.Ellipsis)
                        }
                    }
                    MessageType.CHANNEL_INVITATION -> {
                        val invitation = Json.decodeFromString<NetworkMessage.ChannelInvitation>(message.content)
                        Column {
                            Text(
                                text = "You have been invited to join channel: ${invitation.channelName}",
                                color = textColor,
                                style = MaterialTheme.typography.bodyLarge
                            )
                            Spacer(modifier = Modifier.height(8.dp))
                            Row(horizontalArrangement = Arrangement.SpaceAround, modifier = Modifier.fillMaxWidth()) {
                                Button(onClick = {
                                    scope.launch {
                                        // Send JoinRequest
                                        nexaApp.channelManager.sendJoinRequest(invitation.channelId, invitation.adminId)
                                        // Update local message status
                                        val updatedMessage = message.copy(content = "Invitation to ${invitation.channelName} accepted.", type = MessageType.TEXT)
                                        nexaApp.messageRepository.updateMessage(updatedMessage)
                                    }
                                }) {
                                    Text("Accept")
                                }
                                Button(onClick = {
                                    scope.launch {
                                        // Update local message status
                                        val updatedMessage = message.copy(content = "Invitation to ${invitation.channelName} declined.", type = MessageType.TEXT)
                                        nexaApp.messageRepository.updateMessage(updatedMessage)
                                    }
                                }) {
                                    Text("Decline")
                                }
                            }
                        }
                    }
                    else -> {
                        Text(
                            text = message.content,
                            color = textColor,
                            style = MaterialTheme.typography.bodyLarge
                        )
                    }
                }

                Spacer(modifier = Modifier.height(4.dp))

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.End,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = android.text.format.DateFormat.format("HH:mm", message.timestamp).toString(),
                        color = textColor.copy(alpha = 0.7f),
                        style = MaterialTheme.typography.labelSmall
                    )
                    if (isCurrentUser) {
                        Spacer(modifier = Modifier.width(4.dp))
                        Icon(
                            imageVector = Icons.Default.DoneAll,
                            contentDescription = "Delivered",
                            tint = if (message.isDelivered) MaterialTheme.colorScheme.tertiary else textColor.copy(alpha = 0.7f),
                            modifier = Modifier.size(16.dp)
                        )
                    }
                }
            }
        }
    }
}


@Composable
fun RecordingIndicator() {
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .padding(8.dp),
        contentAlignment = Alignment.Center
    ) {
        Card(
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.error)
        ) {
            Row(
                modifier = Modifier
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
            text = "Voice message",
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.8f)
        )
        
        Spacer(modifier = Modifier.height(8.dp))
        
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically
        ) {
            // Play/Pause button
            IconButton(
                onClick = onPlayPause,
                modifier = Modifier
                    .size(40.dp)
                    .clip(CircleShape)
                    .background(MaterialTheme.colorScheme.primary)
            ) {
                Icon(
                    imageVector = if (isPlaying) Icons.Default.Stop else Icons.Default.PlayArrow,
                    contentDescription = if (isPlaying) "Pause" else "Play",
                    tint = MaterialTheme.colorScheme.onPrimary
                )
            }
            
            Spacer(modifier = Modifier.width(8.dp))
            
            // Progress bar
            Column(
                modifier = Modifier
                    .weight(1f)
                    .height(40.dp)
            ) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(4.dp)
                        .clip(RoundedCornerShape(2.dp))
                        .background(MaterialTheme.colorScheme.surfaceVariant)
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
                
                // Time labels
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Text(
                        text = "${(currentPosition / 1000)}s",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.7f)
                    )
                    Text(
                        text = "${(duration / 1000)}s",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.7f)
                    )
                }
            }
        }
    }
}

@Composable
fun VoiceMessagePreview(
    filePath: String,
    onCancel: () -> Unit,
    onSend: () -> Unit
) {
    val context = LocalContext.current
    val voicePlayer = remember { VoicePlayer(context) }
    var isPlaying by remember { mutableStateOf(false) }
    var currentPosition by remember { mutableStateOf(0) }
    var duration by remember { mutableStateOf(0) }
    val scope = rememberCoroutineScope()

    DisposableEffect(filePath) {
        // Reset player state when filePath changes
        isPlaying = false
        currentPosition = 0
        duration = 0
        onDispose {
            voicePlayer.release()
        }
    }

    Card(
        modifier = Modifier
            .fillMaxWidth()
            .padding(8.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant),
        elevation = CardDefaults.cardElevation(defaultElevation = 4.dp)
    ) {
        Column(
            modifier = Modifier.padding(12.dp)
        ) {
            Text(
                text = "Voice Message Preview",
                style = MaterialTheme.typography.titleMedium,
                modifier = Modifier.padding(bottom = 8.dp)
            )

            VoiceMessagePlayer(
                filePath = filePath,
                isPlaying = isPlaying,
                currentPosition = currentPosition,
                duration = duration,
                onPlayPause = {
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
                }
            )

            Spacer(modifier = Modifier.height(12.dp))

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceAround
            ) {
                Button(
                    onClick = onCancel,
                    colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.error)
                ) {
                    Text("Cancel")
                }
                Button(
                    onClick = onSend,
                    colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.primary)
                ) {
                    Text("Send")
                }
            }
        }
    }
}

@Composable
fun DateSeparator(timestamp: Long) {
    Box(modifier = Modifier.fillMaxWidth().padding(vertical = 8.dp)) {
        Card(
            modifier = Modifier.align(Alignment.Center),
            shape = RoundedCornerShape(12.dp),
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.secondaryContainer)
        ) {
            Text(
                text = android.text.format.DateFormat.format("MMMM dd, yyyy", timestamp).toString(),
                style = MaterialTheme.typography.labelSmall,
                modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
            )
        }
    }
}

fun isSameDay(timestamp1: Long, timestamp2: Long): Boolean {
    val cal1 = java.util.Calendar.getInstance()
    cal1.timeInMillis = timestamp1
    val cal2 = java.util.Calendar.getInstance()
    cal2.timeInMillis = timestamp2
    return cal1.get(java.util.Calendar.YEAR) == cal2.get(java.util.Calendar.YEAR) &&
            cal1.get(java.util.Calendar.DAY_OF_YEAR) == cal2.get(java.util.Calendar.DAY_OF_YEAR)
}