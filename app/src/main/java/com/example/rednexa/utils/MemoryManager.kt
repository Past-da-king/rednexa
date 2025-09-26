package com.example.rednexa.utils

import android.content.Context
import android.database.Cursor
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.media.MediaMetadataRetriever
import android.media.ThumbnailUtils
import android.net.Uri
import android.os.Build
import android.provider.MediaStore
import android.provider.OpenableColumns
import android.util.Log
import com.example.rednexa.data.MessageRepository
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FileOutputStream
import java.util.UUID
import java.util.concurrent.TimeUnit

class MemoryManager(private val context: Context, private val messageRepository: MessageRepository, private val scope: CoroutineScope) {

    private val mediaDirectory = File(context.filesDir, "nexa_media")

    init {
        if (!mediaDirectory.exists()) {
            mediaDirectory.mkdirs()
        }
    }

    fun performCleanup() {
        scope.launch {
            Log.d("MemoryManager", "Starting periodic cleanup...")
            cleanupOldMessages()
            cleanupFileCache()
            Log.d("MemoryManager", "Cleanup complete.")
        }
    }

    private suspend fun cleanupOldMessages() {
        val retentionDays = 30 // From SettingsManager, for now hardcoded
        val cutoffTime = System.currentTimeMillis() - TimeUnit.DAYS.toMillis(retentionDays.toLong())
        messageRepository.deleteMessagesOlderThan(cutoffTime)
        Log.d("MemoryManager", "Cleaned up messages older than $retentionDays days.")
    }

    private fun cleanupFileCache() {
        val cacheDir = File(context.cacheDir, "nexa_files")
        val maxCacheSize = 100 * 1024 * 1024 // 100MB, from SettingsManager, for now hardcoded

        if (cacheDir.exists()) {
            val files = cacheDir.listFiles()?.sortedBy { it.lastModified() } ?: return
            var totalSize = files.sumOf { it.length() }

            // Delete oldest files if over limit
            for (file in files) {
                if (totalSize <= maxCacheSize) break
                totalSize -= file.length()
                file.delete()
                Log.d("MemoryManager", "Deleted old file: ${file.name}")
            }
        }
    }

    fun copyFileFromUri(uri: Uri): File? {
        return try {
            val inputStream = context.contentResolver.openInputStream(uri) ?: return null
            val fileName = getFileName(uri) ?: "file_${System.currentTimeMillis()}"
            val file = File(mediaDirectory, fileName)
            val outputStream = FileOutputStream(file)
            Log.d("MemoryManager", "Copying file to: ${file.absolutePath} with name: $fileName")
            inputStream.copyTo(outputStream)
            inputStream.close()
            outputStream.close()
            Log.d("MemoryManager", "Successfully copied URI: $uri to local path: ${file.absolutePath}")
            file
        } catch (e: Exception) {
            Log.e("MemoryManager", "Error copying file from URI: $uri", e)
            null
        }
    }

    private fun getFileName(uri: Uri): String? {
        // Always generate a unique filename to avoid issues with content URIs
        val extension = context.contentResolver.getType(uri)?.substringAfterLast('/') ?: "dat"
        return "${UUID.randomUUID()}.$extension"
    }

    fun saveMediaFile(fileName: String, data: ByteArray): String {
        val file = File(mediaDirectory, fileName)
        file.writeBytes(data)
        return file.absolutePath
    }

    fun getMediaFile(fileName: String): File? {
        val file = File(mediaDirectory, fileName)
        return if (file.exists()) file else null
    }

    fun compressImage(imagePath: String, maxSizeKB: Int = 500): ByteArray {
        val bitmap = BitmapFactory.decodeFile(imagePath)
        var quality = 90
        var compressedData: ByteArray

        do {
            val stream = ByteArrayOutputStream()
            bitmap.compress(Bitmap.CompressFormat.JPEG, quality, stream)
            compressedData = stream.toByteArray()
            quality -= 10
        } while (compressedData.size > maxSizeKB * 1024 && quality > 10)

        return compressedData
    }

    fun createVideoThumbnail(videoPath: String): Bitmap? {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            val retriever = MediaMetadataRetriever()
            try {
                retriever.setDataSource(videoPath)
                return retriever.getFrameAtTime()
            } catch (e: Exception) {
                Log.e("MemoryManager", "Error creating video thumbnail: ${e.message}", e)
                return null
            } finally {
                retriever.release()
            }
        } else {
            @Suppress("DEPRECATION")
            return ThumbnailUtils.createVideoThumbnail(
                videoPath,
                MediaStore.Images.Thumbnails.MINI_KIND
            )
        }
    }

    fun compressImage(imageData: ByteArray, maxSizeKB: Int = 30): ByteArray {
        val bitmap = BitmapFactory.decodeByteArray(imageData, 0, imageData.size)
        var quality = 90
        var compressedData: ByteArray

        do {
            val stream = ByteArrayOutputStream()
            bitmap.compress(Bitmap.CompressFormat.JPEG, quality, stream)
            compressedData = stream.toByteArray()
            quality -= 10
        } while (compressedData.size > maxSizeKB * 1024 && quality > 10)

        return compressedData
    }
}