# Nexa App Development Plan - Complete Implementation Guide

## 1. Project Overview and Architecture

### 1.1 Development Environment Setup
- **Language**: Kotlin (100% Kotlin, no Java mixed code)
- **Platform**: Android (Minimum SDK 21, Target SDK 34)
- **IDE**: Android Studio (latest stable version)
- **Build System**: Gradle with Kotlin DSL
- **Architecture Pattern**: Simple MVVM (Model-View-ViewModel) - no complex patterns

### 1.2 Core Architecture Principles
- **Keep it Simple**: Use the most straightforward approach for each feature
- **Single Responsibility**: Each class does one thing only
- **No Over-Engineering**: Avoid complex design patterns unless absolutely necessary
- **Direct Communication**: Minimize abstraction layers
- **Fail-Safe Defaults**: Every feature should have simple fallback behavior

### 1.3 Project Structure
```
app/src/main/java/com/nexa/
├── ui/                     # All UI components
├── network/               # P2P networking logic
├── crypto/               # Encryption/decryption
├── storage/              # Local data management
├── discovery/            # Peer discovery
├── messaging/            # Message handling
├── media/               # File/media handling
└── utils/               # Helper functions
```

## 2. Data Models and Storage

### 2.1 Core Data Models

#### User Model
```kotlin
data class User(
    val id: String,           // UUID generated locally
    val username: String,     # User-chosen display name
    val profilePicture: String?, // Base64 encoded image or null
    val publicKey: String,    // For encryption
    val createdAt: Long       // Timestamp
)
```

#### Message Model
```kotlin
data class Message(
    val id: String,           // UUID
    val senderId: String,     // User ID who sent the message
    val recipientId: String,  // User ID who should receive it
    val content: String,      # Encrypted message content
    val type: MessageType,    // TEXT, VOICE, IMAGE, VIDEO, FILE
    val timestamp: Long,      // When message was created
    val hops: Int = 0,       # How many devices it has passed through
    val isDelivered: Boolean = false,
    val filePath: String? = null // For multimedia messages
)

enum class MessageType {
    TEXT, VOICE, IMAGE, VIDEO, FILE
}
```

#### Channel Model
```kotlin
data class Channel(
    val id: String,           // UUID
    val name: String,         # Channel display name
    val description: String?, # Optional description
    val createdBy: String,    # User ID of creator
    val members: List<String>, # List of user IDs
    val createdAt: Long,      # Timestamp
    val isPublic: Boolean = true // Public channels can be discovered
)
```

#### Contact Model
```kotlin
data class Contact(
    val userId: String,       # Their user ID
    val username: String,     # Their display name
    val publicKey: String,    # For encryption
    val lastSeen: Long,      # Last time we saw them online
    val isTrusted: Boolean = false # Manually verified contact
)
```

### 2.2 Local Storage Implementation

#### Database Choice: SQLite with Room
- **Why**: Simple, built into Android, no external dependencies
- **Implementation**: Use Room for simple ORM functionality

#### Database Schema
```kotlin
@Entity(tableName = "users")
data class UserEntity(
    @PrimaryKey val id: String,
    val username: String,
    val profilePicture: String?,
    val publicKey: String,
    val privateKey: String, // Encrypted with device keystore
    val createdAt: Long
)

@Entity(tableName = "messages")
data class MessageEntity(
    @PrimaryKey val id: String,
    val senderId: String,
    val recipientId: String,
    val content: String, // Always encrypted
    val type: String,
    val timestamp: Long,
    val hops: Int,
    val isDelivered: Boolean,
    val filePath: String?
)

@Entity(tableName = "channels")
data class ChannelEntity(
    @PrimaryKey val id: String,
    val name: String,
    val description: String?,
    val createdBy: String,
    val members: String, // JSON array of user IDs
    val createdAt: Long,
    val isPublic: Boolean
)

@Entity(tableName = "contacts")
data class ContactEntity(
    @PrimaryKey val userId: String,
    val username: String,
    val publicKey: String,
    val lastSeen: Long,
    val isTrusted: Boolean
)
```

#### Simple Database Operations
```kotlin
// Keep database operations simple - no complex queries
class NeXaDatabase {
    fun saveMessage(message: Message)
    fun getMessagesForChat(userId: String): List<Message>
    fun getAllPendingMessages(): List<Message>
    fun markMessageDelivered(messageId: String)
    fun saveUser(user: User)
    fun getUser(): User?
    fun saveContact(contact: Contact)
    fun getAllContacts(): List<Contact>
    fun saveChannel(channel: Channel)
    fun getChannelsForUser(userId: String): List<Channel>
}
```

## 3. Cryptography Implementation

### 3.1 Encryption Library Choice
- **Library**: libsodium-jni (NaCl/libsodium for Android)
- **Why**: Simple API, proven security, well-audited
- **Alternative**: If libsodium is too complex, use Android's built-in Cipher class with AES-256-GCM

### 3.2 Key Management
```kotlin
class CryptoManager {
    
    // Generate a new key pair for the user
    fun generateKeyPair(): Pair<String, String> {
        // Returns (publicKey, privateKey) as Base64 strings
        // Store private key in Android Keystore for security
    }
    
    // Encrypt message for a specific recipient
    fun encryptMessage(message: String, recipientPublicKey: String): String {
        // Use recipient's public key to encrypt
        // Return Base64 encrypted string
    }
    
    // Decrypt message with our private key
    fun decryptMessage(encryptedMessage: String): String {
        // Use our private key to decrypt
        // Return plain text message
    }
    
    // Simple message signing for integrity
    fun signMessage(message: String): String {
        // Sign with our private key
        // Return signature as Base64
    }
    
    // Verify message signature
    fun verifySignature(message: String, signature: String, senderPublicKey: String): Boolean {
        // Verify signature with sender's public key
    }
}
```

### 3.3 Implementation Details
- **Key Storage**: Use Android Keystore for private keys
- **Message Format**: `{encryptedContent}:{signature}:{senderPublicKey}`
- **Simple Approach**: Each message is individually encrypted, no complex key exchanges
- **Key Exchange**: Public keys are exchanged during initial contact discovery

## 4. Peer-to-Peer Networking

### 4.1 Network Stack Choice
- **Primary**: Wi-Fi Direct for longer range and higher bandwidth
- **Secondary**: Bluetooth Classic for discovery and small messages
- **No Complex Libraries**: Use Android's built-in APIs only

