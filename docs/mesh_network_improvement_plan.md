# Nexa Mesh Network Improvement Plan

## 1. Introduction

### Objective
To significantly enhance the Nexa mesh network for more instant, smooth, and reliable connectivity. This plan focuses on optimizing peer discovery, intelligent connection management, and robust message routing to ensure efficient communication even in dynamic, decentralized environments.

### Current State Overview
The current Nexa application utilizes Google's Nearby Connections API for peer-to-peer communication, employing a `P2P_CLUSTER` strategy. Key components include:
*   **`DiscoveryManager`**: Handles starting/stopping advertising and discovery, processing QR codes, and managing a list of `nearbyPeers`.
*   **`ConnectionManager`**: Wraps the Nearby Connections API for advertising, discovery, connection requests, and data transfer.
*   **`MessageRouter`**: Manages message sending, receiving, and multi-hop forwarding.
*   **`ChannelManager`**: Manages channel creation, announcements, and member handling.

## 2. Phase 1: Enhanced Peer Discovery and Information Exchange

### 2.1 Rich Discovery Announcements
*   **Current State**: `DiscoveryAnnouncement` contains basic user information (ID, username, public keys) and available channels.
*   **Improvement Goal**: Provide more comprehensive information during discovery to enable smarter connection decisions and network topology mapping.
*   **Proposed Changes**:
    *   **Extend `NetworkMessage.DiscoveryAnnouncement`**: Add fields for:
        *   **Connection Capabilities**: A list of supported Nearby Connections technologies (e.g., `WIFI_LAN`, `BLUETOOTH`, `WIFI_DIRECT`) and their current status on the device.
        *   **Network Topology Hints**: A (potentially encrypted) list of `userId`s of directly connected and trusted peers, indicating who this peer can currently reach. This helps other peers build a local understanding of the network graph.
        *   **Load/Availability Status**: A simple metric (e.g., battery level, current number of active connections, processing load) to indicate the peer's willingness or capacity to act as an intermediary.
    *   **Action**: Modify `DiscoveryManager.kt` to construct these richer announcements and `handleDiscoveryAnnouncement` to parse and utilize this new data for `PeerInfo` and `ContactEntity` updates.

### 2.2 Proactive User Info Exchange
*   **Current State**: When a new channel member is discovered, a placeholder contact is created. Full details are only available if the user is already a direct contact.
*   **Improvement Goal**: Automatically fetch complete user profiles for newly discovered peers or channel members to ensure a rich contact list.
*   **Proposed Changes**:
    *   **Implement `UserInfoRequest` Trigger**: When `DiscoveryManager` identifies a new peer or `ChannelManager` discovers a new channel member for whom a full `ContactEntity` (with public keys, username) is not available, `DiscoveryManager` should proactively send a `NetworkMessage.UserInfoRequest` to that peer.
    *   **Robust `UserInfoResponse` Handling**: `MessageRouter.handleUserInfoRequest` should respond with a `NetworkMessage.UserInfoResponse` containing the requested user's full profile. `DiscoveryManager` would then process this response to update or create a complete `ContactEntity` in the local database.
    *   **Action**: Modify `DiscoveryManager.kt` and `MessageRouter.kt` to implement this request-response flow for user information.

### 2.3 Adaptive Discovery Intervals
*   **Current State**: `DiscoveryManager` uses a fixed periodic announcement interval.
*   **Improvement Goal**: Optimize battery usage and discovery speed by dynamically adjusting announcement frequency.
*   **Proposed Changes**:
    *   **Dynamic Adjustment**: Implement logic in `DiscoveryManager.kt` to vary the `startPeriodicAnnouncement` delay based on:
        *   **Network Density**: More frequent in sparse networks, less frequent in dense, stable networks.
        *   **User Activity**: More frequent when the app is in the foreground or actively chatting, less frequent when in the background or idle.
        *   **Connection Events**: Trigger immediate announcements upon establishing a new connection or losing an existing one.
    *   **Action**: Introduce state management within `DiscoveryManager` to track network conditions and user activity, and adjust the announcement timer accordingly.

