package com.example.rednexa.data

import com.example.rednexa.model.Post
import com.example.rednexa.storage.PostEntity

fun PostEntity.toPost(): Post {
    return Post(
        postId = postId,
        authorId = authorId,
        content = content,
        imagePath = imagePath,
        timestamp = timestamp
    )
}

fun Post.toPostEntity(): PostEntity {
    return PostEntity(
        postId = postId,
        authorId = authorId,
        content = content,
        imagePath = imagePath,
        timestamp = timestamp
    )
}
