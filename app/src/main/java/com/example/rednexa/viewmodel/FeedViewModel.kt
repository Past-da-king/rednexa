package com.example.rednexa.viewmodel

import android.net.Uri
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.example.rednexa.data.CommentRepository
import com.example.rednexa.data.ContactRepository
import com.example.rednexa.data.PostRepository
import com.example.rednexa.data.UserRepository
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
    private val messageRouter: com.example.rednexa.messaging.MessageRouter
) : ViewModel() {

    private val _uiState = MutableStateFlow(FeedUiState())
    val uiState: StateFlow<FeedUiState> = _uiState.asStateFlow()

    init {
        loadFeedData()
    }

    private fun loadFeedData() {
        viewModelScope.launch {
            _uiState.value = _uiState.value.copy(isLoading = true, error = null)
            try {
                combine(
                    postRepository.getAllPostsSortedByTimestampDesc(),
                    userRepository.getUserFlow(),
                    contactRepository.getAllContacts(),
                    // This is not efficient, but for simplicity we do it like this.
                    // A better approach would be to have a query that returns the comment count for each post.
                    commentRepository.getAllComments() 
                ) { posts, user, contacts, allComments ->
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
                _uiState.value = _uiState.value.copy(isLoading = false, error = e.localizedMessage)
            }
        }
    }

    fun createPost(content: String, imageUri: Uri?) {
        viewModelScope.launch {
            val currentUser = _uiState.value.currentUser ?: return@launch

            val imagePath = imageUri?.let { memoryManager.copyFileFromUri(it)?.absolutePath }

            val post = Post(
                postId = UUID.randomUUID().toString(),
                authorId = currentUser.id,
                content = content,
                imagePath = imagePath,
                timestamp = System.currentTimeMillis()
            )
            postRepository.insertPost(post)
            messageRouter.broadcastNewPost(post)
        }
    }

    companion object {
        fun provideFactory(
            postRepository: PostRepository,
            userRepository: UserRepository,
            contactRepository: ContactRepository,
            commentRepository: CommentRepository,
            memoryManager: MemoryManager,
            messageRouter: com.example.rednexa.messaging.MessageRouter
        ): ViewModelProvider.Factory = object : ViewModelProvider.Factory {
            @Suppress("UNCHECKED_CAST")
            override fun <T : ViewModel> create(modelClass: Class<T>): T {
                return FeedViewModel(postRepository, userRepository, contactRepository, commentRepository, memoryManager, messageRouter) as T
            }
        }
    }
}