## 3. Phase 2: Intelligent Connection Management

### 3.1 Connection Prioritization and Selection
*   **Current State**: `ConnectionManager` uses `Strategy.P2P_CLUSTER` and attempts to connect to discovered endpoints.
*   **Improvement Goal**: Make smarter decisions about which peers to connect to and via which underlying technology.
*   **Proposed Changes**:
    *   **Scoring Mechanism**: Develop a scoring system for discovered endpoints based on:
        *   **Trust Level**: Prioritize connections to trusted contacts.
        *   **Signal Strength/Latency**: Prefer stronger, lower-latency connections (if Nearby Connections provides this data).
        *   **Connection Capabilities**: Match preferred connection types (e.g., if a peer announces Wi-Fi Aware support, prioritize that for higher bandwidth).
        *   **Role**: Prioritize connections to peers that are likely to be good intermediaries (e.g., high availability, low load).
    *   **Multi-Path Connectivity**: Explore maintaining multiple connections to the same peer via different underlying technologies (e.g., Bluetooth and Wi-Fi Direct) for redundancy and load balancing.
    *   **Action**: Enhance `DiscoveryManager.onEndpointFound` and `ConnectionManager.connectToPeer` to incorporate this prioritization logic.

### 3.2 Connection Health Monitoring and Maintenance
*   **Current State**: Connections are established and disconnected, but active health monitoring is limited.
*   **Improvement Goal**: Proactively detect and react to connection degradation or loss to maintain smooth connectivity.
*   **Proposed Changes**:
    *   **Keep-Alive/Heartbeat**: Implement a lightweight periodic heartbeat mechanism over active connections to verify their liveness.
    *   **Latency/Throughput Monitoring**: Continuously monitor connection quality.
    *   **Automated Re-connection/Failover**: If a connection degrades or fails, automatically attempt to re-establish it or switch to an alternative path/connection if available.
    *   **Action**: Add monitoring logic within `ConnectionManager.kt` and integrate with `MessageRouter` to reroute messages if a primary connection fails.

### 3.3 Dynamic Connection Topology (Introductions)
*   **Current State**: Peers primarily connect to directly discovered endpoints.
*   **Improvement Goal**: Enable peers to establish connections with "known" peers (from shared contact lists or discovery announcements) even if they are not directly in range, by leveraging intermediaries.
*   **Proposed Changes**:
    *   **Introduction Protocol**: Introduce a `NetworkMessage.ConnectionIntroductionRequest` that a peer can send to an intermediary, asking them to facilitate a connection with a third peer. The intermediary would then send a `NetworkMessage.ConnectionIntroductionResponse` to both parties, providing the necessary endpoint IDs to initiate a connection.
    *   **Action**: Implement new network messages and corresponding handling logic in `MessageRouter.kt` and `ConnectionManager.kt` to support this introduction protocol.

## 4. Phase 3: Advanced Message Routing and Reliability

