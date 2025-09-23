package com.example.rednexa.utils

import android.content.Context
import android.media.MediaPlayer
import android.util.Log
import java.io.File
import java.io.IOException

class VoicePlayer(private val context: Context) {
    private var mediaPlayer: MediaPlayer? = null
    private var isPlaying = false
    private var currentFilePath: String? = null

    /**
     * Play a voice message from file
     * @param filePath path to the voice message file
     * @param onCompletion callback when playback completes
     * @param onError callback when playback encounters an error
     * @return true if playback started successfully, false otherwise
     */
    fun playVoiceMessage(
        filePath: String,
        onCompletion: (() -> Unit)? = null,
        onError: ((Int) -> Unit)? = null
    ): Boolean {
        if (isPlaying) {
            Log.w(TAG, "Already playing a voice message")
            return false
        }

        if (!File(filePath).exists()) {
            Log.e(TAG, "Voice message file does not exist: $filePath")
            return false
        }

        try {
            mediaPlayer = MediaPlayer().apply {
                setDataSource(filePath)
                setOnCompletionListener {
                    this@VoicePlayer.isPlaying = false
                    this@VoicePlayer.currentFilePath = null
                    onCompletion?.invoke()
                    release()
                    this@VoicePlayer.mediaPlayer = null
                }
                setOnErrorListener { _, what, extra ->
                    this@VoicePlayer.isPlaying = false
                    this@VoicePlayer.currentFilePath = null
                    onError?.invoke(extra)
                    release()
                    this@VoicePlayer.mediaPlayer = null
                    false
                }
                prepareAsync()
                setOnPreparedListener {
                    start()
                    this@VoicePlayer.isPlaying = true
                    this@VoicePlayer.currentFilePath = filePath
                }
            }
            Log.d(TAG, "Started playing voice message from $filePath")
            return true
        } catch (e: IOException) {
            Log.e(TAG, "Failed to play voice message from $filePath", e)
            mediaPlayer?.release()
            mediaPlayer = null
            return false
        } catch (e: IllegalStateException) {
            Log.e(TAG, "Failed to play voice message due to illegal state", e)
            mediaPlayer?.release()
            mediaPlayer = null
            return false
        }
    }

    /**
     * Stop playback of current voice message
     */
    fun stopPlayback() {
        if (!isPlaying) {
            Log.w(TAG, "Not currently playing")
            return
        }

        try {
            mediaPlayer?.apply {
                stop()
                release()
            }
        } catch (e: IllegalStateException) {
            Log.e(TAG, "Error stopping playback", e)
        } finally {
            mediaPlayer = null
            isPlaying = false
            currentFilePath = null
        }
        
        Log.d(TAG, "Stopped playback")
    }

    /**
     * Pause current playback
     */
    fun pausePlayback() {
        if (!isPlaying) {
            Log.w(TAG, "Not currently playing")
            return
        }

        try {
            mediaPlayer?.pause()
            isPlaying = false
            Log.d(TAG, "Paused playback")
        } catch (e: IllegalStateException) {
            Log.e(TAG, "Error pausing playback", e)
        }
    }

    /**
     * Resume paused playback
     */
    fun resumePlayback() {
        if (isPlaying) {
            Log.w(TAG, "Already playing")
            return
        }

        if (mediaPlayer == null) {
            Log.w(TAG, "No media player available to resume")
            return
        }

        try {
            mediaPlayer?.start()
            isPlaying = true
            Log.d(TAG, "Resumed playback")
        } catch (e: IllegalStateException) {
            Log.e(TAG, "Error resuming playback", e)
        }
    }

    /**
     * Check if currently playing
     * @return true if playing, false otherwise
     */
    fun isPlaying(): Boolean = isPlaying

    /**
     * Get duration of current media in milliseconds
     * @return duration in milliseconds, or -1 if not available
     */
    fun getDuration(): Int {
        return try {
            mediaPlayer?.duration ?: -1
        } catch (e: IllegalStateException) {
            Log.e(TAG, "Error getting duration", e)
            -1
        }
    }

    /**
     * Get current position in milliseconds
     * @return current position in milliseconds, or -1 if not available
     */
    fun getCurrentPosition(): Int {
        return try {
            mediaPlayer?.currentPosition ?: -1
        } catch (e: IllegalStateException) {
            Log.e(TAG, "Error getting current position", e)
            -1
        }
    }

    /**
     * Release resources
     */
    fun release() {
        stopPlayback()
    }

    companion object {
        private const val TAG = "VoicePlayer"
    }
}