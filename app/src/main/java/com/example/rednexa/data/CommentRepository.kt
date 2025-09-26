package com.example.rednexa.data

import com.example.rednexa.model.Comment
import com.example.rednexa.storage.CommentDao
import com.example.rednexa.storage.CommentEntity
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

class CommentRepository(private val commentDao: CommentDao) {

    fun getCommentsForPost(postId: String): Flow<List<Comment>> {
        return commentDao.getCommentsForPost(postId).map { entities ->
            entities.map { it.toComment() }
        }
    }

    fun getAllComments(): Flow<List<Comment>> {
        return commentDao.getAllComments().map { entities ->
            entities.map { it.toComment() }
        }
    }

    suspend fun insertComment(comment: Comment) {
        commentDao.insertComment(comment.toCommentEntity())
    }
}

fun CommentEntity.toComment(): Comment {
    return Comment(
        commentId = commentId,
        postId = postId,
        authorId = authorId,
        content = content,
        timestamp = timestamp
    )
}

fun Comment.toCommentEntity(): CommentEntity {
    return CommentEntity(
        commentId = commentId,
        postId = postId,
        authorId = authorId,
        content = content,
        timestamp = timestamp
    )
}