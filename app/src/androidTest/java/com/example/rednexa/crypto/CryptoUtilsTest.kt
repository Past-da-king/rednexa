package com.example.rednexa.crypto

import org.junit.Assert.*
import org.junit.Test

/**
 * Unit test for CryptoUtils
 */
class CryptoUtilsTest {
    
    @Test
    fun testBase64Encoding() {
        val data = "Hello, Nexa!".toByteArray()
        val encoded = CryptoUtils.encodeBase64(data)
        assertNotNull(encoded)
        assertTrue(encoded.isNotEmpty())
    }
    
    @Test
    fun testBase64Decoding() {
        val original = "Hello, Nexa!"
        val encoded = CryptoUtils.encodeBase64(original.toByteArray())
        val decoded = CryptoUtils.decodeBase64(encoded)
        assertEquals(original, String(decoded))
    }
    
    @Test
    fun testNonceGeneration() {
        val nonce1 = CryptoUtils.generateNonce(24)
        val nonce2 = CryptoUtils.generateNonce(24)
        assertEquals(24, nonce1.size)
        assertEquals(24, nonce2.size)
        // Nonces should be different
        assertNotEquals(nonce1.contentToString(), nonce2.contentToString())
    }
}