package com.example.rednexa.data

import com.example.rednexa.model.Post
import com.example.rednexa.storage.PostDao
import com.example.rednexa.storage.PostEntity
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

class PostRepository(private val postDao: PostDao) {

    suspend fun insertPost(post: Post) {
        postDao.insertPost(post.toPostEntity())
    }

    suspend fun getPostById(postId: String): Post? {
        return postDao.getPostById(postId)?.toPost()
    }

    fun getAllPostsSortedByTimestampDesc(): Flow<List<Post>> {
        return postDao.getAllPostsSortedByTimestampDesc().map { entities ->
            entities.map { it.toPost() }
        }
    }

    suspend fun deletePost(postId: String) {
        postDao.deletePost(postId)
    }
}