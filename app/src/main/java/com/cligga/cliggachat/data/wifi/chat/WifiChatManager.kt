package com.cligga.cliggachat.data.wifi.chat

import com.cligga.cliggachat.data.crypto.CryptoService
import com.cligga.cliggachat.data.local.MessageDao
import com.cligga.cliggachat.data.local.MessageEntity
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeout
import timber.log.Timber
import java.io.EOFException
import java.io.InputStream
import java.io.OutputStream
import java.net.InetSocketAddress
import java.net.ServerSocket
import java.net.Socket
import java.nio.ByteBuffer
import javax.inject.Inject

/**
 * Encrypted Wi-Fi TCP/IP chat manager.
 * * Architecture Note:
 * This manager handles "Layer 3" (TCP/IP) communication.
 * It assumes "Layer 2" (P2P Group) is already established by WifiController.
 *
 * - Group Owner calls: startServer()
 * - Group Client calls: connect(ipAddress)
 */
class WifiChatManager @Inject constructor(
    private val crypto: CryptoService,
    private val messageDao: MessageDao,
    private val trustedDeviceDao: com.cligga.cliggachat.data.local.TrustedDeviceDao
) {

    sealed class ConnectionState {
        data object Idle : ConnectionState()
        data object Listening : ConnectionState()
        data object Connecting : ConnectionState()
        data class Connected(val peerAddress: String) : ConnectionState()
        data class Error(val reason: String) : ConnectionState()
    }

    private val _state = MutableStateFlow<ConnectionState>(ConnectionState.Idle)
    val state: StateFlow<ConnectionState> = _state

    private val job = SupervisorJob()
    private val scope = CoroutineScope(Dispatchers.IO + job)

    private var serverSocket: ServerSocket? = null
    private var socket: Socket? = null
    private var activeConnectionJob: kotlinx.coroutines.Job? = null

    // Session key for current connection
    @Volatile private var sessionAesKey: ByteArray? = null

    /**
     * Called by the P2P GROUP OWNER.
     * Opens a ServerSocket and waits for the P2P Client to connect via TCP.
     */
    fun startServer() {
        synchronized(this) {
            val currentState = _state.value
            // Don't restart if already listening or connected
            if (currentState is ConnectionState.Listening || currentState is ConnectionState.Connected) {
                Timber.i("Server already active (state: $currentState), ignoring duplicate call")
                return
            }
            // Clean up any existing connections/errors before starting
            safeStopAll()
            safeSetState(ConnectionState.Listening)
        }

        activeConnectionJob = scope.launch {
            var localServerSocket: ServerSocket? = null
            try {
                localServerSocket = ServerSocket(WifiConstants.CHAT_PORT)
                serverSocket = localServerSocket
                Timber.i("Wi-Fi Server listening on port ${WifiConstants.CHAT_PORT}...")

                // BLOCKING: Wait for client connection with 60 second timeout
                val accepted = try {
                    withTimeout(60000) {
                        localServerSocket.accept()
                    }
                } catch (e: TimeoutCancellationException) {
                    Timber.e("Wi-Fi Server accept timeout after 60 seconds")
                    safeSetState(ConnectionState.Error("Connection timeout - no client connected"))
                    return@launch
                } catch (e: java.net.SocketException) {
                    // Socket was closed (likely by disconnect()) - this is expected during graceful shutdown
                    Timber.d("Server socket closed during accept (expected during disconnect)")
                    safeSetState(ConnectionState.Idle)
                    return@launch
                } catch (e: Exception) {
                    Timber.e(e, "Wi-Fi Server accept error")
                    safeSetState(ConnectionState.Error("Accept error: ${e.message}"))
                    return@launch
                }

                socket = accepted
                val peerIp = accepted.inetAddress.hostAddress ?: "Unknown IP"

                Timber.i("Wi-Fi Client connected from: $peerIp")
                _state.value = ConnectionState.Connected(peerIp)

                try {
                    performServerHandshake(accepted.inputStream, accepted.outputStream, peerIp)
                    startReadLoop(accepted.inputStream, peerIp)
                } catch (e: Exception) {
                    Timber.e(e, "Server handshake/read loop failed")
                    safeSetState(ConnectionState.Error("Connection failed: ${e.message}"))
                    safeStopAll()
                }

            } catch (e: TimeoutCancellationException) {
                Timber.e("Wi-Fi Server accept timeout after 60 seconds")
                safeSetState(ConnectionState.Error("Connection timeout - no client connected"))
                safeStopAll()
            } catch (e: java.net.BindException) {
                Timber.e(e, "Port ${WifiConstants.CHAT_PORT} already in use")
                safeSetState(ConnectionState.Error("Port already in use - try again"))
                safeStopAll()
            } catch (e: Exception) {
                Timber.e(e, "Wi-Fi Server error")
                safeSetState(ConnectionState.Error(e.message ?: "Server error"))
                safeStopAll()
            } finally {
                // Only close if we're not connected
                if (_state.value !is ConnectionState.Connected) {
                    runCatching { localServerSocket?.close() }
                }
            }
        }
    }

    /**
     * Called by the P2P CLIENT.
     * Connects to the Group Owner's IP Address.
     * * @param ipAddress The Group Owner's IP (usually 192.168.49.1) obtained from WifiP2pInfo.
     */
    fun connect(ipAddress: String) {
        synchronized(this) {
            val currentState = _state.value
            // Don't reconnect if already connecting or connected
            if (currentState is ConnectionState.Connecting || currentState is ConnectionState.Connected) {
                Timber.i("Client already active (state: $currentState), ignoring duplicate call")
                return
            }
            
            // Validate IP address
            if (ipAddress.isBlank()) {
                Timber.e("Cannot connect: empty IP address")
                safeSetState(ConnectionState.Error("Invalid host address"))
                return
            }
            
            // Clean up any existing connections/errors before connecting
            safeStopAll()
            safeSetState(ConnectionState.Connecting)
        }

        activeConnectionJob = scope.launch {
            var clientSocket: Socket? = null
            try {
                // Wait a bit for server to fully start listening
                Timber.i("Waiting 3 seconds for server to start...")
                kotlinx.coroutines.delay(3000)
                
                // Check if we were cancelled during delay (e.g., user disconnected)
                if (!isActive) {
                    Timber.d("Connection cancelled during delay")
                    return@launch
                }
                
                Timber.i("Connecting to Wi-Fi Host at $ipAddress:${WifiConstants.CHAT_PORT}...")
                clientSocket = Socket()
                
                // Connect with timeout (10s is enough for local WiFi Direct)
                try {
                    withTimeout(10000) {
                        clientSocket.connect(InetSocketAddress(ipAddress, WifiConstants.CHAT_PORT), 10000)
                    }
                } catch (e: TimeoutCancellationException) {
                    Timber.e("Wi-Fi Client connect timeout after 10 seconds")
                    safeSetState(ConnectionState.Error("Connection timeout - peer not available"))
                    clientSocket.close()
                    return@launch
                } catch (e: java.net.ConnectException) {
                    Timber.e(e, "Connection refused - server not ready or firewall blocking")
                    safeSetState(ConnectionState.Error("Connection refused - server not ready"))
                    clientSocket.close()
                    return@launch
                } catch (e: java.net.SocketException) {
                    // Socket closed during connect - expected during disconnect
                    Timber.d("Socket closed during connect (expected during disconnect)")
                    safeSetState(ConnectionState.Idle)
                    return@launch
                }

                socket = clientSocket
                _state.value = ConnectionState.Connected(ipAddress)
                Timber.i("Connected to Wi-Fi Host!")

                try {
                    performClientHandshake(clientSocket.inputStream, clientSocket.outputStream, ipAddress)
                    startReadLoop(clientSocket.inputStream, ipAddress)
                } catch (e: Exception) {
                    Timber.e(e, "Client handshake/read loop failed")
                    safeSetState(ConnectionState.Error("Connection failed: ${e.message}"))
                    safeStopAll()
                }

            } catch (e: TimeoutCancellationException) {
                Timber.e("Wi-Fi Client connect timeout")
                safeSetState(ConnectionState.Error("Connection timeout - host not responding"))
                safeStopAll()
            } catch (e: Exception) {
                Timber.e(e, "Wi-Fi Client connect error")
                safeSetState(ConnectionState.Error(e.message ?: "Connect error"))
                safeStopAll()
            }
        }
    }

    fun sendMessage(text: String) {
        val s = socket ?: run {
            Timber.e("Cannot send message: socket is null")
            return
        }
        val key = sessionAesKey ?: run {
            Timber.e("Cannot send message: session key is null")
            return
        }
        if (text.isBlank()) return

        Timber.i("Sending message: $text")
        scope.launch {
            val messageId = java.util.UUID.randomUUID().toString()
            val peerIp = s.inetAddress.hostAddress ?: "Unknown"
            
            try {
                // 1. Save with SENDING status
                messageDao.insertMessage(
                    MessageEntity(
                        id = messageId,
                        content = text,
                        peerAddress = peerIp,
                        isFromMe = true,
                        timestamp = System.currentTimeMillis(),
                        status = "SENDING"
                    )
                )
                
                // 2. Wrap in protocol: MSG|<id>|<content>
                val payload = "MSG|$messageId|$text"
                val encrypted = crypto.encryptAesGcm(key, payload.toByteArray(Charsets.UTF_8))
                val out = s.outputStream

                writeLengthPrefixed(out, encrypted.nonce)
                writeLengthPrefixed(out, encrypted.ciphertext)
                out.flush()
                
                // 3. Update to SENT
                messageDao.updateMessageStatus(messageId, "SENT")
                Timber.i("Message sent successfully")

            } catch (e: Exception) {
                Timber.e(e, "Send failed")
                messageDao.updateMessageStatus(messageId, "FAILED")
                _state.value = ConnectionState.Error("Send failed: ${e.message}")
            }
        }
    }


    fun disconnect() {
        synchronized(this) {
            Timber.i("Disconnecting WiFi chat...")
            safeStopAll()
            safeSetState(ConnectionState.Idle)
        }
        
        // Clear WiFi TOFU entries synchronously (blocking)
        // WiFi P2P IPs are ephemeral and role-based:
        // - Group owner always gets 192.168.49.1
        // - Client gets 192.168.49.x (varies)
        // - When roles reverse, same device gets different IP with new ephemeral ECDH keys
        try {
            kotlinx.coroutines.runBlocking {
                trustedDeviceDao.deleteAllWifiTrustedDevices()
                Timber.i("Cleared WiFi TOFU entries (IPs and keys are ephemeral)")
            }
        } catch (e: Exception) {
            Timber.e(e, "Error clearing WiFi TOFU entries")
        }
        
        Timber.i("WiFi chat disconnected, state reset to Idle")
    }
    
    private fun sendAck(messageId: String) {
        scope.launch {
            try {
                val key = sessionAesKey ?: return@launch
                val s = socket ?: return@launch
                
                val payload = "ACK|$messageId"
                val encrypted = crypto.encryptAesGcm(key, payload.toByteArray(Charsets.UTF_8))
                val out = s.outputStream
                
                writeLengthPrefixed(out, encrypted.nonce)
                writeLengthPrefixed(out, encrypted.ciphertext)
                out.flush()
            } catch (e: Exception) {
                Timber.e(e, "Failed to send ACK")
            }
        }
    }

    fun release() {
        safeStopAll()
        job.cancel()
    }

    /**
     * Safely set state without throwing exceptions
     */
    private fun safeSetState(state: ConnectionState) {
        try {
            _state.value = state
        } catch (e: Exception) {
            Timber.e(e, "Error setting state to $state")
        }
    }

    /**
     * Safely stop all connections without throwing exceptions
     */
    private fun safeStopAll() {
        // Cancel any active connection attempts
        try {
            activeConnectionJob?.cancel()
            activeConnectionJob = null
        } catch (e: Exception) {
            Timber.e(e, "Error cancelling active job")
        }
        
        // Close sockets (this will interrupt accept() and read() calls)
        try {
            serverSocket?.close()
            Timber.d("Server socket closed")
        } catch (e: Exception) {
            Timber.d("Server socket close: ${e.message}")
        }
        
        try {
            socket?.close()
            Timber.d("Client socket closed")
        } catch (e: Exception) {
            Timber.d("Client socket close: ${e.message}")
        }
        
        serverSocket = null
        socket = null
        sessionAesKey = null
    }

    @Deprecated("Use safeStopAll instead", ReplaceWith("safeStopAll()"))
    private fun stopAll() = safeStopAll()

    // ---------------- Handshake ----------------

    private suspend fun performServerHandshake(
        input: InputStream,
        output: OutputStream,
        peerAddress: String
    ) {
        try {
            val clientPubBytes = readLengthPrefixed(input)
            val clientPub = crypto.bytesToPublicKey(clientPubBytes)

            // TOFU verification
            if (!verifyTOFU(clientPub, peerAddress)) {
                Timber.e("TOFU verification failed for $peerAddress - disconnecting")
                safeSetState(ConnectionState.Error("Security warning: Device fingerprint mismatch"))
                safeStopAll()
                return
            }

            val serverKeys = crypto.generateEphemeralKeyPair()
            val serverPubBytes = crypto.publicKeyToBytes(serverKeys.public)

            writeLengthPrefixed(output, serverPubBytes)
            output.flush()

            sessionAesKey = crypto.deriveAesKey(serverKeys.private, clientPub)
            Timber.i("Server handshake complete, session key derived")
            Timber.i("Session key set: ${sessionAesKey != null}, socket valid: ${socket?.isConnected}")
        } catch (e: EOFException) {
            Timber.e("Peer disconnected during handshake")
            safeSetState(ConnectionState.Error("Peer disconnected during handshake"))
            safeStopAll()
        } catch (e: java.net.SocketException) {
            Timber.d("Socket closed during handshake (expected during disconnect)")
            safeSetState(ConnectionState.Idle)
        } catch (e: Exception) {
            Timber.e(e, "Server handshake error")
            safeSetState(ConnectionState.Error("Handshake failed: ${e.message}"))
            safeStopAll()
        }
    }

    private suspend fun performClientHandshake(
        input: InputStream,
        output: OutputStream,
        peerAddress: String
    ) {
        try {
            val clientKeys = crypto.generateEphemeralKeyPair()
            val clientPubBytes = crypto.publicKeyToBytes(clientKeys.public)

            writeLengthPrefixed(output, clientPubBytes)
            output.flush()

            val serverPubBytes = readLengthPrefixed(input)
            val serverPub = crypto.bytesToPublicKey(serverPubBytes)

            // TOFU verification
            if (!verifyTOFU(serverPub, peerAddress)) {
                Timber.e("TOFU verification failed for $peerAddress - disconnecting")
                safeSetState(ConnectionState.Error("Security warning: Device fingerprint mismatch"))
                safeStopAll()
                return
            }

            sessionAesKey = crypto.deriveAesKey(clientKeys.private, serverPub)
            Timber.i("Client handshake complete, session key derived")
            Timber.i("Session key set: ${sessionAesKey != null}, socket valid: ${socket?.isConnected}")
        } catch (e: EOFException) {
            Timber.e("Peer disconnected during handshake")
            safeSetState(ConnectionState.Error("Peer disconnected during handshake"))
            safeStopAll()
        } catch (e: java.net.SocketException) {
            Timber.d("Socket closed during handshake (expected during disconnect)")
            safeSetState(ConnectionState.Idle)
        } catch (e: Exception) {
            Timber.e(e, "Client handshake error")
            safeSetState(ConnectionState.Error("Handshake failed: ${e.message}"))
            safeStopAll()
        }
    }

    // ---------------- TOFU (Trust-on-First-Use) Verification ----------------

    /**
     * Verify peer device using Trust-on-First-Use.
     * - First connection: Store fingerprint and trust automatically
     * - Subsequent connections: Verify fingerprint matches stored value
     * - Recent reconnections: Allow fingerprint change (ephemeral keys rotate)
     *
     * Note: WiFi Direct uses ephemeral ECDH keys that change per session.
     * For devices seen recently (within 1 hour), we trust fingerprint changes
     * since WiFi P2P already provides WPA2 encryption.
     *
     * @param peerPublicKey The peer's public key from ECDH handshake
     * @param deviceAddress WiFi IP address
     * @return true if trusted, false if fingerprint mismatch (MITM attack!)
     */
    private suspend fun verifyTOFU(
        peerPublicKey: java.security.PublicKey,
        deviceAddress: String
    ): Boolean {
        val fingerprint = crypto.generateFingerprint(peerPublicKey)
        val existingDevice = trustedDeviceDao.getTrustedDevice(deviceAddress)

        return if (existingDevice == null) {
            // First time seeing this device - trust it
            Timber.i("New WiFi device $deviceAddress, storing fingerprint: ${fingerprint.take(16)}...")
            trustedDeviceDao.insertTrustedDevice(
                com.cligga.cliggachat.data.local.TrustedDeviceEntity(
                    deviceAddress = deviceAddress,
                    fingerprint = fingerprint,
                    deviceName = null, // WiFi doesn't have device names
                    connectionType = "WIFI",
                    firstSeenTimestamp = System.currentTimeMillis(),
                    lastSeenTimestamp = System.currentTimeMillis()
                )
            )
            true
        } else {
            val currentTime = System.currentTimeMillis()
            val timeSinceLastSeen = currentTime - existingDevice.lastSeenTimestamp
            val ONE_HOUR_MS = 60 * 60 * 1000L
            
            if (existingDevice.fingerprint == fingerprint) {
                // Fingerprint matches - update last seen
                Timber.i("WiFi device $deviceAddress verified, fingerprint matches")
                trustedDeviceDao.updateLastSeen(deviceAddress, currentTime)
                true
            } else if (timeSinceLastSeen < ONE_HOUR_MS) {
                // Fingerprint changed but device seen recently - trust it (ephemeral keys rotated)
                Timber.w("WiFi device $deviceAddress fingerprint changed (seen ${timeSinceLastSeen/1000}s ago)")
                Timber.w("Old: ${existingDevice.fingerprint.take(16)}... → New: ${fingerprint.take(16)}...")
                Timber.i("Trusting fingerprint change (ephemeral key rotation within trust window)")
                
                // Update stored fingerprint for this session
                trustedDeviceDao.insertTrustedDevice(
                    existingDevice.copy(
                        fingerprint = fingerprint,
                        lastSeenTimestamp = currentTime
                    )
                )
                true
            } else {
                // Fingerprint mismatch after long absence - POSSIBLE MITM ATTACK!
                Timber.e("SECURITY WARNING: WiFi device $deviceAddress fingerprint mismatch!")
                Timber.e("Last seen: ${timeSinceLastSeen / 1000 / 60} minutes ago")
                Timber.e("Expected: ${existingDevice.fingerprint.take(16)}...")
                Timber.e("Received: ${fingerprint.take(16)}...")
                false
            }
        }
    }

    // ---------------- Read loop ----------------

    private fun startReadLoop(input: InputStream, peerAddress: String) {
        scope.launch {
            Timber.i("Read loop started for $peerAddress")
            try {
                while (isActive) {
                    val key = sessionAesKey
                    if (key == null) {
                        Timber.d("Session key cleared, exiting read loop")
                        break
                    }

                    Timber.i("Waiting for message from $peerAddress...")
                    val nonce = readLengthPrefixed(input)
                    val cipher = readLengthPrefixed(input)

                    val plaintextBytes = try {
                        crypto.decryptAesGcm(key, nonce, cipher)
                    } catch (e: Exception) {
                        Timber.e(e, "Decryption failed - possible data corruption")
                        continue // Skip this message, try next
                    }
                    
                    val payload = String(plaintextBytes, Charsets.UTF_8)
                    
                    // Parse protocol: MSG|<id>|<content> or ACK|<id>
                    val parts = payload.split("|", limit = 3)
                    when (parts[0]) {
                        "MSG" -> {
                            val messageId = parts[1]
                            val content = parts[2]
                            Timber.i("Received message from $peerAddress: $content")
                            
                            try {
                                messageDao.insertMessage(
                                    MessageEntity(
                                        id = messageId,
                                        content = content,
                                        peerAddress = peerAddress,
                                        isFromMe = false,
                                        timestamp = System.currentTimeMillis(),
                                        status = "DELIVERED"
                                    )
                                )
                            } catch (e: Exception) {
                                Timber.e(e, "Failed to save message to database")
                                // Continue receiving, don't break connection for DB errors
                            }
                            
                            // Send ACK back
                            sendAck(messageId)
                        }
                        "ACK" -> {
                            val messageId = parts[1]
                            messageDao.updateMessageStatus(messageId, "DELIVERED")
                        }
                    }
                }
            } catch (e: java.net.SocketException) {
                // Socket closed - clear TOFU for this device so reconnection works
                handlePeerDisconnect(peerAddress, "socket closed")
            } catch (e: EOFException) {
                // Peer closed connection gracefully - clear TOFU for this device
                handlePeerDisconnect(peerAddress, "EOF")
            } catch (e: IllegalArgumentException) {
                // Invalid frame length - protocol error
                Timber.e(e, "Protocol error in read loop")
                safeSetState(ConnectionState.Error("Protocol error: ${e.message}"))
                safeStopAll()
            } catch (e: Exception) {
                Timber.e(e, "Read loop error")
                if (_state.value is ConnectionState.Connected) {
                    safeSetState(ConnectionState.Error("Connection lost: ${e.message}"))
                }
                safeStopAll()
            }
        }
    }
    
    /**
     * Handle peer disconnect gracefully
     */
    private suspend fun handlePeerDisconnect(peerAddress: String, reason: String) {
        val wasConnected = synchronized(this) {
            val currentState = _state.value
            if (currentState is ConnectionState.Connected) {
                safeSetState(ConnectionState.Idle)
                true
            } else {
                false
            }
        }
        
        if (wasConnected) {
            Timber.i("WiFi peer disconnected ($reason)")
            try {
                trustedDeviceDao.deleteTrustedDevice(peerAddress)
                Timber.i("Cleared TOFU entry for $peerAddress (peer disconnected)")
            } catch (e: Exception) {
                Timber.e(e, "Error clearing TOFU entry")
            }
        } else {
            Timber.d("Socket closed during disconnect (expected)")
        }
    }

    // ---------------- Framing helpers ----------------

    private fun writeLengthPrefixed(out: OutputStream, data: ByteArray) {
        val lenBytes = ByteBuffer.allocate(4).putInt(data.size).array()
        out.write(lenBytes)
        out.write(data)
    }

    private fun readLengthPrefixed(input: InputStream): ByteArray {
        val lenBytes = input.readExactly(4)
        val len = ByteBuffer.wrap(lenBytes).int
        require(len in 0..1_000_000) { "Invalid frame length: $len" }
        return input.readExactly(len)
    }

    private fun InputStream.readExactly(n: Int): ByteArray {
        val buf = ByteArray(n)
        var read = 0
        while (read < n) {
            val r = this.read(buf, read, n - read)
            if (r == -1) throw EOFException("Stream closed")
            read += r
        }
        return buf
    }
}