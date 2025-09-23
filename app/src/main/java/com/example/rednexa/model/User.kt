package com.example.rednexa.model

data class User(
    val id: String,
    val username: String,
    val profilePicture: String?, // Stores file path to profile picture
    val publicKey: String,
    val signingPublicKey: String,
    val createdAt: Long
)