### 4.2 Connection Manager
```kotlin
class ConnectionManager {
    
    private val activeConnections = mutableMapOf<String, Connection>()
    
    // Start advertising our presence
    fun startAdvertising() {
        // Start Wi-Fi Direct group owner mode
        // Start Bluetooth discoverable mode
    }
    
    // Start scanning for other devices
    fun startScanning() {
        // Scan for Wi-Fi Direct peers
        // Scan for Bluetooth devices
    }
    
    // Connect to a discovered peer
    fun connectToPeer(peerId: String, connectionType: ConnectionType) {
        // Establish connection via Wi-Fi Direct or Bluetooth
        // Add to activeConnections
    }
    
    // Send data to a specific peer
    fun sendToPeer(peerId: String, data: ByteArray) {
        // Send via established connection
    }
    
    // Send data to all connected peers (for mesh forwarding)
    fun broadcastToAllPeers(data: ByteArray) {
        activeConnections.forEach { (_, connection) ->
            connection.send(data)
        }
    }
}

enum class ConnectionType {
    BLUETOOTH, WIFI_DIRECT
}
```

### 4.3 Message Routing (Store-and-Forward)
```kotlin
class MessageRouter {
    
    private val messageBuffer = mutableListOf<Message>()
    private val seenMessages = mutableSetOf<String>() // Prevent loops
    
    // Receive a message from network
    fun receiveMessage(message: Message, fromPeerId: String) {
        
        // Prevent message loops
        if (seenMessages.contains(message.id)) {
            return
        }
        seenMessages.add(message.id)
        
        // Is this message for us?
        if (message.recipientId == getCurrentUser().id) {
            // Deliver locally
            deliverMessageLocally(message)
            return
        }
        
        // Is this message for a channel we're in?
        if (isMessageForOurChannel(message)) {
            deliverMessageLocally(message)
            // Don't return - also forward to other channel members
        }
        
        // Forward to other peers (mesh behavior)
        val updatedMessage = message.copy(hops = message.hops + 1)
        
        // Simple hop limit to prevent infinite forwarding
        if (updatedMessage.hops < 10) {
            connectionManager.broadcastToAllPeers(
                serializeMessage(updatedMessage)
            )
        }
    }
    
    // Send a new message
    fun sendMessage(message: Message) {
        // Save to local database
        database.saveMessage(message)
        
        // Try to send via network
        connectionManager.broadcastToAllPeers(
            serializeMessage(message)
        )
    }
}
```

### 4.4 Simple Protocol Design
- **Message Format**: JSON for simplicity (not binary protocols)
- **Message Types**: `MESSAGE`, `DISCOVERY`, `ACK`, `USER_INFO`, `CHANNEL_INFO`
- **No Complex Handshakes**: Simple request-response pattern

```kotlin
data class NetworkPacket(
    val type: String,         // MESSAGE, DISCOVERY, ACK, etc.
    val payload: String,      // JSON payload specific to type
    val senderId: String,     // Who sent this packet
    val timestamp: Long       // When it was sent
)
```

## 5. Peer Discovery Implementation

### 5.1 Discovery Manager
```kotlin
class DiscoveryManager {
    
    private val nearbyPeers = mutableMapOf<String, PeerInfo>()
    
    // Start discovering nearby peers
    fun startDiscovery() {
        startBluetoothDiscovery()
        startWiFiDirectDiscovery()
    }
    
    // Bluetooth discovery
    private fun startBluetoothDiscovery() {
        // Use BluetoothAdapter to scan for discoverable devices
        // Look for devices advertising Nexa service UUID
        // When found, try to exchange user info
    }
    
    // Wi-Fi Direct discovery
    private fun startWiFiDirectDiscovery() {
        // Use WifiP2pManager to discover peers
        // Connect and exchange basic info
        // Add to nearby peers list
    }
    
    // Generate QR code for manual connection
    fun generateConnectionQR(): String {
        val connectionInfo = ConnectionQR(
            userId = getCurrentUser().id,
            username = getCurrentUser().username,
            publicKey = getCurrentUser().publicKey
        )
        return Json.encodeToString(connectionInfo)
    }
    
    // Process scanned QR code
    fun processQRCode(qrContent: String): Boolean {
        try {
            val connectionInfo = Json.decodeFromString<ConnectionQR>(qrContent)
            // Add as trusted contact
            addTrustedContact(connectionInfo)
            return true
        } catch (e: Exception) {
            return false
        }
    }
}

data class PeerInfo(
    val userId: String,
    val username: String,
    val publicKey: String,
    val connectionType: ConnectionType,
    val signal: Int, // Signal strength
    val lastSeen: Long
)

data class ConnectionQR(
    val userId: String,
    val username: String,
    val publicKey: String
)
```

### 5.2 Discovery Protocol
- **Bluetooth**: Use custom service UUID for Nexa
- **Wi-Fi Direct**: Use service name "NEXA_P2P"
- **Information Exchange**: Basic user info (ID, username, public key)
- **No Complex Protocols**: Simple JSON exchange

## 6. User Interface Implementation

### 6.1 Activity Structure (Keep Simple)
```kotlin
// Main Activities (only 4 activities total)
1. MainActivity - Main chat list and navigation
2. ChatActivity - Individual or group chat
3. DiscoveryActivity - Find and add contacts
4. SettingsActivity - User profile and app settings
```

### 6.2 MainActivity Layout
```kotlin
class MainActivity : AppCompatActivity() {
    
    // Simple layout:
    // - Top: User profile section
    // - Middle: List of active chats (contacts and channels)
    // - Bottom: Navigation (Chats, Discovery, Settings)
    // - Floating button: New message
    
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        
        // Initialize core services
        initializeNetworking()
        initializeDiscovery()
        
        // Setup simple RecyclerView for chat list
        setupChatList()
        
        // Setup bottom navigation
        setupNavigation()
    }
    
    private fun setupChatList() {
        // Simple adapter showing:
        // - Contact name
        // - Last message preview
        // - Timestamp
        // - Online status indicator
    }
}
```

### 6.3 ChatActivity Implementation
```kotlin
class ChatActivity : AppCompatActivity() {
    
    private lateinit var messagesAdapter: MessagesAdapter
    private val messages = mutableListOf<Message>()
    
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        
        // Simple chat layout:
        // - RecyclerView for messages (full height)
        // - Input area at bottom with:
        //   - Text input field
        //   - Voice record button
        //   - Attach file button
        //   - Send button
        
        loadChatHistory()
        setupMessageInput()
        setupVoiceRecording()
    }
    
    private fun setupMessageInput() {
        sendButton.setOnClickListener {
            val messageText = messageInput.text.toString().trim()
            if (messageText.isNotEmpty()) {
                sendTextMessage(messageText)
                messageInput.text.clear()
            }
        }
    }
    
    private fun sendTextMessage(content: String) {
        val message = Message(
            id = UUID.randomUUID().toString(),
            senderId = getCurrentUser().id,
            recipientId = chatPartnerId,
            content = cryptoManager.encryptMessage(content, partnerPublicKey),
            type = MessageType.TEXT,
            timestamp = System.currentTimeMillis()
        )
        
        // Save locally
        database.saveMessage(message)
        
        // Send via network
        messageRouter.sendMessage(message)
        
        // Update UI
        messages.add(message)
        messagesAdapter.notifyItemInserted(messages.size - 1)
    }
}
```