### 4.1 Intelligent Multi-Hop Routing (Path Discovery & Caching)
*   **Current State**: `MessageRouter.forwardMessage` uses a simple random selection of up to 3 intermediaries.
*   **Improvement Goal**: Optimize message delivery paths for efficiency, reliability, and speed.
*   **Proposed Changes**:
    *   **Network Graph Construction**: Peers should maintain a local, dynamic view of the mesh network topology based on discovery announcements and active connections.
    *   **Path Discovery Algorithms**: When sending a message to a peer not directly connected, use a path discovery algorithm (e.g., a modified Dijkstra's or A* algorithm) on the local network graph to find the optimal sequence of intermediaries.
    *   **Path Caching and Validation**: Cache successful paths for frequently messaged peers and periodically validate their freshness.
    *   **Adaptive Routing**: Dynamically adjust routing paths based on real-time network conditions (e.g., avoid congested intermediaries, prefer stable connections, consider announced load status).
    *   **Action**: Significantly refactor `MessageRouter.forwardMessage` to incorporate network graph management and pathfinding logic.

### 4.2 End-to-End Message Acknowledgment and Retransmission
*   **Current State**: `DeliveryReceipt` is sent from the final recipient to the original sender.
*   **Improvement Goal**: Ensure guaranteed message delivery across multiple hops and unreliable connections.
*   **Proposed Changes**:
    *   **Sequence Numbers**: Assign unique sequence numbers to messages for ordering and duplicate detection.
    *   **Hop-by-Hop Acknowledgments**: Implement optional hop-by-hop acknowledgments between intermediaries to confirm successful relay.
    *   **Retransmission Timers**: The original sender should maintain a retransmission timer for each message. If a final `DeliveryReceipt` is not received within the timeout, retransmit the message (potentially via an alternative path).
    *   **Action**: Enhance `NetworkMessage.ChatMessage` and `NetworkMessage.DeliveryReceipt` to include sequence numbers. Modify `MessageRouter.sendMessage` and `handleDeliveryReceipt` to manage message states and trigger retransmissions.

### 4.3 Store-and-Forward Optimization
*   **Current State**: `retryPendingMessages` attempts to resend all pending messages.
*   **Improvement Goal**: Prioritize and intelligently retry pending messages.
*   **Proposed Changes**:
    *   **Prioritized Retries**: Prioritize pending messages based on the availability of their recipients or the likelihood of finding a path to them (using `DiscoveryManager`'s `nearbyPeers` and network graph information).
    *   **Adaptive Retry Intervals**: Implement exponential backoff or other adaptive strategies for retrying messages to avoid network congestion.
    *   **Action**: Modify `MessageRouter.retryPendingMessages` to incorporate prioritization and adaptive retry logic.

### 4.4 Channel Message Reliability for Offline Members
*   **Current State**: Channel messages are sent individually to each online member. Offline members might miss messages.
*   **Improvement Goal**: Ensure that channel messages eventually reach all members, even if they are temporarily offline or unreachable.
*   **Proposed Changes**:
    *   **Intermediary Caching**: Implement a mechanism where online intermediaries (trusted peers) can temporarily cache channel messages for their offline channel members.
    *   **Message Synchronization on Reconnect**: When an offline member comes online and reconnects, they should query their trusted intermediaries or the channel admin for missed channel messages.
    *   **Action**: Introduce a "message queue" concept for channels, potentially managed by trusted intermediaries or a designated channel server (if a hybrid model is acceptable). This would require new network messages for message requests and synchronization.

## 5. Phase 4: Scalability and Performance Considerations

### 5.1 Resource Management
*   **Improvement Goal**: Ensure efficient use of device resources (battery, CPU, memory) as the mesh network grows.
*   **Proposed Changes**:
    *   **Optimize Data Structures**: Use efficient data structures for network graphs, message queues, and peer information.
    *   **Reduce Overhead**: Minimize unnecessary network traffic, logging, and background processing.
    *   **Adaptive Power Management**: Integrate with Android's power management APIs to adjust network activity based on battery levels and app state.
    *   **Action**: Profile the application under various network loads and optimize critical paths.

### 5.2 Comprehensive Testing and Simulation
*   **Improvement Goal**: Validate the mesh network's performance, reliability, and resilience under diverse and challenging conditions.
*   **Proposed Changes**:
    *   **Mesh Network Simulator**: Develop a dedicated simulation environment to model multiple Nexa instances interacting in a controlled mesh network. This would allow testing of routing algorithms, connection management, and message delivery under various scenarios (e.g., high peer churn, network partitions, varying latency).
    *   **Advanced Integration Tests**: Expand instrumented tests to cover multi-device scenarios and network failure injection.
    *   **Action**: Design and implement a simulation framework and extend the existing test suite.

## 6. Conclusion
This detailed plan outlines a significant evolution of the Nexa mesh network, moving towards a more intelligent, resilient, and user-friendly decentralized communication system. Each phase builds upon the existing foundation to create a more robust and intelligent decentralized communication system, ultimately delivering a smoother and more instant user experience.
