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
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Send
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.core.content.ContextCompat
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.navigation.NavController
import coil.compose.AsyncImage
import com.example.rednexa.NexaApplication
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

    val chatViewModel: ChatViewModel = viewModel(factory = ChatViewModel.provideFactory(messageRepository, userRepository, messageRouter, chatId, isChannel))
    val uiState by chatViewModel.uiState.collectAsState()
    
    // Get the contact information to show in the top bar
    val contact by produceState<Contact?>(initialValue = null, chatId) {
        value = contactRepository.getContactById(chatId!!)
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

    // Get profile bitmap for the contact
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

    Column(modifier = Modifier.fillMaxSize()) {
        // Top app bar with contact info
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
                            // Online status indicator
                            Box(
                                modifier = Modifier
                                    .size(12.dp)
                                    .clip(CircleShape)
                                    .background(
                                        if (System.currentTimeMillis() - (contact?.lastSeen ?: 0) < 300000) { // Less than 5 minutes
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
            )
        )

        LazyColumn(
            modifier = Modifier.weight(1f).fillMaxWidth(),
            reverseLayout = false,
            contentPadding = PaddingValues(bottom = 8.dp, top = 8.dp)
        ) {
            items(uiState.messages) { message ->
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
                                    }                )
            }
        }

        // Improved message input area
        Surface(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 8.dp),
            shape = RoundedCornerShape(24.dp),
            color = MaterialTheme.colorScheme.surfaceVariant,
            shadowElevation = 4.dp
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 8.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                IconButton(
                    onClick = { showAttachmentDialog = true },
                    modifier = Modifier.size(48.dp)
                ) {
                    Icon(
                        Icons.Default.AttachFile,
                        contentDescription = "Attach File",
                        tint = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }

                Spacer(modifier = Modifier.width(4.dp))

                OutlinedTextField(
                    value = messageInput,
                    onValueChange = { messageInput = it },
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
                        onClick = {
                            chatViewModel.sendTextMessage(messageInput, chatId)
                            messageInput = ""
                        },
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
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(12.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        // Attach button
        IconButton(
            onClick = onAttachClick,
            modifier = Modifier
                .size(48.dp)
                .clip(CircleShape)
                .background(MaterialTheme.colorScheme.surfaceVariant)
        ) {
            Icon(
                imageVector = Icons.Default.AttachFile,
                contentDescription = "Attach File",
                tint = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }

        // Text input field with rounded corners and better padding
        TextField(
            value = messageInput,
            onValueChange = onMessageInputChange,
            modifier = Modifier
                .weight(1f)
                .padding(horizontal = 8.dp),
            placeholder = { Text("Type a message...") },
            shape = RoundedCornerShape(24.dp),
            colors = TextFieldDefaults.colors(
                focusedIndicatorColor = Color.Transparent,
                unfocusedIndicatorColor = Color.Transparent,
                disabledIndicatorColor = Color.Transparent
            ),
            singleLine = true
        )

        if (isRecording) {
            // Stop recording button when recording
            IconButton(
                onClick = onRecordClick,
                modifier = Modifier
                    .size(48.dp)
                    .clip(CircleShape)
                    .background(MaterialTheme.colorScheme.error)
            ) {
                Icon(
                    imageVector = Icons.Default.Stop,
                    contentDescription = "Stop Recording",
                    tint = MaterialTheme.colorScheme.onError
                )
            }
        } else {
            if (messageInput.isEmpty()) {
                // Microphone button when no text is entered
                IconButton(
                    onClick = onRecordClick,
                    modifier = Modifier
                        .size(48.dp)
                        .clip(CircleShape)
                        .background(MaterialTheme.colorScheme.surfaceVariant)
                ) {
                    Icon(
                        imageVector = Icons.Default.Mic,
                        contentDescription = "Record Voice",
                        tint = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            } else {
                // Send button when text is entered
                IconButton(
                    onClick = onSendClick,
                    modifier = Modifier
                        .size(48.dp)
                        .clip(CircleShape)
                        .background(MaterialTheme.colorScheme.primary)
                ) {
                    Icon(
                        imageVector = Icons.AutoMirrored.Filled.Send,
                        contentDescription = "Send",
                        tint = MaterialTheme.colorScheme.onPrimary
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

@OptIn(ExperimentalFoundationApi::class, ExperimentalMaterial3Api::class)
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
    val backgroundColor = if (isCurrentUser) {
        MaterialTheme.colorScheme.primary
    } else {
        MaterialTheme.colorScheme.surfaceVariant
    }
    
    val textColor = if (isCurrentUser) {
        MaterialTheme.colorScheme.onPrimary
    } else {
        MaterialTheme.colorScheme.onSurface
    }

    val context = LocalContext.current
    val nexaApp = context.applicationContext as NexaApplication
    val memoryManager = remember { nexaApp.memoryManager }
    val scope = rememberCoroutineScope()

    val alignment = if (isCurrentUser) {
        Alignment.End
    } else {
        Alignment.Start
    }

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 4.dp),
        horizontalArrangement = if (isCurrentUser) Arrangement.End else Arrangement.Start
    ) {
        if (isChannel && !isCurrentUser) {
            val senderProfileBitmap: Bitmap? = remember(contact?.profilePicture) {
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
            if (senderProfileBitmap != null) {
                Image(
                    bitmap = senderProfileBitmap.asImageBitmap(),
                    contentDescription = "Sender Profile Picture",
                    modifier = Modifier
                        .size(40.dp)
                        .clip(CircleShape)
                )
            } else {
                Icon(
                    imageVector = Icons.Default.Person,
                    contentDescription = "Sender Icon",
                    modifier = Modifier
                        .size(40.dp)
                        .clip(CircleShape)
                )
            }
            Spacer(modifier = Modifier.width(8.dp))
        }
        Card(
            modifier = Modifier
                .wrapContentWidth(align = Alignment.Start, unbounded = false)
                .widthIn(min = 48.dp, max = 280.dp),
            colors = CardDefaults.cardColors(containerColor = backgroundColor),
            elevation = CardDefaults.cardElevation(defaultElevation = 2.dp),
            shape = if (isCurrentUser) {
                RoundedCornerShape(
                    topStart = 20.dp,
                    topEnd = 4.dp,
                    bottomStart = 20.dp,
                    bottomEnd = 20.dp
                )
            } else {
                RoundedCornerShape(
                    topStart = 4.dp,
                    topEnd = 20.dp,
                    bottomStart = 20.dp,
                    bottomEnd = 20.dp
                )
            }
        ) {
            Column(modifier = Modifier.padding(12.dp)) {
                if (isChannel && !isCurrentUser) {
                    Text(
                        text = contact?.username ?: "Unknown",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(bottom = 4.dp)
                    )
                }
                when (message.type) {
                    MessageType.TEXT -> {
                        Text(
                            text = message.content,
                            color = textColor,
                            style = MaterialTheme.typography.bodyLarge.copy(fontSize = 18.sp),
                            lineHeight = 24.sp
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
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(200.dp)
                                .clip(RoundedCornerShape(8.dp))
                        ) {
                            AsyncImage(
                                model = message.filePath,
                                contentDescription = "Image Message",
                                modifier = Modifier
                                    .fillMaxSize()
                                    .clickable { 
                                        val encodedPath = URLEncoder.encode(message.filePath, StandardCharsets.UTF_8.toString())
                                        navController.navigate(Screen.FullScreenImageViewer.createRoute(encodedPath))
                                    },
                                contentScale = ContentScale.Crop
                            )
                        }
                        if (message.content.isNotEmpty()) {
                            Spacer(modifier = Modifier.height(6.dp))
                            Text(
                                text = message.content,
                                color = textColor,
                                style = MaterialTheme.typography.bodyMedium,
                                lineHeight = 18.sp
                            )
                        }
                    }
                    MessageType.VIDEO -> {
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(200.dp)
                                .clip(RoundedCornerShape(8.dp))
                                .background(Color.Black)
                                .clickable { 
                                    val encodedPath = URLEncoder.encode(message.filePath, StandardCharsets.UTF_8.toString())
                                    navController.navigate(Screen.VideoPlayer.createRoute(encodedPath))
                                }
                        ) {
                            AsyncImage(
                                model = message.filePath,
                                contentDescription = "Video Thumbnail",
                                modifier = Modifier.fillMaxSize(),
                                contentScale = ContentScale.Crop
                            )
                            Icon(
                                Icons.Default.PlayCircle,
                                contentDescription = "Play Video",
                                tint = Color.White,
                                modifier = Modifier
                                    .size(60.dp)
                                    .align(Alignment.Center)
                            )
                        }
                    }
                    MessageType.FILE -> {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Icon(
                                Icons.Default.AttachFile,
                                contentDescription = "File Message",
                                tint = textColor
                            )
                            Spacer(modifier = Modifier.width(8.dp))
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = message.content,
                                    color = textColor,
                                    style = MaterialTheme.typography.bodyLarge,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                                Text(
                                    text = "File attachment",
                                    color = textColor.copy(alpha = 0.7f),
                                    style = MaterialTheme.typography.bodySmall
                                )
                            }
                        }
                    }
                    MessageType.CONTACT_SHARE -> {
                        val sharedContactId = message.content.substringAfter("Shared contact: ").substringAfter("Received contact: ")
                        val sharedContact by produceState<Contact?>(initialValue = null, sharedContactId) {
                            value = nexaApp.contactRepository.getContactById(sharedContactId)
                        }

                        if (sharedContact != null) {
                            Column {
                                Text("Contact Share", style = MaterialTheme.typography.titleMedium, color = textColor)
                                Spacer(modifier = Modifier.height(8.dp))
                                Text("Name: ${sharedContact!!.username}", color = textColor)
                                Spacer(modifier = Modifier.height(8.dp))
                                Button(onClick = {
                                    scope.launch {
                                        nexaApp.contactRepository.insertContact(sharedContact!!)
                                        Toast.makeText(context, "${sharedContact!!.username} added to contacts", Toast.LENGTH_SHORT).show()
                                    }
                                }) {
                                    Text("Add Contact")
                                }
                            }
                        } else {
                            Text("Loading shared contact...", color = textColor)
                        }
                    }
                }
                
                // Timestamp
                Spacer(modifier = Modifier.height(4.dp))
                Text(
                    text = android.text.format.DateFormat.format("HH:mm", message.timestamp).toString(),
                    color = if (isCurrentUser) MaterialTheme.colorScheme.onPrimary.copy(alpha = 0.7f) else MaterialTheme.colorScheme.onSurface.copy(alpha = 0.7f),
                    style = MaterialTheme.typography.bodySmall,
                    modifier = Modifier.align(Alignment.End)
                )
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