### 6.4 Voice Message Implementation
```kotlin
class VoiceRecorder {
    
    private var mediaRecorder: MediaRecorder? = null
    private var isRecording = false
    
    fun startRecording(outputFile: String) {
        mediaRecorder = MediaRecorder().apply {
            setAudioSource(MediaRecorder.AudioSource.MIC)
            setOutputFormat(MediaRecorder.OutputFormat.MPEG_4)
            setAudioEncoder(MediaRecorder.AudioEncoder.AAC)
            setOutputFile(outputFile)
            
            prepare()
            start()
        }
        isRecording = true
    }
    
    fun stopRecording(): String? {
        if (!isRecording) return null
        
        mediaRecorder?.apply {
            stop()
            release()
        }
        mediaRecorder = null
        isRecording = false
        
        return outputFile // Return path to recorded file
    }
}

// Simple voice message UI
class VoiceMessageView(context: Context) : LinearLayout(context) {
    
    private val recordButton = Button(context)
    private val playButton = Button(context)
    private val waveformView = View(context) // Simple visual feedback
    
    fun setupVoiceMessage(message: Message) {
        // Show play button for received voice messages
        // Show duration and simple waveform visualization
    }
}
```

### 6.5 File Sharing Implementation
```kotlin
class FileManager {
    
    // Simple file picker
    fun pickFile(activity: Activity) {
        val intent = Intent(Intent.ACTION_GET_CONTENT).apply {
            type = "*/*"
            addCategory(Intent.CATEGORY_OPENABLE)
        }
        activity.startActivityForResult(intent, REQUEST_FILE_PICK)
    }
    
    // Send file as message
    fun sendFile(filePath: String, recipientId: String, recipientPublicKey: String) {
        
        // Simple approach: Read file into byte array
        val fileBytes = File(filePath).readBytes()
        
        // Encrypt file content
        val encryptedContent = cryptoManager.encryptMessage(
            Base64.encodeToString(fileBytes, Base64.DEFAULT),
            recipientPublicKey
        )
        
        // Create message
        val message = Message(
            id = UUID.randomUUID().toString(),
            senderId = getCurrentUser().id,
            recipientId = recipientId,
            content = encryptedContent,
            type = getFileMessageType(filePath),
            timestamp = System.currentTimeMillis(),
            filePath = filePath
        )
        
        // Send via network (will be chunked automatically by network layer)
        messageRouter.sendMessage(message)
    }
    
    private fun getFileMessageType(filePath: String): MessageType {
        return when (File(filePath).extension.lowercase()) {
            "jpg", "jpeg", "png", "gif" -> MessageType.IMAGE
            "mp4", "avi", "mov" -> MessageType.VIDEO
            "mp3", "wav", "aac" -> MessageType.VOICE
            else -> MessageType.FILE
        }
    }
}
```

## 7. Channel (Group Chat) Implementation

### 7.1 Channel Management
```kotlin
class ChannelManager {
    
    // Create new channel
    fun createChannel(name: String, description: String?, isPublic: Boolean): Channel {
        val channel = Channel(
            id = UUID.randomUUID().toString(),
            name = name,
            description = description,
            createdBy = getCurrentUser().id,
            members = listOf(getCurrentUser().id),
            createdAt = System.currentTimeMillis(),
            isPublic = isPublic
        )
        
        database.saveChannel(channel)
        
        // Announce channel to network if public
        if (isPublic) {
            announceChannelToNetwork(channel)
        }
        
        return channel
    }
    
    // Join existing channel
    fun joinChannel(channelId: String): Boolean {
        // Request to join from channel admin
        // Simple approval mechanism
        val joinRequest = JoinRequest(
            channelId = channelId,
            userId = getCurrentUser().id,
            timestamp = System.currentTimeMillis()
        )
        
        // Send to channel admin
        sendJoinRequest(joinRequest)
        return true
    }
    
    // Send message to channel
    fun sendChannelMessage(channelId: String, content: String) {
        val channel = database.getChannel(channelId) ?: return
        
        // Encrypt for all channel members
        channel.members.forEach { memberId ->
            if (memberId != getCurrentUser().id) {
                val contact = database.getContact(memberId)
                if (contact != null) {
                    val message = Message(
                        id = UUID.randomUUID().toString(),
                        senderId = getCurrentUser().id,
                        recipientId = memberId,
                        content = cryptoManager.encryptMessage(content, contact.publicKey),
                        type = MessageType.TEXT,
                        timestamp = System.currentTimeMillis()
                    )
                    
                    messageRouter.sendMessage(message)
                }
            }
        }
        
        // Save local copy
        val localMessage = Message(
            id = UUID.randomUUID().toString(),
            senderId = getCurrentUser().id,
            recipientId = channelId, // Use channel ID as recipient for local storage
            content = content, // Store unencrypted locally for our own view
            type = MessageType.TEXT,
            timestamp = System.currentTimeMillis()
        )
        
        database.saveMessage(localMessage)
    }
}
```

## 8. Network Protocols and Message Formats

### 8.1 Simple Protocol Specification
```kotlin
// All network communication uses JSON messages
sealed class NetworkMessage {
    
    data class ChatMessage(
        val messageId: String,
        val senderId: String,
        val recipientId: String,
        val encryptedContent: String,
        val messageType: String,
        val timestamp: Long,
        val hops: Int
    ) : NetworkMessage()
    
    data class DiscoveryAnnouncement(
        val userId: String,
        val username: String,
        val publicKey: String,
        val availableChannels: List<String>
    ) : NetworkMessage()
    
    data class DeliveryReceipt(
        val messageId: String,
        val recipientId: String,
        val timestamp: Long
    ) : NetworkMessage()
    
    data class ChannelAnnouncement(
        val channelId: String,
        val channelName: String,
        val description: String?,
        val adminId: String,
        val isPublic: Boolean
    ) : NetworkMessage()
}
```

### 8.2 Network Layer Implementation
```kotlin
class NetworkLayer {
    
    private val connectionManager = ConnectionManager()
    private val messageRouter = MessageRouter()
    
    // Send any type of network message
    fun sendNetworkMessage(message: NetworkMessage, targetPeerId: String? = null) {
        val json = Json.encodeToString(message)
        val packet = NetworkPacket(
            type = message::class.simpleName ?: "Unknown",
            payload = json,
            senderId = getCurrentUser().id,
            timestamp = System.currentTimeMillis()
        )
        
        val packetJson = Json.encodeToString(packet)
        val packetBytes = packetJson.toByteArray()
        
        if (targetPeerId != null) {
            connectionManager.sendToPeer(targetPeerId, packetBytes)
        } else {
            connectionManager.broadcastToAllPeers(packetBytes)
        }
    }
    
    // Receive and process network messages
    fun processReceivedData(data: ByteArray, fromPeerId: String) {
        try {
            val packetJson = String(data)
            val packet = Json.decodeFromString<NetworkPacket>(packetJson)
            
            when (packet.type) {
                "ChatMessage" -> {
                    val chatMessage = Json.decodeFromString<NetworkMessage.ChatMessage>(packet.payload)
                    handleChatMessage(chatMessage, fromPeerId)
                }
                "DiscoveryAnnouncement" -> {
                    val discovery = Json.decodeFromString<NetworkMessage.DiscoveryAnnouncement>(packet.payload)
                    handleDiscoveryAnnouncement(discovery, fromPeerId)
                }
                "DeliveryReceipt" -> {
                    val receipt = Json.decodeFromString<NetworkMessage.DeliveryReceipt>(packet.payload)
                    handleDeliveryReceipt(receipt)
                }
                "ChannelAnnouncement" -> {
                    val channel = Json.decodeFromString<NetworkMessage.ChannelAnnouncement>(packet.payload)
                    handleChannelAnnouncement(channel)
                }
            }
        } catch (e: Exception) {
            // Log error and ignore malformed packets
            Log.e("NetworkLayer", "Failed to process packet: ${e.message}")
        }
    }
}
```

