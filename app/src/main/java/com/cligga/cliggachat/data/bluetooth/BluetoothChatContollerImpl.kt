package com.cligga.cliggachat.data.bluetooth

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
 *  Client -> Server: [clientPubLen][clientPub]
 *  Server -> Client: [serverPubLen][serverPub]
 *
 * Messages:
 *  [nonceLen][nonce][cipherLen][cipher]
 */
class BluetoothChatContollerImpl @Inject constructor(
    private val context: Context,
    private val crypto: CryptoService,
    private val messageDao: MessageDao
) : BluetoothChatController {

    sealed class ConnectionState {
        data object Idle : ConnectionState()
        data object Listening : ConnectionState()
        data object Connecting : ConnectionState()
        data class Connected(val peerName: String?, val peerAddress: String) : ConnectionState()
        data class Error(val reason: String) : ConnectionState()
    }

    private val _state = MutableStateFlow<ConnectionState>(ConnectionState.Idle)
    val state: StateFlow<ConnectionState> = _state

    private val scope = CoroutineScope(Dispatchers.IO + SupervisorJob())

    private val bluetoothAdapter: BluetoothAdapter? by lazy {
        context.getSystemService(BluetoothManager::class.java)?.adapter
    }

    private var serverSocket: BluetoothServerSocket? = null
    private var socket: BluetoothSocket? = null

    // Session key for current connection
    @Volatile private var sessionAesKey: ByteArray? = null

    @SuppressLint("MissingPermission")
    fun startServer() {
        if (_state.value is ConnectionState.Connected) return
        stopAll()
        _state.value = ConnectionState.Listening

        scope.launch {
            try {
                val adapter = bluetoothAdapter ?: throw IllegalStateException("Bluetooth adapter unavailable")
                serverSocket = adapter.listenUsingInsecureRfcommWithServiceRecord(
                    BluetoothConstants.SERVICE_NAME,
                    BluetoothConstants.CHAT_UUID
                )

                //Timber.i("BT Server listening...")

                val accepted = serverSocket?.accept()
                    ?: run {
                        _state.value = ConnectionState.Error("Server accept returned null")
                        return@launch
                    }

                socket = accepted
                val device = accepted.remoteDevice
                _state.value = ConnectionState.Connected(device.name, device.address)

                performServerHandshake(accepted.inputStream, accepted.outputStream)
                startReadLoop(accepted.inputStream, device.address)

            } catch (e: Exception) {
                //Timber.e(e, "BT Server error")
                _state.value = ConnectionState.Error(e.message ?: "Server error")
                stopAll()
            }
        }
    }

    @SuppressLint("MissingPermission")
    fun connect(device: BluetoothDevice) {
        if (_state.value is ConnectionState.Connected) return
        stopAll()
        _state.value = ConnectionState.Connecting

        scope.launch {
            try {
                val adapter = bluetoothAdapter ?: throw IllegalStateException("Bluetooth adapter unavailable")
                adapter.cancelDiscovery()

                val clientSocket = device.createInsecureRfcommSocketToServiceRecord(
                    BluetoothConstants.CHAT_UUID
                )
                clientSocket.connect()

                socket = clientSocket
                _state.value = ConnectionState.Connected(device.name, device.address)

                performClientHandshake(clientSocket.inputStream, clientSocket.outputStream)
                startReadLoop(clientSocket.inputStream, device.address)

            } catch (e: Exception) {
                //Timber.e(e, "BT Client connect error")
                _state.value = ConnectionState.Error(e.message ?: "Connect error")
                stopAll()
            }
        }
    }

    fun sendMessage(text: String) {
        val s = socket ?: return
        val key = sessionAesKey ?: return
        if (text.isBlank()) return

        scope.launch {
            try {
                val encrypted = crypto.encryptAesGcm(key, text.toByteArray(Charsets.UTF_8))
                val out = s.outputStream

                writeLengthPrefixed(out, encrypted.nonce)
                writeLengthPrefixed(out, encrypted.ciphertext)
                out.flush()

                messageDao.insertMessage(
                    MessageEntity(
                        content = text,
                        peerAddress = s.remoteDevice?.address ?: "Unknown",
                        isFromMe = true,
                        timestamp = System.currentTimeMillis()
                    )
                )

            } catch (e: Exception) {
                //Timber.e(e, "Send failed")
                _state.value = ConnectionState.Error("Send failed: ${e.message}")
            }
        }
    }

    fun disconnect() {
        stopAll()
        _state.value = ConnectionState.Idle
    }

    private fun stopAll() {
        runCatching { serverSocket?.close() }
        runCatching { socket?.close() }
        serverSocket = null
        socket = null
        sessionAesKey = null
    }

    // ---------------- Handshake ----------------

    private suspend fun performServerHandshake(input: InputStream, output: OutputStream) {
        // Receive client pub
        val clientPubBytes = readLengthPrefixed(input)

        // Generate server keys
        val serverKeys = crypto.generateEphemeralKeyPair()
        val serverPubBytes = crypto.publicKeyToBytes(serverKeys.public)

        // Send server pub
        writeLengthPrefixed(output, serverPubBytes)
        output.flush()

        val clientPub = crypto.bytesToPublicKey(clientPubBytes)
        sessionAesKey = crypto.deriveAesKey(serverKeys.private, clientPub)

        //Timber.i("Server handshake complete.")
    }

    private suspend fun performClientHandshake(input: InputStream, output: OutputStream) {
        val clientKeys = crypto.generateEphemeralKeyPair()
        val clientPubBytes = crypto.publicKeyToBytes(clientKeys.public)

        // Send client pub
        writeLengthPrefixed(output, clientPubBytes)
        output.flush()

        // Receive server pub
        val serverPubBytes = readLengthPrefixed(input)
        val serverPub = crypto.bytesToPublicKey(serverPubBytes)

        sessionAesKey = crypto.deriveAesKey(clientKeys.private, serverPub)

        //Timber.i("Client handshake complete.")
    }

    // ---------------- Read loop ----------------

    private fun startReadLoop(input: InputStream, peerAddress: String) {
        scope.launch {
            try {
                while (isActive) {
                    val key = sessionAesKey ?: break

                    val nonce = readLengthPrefixed(input)
                    val cipher = readLengthPrefixed(input)

                    val plaintextBytes = crypto.decryptAesGcm(key, nonce, cipher)
                    val text = String(plaintextBytes, Charsets.UTF_8)

                    messageDao.insertMessage(
                        MessageEntity(
                            content = text,
                            peerAddress = peerAddress,
                            isFromMe = false,
                            timestamp = System.currentTimeMillis()
                        )
                    )
                }
            } catch (e: Exception) {
                //Timber.e(e, "Read loop ended")
                if (_state.value is ConnectionState.Connected) {
                    _state.value = ConnectionState.Error("Connection lost: ${e.message}")
                }
                stopAll()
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