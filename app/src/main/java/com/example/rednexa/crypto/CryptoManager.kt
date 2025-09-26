package com.example.rednexa.crypto

import android.content.Context
import android.content.SharedPreferences
import androidx.security.crypto.EncryptedSharedPreferences
import androidx.security.crypto.MasterKey
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import org.libsodium.jni.Sodium
import org.libsodium.jni.SodiumConstants
import java.nio.charset.StandardCharsets

@Suppress("DEPRECATION")
class CryptoManager(private val context: Context, private val prefsName: String = "secure_prefs") {

    private val masterKeyAlias = MasterKey.Builder(context, MasterKey.DEFAULT_MASTER_KEY_ALIAS)
        .setKeyGenParameterSpec(
            KeyGenParameterSpec.Builder(
                MasterKey.DEFAULT_MASTER_KEY_ALIAS,
                KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT
            )
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                .setKeySize(MasterKey.DEFAULT_AES_GCM_MASTER_KEY_SIZE)
                .build()
        )
        .build()
    private val sharedPreferences: SharedPreferences

    init {
        sharedPreferences = EncryptedSharedPreferences.create(
            context,
            prefsName, // Use the provided preference file name
            masterKeyAlias,
            EncryptedSharedPreferences.PrefKeyEncryptionScheme.AES256_SIV,
            EncryptedSharedPreferences.PrefValueEncryptionScheme.AES256_GCM
        )
        System.loadLibrary("sodiumjni")
        // Initialize libsodium
        Sodium.sodium_init()
    }

    // --- Encryption Key Pair Management ---

    fun generateEncryptionKeyPair(): Pair<String, String> {
        val publicKey = ByteArray(Sodium.crypto_box_publickeybytes())
        val privateKey = ByteArray(Sodium.crypto_box_secretkeybytes())
        Sodium.crypto_box_keypair(publicKey, privateKey)

        val publicKeyBase64 = CryptoUtils.encodeBase64(publicKey)
        val privateKeyBase64 = CryptoUtils.encodeBase64(privateKey)

        saveEncryptionKeyPair(publicKeyBase64, privateKeyBase64)
        return Pair(publicKeyBase64, privateKeyBase64)
    }

    private fun saveEncryptionKeyPair(publicKey: String, privateKey: String) {
        with(sharedPreferences.edit()) {
            putString("encryption_public_key", publicKey)
            putString("encryption_private_key", privateKey)
            apply()
        }
    }

    fun getPublicKey(): String {
        return sharedPreferences.getString("encryption_public_key", "") ?: ""
    }

    private fun getPrivateKey(): String {
        return sharedPreferences.getString("encryption_private_key", "") ?: ""
    }

    // --- Signing Key Pair Management ---

    fun generateSigningKeyPair(): Pair<String, String> {
        val publicKey = ByteArray(Sodium.crypto_sign_publickeybytes())
        val privateKey = ByteArray(Sodium.crypto_sign_secretkeybytes())
        Sodium.crypto_sign_keypair(publicKey, privateKey)

        val publicKeyBase64 = CryptoUtils.encodeBase64(publicKey)
        val privateKeyBase64 = CryptoUtils.encodeBase64(privateKey)

        saveSigningKeyPair(publicKeyBase64, privateKeyBase64)
        return Pair(publicKeyBase64, privateKeyBase64)
    }

    private fun saveSigningKeyPair(publicKey: String, privateKey: String) {
        with(sharedPreferences.edit()) {
            putString("signing_public_key", publicKey)
            putString("signing_private_key", privateKey)
            apply()
        }
    }

    fun getSignPublicKey(): String {
        return sharedPreferences.getString("signing_public_key", "") ?: ""
    }

    private fun getSignPrivateKey(): String {
        return sharedPreferences.getString("signing_private_key", "") ?: ""
    }

    // --- Message Encryption/Decryption ---

    fun encryptMessage(message: String, recipientPublicKeyBase64: String): String {
        val senderPrivateKey = CryptoUtils.decodeBase64(getPrivateKey())
        val recipientPublicKey = CryptoUtils.decodeBase64(recipientPublicKeyBase64)
        val nonce = CryptoUtils.generateNonce(Sodium.crypto_box_noncebytes())
        val messageBytes = message.toByteArray(StandardCharsets.UTF_8)
        val encryptedBytes = ByteArray(Sodium.crypto_box_macbytes() + messageBytes.size)

        Sodium.crypto_box_easy(
            encryptedBytes,
            messageBytes,
            messageBytes.size,
            nonce,
            recipientPublicKey,
            senderPrivateKey
        )

        // Combine nonce and encrypted message for transmission
        val combined = nonce + encryptedBytes
        return CryptoUtils.encodeBase64(combined)
    }

    fun decryptMessage(encryptedMessageBase64: String, senderPublicKeyBase64: String): String? {
        val recipientPrivateKey = CryptoUtils.decodeBase64(getPrivateKey())
        val senderPublicKey = CryptoUtils.decodeBase64(senderPublicKeyBase64)
        val combined = CryptoUtils.decodeBase64(encryptedMessageBase64)

        if (combined.size < Sodium.crypto_box_noncebytes()) {
            return null // Invalid message format
        }

        val nonce = combined.copyOfRange(0, Sodium.crypto_box_noncebytes())
        val encryptedBytes = combined.copyOfRange(Sodium.crypto_box_noncebytes(), combined.size)
        val decryptedBytes = ByteArray(encryptedBytes.size - Sodium.crypto_box_macbytes())

        if (Sodium.crypto_box_open_easy(
            decryptedBytes,
            encryptedBytes,
            encryptedBytes.size,
            nonce,
            senderPublicKey,
            recipientPrivateKey
        ) != 0) {
            return null // Decryption failed
        }

        return decryptedBytes.toString(StandardCharsets.UTF_8)
    }

    // --- Message Signing/Verification ---

    fun signMessage(message: String): String {
        val signingPrivateKey = CryptoUtils.decodeBase64(getSignPrivateKey())
        val messageBytes = message.toByteArray(StandardCharsets.UTF_8)
        val signature = ByteArray(Sodium.crypto_sign_bytes())

        Sodium.crypto_sign_detached(signature, intArrayOf(0), messageBytes, messageBytes.size, signingPrivateKey)
        return CryptoUtils.encodeBase64(signature)
    }

    fun verifySignature(message: String, signatureBase64: String, senderSignPublicKeyBase64: String): Boolean {
        val senderSignPublicKey = CryptoUtils.decodeBase64(senderSignPublicKeyBase64)
        val signature = CryptoUtils.decodeBase64(signatureBase64)
        val messageBytes = message.toByteArray(StandardCharsets.UTF_8)

        return Sodium.crypto_sign_verify_detached(signature, messageBytes, messageBytes.size, senderSignPublicKey) == 0
    }

    // --- Initialization Check ---
    // This method can be used to check if keys are already generated
    fun areKeysGenerated(): Boolean {
        return getPublicKey().isNotEmpty() && getSignPublicKey().isNotEmpty()
    }

    // --- Key Pair Generation on First Run (if not already present) ---
    fun ensureKeysExist() {
        if (!areKeysGenerated()) {
            generateEncryptionKeyPair()
            generateSigningKeyPair()
        }
    }
}