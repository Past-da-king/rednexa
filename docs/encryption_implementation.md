# End-to-End Encryption Implementation for Nexa App

This document explains the implementation of end-to-end encryption in the Nexa app using libsodium.

## Overview

The Nexa app implements end-to-end encryption using the libsodium cryptographic library through the libsodium-jni Android bindings. The implementation provides:

1. Key generation and management
2. Secure key storage using Android Keystore
3. Message encryption and decryption
4. Message signing and verification

## Implementation Details

### 1. Dependencies

The implementation uses the following dependencies:

- `libsodium-jni`: JNI bindings for libsodium
- `androidx.security:security-crypto`: For secure key storage

### 2. Key Generation

The system generates two types of key pairs:

- **Encryption Key Pair**: Used for encrypting/decrypting messages using `crypto_box_keypair`
- **Signing Key Pair**: Used for signing/verifying messages using `crypto_sign_keypair`

Keys are generated using libsodium's secure random number generation and stored securely.

### 3. Key Storage

Keys are stored using Android's secure storage mechanisms:

- **EncryptedSharedPreferences**: For storing public keys and encrypted private keys
- **Android Keystore**: For protecting the master key used by EncryptedSharedPreferences

### 4. Encryption Process

1. Generate a random nonce using libsodium's secure random generator
2. Use `crypto_box_easy` to encrypt the message with:
   - Recipient's public key
   - Sender's private key
   - Generated nonce
3. Combine nonce and encrypted message for transmission

### 5. Decryption Process

1. Extract nonce from the received message
2. Extract ciphertext from the received message
3. Use `crypto_box_open_easy` to decrypt the message with:
   - Sender's public key
   - Recipient's private key
   - Extracted nonce

### 6. Message Signing

1. Use `crypto_sign_detached` to create a signature with the sender's signing private key
2. Send both the message and signature to the recipient

### 7. Signature Verification

1. Use `crypto_sign_verify_detached` to verify the signature with:
   - Original message
   - Received signature
   - Sender's signing public key

## Security Considerations

1. **Key Storage**: Private keys are protected by Android Keystore
2. **Random Number Generation**: Uses libsodium's cryptographically secure random number generator
3. **Memory Management**: Sensitive data is handled in memory securely
4. **Algorithm Choice**: Uses well-vetted cryptographic algorithms from libsodium

## Usage Examples

### Initialize CryptoManager

```kotlin
val cryptoManager = CryptoManager(context)
```

### Encrypt a Message

```kotlin
val message = "Hello, Nexa!"
val recipientPublicKey = Base64.decode(recipientPublicKeyBase64, Base64.NO_WRAP)
val encryptedMessage = cryptoManager.encryptMessage(message, recipientPublicKey)
```

### Decrypt a Message

```kotlin
val decryptedMessage = cryptoManager.decryptMessage(encryptedMessageBase64, senderPublicKey)
```

### Sign a Message

```kotlin
val signature = cryptoManager.signMessage(message)
```

### Verify a Signature

```kotlin
val isValid = cryptoManager.verifySignature(message, signatureBase64, senderPublicKey)
```

## Testing

The implementation includes both unit tests and instrumented tests to verify:

- Key generation
- Encryption/decryption
- Message signing/verification

## Future Improvements

1. Integration with Android Keystore for direct private key storage
2. Implementation of forward secrecy
3. Support for group messaging encryption
4. Key rotation mechanisms