package com.example.rednexa.storage

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Update
import kotlinx.coroutines.flow.Flow

@Dao
interface ContactDao {
    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertContact(contact: ContactEntity)

    @Update
    suspend fun updateContact(contact: ContactEntity)

    @Query("SELECT * FROM contacts WHERE userId = :userId")
    suspend fun getContactById(userId: String): ContactEntity?

    @Query("SELECT * FROM contacts")
    fun getAllContacts(): Flow<List<ContactEntity>>

    @Query("DELETE FROM contacts WHERE userId = :userId")
    suspend fun deleteContact(userId: String)

    @Query("UPDATE contacts SET isTrusted = 1 WHERE userId = :userId")
    suspend fun markContactAsTrusted(userId: String)

    @Query("UPDATE contacts SET isTrusted = 0 WHERE userId = :userId")
    suspend fun markContactAsUntrusted(userId: String)

    @Query("DELETE FROM contacts")
    suspend fun deleteAllContacts()
}