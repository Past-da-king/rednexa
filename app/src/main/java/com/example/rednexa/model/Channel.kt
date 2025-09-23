package com.example.rednexa.model

data class Channel(
    val id: String,
    val name: String,
    val description: String?,
    val createdBy: String,
    val members: List<String>,
    val createdAt: Long,
    val isPublic: Boolean
)