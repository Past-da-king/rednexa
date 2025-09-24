package com.example.rednexa.model

data class Contact(
    val userId: String,
    val username: String,
    val publicKey: String,
    val signingPublicKey: String,
    val lastSeen: Long,
    val isTrusted: Boolean,
    val profilePicture: String? = null
)