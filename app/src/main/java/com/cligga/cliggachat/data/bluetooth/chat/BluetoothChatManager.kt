package com.cligga.cliggachat.data.bluetooth.chat

import android.annotation.SuppressLint
import android.bluetooth.BluetoothAdapter
import android.bluetooth.BluetoothDevice
import android.bluetooth.BluetoothManager
import android.bluetooth.BluetoothServerSocket
import android.bluetooth.BluetoothSocket
import android.content.Context
import com.cligga.cliggachat.data.crypto.CryptoService
import com.cligga.cliggachat.data.local.MessageDao
import com.cligga.cliggachat.data.local.MessageEntity
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import timber.log.Timber
import java.io.InputStream
import java.io.OutputStream
import java.nio.ByteBuffer
import javax.inject.Inject

/**
 * Encrypted Bluetooth Classic RFCOMM chat manager.
 *
 * - Server: startServer()
 * - Client: connect(device)
 *
 * Handshake:
 *  Client -> Server
 *  Server -> Client
 *
 * Messages framing:
 *  [len][nonce][len][cipher]
 */
class BluetoothChatManager @Inject constructor(
    private val context: Context,
    private val crypto: CryptoService,
    private val messageDao: MessageDao,
    private val trustedDeviceDao: com.cligga.cliggachat.data.local.TrustedDeviceDao
) {

    sealed class ConnectionState {
        data object Idle : ConnectionState()
        data object Listening : ConnectionState()
        data object Connecting : ConnectionState()
        data class Connected(val peerName: String?, val peerAddress: String) : ConnectionState()
        data class Error(val reason: String) : ConnectionState()
    }

    private val _state = MutableStateFlow<ConnectionState>(ConnectionState.Idle)
    val state: StateFlow<ConnectionState> = _state

    private val job = SupervisorJob()
    private val scope = CoroutineScope(Dispatchers.IO + job)

    private val bluetoothAdapter: BluetoothAdapter? by lazy {
        context.getSystemService(BluetoothManager::class.java)?.adapter
    }

    private var serverSocket: BluetoothServerSocket? = null
    private var socket: BluetoothSocket? = null

    // Track coroutines so we can cancel intentionally without "fake errors"
    private var serverJob: Job? = null
    private var connectJob: Job? = null
    private var readJob: Job? = null

    // Session key for current connection
    @Volatile private var sessionAesKey: ByteArray? = null

    // ---------------- Public API ----------------

    /**
     * Start listening for inbound RFCOMM connections.
     */
    @SuppressLint("MissingPermission")
    fun startServer() {
        if (_state.value is ConnectionState.Connected) return

        // Cancel any outgoing connect attempt and any active connection,
        // but DO NOT mark it as an error.
        cancelConnect()
        closeClientConnection()

        // Restart server accept cleanly
        closeServerOnly()

        _state.value = ConnectionState.Listening

        serverJob = scope.launch {
            try {
                val adapter = bluetoothAdapter ?: throw IllegalStateException("Bluetooth adapter unavailable")
                serverSocket = adapter.listenUsingInsecureRfcommWithServiceRecord(
                    BluetoothConstants.SERVICE_NAME,
                    BluetoothConstants.CHAT_UUID
                )

                Timber.i("BT Server listening...")

                val accepted = withTimeout(30000) {
                    serverSocket?.accept()
                } ?: run {
                    // accept() returning null is unusual; treat as soft error
                    _state.value = ConnectionState.Error("Server accept returned null")
                    closeServerOnly()
                    return@launch
                }

                socket = accepted
                val device = accepted.remoteDevice
                _state.value = ConnectionState.Connected(device.name, device.address)

                // Once connected, we don't need the server socket anymore for single-connection model
                closeServerOnly()

                performServerHandshake(
                    accepted.inputStream,
                    accepted.outputStream,
                    device.address,
                    device.name
                )
                startReadLoop(accepted.inputStream, device.address)

            } catch (e: TimeoutCancellationException) {
                // Timeout is expected if no one connects
                Timber.i("BT Server accept timeout after 30 seconds")
                if (_state.value is ConnectionState.Listening) {
                    _state.value = ConnectionState.Error("Connection timeout - no client connected")
                }
                closeServerOnly()
            } catch (e: CancellationException) {
                // We cancelled serverJob intentionally (e.g., user pressed connect)
                Timber.d("BT Server accept cancelled")
                closeServerOnly()
            } catch (e: java.io.IOException) {
                // Often thrown when serverSocket is closed intentionally during accept()
                val current = _state.value
                val msg = e.message.orEmpty()

                val likelyIntentional =
                    current is ConnectionState.Connecting ||
                            current is ConnectionState.Idle ||
                            msg.contains("socket might closed", ignoreCase = true) ||
                            msg.contains("socket closed", ignoreCase = true) ||
                            msg.contains("read failed", ignoreCase = true)

                if (likelyIntentional) {
                    Timber.d("BT Server accept aborted (expected): ${e.message}")
                    closeServerOnly()
                } else {
                    Timber.e(e, "BT Server I/O error")
                    _state.value = ConnectionState.Error(e.message ?: "Server error")
                    closeServerOnly()
                }
            } catch (e: Exception) {
                Timber.e(e, "BT Server error")
                _state.value = ConnectionState.Error(e.message ?: "Server error")
                closeServerOnly()
            }
        }
    }

    /**
     * Connect to a remote device as a client.
     * This will cancel any server accept() cleanly to avoid false errors.
     */
    @SuppressLint("MissingPermission")
    fun connect(device: BluetoothDevice) {
        if (_state.value is ConnectionState.Connected) return

        // Cancel server accept loop cleanly (this is the key fix)
        cancelServerAccept()

        // Stop any existing client connection/read loop
        closeClientConnection()

        _state.value = ConnectionState.Connecting

        connectJob = scope.launch {
            try {
                val adapter = bluetoothAdapter ?: throw IllegalStateException("Bluetooth adapter unavailable")
                adapter.cancelDiscovery()

                val clientSocket = device.createInsecureRfcommSocketToServiceRecord(
                    BluetoothConstants.CHAT_UUID
                )

                withTimeout(30000) {
                    clientSocket.connect()
                }

                socket = clientSocket
                _state.value = ConnectionState.Connected(device.name, device.address)

                performClientHandshake(
                    clientSocket.inputStream,
                    clientSocket.outputStream,
                    device.address,
                    device.name
                )
                startReadLoop(clientSocket.inputStream, device.address)

            } catch (e: TimeoutCancellationException) {
                Timber.e("BT Client connect timeout after 30 seconds")
                _state.value = ConnectionState.Error("Connection timeout - server not responding")
                closeClientConnection()
            } catch (e: CancellationException) {
                Timber.d("BT Client connect cancelled")
                // Do not set error; user likely started server or disconnected
                closeClientConnection()
            } catch (e: Exception) {
                Timber.e(e, "BT Client connect error")
                _state.value = ConnectionState.Error(e.message ?: "Connect error")
                closeClientConnection()
            }
        }
    }

    fun sendMessage(text: String) {
        val s = socket ?: return
        val key = sessionAesKey ?: return
        if (text.isBlank()) return

        scope.launch {
            val messageId = java.util.UUID.randomUUID().toString()
            val peerAddress = s.remoteDevice?.address ?: "Unknown"

            try {
                messageDao.insertMessage(
                    MessageEntity(
                        id = messageId,
                        content = text,
                        peerAddress = peerAddress,
                        isFromMe = true,
                        timestamp = System.currentTimeMillis(),
                        status = "SENDING"
                    )
                )

                val payload = "MSG|$messageId|$text"
                val encrypted = crypto.encryptAesGcm(key, payload.toByteArray(Charsets.UTF_8))
                val out = s.outputStream

                writeLengthPrefixed(out, encrypted.nonce)
                writeLengthPrefixed(out, encrypted.ciphertext)
                out.flush()

                messageDao.updateMessageStatus(messageId, "SENT")
            } catch (e: Exception) {
                Timber.e(e, "Send failed")
                messageDao.updateMessageStatus(messageId, "FAILED")
                _state.value = ConnectionState.Error("Send failed: ${e.message}")
            }
        }
    }

    fun disconnect() {
        Timber.i("Disconnecting Bluetooth...")

        cancelServerAccept()
        cancelConnect()
        closeClientConnection()
        closeServerOnly()

        _state.value = ConnectionState.Idle

        runBlocking {
            trustedDeviceDao.deleteAllBluetoothTrustedDevices()
            Timber.i("Cleared Bluetooth TOFU entries (ECDH keys are ephemeral)")
        }

        Timber.i("Bluetooth disconnected, state reset to Idle")
    }

    fun release() {
        disconnect()
        job.cancel()
    }

    // ---------------- Internal helpers: jobs/sockets ----------------

    private fun cancelServerAccept() {
        serverJob?.cancel()
        serverJob = null
        // Closing the server socket forces accept() to unblock immediately.
        closeServerOnly()
    }

    private fun cancelConnect() {
        connectJob?.cancel()
        connectJob = null
    }

    private fun closeServerOnly() {
        runCatching { serverSocket?.close() }
        serverSocket = null
    }

    private fun closeClientConnection() {
        // stop read loop
        readJob?.cancel()
        readJob = null

        runCatching { socket?.close() }
        socket = null
        sessionAesKey = null
    }

    // ---------------- ACK ----------------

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

    // ---------------- Handshake ----------------

    private suspend fun performServerHandshake(
        input: InputStream,
        output: OutputStream,
        deviceAddress: String,
        deviceName: String?
    ) {
        val clientPubBytes = readLengthPrefixed(input)
        val clientPub = crypto.bytesToPublicKey(clientPubBytes)

        if (!verifyTOFU(clientPub, deviceAddress, deviceName)) {
            Timber.e("TOFU verification failed for $deviceAddress - disconnecting")
            _state.value = ConnectionState.Error("Security warning: Device fingerprint mismatch")
            closeClientConnection()
            return
        }

        val serverKeys = crypto.generateEphemeralKeyPair()
        val serverPubBytes = crypto.publicKeyToBytes(serverKeys.public)

        writeLengthPrefixed(output, serverPubBytes)
        output.flush()

        sessionAesKey = crypto.deriveAesKey(serverKeys.private, clientPub)
        Timber.i("Server handshake complete, session key derived")
    }

    private suspend fun performClientHandshake(
        input: InputStream,
        output: OutputStream,
        deviceAddress: String,
        deviceName: String?
    ) {
        val clientKeys = crypto.generateEphemeralKeyPair()
        val clientPubBytes = crypto.publicKeyToBytes(clientKeys.public)

        writeLengthPrefixed(output, clientPubBytes)
        output.flush()

        val serverPubBytes = readLengthPrefixed(input)
        val serverPub = crypto.bytesToPublicKey(serverPubBytes)

        if (!verifyTOFU(serverPub, deviceAddress, deviceName)) {
            Timber.e("TOFU verification failed for $deviceAddress - disconnecting")
            _state.value = ConnectionState.Error("Security warning: Device fingerprint mismatch")
            closeClientConnection()
            return
        }

        sessionAesKey = crypto.deriveAesKey(clientKeys.private, serverPub)
        Timber.i("Client handshake complete, session key derived")
    }

    // ---------------- TOFU ----------------

    private suspend fun verifyTOFU(
        peerPublicKey: java.security.PublicKey,
        deviceAddress: String,
        deviceName: String?
    ): Boolean {
        val fingerprint = crypto.generateFingerprint(peerPublicKey)
        val existingDevice = trustedDeviceDao.getTrustedDevice(deviceAddress)

        return if (existingDevice == null) {
            Timber.i("New device $deviceAddress, storing fingerprint: ${fingerprint.take(16)}...")
            trustedDeviceDao.insertTrustedDevice(
                com.cligga.cliggachat.data.local.TrustedDeviceEntity(
                    deviceAddress = deviceAddress,
                    fingerprint = fingerprint,
                    deviceName = deviceName,
                    connectionType = "BLUETOOTH",
                    firstSeenTimestamp = System.currentTimeMillis(),
                    lastSeenTimestamp = System.currentTimeMillis()
                )
            )
            true
        } else {
            if (existingDevice.fingerprint == fingerprint) {
                Timber.i("Device $deviceAddress verified, fingerprint matches")
                trustedDeviceDao.updateLastSeen(deviceAddress, System.currentTimeMillis())
                true
            } else {
                Timber.e("SECURITY WARNING: Device $deviceAddress fingerprint mismatch!")
                Timber.e("Expected: ${existingDevice.fingerprint.take(16)}...")
                Timber.e("Received: ${fingerprint.take(16)}...")
                false
            }
        }
    }

    // ---------------- Read loop ----------------

    private fun startReadLoop(input: InputStream, peerAddress: String) {
        readJob?.cancel()
        readJob = scope.launch {
            try {
                while (isActive) {
                    val key = sessionAesKey ?: break

                    val nonce = readLengthPrefixed(input)
                    val cipher = readLengthPrefixed(input)

                    val plaintextBytes = crypto.decryptAesGcm(key, nonce, cipher)
                    val payload = String(plaintextBytes, Charsets.UTF_8)

                    val parts = payload.split("|", limit = 3)
                    when (parts[0]) {
                        "MSG" -> {
                            val messageId = parts[1]
                            val content = parts.getOrElse(2) { "" }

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

                            sendAck(messageId)
                        }
                        "ACK" -> {
                            val messageId = parts[1]
                            messageDao.updateMessageStatus(messageId, "DELIVERED")
                        }
                    }
                }
            } catch (e: java.io.IOException) {
                Timber.i("Bluetooth peer disconnected: ${e.message}")
                _state.value = ConnectionState.Idle
                runCatching { trustedDeviceDao.deleteTrustedDevice(peerAddress) }
                Timber.i("Cleared TOFU entry for $peerAddress (peer disconnected)")
                closeClientConnection()
            } catch (e: CancellationException) {
                Timber.d("Read loop cancelled")
                closeClientConnection()
            } catch (e: Exception) {
                Timber.e(e, "Read loop ended")
                if (_state.value is ConnectionState.Connected) {
                    _state.value = ConnectionState.Error("Connection lost: ${e.message}")
                }
                closeClientConnection()
            }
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
            if (r == -1) throw java.io.EOFException("Stream closed")
            read += r
        }
        return buf
    }
}