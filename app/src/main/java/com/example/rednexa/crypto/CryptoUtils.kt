package com.example.rednexa.crypto

import android.util.Base64
import org.libsodium.jni.Sodium

object CryptoUtils {

    fun encodeBase64(data: ByteArray): String {
        return Base64.encodeToString(data, Base64.NO_WRAP)
    }

    fun decodeBase64(encoded: String): ByteArray {
        return Base64.decode(encoded, Base64.NO_WRAP)
    }

    fun generateNonce(size: Int): ByteArray {
        val nonce = ByteArray(size)
        Sodium.randombytes_buf(nonce, size)
        return nonce
    }
}