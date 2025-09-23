# Test Plan for Rednexa Messaging, Connectivity, and DTN

This document outlines the test cases designed to verify the core functionalities of the Rednexa application, focusing on messaging, peer connectivity, and Delay-Tolerant Networking (DTN) principles.

## I. Core Messaging Functionality

### 1. `testSendMessageAndReceiveDirectly`

*   **Objective:** Verify direct message transmission and reception between two connected users.
*   **Scenario:**
    *   Simulate two users (User A, User B) with initialized `MessageRouter` and `ConnectionManager` instances.
    *   Establish a direct, simulated connection between User A and User B.
    *   User A sends a text message to User B.
*   **Assertions:**
    *   User B's `MessageRouter` successfully receives the message.
    *   The message is correctly stored in User B's local database, marked as delivered.

### 2. `testMessageEncryptionAndDecryption`

*   **Objective:** Verify end-to-end encryption and decryption of messages.
*   **Scenario:**
    *   Similar setup to `testSendMessageAndReceiveDirectly`.
    *   User A sends a message to User B.
*   **Assertions:**
    *   The message payload is encrypted when transmitted over the simulated network (assert it's not plaintext).
    *   User B's `MessageRouter` successfully decrypts the message to its original content.

### 3. `testMessageSigningAndVerification`

*   **Objective:** Verify message authenticity and integrity through digital signatures.
*   **Scenario:**
    *   Similar setup to `testSendMessageAndReceiveDirectly`.
    *   User A sends a message to User B.
*   **Assertions:**
    *   The message includes a valid signature from User A.
    *   User B's `MessageRouter` successfully verifies the message's signature using User A's public signing key.
    *   (Negative Test): If the message content or signature is tampered with during transmission, User B's `MessageRouter` rejects the message due to signature verification failure.

## II. Connection to Friends (Contact Management)

### 1. `testQrCodeConnectionAndContactCreation`

*   **Objective:** Verify that scanning a QR code correctly establishes a trusted contact.
*   **Scenario:**
    *   User A generates a QR code containing their public profile information.
    *   User B simulates scanning this QR code.
*   **Assertions:**
    *   User B's `DiscoveryManager` successfully processes the QR code content.
    *   A new `ContactEntity` for User A is created in User B's local database.
    *   The newly created contact is correctly marked as `isTrusted = true`.

## III. DTN (Delay-Tolerant Networking) and Hopping

### 1. `testMessageStoreAndForward`

*   **Objective:** Verify that messages are stored when the recipient is unreachable and automatically forwarded when a connection becomes available.
*   **Scenario:**
    *   User A sends a message to User B, who is initially simulated as offline/unreachable.
*   **Assertions:**
    *   The message is initially stored in User A's local database, marked as undelivered.
    *   When User B (or an intermediary) becomes reachable, User A's `MessageRouter` (via `retryPendingMessages`) automatically re-attempts sending the message.
    *   User B successfully receives and processes the message.

### 2. `testMessageHopping` (Multi-hop forwarding)

*   **Objective:** Verify that messages can be successfully relayed through an intermediary peer to reach a non-directly connected recipient.
*   **Scenario:**
    *   Simulate three users: User A (sender), User I (intermediary), and User B (recipient).
    *   User A is connected to User I. User I is connected to User B. User A is *not* directly connected to User B.
    *   User A sends a message to User B.
*   **Assertions:**
    *   User I's `MessageRouter` receives the message, increments the `hops` count, and forwards it towards User B.
    *   User B successfully receives and processes the message.
    *   The `hops` count in the message received by User B is greater than 0.

### 3. `testMessageHopLimit`

*   **Objective:** Verify that messages are dropped if they exceed the predefined maximum hop limit.
*   **Scenario:**
    *   Configure `MAX_HOPS` to a low value (e.g., 1 or 2) for testing purposes.
    *   Create a scenario where a message would require more hops than `MAX_HOPS` to reach its destination (e.g., User A -> User I -> User J -> User B, with `MAX_HOPS = 2`).
    *   User A sends a message to User B.
*   **Assertions:**
    *   The message is forwarded by intermediaries up to the `MAX_HOPS` limit.
    *   The message is *not* received by User B, as it is dropped by an intermediary when the hop limit is exceeded.

## IV. Background Service and Periodic Tasks

### 1. `testBackgroundServiceStartsAndRunsPeriodicTasks`

*   **Objective:** Verify that `NexaBackgroundService` starts correctly and initiates its periodic tasks.
*   **Scenario:**
    *   Start `NexaBackgroundService` using Android's `ServiceTestRule`.
*   **Assertions:**
    *   `ConnectionManager.startAdvertising()` and `ConnectionManager.startScanning()` are called upon service startup.
    *   `MessageRouter.retryPendingMessages()` is called periodically (e.g., within a reasonable time frame after service start).
    *   `MemoryManager.performCleanup()` is called periodically.
    *   (Note: Verifying periodic calls might require mocking or observing logs/state changes over time.)

---

**Implementation Considerations:**

*   All tests will be Android Instrumented Tests, located in `app/src/androidTest/java/com/example/rednexa/`.
*   Test setup will involve creating simulated user environments, including `CryptoManager`, `MessageRouter`, and `ConnectionManager` instances.
*   Network interactions will be simulated by directly calling `onDataReceived` on the `DataReceiver` interface of `ConnectionManager` or by using in-memory `ConnectionManager` instances that can exchange data.
*   Database interactions will use the Room database (`NexaDatabase`) directly for setting up initial states (users, contacts) and verifying message persistence.
*   Asynchronous operations will be handled using `runBlocking` or `delay` for simplicity in tests. Mocking frameworks may be used for isolating units of code where appropriate.
