package com.example.rednexa.storage

import androidx.room.TypeConverter
import kotlinx.serialization.json.Json
import com.example.rednexa.model.Attachment
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.builtins.serializer

class Converters {
    @TypeConverter
    fun fromStringList(value: List<String>): String {
        return Json.encodeToString(ListSerializer(String.serializer()), value)
    }

    @TypeConverter
    fun toStringList(value: String): List<String> {
        return Json.decodeFromString(ListSerializer(String.serializer()), value)
    }

    @TypeConverter
    fun fromAttachmentList(value: List<Attachment>): String {
        return Json.encodeToString(ListSerializer(Attachment.serializer()), value)
    }

    @TypeConverter
    fun toAttachmentList(value: String): List<Attachment> {
        return Json.decodeFromString(ListSerializer(Attachment.serializer()), value)
    }
}