package com.example.rednexa.data

import com.example.rednexa.model.User
import com.example.rednexa.storage.UserDao
import com.example.rednexa.storage.UserEntity
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

class UserRepository(private val userDao: UserDao) {

    fun getUserFlow(): Flow<User?> {
        return userDao.getUserFlow().map { it?.toUser() }
    }

    suspend fun getUser(): User? {
        return userDao.getUser()?.toUser()
    }

    suspend fun insertUser(user: User) {
        userDao.insertUser(user.toUserEntity())
    }

    suspend fun updateUser(user: User) {
        userDao.updateUser(user.toUserEntity())
    }

    suspend fun deleteAllUsers() {
        userDao.deleteAllUsers()
    }
}

fun UserEntity.toUser(): User {
    return User(
        id = id,
        username = username,
        profilePicture = profilePicture,
        publicKey = publicKey,
        signingPublicKey = signingPublicKey,
        createdAt = createdAt
    )
}

fun User.toUserEntity(): UserEntity {
    return UserEntity(
        id = id,
        username = username,
        profilePicture = profilePicture,
        publicKey = publicKey,
        signingPublicKey = signingPublicKey,
        createdAt = createdAt
    )
}