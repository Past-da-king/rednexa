package com.example.rednexa.ui.composables

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.Send
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.navigation.NavController
import coil.compose.AsyncImage
import com.example.rednexa.NexaApplication
import com.example.rednexa.viewmodel.PostDetailsViewModel
import com.example.rednexa.viewmodel.CommentWithAuthor

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PostDetailsScreen(navController: NavController, postId: String) {
    val context = LocalContext.current
    val nexaApp = context.applicationContext as NexaApplication
    val postDetailsViewModel: PostDetailsViewModel = viewModel(factory = PostDetailsViewModel.provideFactory(postId, nexaApp.postRepository, nexaApp.commentRepository, nexaApp.userRepository, nexaApp.contactRepository, nexaApp.messageRouter))
    val uiState by postDetailsViewModel.uiState.collectAsState()

    var commentContent by remember { mutableStateOf("") }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("Post Details") },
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
                LazyColumn(modifier = Modifier.weight(1f)) {
                    item {
                        uiState.post?.let {
                            PostItem(postWithAuthor = it, onPostClick = {}, isClickable = false)
                        }
                    }
                    items(uiState.comments) { comment ->
                        CommentItem(comment = comment)
                    }
                }
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    OutlinedTextField(
                        value = commentContent,
                        onValueChange = { commentContent = it },
                        label = { Text("Add a comment...") },
                        modifier = Modifier.weight(1f)
                    )
                    IconButton(onClick = {
                        if (commentContent.isNotBlank()) {
                            postDetailsViewModel.addComment(commentContent)
                            commentContent = ""
                        }
                    }) {
                        Icon(Icons.AutoMirrored.Filled.Send, contentDescription = "Send comment")
                    }
                }
            }
        }
    }
}

@Composable
fun CommentItem(comment: CommentWithAuthor) {
    Card(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 4.dp),
        elevation = CardDefaults.cardElevation(2.dp)
    ) {
        Column(modifier = Modifier.padding(12.dp)) {
            Text(text = comment.authorUsername, fontWeight = FontWeight.Bold)
            Spacer(modifier = Modifier.height(4.dp))
            Text(text = comment.comment.content)
            Spacer(modifier = Modifier.height(4.dp))
            Text(
                text = android.text.format.DateFormat.format("MM/dd/yyyy hh:mm a", comment.comment.timestamp).toString(),
                style = MaterialTheme.typography.bodySmall
            )
        }
    }
}
