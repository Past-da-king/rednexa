package com.example.rednexa.storage

import androidx.room.Entity
import androidx.room.PrimaryKey

@Entity(tableName = "contacts")
data class ContactEntity(
    @PrimaryKey val userId: String,
    val username: String,
    val publicKey: String,
    val signingPublicKey: String,
    val lastSeen: Long,
    val isTrusted: Boolean,
    val profilePicture: String? = null
)