## 9. Error Handling and Resilience

### 9.1 Simple Error Handling Strategy
```kotlin
class ErrorHandler {
    
    // Simple retry mechanism
    fun <T> retryOperation(maxRetries: Int = 3, operation: () -> T): T? {
        repeat(maxRetries) { attempt ->
            try {
                return operation()
            } catch (e: Exception) {
                if (attempt == maxRetries - 1) {
                    Log.e("ErrorHandler", "Operation failed after $maxRetries attempts", e)
                    return null
                }
                Thread.sleep(1000L * (attempt + 1)) // Simple backoff
            }
        }
        return null
    }
    
    // Handle network connection failures
    fun handleNetworkError(error: Exception) {
        when (error) {
            is BluetoothException -> {
                // Try to restart Bluetooth discovery
                restartBluetoothDiscovery()
            }
            is WifiP2pException -> {
                // Try to restart Wi-Fi Direct
                restartWiFiDirectDiscovery()
            }
            else -> {
                // General network error - log and continue
                Log.w("NetworkError", "Network operation failed", error)
            }
        }
    }
    
    // Handle storage errors
    fun handleStorageError(error: Exception) {
        // Simple approach: clear corrupted data and restart
        if (isCorruptionError(error)) {
            clearCorruptedData()
            restartApp()
        }
    }
}
```

### 9.2 Message Persistence and Retry
```kotlin
class MessagePersistenceManager {
    
    private val pendingMessages = mutableListOf<Message>()
    
    // Save message for retry if network send fails
    fun queueMessageForRetry(message: Message) {
        pendingMessages.add(message)
        database.saveMessage(message.copy(isDelivered = false))
    }
    
    // Periodically retry failed messages
    fun retryPendingMessages() {
        val currentTime = System.currentTimeMillis()
        val messagesToRetry = database.getAllPendingMessages()
        
        messagesToRetry.forEach { message ->
            // Retry if more than 30 seconds old
            if (currentTime - message.timestamp > 30_000) {
                messageRouter.sendMessage(message)
            }
        }
    }
    
    // Mark message as delivered when we get confirmation
    fun markDelivered(messageId: String) {
        database.markMessageDelivered(messageId)
        pendingMessages.removeIf { it.id == messageId }
    }
}
```

## 10. Permissions and Android Integration

### 10.1 Required Permissions
```xml
<!-- Manifest permissions -->
<uses-permission android:name="android.permission.BLUETOOTH" />
<uses-permission android:name="android.permission.BLUETOOTH_ADMIN" />
<uses-permission android:name="android.permission.ACCESS_WIFI_STATE" />
<uses-permission android:name="android.permission.CHANGE_WIFI_STATE" />
<uses-permission android:name="android.permission.ACCESS_FINE_LOCATION" />
<uses-permission android:name="android.permission.RECORD_AUDIO" />
<uses-permission android:name="android.permission.WRITE_EXTERNAL_STORAGE" />
<uses-permission android:name="android.permission.READ_EXTERNAL_STORAGE" />
<uses-permission android:name="android.permission.CAMERA" />

<!-- For newer Android versions -->
<uses-permission android:name="android.permission.BLUETOOTH_SCAN" />
<uses-permission android:name="android.permission.BLUETOOTH_ADVERTISE" />
<uses-permission android:name="android.permission.BLUETOOTH_CONNECT" />
<uses-permission android:name="android.permission.NEARBY_WIFI_DEVICES" />
```

### 10.2 Permission Handling
```kotlin
class PermissionManager(private val activity: Activity) {
    
    companion object {
        private const val PERMISSION_REQUEST_CODE = 1001
    }
    
    private val requiredPermissions = arrayOf(
        Manifest.permission.BLUETOOTH,
        Manifest.permission.BLUETOOTH_ADMIN,
        Manifest.permission.ACCESS_FINE_LOCATION,
        Manifest.permission.RECORD_AUDIO,
        Manifest.permission.WRITE_EXTERNAL_STORAGE
    )
    
    fun requestAllPermissions() {
        val missingPermissions = requiredPermissions.filter {
            ContextCompat.checkSelfPermission(activity, it) != PackageManager.PERMISSION_GRANTED
        }.toTypedArray()
        
        if (missingPermissions.isNotEmpty()) {
            ActivityCompat.requestPermissions(
                activity,
                missingPermissions,
                PERMISSION_REQUEST_CODE
            )
        }
    }
    
    fun areAllPermissionsGranted(): Boolean {
        return requiredPermissions.all {
            ContextCompat.checkSelfPermission(activity, it) == PackageManager.PERMISSION_GRANTED
        }
    }
}
```

### 10.3 Battery Optimization
```kotlin
class PowerManager {
    
    // Request to ignore battery optimization for background operation
    fun requestBatteryOptimizationExemption(context: Context) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
            val powerManager = context.getSystemService(Context.POWER_SERVICE) as android.os.PowerManager
            if (!powerManager.isIgnoringBatteryOptimizations(context.packageName)) {
                val intent = Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS).apply {
                    data = Uri.parse("package:${context.packageName}")
                }
                context.startActivity(intent)
            }
        }
    }
}
```

## 11. Testing Strategy (Keep Simple)

### 11.1 Unit Tests
```kotlin
// Simple unit tests for core functions
class CryptoManagerTest {
    
    @Test
    fun testEncryptionDecryption() {
        val cryptoManager = CryptoManager()
        val keyPair = cryptoManager.generateKeyPair()
        
        val originalMessage = "Hello, World!"
        val encrypted = cryptoManager.encryptMessage(originalMessage, keyPair.first)
        val decrypted = cryptoManager.decryptMessage(encrypted)
        
        assertEquals(originalMessage, decrypted)
    }
}

class MessageRouterTest {
    
    @Test
    fun testMessageRouting() {
        val router = MessageRouter()
        val message = createTestMessage()
        
        // Test that message is routed correctly
        router.receiveMessage(message, "peer1")
        
        // Verify it was stored and forwarded
        assertTrue(router.hasMessage(message.id))
    }
}
```

