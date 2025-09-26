package com.example.rednexa.viewmodel

import android.net.Uri
import android.util.Log
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.example.rednexa.data.CommentRepository
import com.example.rednexa.data.ContactRepository
import com.example.rednexa.data.PostRepository
import com.example.rednexa.data.UserRepository
import com.example.rednexa.messaging.MessageRouter
import com.example.rednexa.model.Post
import com.example.rednexa.model.User
import com.example.rednexa.utils.MemoryManager
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.launch
import java.util.UUID

data class PostWithAuthor(
    val post: Post,
    val authorUsername: String,
    val commentCount: Int
)

data class FeedUiState(
    val posts: List<PostWithAuthor> = emptyList(),
    val currentUser: User? = null,
    val isLoading: Boolean = true,
    val error: String? = null
)

class FeedViewModel(
    private val postRepository: PostRepository,
    private val userRepository: UserRepository,
    private val contactRepository: ContactRepository,
    private val commentRepository: CommentRepository,
    private val memoryManager: MemoryManager,
    private val messageRouter: MessageRouter
) : ViewModel() {

    private val _uiState = MutableStateFlow(FeedUiState())
    val uiState: StateFlow<FeedUiState> = _uiState.asStateFlow()

    init {
        Log.d(TAG, "Initializing FeedViewModel.")
        loadFeedData()
    }

    private fun loadFeedData() {
        Log.d(TAG, "loadFeedData: Loading all posts, contacts, and comments for feed.")
        viewModelScope.launch {
            _uiState.value = _uiState.value.copy(isLoading = true, error = null)
            try {
                combine(
                    postRepository.getAllPostsSortedByTimestampDesc(),
                    userRepository.getUserFlow(),
                    contactRepository.getAllContacts(),
                    commentRepository.getAllComments()
                ) { posts, user, contacts, allComments ->
                    Log.d(TAG, "loadFeedData: Combining ${posts.size} posts, ${contacts.size} contacts, ${allComments.size} comments.")
                    val postsWithAuthor = posts.map { post ->
                        val author = contacts.find { it.userId == post.authorId }?.username
                            ?: if (post.authorId == user?.id) user.username else "Unknown"
                        val commentCount = allComments.count { it.postId == post.postId }
                        PostWithAuthor(post, author, commentCount)
                    }
                    _uiState.value.copy(
                        posts = postsWithAuthor,
                        currentUser = user,
                        isLoading = false
                    )
                }.collect { newState ->
                    _uiState.value = newState
                }
            } catch (e: Exception) {
                Log.e(TAG, "loadFeedData: Error loading feed data.", e)
                _uiState.value = _uiState.value.copy(isLoading = false, error = e.localizedMessage)
            }
        }
    }

    fun createPost(content: String, imageUri: Uri?) {
        Log.i(TAG, "createPost: User creating new post. Has image: ${imageUri != null}")
        viewModelScope.launch {
            val currentUser = _uiState.value.currentUser
            if (currentUser == null) {
                Log.e(TAG, "createPost: Cannot create post, current user is null.")
                return@launch
            }

            val imagePath = imageUri?.let { uri ->
                Log.d(TAG, "createPost: Copying image from URI $uri")
                memoryManager.copyFileFromUri(uri)?.absolutePath
            }

            val post = Post(
                postId = UUID.randomUUID().toString(),
                authorId = currentUser.id,
                content = content,
                imagePath = imagePath,
                timestamp = System.currentTimeMillis()
            )
            Log.d(TAG, "createPost: Inserting post ${post.postId} locally and broadcasting.")
            postRepository.insertPost(post)
            messageRouter.broadcastNewPost(post)
        }
    }

    companion object {
        private const val TAG = "FeedViewModel"
        fun provideFactory(
            postRepository: PostRepository,
            userRepository: UserRepository,
            contactRepository: ContactRepository,
            commentRepository: CommentRepository,
            memoryManager: MemoryManager,
            messageRouter: MessageRouter
        ): ViewModelProvider.Factory = object : ViewModelProvider.Factory {
            @Suppress("UNCHECKED_CAST")
            override fun <T : ViewModel> create(modelClass: Class<T>): T {
                return FeedViewModel(postRepository, userRepository, contactRepository, commentRepository, memoryManager, messageRouter) as T
            }
        }
    }
}