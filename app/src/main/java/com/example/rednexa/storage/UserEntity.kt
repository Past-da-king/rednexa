package com.example.rednexa.storage

import androidx.room.Entity
import androidx.room.PrimaryKey

@Entity(tableName = "users")
data class UserEntity(
    @PrimaryKey val id: String,
    val username: String,
    val profilePicture: String?, // Stores file path to profile picture
    val publicKey: String,
    val signingPublicKey: String,
    val createdAt: Long
)