### 11.2 Integration Testing
```kotlin
// Simple end-to-end tests
class IntegrationTest {
    
    @Test
    fun testFullMessageFlow() {
        // Create two mock devices
        val device1 = createMockDevice("user1")
        val device2 = createMockDevice("user2")
        
        // Connect devices
        device1.connectTo(device2)
        
        // Send message from device1 to device2
        val message = "Test message"
        device1.sendMessage(message, device2.userId)
        
        // Verify message was received and decrypted correctly
        val receivedMessages = device2.getReceivedMessages()
        assertEquals(1, receivedMessages.size)
        assertEquals(message, receivedMessages.first().content)
    }
}
```

## 12. Performance Optimization (Simple Approach)

### 12.1 Memory Management
```kotlin
class MemoryManager {
    
    // Simple message cleanup - keep only recent messages in memory
    fun cleanupOldMessages() {
        val cutoffTime = System.currentTimeMillis() - TimeUnit.DAYS.toMillis(30)
        database.deleteMessagesOlderThan(cutoffTime)
    }
    
    // Limit file cache size
    fun cleanupFileCache() {
        val cacheDir = File(context.cacheDir, "nexa_files")
        val maxCacheSize = 100 * 1024 * 1024 // 100MB
        
        if (cacheDir.exists()) {
            val files = cacheDir.listFiles()?.sortedBy { it.lastModified() } ?: return
            var totalSize = files.sumOf { it.length() }
            
            // Delete oldest files if over limit
            for (file in files) {
                if (totalSize <= maxCacheSize) break
                totalSize -= file.length()
                file.delete()
            }
        }
    }
    
    // Simple background cleanup task
    fun startPeriodicCleanup() {
        Timer().schedule(object : TimerTask() {
            override fun run() {
                cleanupOldMessages()
                cleanupFileCache()
            }
        }, 0, TimeUnit.HOURS.toMillis(6)) // Every 6 hours
    }
}
```

### 12.2 Network Optimization
```kotlin
class NetworkOptimizer {
    
    // Simple connection prioritization
    fun prioritizeConnections() {
        val connections = connectionManager.getActiveConnections()
        
        // Prefer Wi-Fi Direct over Bluetooth for better bandwidth
        connections.sortedBy { connection ->
            when (connection.type) {
                ConnectionType.WIFI_DIRECT -> 1
                ConnectionType.BLUETOOTH -> 2
            }
        }
    }
    
    // Simple message batching for efficiency
    fun batchMessages(messages: List<Message>): List<ByteArray> {
        return messages.chunked(5).map { batch ->
            val batchJson = Json.encodeToString(batch)
            batchJson.toByteArray()
        }
    }
    
    // Adaptive message retry intervals
    fun getRetryInterval(attemptNumber: Int): Long {
        return minOf(1000L * (1 shl attemptNumber), 30000L) // Max 30 seconds
    }
}
```

## 13. User Experience Considerations

### 13.1 Offline Indicators
```kotlin
class StatusManager {
    
    // Simple online/offline status
    fun getNetworkStatus(): NetworkStatus {
        val hasActiveConnections = connectionManager.hasActiveConnections()
        val nearbyPeers = discoveryManager.getNearbyPeersCount()
        
        return when {
            hasActiveConnections && nearbyPeers > 0 -> NetworkStatus.CONNECTED
            nearbyPeers > 0 -> NetworkStatus.PEERS_NEARBY
            else -> NetworkStatus.OFFLINE
        }
    }
    
    // Update UI based on network status
    fun updateStatusIndicator(statusView: View, status: NetworkStatus) {
        when (status) {
            NetworkStatus.CONNECTED -> {
                statusView.setBackgroundColor(Color.GREEN)
                (statusView as TextView).text = "Connected"
            }
            NetworkStatus.PEERS_NEARBY -> {
                statusView.setBackgroundColor(Color.YELLOW)
                (statusView as TextView).text = "Peers Nearby"
            }
            NetworkStatus.OFFLINE -> {
                statusView.setBackgroundColor(Color.RED)
                (statusView as TextView).text = "Offline"
            }
        }
    }
}

enum class NetworkStatus {
    CONNECTED, PEERS_NEARBY, OFFLINE
}
```

### 13.2 Message Delivery Status
```kotlin
class DeliveryStatusManager {
    
    // Simple delivery status tracking
    fun getMessageStatus(messageId: String): MessageStatus {
        val message = database.getMessage(messageId)
        return when {
            message == null -> MessageStatus.FAILED
            message.isDelivered -> MessageStatus.DELIVERED
            isMessageInTransit(messageId) -> MessageStatus.SENDING
            else -> MessageStatus.PENDING
        }
    }
    
    // Update message UI with status indicators
    fun updateMessageStatusUI(messageView: View, status: MessageStatus) {
        val statusIcon = messageView.findViewById<ImageView>(R.id.status_icon)
        
        when (status) {
            MessageStatus.SENDING -> statusIcon.setImageResource(R.drawable.ic_sending)
            MessageStatus.DELIVERED -> statusIcon.setImageResource(R.drawable.ic_delivered)
            MessageStatus.PENDING -> statusIcon.setImageResource(R.drawable.ic_pending)
            MessageStatus.FAILED -> statusIcon.setImageResource(R.drawable.ic_failed)
        }
    }
}

enum class MessageStatus {
    SENDING, DELIVERED, PENDING, FAILED
}
```

### 13.3 Simple Notification System
```kotlin
class NotificationManager(private val context: Context) {
    
    companion object {
        private const val CHANNEL_ID = "nexa_messages"
        private const val NOTIFICATION_ID = 1001
    }
    
    init {
        createNotificationChannel()
    }
    
    private fun createNotificationChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val channel = NotificationChannel(
                CHANNEL_ID,
                "Nexa Messages",
                NotificationManager.IMPORTANCE_DEFAULT
            ).apply {
                description = "New messages from Nexa network"
            }
            
            val notificationManager = context.getSystemService(Context.NOTIFICATION_SERVICE) 
                as android.app.NotificationManager
            notificationManager.createNotificationChannel(channel)
        }
    }
    
    // Show simple notification for new message
    fun showMessageNotification(senderName: String, messagePreview: String) {
        val notification = NotificationCompat.Builder(context, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_nexa)
            .setContentTitle("New message from $senderName")
            .setContentText(messagePreview)
            .setPriority(NotificationCompat.PRIORITY_DEFAULT)
            .setAutoCancel(true)
            .build()
        
        with(NotificationManagerCompat.from(context)) {
            if (ActivityCompat.checkSelfPermission(
                context,
                Manifest.permission.POST_NOTIFICATIONS
            ) == PackageManager.PERMISSION_GRANTED) {
                notify(NOTIFICATION_ID, notification)
            }
        }
    }
}
```

