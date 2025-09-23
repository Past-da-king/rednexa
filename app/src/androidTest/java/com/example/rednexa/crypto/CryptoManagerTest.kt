package com.example.rednexa.crypto

import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

/**
 * Instrumented test for CryptoManager
 */
@RunWith(AndroidJUnit4::class)
class CryptoManagerTest {
    
    private lateinit var cryptoManager: CryptoManager
    
    @Before
    fun setUp() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        cryptoManager = CryptoManager(context)
    }
    
    @Test
    fun testEncryptionKeyGeneration() {
        // Test that we can generate an encryption key pair
        val keyPair = cryptoManager.generateEncryptionKeyPair()
        assertNotNull(keyPair.first)
        assertNotNull(keyPair.second)
        assertTrue(keyPair.first.isNotEmpty())
        assertTrue(keyPair.second.isNotEmpty())
    }
    
    @Test
    fun testSigningKeyGeneration() {
        // Test that we can generate a signing key pair
        val keyPair = cryptoManager.generateSigningKeyPair()
        assertNotNull(keyPair.first)
        assertNotNull(keyPair.second)
        assertTrue(keyPair.first.isNotEmpty())
        assertTrue(keyPair.second.isNotEmpty())
    }
    
    @Test
    fun testPublicKeyRetrieval() {
        // Test that we can get the public keys
        val publicKey = cryptoManager.getPublicKey()
        val signPublicKey = cryptoManager.getSignPublicKey()
        assertNotNull(publicKey)
        assertNotNull(signPublicKey)
        assertTrue(publicKey.isNotEmpty())
        assertTrue(signPublicKey.isNotEmpty())
    }
    
    @Test
    fun testEncryptionDecryption() {
        // Test encryption and decryption
        val message = "Hello, Nexa!"
        val keyPair = cryptoManager.generateEncryptionKeyPair()
        val recipientPublicKey = keyPair.first
        
        // Encrypt the message
        val encryptedMessage = cryptoManager.encryptMessage(message, recipientPublicKey)
        assertNotNull(encryptedMessage)
        assertTrue(encryptedMessage.isNotEmpty())
        
        // Decrypt the message
        val decryptedMessage = cryptoManager.decryptMessage(encryptedMessage, cryptoManager.getPublicKey())
        assertEquals(message, decryptedMessage)
    }
    
    @Test
    fun testMessageSigningAndVerification() {
        // Test message signing and verification
        val message = "Hello, Nexa!"
        val signature = cryptoManager.signMessage(message)
        assertNotNull(signature)
        assertTrue(signature.isNotEmpty())
        
        // Verify the signature
        val isValid = cryptoManager.verifySignature(message, signature, cryptoManager.getSignPublicKey())
        assertTrue(isValid)
    }
}