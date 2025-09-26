package com.example.rednexa.viewmodel

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.example.rednexa.data.CommentRepository
import com.example.rednexa.data.ContactRepository
import com.example.rednexa.data.PostRepository
import com.example.rednexa.data.UserRepository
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
    private val messageRouter: com.example.rednexa.messaging.MessageRouter
) : ViewModel() {

    private val _uiState = MutableStateFlow(PostDetailsUiState())
    val uiState: StateFlow<PostDetailsUiState> = _uiState.asStateFlow()

    init {
        loadPostAndComments()
    }

    private fun loadPostAndComments() {
        viewModelScope.launch {
            _uiState.value = _uiState.value.copy(isLoading = true, error = null)
            try {
                combine(
                    postRepository.getPostById(postId).let { MutableStateFlow(it) }, // Simplified for single post
                    commentRepository.getCommentsForPost(postId),
                    userRepository.getUserFlow(),
                    contactRepository.getAllContacts()
                ) { post, comments, user, contacts ->
                    val postWithAuthor = post?.let {
                        val author = contacts.find { c -> c.userId == it.authorId }?.username
                            ?: if (it.authorId == user?.id) user.username else "Unknown"
                        val commentCount = comments.size // The comments are already for this post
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
                _uiState.value = _uiState.value.copy(isLoading = false, error = e.localizedMessage)
            }
        }
    }

    fun addComment(content: String) {
        viewModelScope.launch {
            val currentUser = _uiState.value.currentUser ?: return@launch
            val comment = Comment(
                commentId = UUID.randomUUID().toString(),
                postId = postId,
                authorId = currentUser.id,
                content = content,
                timestamp = System.currentTimeMillis()
            )
            commentRepository.insertComment(comment)
            messageRouter.broadcastNewComment(comment)
        }
    }

    companion object {
        fun provideFactory(
            postId: String,
            postRepository: PostRepository,
            commentRepository: CommentRepository,
            userRepository: UserRepository,
            contactRepository: ContactRepository,
            messageRouter: com.example.rednexa.messaging.MessageRouter
        ): ViewModelProvider.Factory = object : ViewModelProvider.Factory {
            @Suppress("UNCHECKED_CAST")
            override fun <T : ViewModel> create(modelClass: Class<T>): T {
                return PostDetailsViewModel(postId, postRepository, commentRepository, userRepository, contactRepository, messageRouter) as T
            }
        }
    }
}