## 14. Security Considerations

### 14.1 Simple Security Measures
```kotlin
class SecurityManager {
    
    // Simple spam prevention
    private val messageRateLimit = mutableMapOf<String, Long>()
    private val maxMessagesPerMinute = 30
    
    fun isMessageAllowed(senderId: String): Boolean {
        val currentTime = System.currentTimeMillis()
        val lastMessageTime = messageRateLimit[senderId] ?: 0
        
        return if (currentTime - lastMessageTime > 2000) { // 2 seconds between messages
            messageRateLimit[senderId] = currentTime
            true
        } else {
            false
        }
    }
    
    // Simple trusted contact verification
    fun isTrustedContact(userId: String): Boolean {
        val contact = database.getContact(userId)
        return contact?.isTrusted == true
    }
    
    // Block malicious users
    private val blockedUsers = mutableSetOf<String>()
    
    fun blockUser(userId: String) {
        blockedUsers.add(userId)
        database.markUserAsBlocked(userId)
    }
    
    fun isUserBlocked(userId: String): Boolean {
        return blockedUsers.contains(userId)
    }
    
    // Simple message validation
    fun validateMessage(message: Message): Boolean {
        return when {
            message.content.length > 10000 -> false // Too long
            message.hops > 10 -> false // Too many hops
            isUserBlocked(message.senderId) -> false // From blocked user
            else -> true
        }
    }
}
```

### 14.2 Data Protection
```kotlin
class DataProtection {
    
    // Simple app lock with PIN
    private var appPin: String? = null
    private var isUnlocked = false
    private var lastUnlockTime = 0L
    
    fun setAppPin(pin: String) {
        // Store encrypted PIN in SharedPreferences
        val encryptedPin = hashPin(pin)
        context.getSharedPreferences("nexa_security", Context.MODE_PRIVATE)
            .edit()
            .putString("app_pin", encryptedPin)
            .apply()
        appPin = encryptedPin
    }
    
    fun validatePin(pin: String): Boolean {
        val hashedPin = hashPin(pin)
        return hashedPin == appPin
    }
    
    fun unlockApp(pin: String): Boolean {
        if (validatePin(pin)) {
            isUnlocked = true
            lastUnlockTime = System.currentTimeMillis()
            return true
        }
        return false
    }
    
    fun requireUnlock(): Boolean {
        val currentTime = System.currentTimeMillis()
        // Auto-lock after 5 minutes of inactivity
        if (currentTime - lastUnlockTime > TimeUnit.MINUTES.toMillis(5)) {
            isUnlocked = false
        }
        return !isUnlocked
    }
    
    private fun hashPin(pin: String): String {
        val md = MessageDigest.getInstance("SHA-256")
        val hashedBytes = md.digest(pin.toByteArray())
        return Base64.encodeToString(hashedBytes, Base64.NO_WRAP)
    }
}
```

## 15. Background Services

### 15.1 Simple Background Service
```kotlin
class NeXaBackgroundService : Service() {
    
    private lateinit var connectionManager: ConnectionManager
    private lateinit var discoveryManager: DiscoveryManager
    private lateinit var messageRouter: MessageRouter
    
    private val serviceHandler = Handler(Looper.getMainLooper())
    private var isRunning = false
    
    override fun onBind(intent: Intent?): IBinder? = null
    
    override fun onCreate() {
        super.onCreate()
        
        // Initialize core components
        connectionManager = ConnectionManager()
        discoveryManager = DiscoveryManager()
        messageRouter = MessageRouter()
        
        createForegroundNotification()
    }
    
    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        startForegroundService()
        return START_STICKY // Restart if killed
    }
    
    private fun startForegroundService() {
        if (isRunning) return
        isRunning = true
        
        // Start network discovery and connections
        discoveryManager.startDiscovery()
        connectionManager.startAdvertising()
        
        // Periodic tasks
        startPeriodicTasks()
    }
    
    private fun startPeriodicTasks() {
        // Check for pending messages every 30 seconds
        val messageCheckTask = object : Runnable {
            override fun run() {
                if (isRunning) {
                    retryPendingMessages()
                    serviceHandler.postDelayed(this, 30000)
                }
            }
        }
        serviceHandler.post(messageCheckTask)
        
        // Cleanup old data every hour
        val cleanupTask = object : Runnable {
            override fun run() {
                if (isRunning) {
                    performCleanup()
                    serviceHandler.postDelayed(this, TimeUnit.HOURS.toMillis(1))
                }
            }
        }
        serviceHandler.post(cleanupTask)
    }
    
    private fun createForegroundNotification() {
        val notification = NotificationCompat.Builder(this, "nexa_service")
            .setContentTitle("Nexa Network")
            .setContentText("Running in background")
            .setSmallIcon(R.drawable.ic_nexa)
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .build()
        
        startForeground(2001, notification)
    }
    
    override fun onDestroy() {
        isRunning = false
        discoveryManager.stopDiscovery()
        connectionManager.stopAdvertising()
        super.onDestroy()
    }
}
```

### 15.2 Service Lifecycle Management
```kotlin
class ServiceManager(private val context: Context) {
    
    fun startBackgroundService() {
        val intent = Intent(context, NeXaBackgroundService::class.java)
        
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            context.startForegroundService(intent)
        } else {
            context.startService(intent)
        }
    }
    
    fun stopBackgroundService() {
        val intent = Intent(context, NeXaBackgroundService::class.java)
        context.stopService(intent)
    }
    
    // Auto-start service on boot
    class BootReceiver : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            if (intent.action == Intent.ACTION_BOOT_COMPLETED) {
                ServiceManager(context).startBackgroundService()
            }
        }
    }
}
```

## 16. File and Media Handling

### 16.1 Simple Media Management
```kotlin
class MediaManager(private val context: Context) {
    
    private val mediaDirectory = File(context.filesDir, "nexa_media")
    
    init {
        if (!mediaDirectory.exists()) {
            mediaDirectory.mkdirs()
        }
    }
    
    // Save received media file
    fun saveMediaFile(fileName: String, data: ByteArray): String {
        val file = File(mediaDirectory, fileName)
        file.writeBytes(data)
        return file.absolutePath
    }
    
    // Get media file for display
    fun getMediaFile(fileName: String): File? {
        val file = File(mediaDirectory, fileName)
        return if (file.exists()) file else null
    }
    
    // Simple image compression
    fun compressImage(imagePath: String, maxSizeKB: Int = 500): ByteArray {
        val bitmap = BitmapFactory.decodeFile(imagePath)
        var quality = 90
        var compressedData: ByteArray
        
        do {
            val stream = ByteArrayOutputStream()
            bitmap.compress(Bitmap.CompressFormat.JPEG, quality, stream)
            compressedData = stream.toByteArray()
            quality -= 10
        } while (compressedData.size > maxSizeKB * 1024 && quality > 10)
        
        return compressedData
    }
    
    // Simple video thumbnail
    fun createVideoThumbnail(videoPath: String): Bitmap? {
        return ThumbnailUtils.createVideoThumbnail(
            videoPath,
            MediaStore.Images.Thumbnails.MINI_KIND
        )
    }
}
```

