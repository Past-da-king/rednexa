package com.example.rednexa.ui.composables

import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.automirrored.filled.Comment
import androidx.compose.material.icons.filled.Image
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.navigation.NavController
import coil.compose.AsyncImage
import com.example.rednexa.NexaApplication
import com.example.rednexa.ui.Screen
import com.example.rednexa.viewmodel.FeedViewModel
import com.example.rednexa.viewmodel.PostWithAuthor

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun FeedScreen(navController: NavController) {
    val context = LocalContext.current
    val nexaApp = context.applicationContext as NexaApplication
    val feedViewModel: FeedViewModel = viewModel(factory = FeedViewModel.provideFactory(nexaApp.postRepository, nexaApp.userRepository, nexaApp.contactRepository, nexaApp.commentRepository, nexaApp.memoryManager, nexaApp.messageRouter))
    val uiState by feedViewModel.uiState.collectAsState()

    var showCreatePostDialog by remember { mutableStateOf(false) }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("Public Feed") },
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = MaterialTheme.colorScheme.primary,
                    titleContentColor = MaterialTheme.colorScheme.onPrimary
                )
            )
        },
        floatingActionButton = {
            FloatingActionButton(onClick = { showCreatePostDialog = true }) {
                Icon(Icons.Default.Add, contentDescription = "Create Post")
            }
        },
        bottomBar = { BottomNav(navController) }
    ) { paddingValues ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(paddingValues)
        ) {
            if (uiState.isLoading) {
                Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    CircularProgressIndicator()
                }
            } else if (uiState.error != null) {
                Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    Text("Error: ${uiState.error}")
                }
            } else {
                LazyColumn(modifier = Modifier.fillMaxSize(), contentPadding = PaddingValues(8.dp)) {
                    items(uiState.posts) { postWithAuthor ->
                        PostItem(postWithAuthor = postWithAuthor, onPostClick = {
                            navController.navigate(Screen.PostDetails.createRoute(postWithAuthor.post.postId))
                        })
                    }
                }
            }
        }

        if (showCreatePostDialog) {
            CreatePostDialog(
                onDismiss = { showCreatePostDialog = false },
                onPost = {
                    content, imageUri ->
                    feedViewModel.createPost(content, imageUri)
                    showCreatePostDialog = false
                }
            )
        }
    }
}

@Composable
fun PostItem(postWithAuthor: PostWithAuthor, onPostClick: () -> Unit, isClickable: Boolean = true) {
    Card(
        modifier = Modifier
            .fillMaxWidth()
            .padding(8.dp)
            .then(if (isClickable) Modifier.clickable { onPostClick() } else Modifier),
        elevation = CardDefaults.cardElevation(4.dp)
    ) {
        Column(modifier = Modifier.padding(16.dp)) {
            Text(text = postWithAuthor.authorUsername, fontWeight = FontWeight.Bold)
            Spacer(modifier = Modifier.height(4.dp))
            if (postWithAuthor.post.content.isNotBlank()) {
                Text(text = postWithAuthor.post.content)
                Spacer(modifier = Modifier.height(8.dp))
            }
            postWithAuthor.post.imagePath?.let {
                AsyncImage(
                    model = it,
                    contentDescription = "Post image",
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(200.dp),
                    contentScale = ContentScale.Crop
                )
                Spacer(modifier = Modifier.height(8.dp))
            }
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    text = android.text.format.DateFormat.format("MM/dd/yyyy hh:mm a", postWithAuthor.post.timestamp).toString(),
                    style = MaterialTheme.typography.bodySmall
                )
                Spacer(modifier = Modifier.weight(1f))
                Icon(Icons.AutoMirrored.Filled.Comment, contentDescription = "Comment count", modifier = Modifier.size(16.dp))
                Spacer(modifier = Modifier.width(4.dp))
                Text(text = postWithAuthor.commentCount.toString(), style = MaterialTheme.typography.bodySmall)
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun CreatePostDialog(onDismiss: () -> Unit, onPost: (String, Uri?) -> Unit) {
    var postContent by remember { mutableStateOf("") }
    var imageUri by remember { mutableStateOf<Uri?>(null) }

    val imagePickerLauncher = rememberLauncherForActivityResult(contract = ActivityResultContracts.GetContent()) { uri: Uri? ->
        imageUri = uri
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Create a new post") },
        text = {
            Column {
                OutlinedTextField(
                    value = postContent,
                    onValueChange = { postContent = it },
                    label = { Text("What's on your mind?") },
                    modifier = Modifier.fillMaxWidth()
                )
                Spacer(modifier = Modifier.height(8.dp))
                imageUri?.let {
                    AsyncImage(
                        model = it,
                        contentDescription = "Selected image",
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(150.dp)
                    )
                }
            }
        },
        confirmButton = {
            Row {
                IconButton(onClick = { imagePickerLauncher.launch("image/*") }) {
                    Icon(Icons.Default.Image, contentDescription = "Add image")
                }
                Button(onClick = {
                    if (postContent.isNotBlank() || imageUri != null) {
                        onPost(postContent, imageUri)
                    }
                }) {
                    Text("Post")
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
