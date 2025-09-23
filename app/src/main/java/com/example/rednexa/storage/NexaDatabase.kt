package com.example.rednexa.storage

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.TypeConverters

@Database(entities = [UserEntity::class, MessageEntity::class, ChannelEntity::class, ContactEntity::class], version = 1, exportSchema = false)
@TypeConverters(Converters::class)
abstract class NexaDatabase : RoomDatabase() {
    abstract fun userDao(): UserDao
    abstract fun messageDao(): MessageDao
    abstract fun channelDao(): ChannelDao
    abstract fun contactDao(): ContactDao

    companion object {
        @Volatile
        private var INSTANCE: NexaDatabase? = null

        fun getDatabase(context: Context): NexaDatabase {
            return INSTANCE ?: synchronized(this) {
                val instance = Room.databaseBuilder(
                    context.applicationContext,
                    NexaDatabase::class.java,
                    "nexa_database"
                ).build()
                INSTANCE = instance
                instance
            }
        }
    }
}