### 16.2 Audio Recording and Playback
```kotlin
class AudioManager {
    
    private var mediaRecorder: MediaRecorder? = null
    private var mediaPlayer: MediaPlayer? = null
    
    // Simple audio recording
    fun startRecording(outputFile: String) {
        mediaRecorder = MediaRecorder().apply {
            setAudioSource(MediaRecorder.AudioSource.MIC)
            setOutputFormat(MediaRecorder.OutputFormat.MPEG_4)
            setAudioEncoder(MediaRecorder.AudioEncoder.AAC)
            setAudioEncodingBitRate(64000)
            setAudioSamplingRate(44100)
            setOutputFile(outputFile)
            
            prepare()
            start()
        }
    }
    
    fun stopRecording(): Boolean {
        return try {
            mediaRecorder?.apply {
                stop()
                release()
            }
            mediaRecorder = null
            true
        } catch (e: Exception) {
            false
        }
    }
    
    // Simple audio playback
    fun playAudio(filePath: String) {
        mediaPlayer?.release()
        mediaPlayer = MediaPlayer().apply {
            setDataSource(filePath)
            prepare()
            start()
        }
    }
    
    fun stopAudio() {
        mediaPlayer?.apply {
            if (isPlaying) {
                stop()
            }
            release()
        }
        mediaPlayer = null
    }
}
```

## 17. QR Code Implementation

### 17.1 QR Code Generation and Scanning
```kotlin
class QRCodeManager {
    
    // Generate QR code for user connection info
    fun generateConnectionQR(user: User): Bitmap {
        val connectionInfo = Json.encodeToString(
            mapOf(
                "userId" to user.id,
                "username" to user.username,
                "publicKey" to user.publicKey,
                "timestamp" to System.currentTimeMillis()
            )
        )
        
        return generateQRCodeBitmap(connectionInfo, 512)
    }
    
    private fun generateQRCodeBitmap(content: String, size: Int): Bitmap {
        val writer = QRCodeWriter()
        val bitMatrix = writer.encode(content, BarcodeFormat.QR_CODE, size, size)
        val width = bitMatrix.width
        val height = bitMatrix.height
        val bitmap = Bitmap.createBitmap(width, height, Bitmap.Config.RGB_565)
        
        for (x in 0 until width) {
            for (y in 0 until height) {
                bitmap.setPixel(x, y, if (bitMatrix[x, y]) Color.BLACK else Color.WHITE)
            }
        }
        
        return bitmap
    }
    
    // Process scanned QR code
    fun processScannedQR(qrContent: String): Contact? {
        return try {
            val connectionData = Json.decodeFromString<Map<String, String>>(qrContent)
            
            Contact(
                userId = connectionData["userId"] ?: return null,
                username = connectionData["username"] ?: return null,
                publicKey = connectionData["publicKey"] ?: return null,
                lastSeen = System.currentTimeMillis(),
                isTrusted = true // QR codes create trusted connections
            )
        } catch (e: Exception) {
            null
        }
    }
}

// Simple QR scanner activity
class QRScanActivity : AppCompatActivity() {
    
    private lateinit var codeScanner: CodeScanner
    
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_qr_scan)
        
        val scannerView = findViewById<CodeScannerView>(R.id.scanner_view)
        codeScanner = CodeScanner(this, scannerView)
        
        codeScanner.decodeCallback = DecodeCallback { result ->
            runOnUiThread {
                processQRResult(result.text)
            }
        }
    }
    
    private fun processQRResult(qrContent: String) {
        val contact = QRCodeManager().processScannedQR(qrContent)
        if (contact != null) {
            // Add contact and show success
            database.saveContact(contact)
            showSuccess("Contact added: ${contact.username}")
            finish()
        } else {
            showError("Invalid QR code")
        }
    }
}
```

## 18. Settings and Configuration

### 18.1 Simple Settings Management
```kotlin
class SettingsManager(private val context: Context) {
    
    private val prefs = context.getSharedPreferences("nexa_settings", Context.MODE_PRIVATE)
    
    // User profile settings
    var username: String
        get() = prefs.getString("username", "") ?: ""
        set(value) = prefs.edit().putString("username", value).apply()
    
    var profilePicture: String?
        get() = prefs.getString("profile_picture", null)
        set(value) = prefs.edit().putString("profile_picture", value).apply()
    
    // Network settings
    var enableBluetooth: Boolean
        get() = prefs.getBoolean("enable_bluetooth", true)
        set(value) = prefs.edit().putBoolean("enable_bluetooth", value).apply()
    
    var enableWiFiDirect: Boolean
        get() = prefs.getBoolean("enable_wifi_direct", true)
        set(value) = prefs.edit().putBoolean("enable_wifi_direct", value).apply()
    
    var maxHops: Int
        get() = prefs.getInt("max_hops", 10)
        set(value) = prefs.edit().putInt("max_hops", value).apply()
    
    // Privacy settings
    var requirePinLock: Boolean
        get() = prefs.getBoolean("require_pin", false)
        set(value) = prefs.edit().putBoolean("require_pin", value).apply()
    
    var autoDeleteOldMessages: Boolean
        get() = prefs.getBoolean("auto_delete_old", true)
        set(value) = prefs.edit().putBoolean("auto_delete_old", value).apply()
    
    var messageRetentionDays: Int
        get() = prefs.getInt("retention_days", 30)
        set(value) = prefs.edit().putInt("retention_days", value).apply()
    
    // Notification settings
    var enableNotifications: Boolean
        get() = prefs.getBoolean("enable_notifications", true)
        set(value) = prefs.edit().putBoolean("enable_notifications", value).apply()
    
    var notificationSound: Boolean
        get() = prefs.getBoolean("notification_sound", true)
        set(value) = prefs.edit().putBoolean("notification_sound", value).apply()
}
```

