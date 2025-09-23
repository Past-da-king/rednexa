package com.example.rednexa.data

import com.example.rednexa.model.Channel
import com.example.rednexa.storage.ChannelDao
import com.example.rednexa.storage.ChannelEntity
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import kotlinx.serialization.encodeToString
import kotlinx.serialization.decodeFromString
import kotlinx.serialization.json.Json

class ChannelRepository(private val channelDao: ChannelDao) {

    suspend fun insertChannel(channel: Channel) {
        channelDao.insertChannel(channel.toChannelEntity())
    }

    suspend fun updateChannel(channel: Channel) {
        channelDao.updateChannel(channel.toChannelEntity())
    }

    suspend fun getChannelById(channelId: String): Channel? {
        return channelDao.getChannelById(channelId)?.toChannel()
    }

    fun getAllChannels(): Flow<List<Channel>> {
        return channelDao.getAllChannels().map { entities ->
            entities.map { it.toChannel() }
        }
    }

    suspend fun deleteChannel(channelId: String) {
        channelDao.deleteChannel(channelId)
    }
}

fun ChannelEntity.toChannel(): Channel {
    return Channel(
        id = id,
        name = name,
        description = description,
        createdBy = createdBy,
        members = Json.decodeFromString(members),
        createdAt = createdAt,
        isPublic = isPublic
    )
}

fun Channel.toChannelEntity(): ChannelEntity {
    return ChannelEntity(
        id = id,
        name = name,
        description = description,
        createdBy = createdBy,
        members = Json.encodeToString(members),
        createdAt = createdAt,
        isPublic = isPublic
    )
}