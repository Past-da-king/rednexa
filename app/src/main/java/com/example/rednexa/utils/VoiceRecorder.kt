package com.example.rednexa.utils

import android.content.Context
import android.media.MediaRecorder
import android.os.Build
import android.util.Log
import java.io.File
import java.io.IOException

class VoiceRecorder(private val context: Context) {
    private var mediaRecorder: MediaRecorder? = null
    private var outputFile: File? = null
    private var isRecording = false

    /**
     * Start recording voice message
     * @return true if recording started successfully, false otherwise
     */
    fun startRecording(): Boolean {
        if (isRecording) {
            Log.w(TAG, "Already recording")
            return false
        }

        try {
            // Create output file
            val fileName = "voice_${System.currentTimeMillis()}.aac"
            outputFile = File(context.getExternalFilesDir(null), fileName)
            
            mediaRecorder = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                MediaRecorder(context)
            } else {
                MediaRecorder()
            }

            mediaRecorder?.apply {
                setAudioSource(MediaRecorder.AudioSource.MIC)
                setOutputFormat(MediaRecorder.OutputFormat.MPEG_4)
                setAudioEncoder(MediaRecorder.AudioEncoder.AAC)
                setOutputFile(outputFile?.absolutePath)
                
                prepare()
                start()
                
                isRecording = true
                Log.d(TAG, "Started recording to ${outputFile?.absolutePath}")
                return true
            }
        } catch (e: IOException) {
            Log.e(TAG, "Failed to start recording", e)
            stopRecording()
            return false
        } catch (e: IllegalStateException) {
            Log.e(TAG, "Failed to start recording due to illegal state", e)
            stopRecording()
            return false
        }
        
        return false
    }

    /**
     * Stop recording and return the recorded file path
     * @return path to the recorded file, or null if not recording
     */
    fun stopRecording(): String? {
        if (!isRecording) {
            Log.w(TAG, "Not currently recording")
            return null
        }

        try {
            mediaRecorder?.apply {
                stop()
                release()
            }
        } catch (e: RuntimeException) {
            Log.e(TAG, "Failed to stop recording", e)
            // Delete the output file if recording failed
            outputFile?.delete()
            outputFile = null
        } finally {
            mediaRecorder = null
            isRecording = false
        }

        val filePath = outputFile?.absolutePath
        outputFile = null
        Log.d(TAG, "Stopped recording. File: $filePath")
        return filePath
    }

    /**
     * Check if currently recording
     * @return true if recording, false otherwise
     */
    fun isRecording(): Boolean = isRecording

    /**
     * Cancel current recording without saving
     */
    fun cancelRecording() {
        if (!isRecording) {
            Log.w(TAG, "Not currently recording")
            return
        }

        try {
            mediaRecorder?.apply {
                stop()
                release()
            }
        } catch (e: RuntimeException) {
            Log.e(TAG, "Error cancelling recording", e)
        } finally {
            mediaRecorder = null
            isRecording = false
            // Delete the output file
            outputFile?.delete()
            outputFile = null
        }
        
        Log.d(TAG, "Cancelled recording")
    }
    
    /**
     * Release resources
     */
    fun release() {
        if (isRecording) {
            cancelRecording()
        }
        mediaRecorder?.release()
        mediaRecorder = null
    }

    companion object {
        private const val TAG = "VoiceRecorder"
    }
}