### 18.2 Settings UI
```kotlin
class SettingsActivity : AppCompatActivity() {
    
    private lateinit var settingsManager: SettingsManager
    
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_settings)
        
        settingsManager = SettingsManager(this)
        
        setupProfileSection()
        setupNetworkSection()
        setupPrivacySection()
        setupNotificationSection()
    }
    
    private fun setupProfileSection() {
        val usernameEdit = findViewById<EditText>(R.id.username_edit)
        val profilePictureButton = findViewById<Button>(R.id.profile_picture_button)
        
        usernameEdit.setText(settingsManager.username)
        usernameEdit.setOnFocusChangeListener { _, hasFocus ->
            if (!hasFocus) {
                settingsManager.username = usernameEdit.text.toString()
            }
        }
        
        profilePictureButton.setOnClickListener {
            selectProfilePicture()
        }
    }
    
    private fun setupNetworkSection() {
        val bluetoothSwitch = findViewById<Switch>(R.id.bluetooth_switch)
        val wifiDirectSwitch = findViewById<Switch>(R.id.wifi_direct_switch)
        val maxHopsSeeker = findViewById<SeekBar>(R.id.max_hops_seek)
        
        bluetoothSwitch.isChecked = settingsManager.enableBluetooth
        bluetoothSwitch.setOnCheckedChangeListener { _, isChecked ->
            settingsManager.enableBluetooth = isChecked
        }
        
        wifiDirectSwitch.isChecked = settingsManager.enableWiFiDirect
        wifiDirectSwitch.setOnCheckedChangeListener { _, isChecked ->
            settingsManager.enableWiFiDirect = isChecked
        }
        
        maxHopsSeeker.progress = settingsManager.maxHops
        maxHopsSeeker.setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
            override fun onProgressChanged(seekBar: SeekBar?, progress: Int, fromUser: Boolean) {
                if (fromUser) {
                    settingsManager.maxHops = progress
                }
            }
            override fun onStartTrackingTouch(seekBar: SeekBar?) {}
            override fun onStopTrackingTouch(seekBar: SeekBar?) {}
        })
    }
}
```

## 19. Deployment and Distribution

### 19.1 Build Configuration
```kotlin
// build.gradle.kts (app level)
android {
    compileSdk = 34
    
    defaultConfig {
        applicationId = "com.nexa.app"
        minSdk = 21
        targetSdk = 34
        versionCode = 1
        versionName = "1.0.0"
        
        multiDexEnabled = true
    }
    
    buildTypes {
        release {
            isMinifyEnabled = false
            proguardFiles(
                getDefaultProguardFile("proguard-android-optimize.txt"),
                "proguard-rules.pro"
            )
        }
    }
    
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_1_8
        targetCompatibility = JavaVersion.VERSION_1_8
    }
    
    kotlinOptions {
        jvmTarget = "1.8"
    }
}

dependencies {
    implementation("androidx.core:core-ktx:1.12.0")
    implementation("androidx.appcompat:appcompat:1.6.1")
    implementation("com.google.android.material:material:1.10.0")
    implementation("androidx.constraintlayout:constraintlayout:2.1.4")
    
    // Room database
    implementation("androidx.room:room-runtime:2.6.0")
    implementation("androidx.room:room-ktx:2.6.0")
    kapt("androidx.room:room-compiler:2.6.0")
    
    // JSON serialization
    implementation("org.jetbrains.kotlinx:kotlinx-serialization-json:1.6.0")
    
    // QR code
    implementation("com.journeyapps:zxing-android-embedded:4.3.0")
    implementation("com.google.zxing:core:3.5.2")
    
    // Cryptography (choose one)
    implementation("com.github.joshjdevl.libsodiumjni:libsodium-jni-aar:2.0.2")
    // OR use built-in Android crypto (simpler but less secure)
    
    // Testing
    testImplementation("junit:junit:4.13.2")
    androidTestImplementation("androidx.test.ext:junit:1.1.5")
}
```

### 19.2 ProGuard Configuration
```
# Keep all classes related to networking
-keep class com.nexa.network.** { *; }

# Keep encryption classes
-keep class com.nexa.crypto.** { *; }

# Keep data models
-keep class com.nexa.** implements java.io.Serializable { *; }

# Keep Room database classes
-keep class * extends androidx.room.RoomDatabase
-keep @androidx.room.Entity class *
-dontwarn androidx.room.paging.**

# Keep Kotlin serialization
-keepattributes *Annotation*, InnerClasses
-dontnote kotlinx.serialization.AnnotationsKt
```

## 20. Maintenance and Updates

### 20.1 Simple Update Mechanism
```kotlin
class UpdateManager {
    
    // Simple version checking (when internet is available)
    fun checkForUpdates(callback: (Boolean) -> Unit) {
        // Only check when connected to internet
        if (isInternetAvailable()) {
            // Check for new version from GitHub releases or similar
            // Simple HTTP request to check version
            GlobalScope.launch {
                val hasUpdate = checkVersionOnServer()
                callback(hasUpdate)
            }
        }
    }
    
    // Simple database migration
    fun migrateDatabase(oldVersion: Int, newVersion: Int) {
        when (oldVersion) {
            1 -> {
                // Migration from version 1 to 2
                database.execSQL("ALTER TABLE messages ADD COLUMN filePath TEXT")
            }
            2 -> {
                // Migration from version 2 to 3
                database.execSQL("CREATE TABLE channels (...)")
            }
        }
    }
}
```

### 20.2 Error Reporting
```kotlin
class ErrorReporter {
    
    // Simple crash reporting (stored locally)
    fun reportCrash(exception: Throwable) {
        val crashReport = CrashReport(
            timestamp = System.currentTimeMillis(),
            exception = exception.toString(),
            stackTrace = exception.stackTraceToString(),
            appVersion = BuildConfig.VERSION_NAME,
            androidVersion = Build.VERSION.RELEASE
        )
        
        // Save crash report locally
        saveCrashReportLocally(crashReport)
        
        // Try to send via network if available
        trySendCrashReport(crashReport)
    }
    
    private fun saveCrashReportLocally(report: CrashReport) {
        val file = File(context.filesDir, "crashes/${report.timestamp}.json")
        file.parentFile?.mkdirs()
        file.writeText(Json.encodeToString(report))
    }
}
```

## 21. Final Implementation Checklist

### 21.1 Core Features Completion List
- [ ] User creation and local storage
- [ ] Basic encryption/decryption
- [ ] Bluetooth discovery and connection
- [ ] Wi-Fi Direct discovery and connection
- [ ] Text message sending/receiving
- [ ] Message routing (store-and-forward)
- [ ] Local message storage
- [ ] Contact management
- [ ] QR code generation/scanning
- [ ] Voice message recording/playback
- [ ] Image/file sharing
- [ ] Group chat (channels)
- [ ] Basic UI for all features
- [ ] Background service
- [ ] Notifications
- [ ] Settings management
- [ ] Basic security measures

### 21.2 Testing Checklist
- [ ] Unit tests for core functions
- [ ] Integration tests for message flow
- [ ] Device-to-device testing
- [ ] Multi-hop message testing
- [ ] Performance testing with multiple connections
- [ ] Battery usage optimization
- [ ] Memory leak testing
- [ ] Encryption/decryption verification
- [ ] QR code functionality testing
- [ ] File transfer testing

### 21.3 Deployment Checklist
- [ ] App signing certificate
- [ ] ProGuard configuration
- [ ] Permissions optimization
- [ ] APK size optimization
- [ ] Battery optimization whitelist request
- [ ] User guide/documentation
- [ ] Privacy policy
- [ ] Terms of service
- [ ] F-Droid or direct APK distribution setup

This comprehensive development plan provides a straightforward, no-frills approach to building the
        