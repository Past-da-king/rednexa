package com.example.rednexa.viewmodel

import android.util.Log
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.example.rednexa.data.CommentRepository
import com.example.rednexa.data.ContactRepository
import com.example.rednexa.data.PostRepository
import com.example.rednexa.data.UserRepository
import com.example.rednexa.messaging.MessageRouter
import com.example.rednexa.model.Comment
import com.example.rednexa.model.Post
import com.example.rednexa.model.User
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.launch
import java.util.UUID

data class CommentWithAuthor(
    val comment: Comment,
    val authorUsername: String
)

data class PostDetailsUiState(
    val post: PostWithAuthor? = null,
    val comments: List<CommentWithAuthor> = emptyList(),
    val currentUser: User? = null,
    val isLoading: Boolean = true,
    val error: String? = null
)

class PostDetailsViewModel(
    private val postId: String,
    private val postRepository: PostRepository,
    private val commentRepository: CommentRepository,
    private val userRepository: UserRepository,
    private val contactRepository: ContactRepository,
    private val messageRouter: MessageRouter
) : ViewModel() {

    private val _uiState = MutableStateFlow(PostDetailsUiState())
    val uiState: StateFlow<PostDetailsUiState> = _uiState.asStateFlow()

    init {
        Log.d(TAG, "Initializing PostDetailsViewModel for postId: $postId")
        loadPostAndComments()
    }

    private fun loadPostAndComments() {
        Log.d(TAG, "loadPostAndComments: Loading details for post $postId")
        viewModelScope.launch {
            _uiState.value = _uiState.value.copy(isLoading = true, error = null)
            try {
                // This is not a great way to get a single post, but we'll keep the logic for now.
                val postFlow = MutableStateFlow(postRepository.getPostById(postId))

                combine(
                    postFlow,
                    commentRepository.getCommentsForPost(postId),
                    userRepository.getUserFlow(),
                    contactRepository.getAllContacts()
                ) { post, comments, user, contacts ->
                    Log.d(TAG, "loadPostAndComments: Combining post, ${comments.size} comments, user, and ${contacts.size} contacts.")
                    val postWithAuthor = post?.let {
                        val author = contacts.find { c -> c.userId == it.authorId }?.username
                            ?: if (it.authorId == user?.id) user.username else "Unknown"
                        val commentCount = comments.size
                        PostWithAuthor(it, author, commentCount)
                    }

                    val commentsWithAuthor = comments.map { comment ->
                        val author = contacts.find { c -> c.userId == comment.authorId }?.username
                            ?: if (comment.authorId == user?.id) user.username else "Unknown"
                        CommentWithAuthor(comment, author)
                    }

                    _uiState.value.copy(
                        post = postWithAuthor,
                        comments = commentsWithAuthor,
                        currentUser = user,
                        isLoading = false
                    )
                }.collect { newState ->
                    _uiState.value = newState
                }
            } catch (e: Exception) {
                Log.e(TAG, "loadPostAndComments: Error loading post details for $postId", e)
                _uiState.value = _uiState.value.copy(isLoading = false, error = e.localizedMessage)
            }
        }
    }

    fun addComment(content: String) {
        Log.i(TAG, "addComment: User adding new comment to post $postId")
        viewModelScope.launch {
            val currentUser = _uiState.value.currentUser
            if (currentUser == null) {
                Log.e(TAG, "addComment: Cannot add comment, current user is null.")
                return@launch
            }
            val comment = Comment(
                commentId = UUID.randomUUID().toString(),
                postId = postId,
                authorId = currentUser.id,
                content = content,
                timestamp = System.currentTimeMillis()
            )
            Log.d(TAG, "addComment: Inserting comment ${comment.commentId} locally and broadcasting.")
            commentRepository.insertComment(comment)
            messageRouter.broadcastNewComment(comment)
        }
    }

    companion object {
        private const val TAG = "PostDetailsViewModel"
        fun provideFactory(
            postId: String,
            postRepository: PostRepository,
            commentRepository: CommentRepository,
            userRepository: UserRepository,
            contactRepository: ContactRepository,
            messageRouter: MessageRouter
        ): ViewModelProvider.Factory = object : ViewModelProvider.Factory {
            @Suppress("UNCHECKED_CAST")
            override fun <T : ViewModel> create(modelClass: Class<T>): T {
                return PostDetailsViewModel(postId, postRepository, commentRepository, userRepository, contactRepository, messageRouter) as T
            }
        }
    }
}