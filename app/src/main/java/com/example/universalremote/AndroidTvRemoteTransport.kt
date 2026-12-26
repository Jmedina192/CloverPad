package com.example.universalremote

import android.content.Context
import android.os.Build
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.ByteArrayOutputStream
import java.io.EOFException
import java.io.InputStream
import java.io.OutputStream
import java.net.InetSocketAddress
import java.security.KeyPairGenerator
import java.security.KeyStore
import java.security.MessageDigest
import java.security.SecureRandom
import java.security.cert.CertificateException
import java.security.cert.X509Certificate
import java.security.interfaces.RSAPublicKey
import java.util.Calendar
import javax.net.ssl.KeyManagerFactory
import javax.net.ssl.SSLContext
import javax.net.ssl.SSLSocket
import javax.net.ssl.TrustManager
import javax.net.ssl.X509TrustManager
import javax.security.auth.x500.X500Principal

class AndroidTvRemoteTransport(
    context: Context,
    initialHost: String = ""
) : RemoteTransport {

    override val name: String = "Wi-Fi (Android TV)"
    override val isAvailable: Boolean = true

    private val prefs = context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
    private val connectMutex = Mutex()
    private val sendMutex = Mutex()
    private val pairingMutex = Mutex()
    private val ioScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    var host: String = initialHost.ifBlank { prefs.getString(KEY_SAVED_ATV_HOST, "") ?: "" }
        set(value) {
            val cleaned = value.trim()
            if (field != cleaned) {
                field = cleaned
                prefs.edit().putString(KEY_SAVED_ATV_HOST, cleaned).apply()
                closeRemoteConnection()
            }
        }

    var tvName: String = prefs.getString(KEY_SAVED_ATV_NAME, "") ?: ""
        private set

    @Volatile
    private var remoteSocket: SSLSocket? = null

    @Volatile
    private var remoteOut: OutputStream? = null

    @Volatile
    private var connectedHost: String? = null

    @Volatile
    private var isConfigured: Boolean = false

    private var readerJob: Job? = null

    // Active pairing session state (port 6467)
    private var pairingSocket: SSLSocket? = null
    private var pairingHost: String? = null

    fun setTvTarget(ip: String, name: String? = null): Result<Unit> {
        val cleaned = ip.trim()
        if (!WifiRemoteTransport.isPrivateLanIp(cleaned)) {
            return Result.failure(IllegalArgumentException("Please enter a valid local Wi-Fi IP (e.g. 192.168.x.x)"))
        }
        host = cleaned
        val resolvedName = name?.trim().orEmpty().ifBlank { "Android TV" }
        tvName = resolvedName
        prefs.edit().putString(KEY_SAVED_ATV_NAME, resolvedName).apply()
        return Result.success(Unit)
    }

    fun isPaired(targetIp: String = host): Boolean {
        val cleaned = targetIp.trim()
        return cleaned.isNotEmpty() && prefs.getBoolean("atv_paired_$cleaned", false)
    }

    /**
     * Step 1 of Android TV Remote v2 pairing (port 6467):
     * Sends PairingRequest -> PairingOption -> PairingConfiguration so the 6-char hex PIN appears on the TV.
     */
    suspend fun startPairing(targetIp: String = host): Result<Unit> = withContext(Dispatchers.IO) {
        pairingMutex.withLock {
            try {
                val ip = targetIp.trim()
                if (!WifiRemoteTransport.isPrivateLanIp(ip)) {
                    throw SecurityException("Blocked non-local IP address: $ip")
                }
                closePairingConnection()
                closeRemoteConnection()

                val sslSocket = openPinnedTlsSocket(ip, PAIRING_PORT, allowNewPin = true)
                pairingSocket = sslSocket
                pairingHost = ip

                val input = sslSocket.inputStream
                val output = sslSocket.outputStream

                // 1. PairingRequest
                val pairingRequest = protoMessage {
                    writeString(1, "com.fourleaftime.cloverpad") // service_name
                    writeString(2, "CloverPad")                  // client_name
                }
                writeDelimited(output, wrapPairingMessage(10, pairingRequest))
                val reqAck = readDelimited(input)
                ensurePairingStatusOk(reqAck, "Pairing request rejected by TV")

                // 2. PairingOption (HEXADECIMAL = 3, length = 6, role = INPUT = 1)
                val encoding = protoMessage {
                    writeVarint(1, 3) // ENCODING_TYPE_HEXADECIMAL
                    writeVarint(2, 6) // symbol_length = 6
                }
                val pairingOption = protoMessage {
                    writeBytes(1, encoding) // input_encodings
                    writeVarint(3, 1)       // ROLE_TYPE_INPUT
                }
                writeDelimited(output, wrapPairingMessage(20, pairingOption))
                val optAck = readDelimited(input)
                ensurePairingStatusOk(optAck, "Pairing options rejected by TV")

                // 3. PairingConfiguration -> triggers the 6-character PIN on TV screen
                val pairingConfig = protoMessage {
                    writeBytes(1, encoding) // encoding
                    writeVarint(2, 1)       // client_role = ROLE_TYPE_INPUT
                }
                writeDelimited(output, wrapPairingMessage(30, pairingConfig))
                val configAck = readDelimited(input)
                ensurePairingStatusOk(configAck, "Pairing configuration rejected by TV")

                Result.success(Unit)
            } catch (e: Exception) {
                closePairingConnection()
                Result.failure(e)
            }
        }
    }

    /**
     * Step 2 of Android TV Remote v2 pairing:
     * Validates the 6-hex-character PIN displayed on the TV and completes the cryptographic handshake.
     */
    suspend fun submitPairingPin(pin: String): Result<Unit> = withContext(Dispatchers.IO) {
        pairingMutex.withLock {
            try {
                val socket = pairingSocket
                    ?: return@withContext Result.failure(IllegalStateException("Pairing session expired. Please start pairing again."))
                val ip = pairingHost
                    ?: return@withContext Result.failure(IllegalStateException("Missing pairing host"))

                val cleanedPin = pin.trim().uppercase()
                if (cleanedPin.length != 6 || cleanedPin.any { it !in '0'..'9' && it !in 'A'..'F' }) {
                    return@withContext Result.failure(IllegalArgumentException("Enter the exact 6-character code shown on your TV"))
                }

                val codeBytes = ByteArray(3) { idx ->
                    cleanedPin.substring(idx * 2, idx * 2 + 2).toInt(16).toByte()
                }

                val clientCert = getOrCreateClientCertificate()
                val clientPub = clientCert.publicKey as RSAPublicKey
                val serverCert = socket.session.peerCertificates.firstOrNull() as? X509Certificate
                    ?: throw IllegalStateException("Missing TV certificate")
                val serverPub = serverCert.publicKey as RSAPublicKey

                val digest = MessageDigest.getInstance("SHA-256").apply {
                    update(stripLeadingZeros(clientPub.modulus.toByteArray()))
                    update(stripLeadingZeros(clientPub.publicExponent.toByteArray()))
                    update(stripLeadingZeros(serverPub.modulus.toByteArray()))
                    update(stripLeadingZeros(serverPub.publicExponent.toByteArray()))
                    update(codeBytes, 1, 2)
                }.digest()

                if (digest[0] != codeBytes[0]) {
                    return@withContext Result.failure(
                        IllegalArgumentException("Incorrect code. Double-check the 6 characters on your TV.")
                    )
                }

                val secretPayload = protoMessage {
                    writeBytes(1, digest)
                }
                writeDelimited(socket.outputStream, wrapPairingMessage(40, secretPayload))
                val secretAck = readDelimited(socket.inputStream)
                ensurePairingStatusOk(secretAck, "TV rejected the pairing code")

                prefs.edit().putBoolean("atv_paired_$ip", true).apply()
                closePairingConnection()
                Result.success(Unit)
            } catch (e: Exception) {
                closePairingConnection()
                Result.failure(e)
            }
        }
    }

    fun cancelPairing() {
        closePairingConnection()
    }

    suspend fun resetPairing(): Result<Unit> = withContext(Dispatchers.IO) {
        if (host.isBlank()) {
            return@withContext Result.failure(IllegalStateException("No Android TV selected."))
        }
        prefs.edit()
            .remove("atv_paired_$host")
            .remove("atv_cert_pin_$host")
            .apply()
        closePairingConnection()
        closeRemoteConnection()
        Result.success(Unit)
    }

    override suspend fun sendCommand(command: RemoteCommand): Result<Unit> = withContext(Dispatchers.IO) {
        val keyCode = when (command) {
            RemoteCommand.POWER -> 26         // KEYCODE_POWER
            RemoteCommand.UP -> 19            // KEYCODE_DPAD_UP
            RemoteCommand.DOWN -> 20          // KEYCODE_DPAD_DOWN
            RemoteCommand.LEFT -> 21          // KEYCODE_DPAD_LEFT
            RemoteCommand.RIGHT -> 22         // KEYCODE_DPAD_RIGHT
            RemoteCommand.OK -> 23            // KEYCODE_DPAD_CENTER
            RemoteCommand.BACK -> 4           // KEYCODE_BACK
            RemoteCommand.HOME -> 3           // KEYCODE_HOME
            RemoteCommand.MENU -> 82          // KEYCODE_MENU
            RemoteCommand.INPUT -> 178        // KEYCODE_TV_INPUT
            RemoteCommand.VOLUME_UP -> 24     // KEYCODE_VOLUME_UP
            RemoteCommand.VOLUME_DOWN -> 25   // KEYCODE_VOLUME_DOWN
            RemoteCommand.MUTE -> 164         // KEYCODE_VOLUME_MUTE
            RemoteCommand.CHANNEL_UP -> 166   // KEYCODE_CHANNEL_UP
            RemoteCommand.CHANNEL_DOWN -> 167 // KEYCODE_CHANNEL_DOWN
            RemoteCommand.PLAY_PAUSE -> 85    // KEYCODE_MEDIA_PLAY_PAUSE
            RemoteCommand.PLAY -> 126         // KEYCODE_MEDIA_PLAY
            RemoteCommand.PAUSE -> 127        // KEYCODE_MEDIA_PAUSE
            RemoteCommand.REWIND -> 89        // KEYCODE_MEDIA_REWIND
            RemoteCommand.FAST_FORWARD -> 90  // KEYCODE_MEDIA_FAST_FORWARD
        }
        try {
            ensureRemoteConnected()
            sendKeyCode(keyCode)
            Result.success(Unit)
        } catch (_: Exception) {
            // Reconnect once automatically if the socket closed while the Android TV was sleeping
            closeRemoteConnection()
            try {
                ensureRemoteConnected()
                sendKeyCode(keyCode)
                Result.success(Unit)
            } catch (retryErr: Exception) {
                closeRemoteConnection()
                Result.failure(retryErr)
            }
        }
    }

    suspend fun launchAppLink(url: String): Result<Unit> = withContext(Dispatchers.IO) {
        try {
            ensureRemoteConnected()
            val appLink = protoMessage {
                writeString(1, url)
            }
            val msg = protoMessage {
                writeBytes(90, appLink) // remote_app_link_launch_request
            }
            sendRawRemoteMessage(msg)
            Result.success(Unit)
        } catch (e: Exception) {
            closeRemoteConnection()
            Result.failure(e)
        }
    }

    suspend fun sendText(text: String): Result<Unit> = withContext(Dispatchers.IO) {
        try {
            ensureRemoteConnected()
            for (ch in text) {
                val keyCode = charToAndroidKeyCode(ch) ?: continue
                sendKeyCode(keyCode)
            }
            Result.success(Unit)
        } catch (e: Exception) {
            closeRemoteConnection()
            Result.failure(e)
        }
    }

    suspend fun sendBackspace(count: Int = 1): Result<Unit> = withContext(Dispatchers.IO) {
        try {
            ensureRemoteConnected()
            repeat(count.coerceAtLeast(1)) {
                sendKeyCode(67) // KEYCODE_DEL
            }
            Result.success(Unit)
        } catch (e: Exception) {
            closeRemoteConnection()
            Result.failure(e)
        }
    }

    suspend fun sendEnterKey(): Result<Unit> = withContext(Dispatchers.IO) {
        try {
            ensureRemoteConnected()
            sendKeyCode(66) // KEYCODE_ENTER
            Result.success(Unit)
        } catch (e: Exception) {
            closeRemoteConnection()
            Result.failure(e)
        }
    }

    private suspend fun ensureRemoteConnected() = connectMutex.withLock {
        val targetHost = host.trim()
        if (targetHost.isEmpty()) {
            throw IllegalStateException("No Android TV connected. Tap the top bar to scan.")
        }
        if (!WifiRemoteTransport.isPrivateLanIp(targetHost)) {
            throw SecurityException("Blocked non-local IP address: $targetHost")
        }
        if (!isPaired(targetHost)) {
            throw IllegalStateException("Android TV needs pairing first. Tap the top bar to pair.")
        }
        if (remoteSocket != null && remoteSocket?.isClosed == false && connectedHost == targetHost && isConfigured) {
            return@withLock
        }

        closeRemoteConnection()

        val socket = openPinnedTlsSocket(targetHost, REMOTE_PORT, allowNewPin = false)
        val input = socket.inputStream
        val output = socket.outputStream

        // Complete initial RemoteConfigure & RemoteSetActive handshake
        var configured = false
        var activeSet = false
        val deadline = System.currentTimeMillis() + 5_000
        while ((!configured || !activeSet) && System.currentTimeMillis() < deadline) {
            val frame = readDelimited(input)
            val fields = parseTopLevelFields(frame)
            if (fields.containsKey(1)) { // remote_configure
                val deviceInfo = protoMessage {
                    writeString(1, Build.MODEL ?: "Android")
                    writeString(2, Build.MANUFACTURER ?: "Android")
                    writeVarint(3, 1)
                    writeString(4, "1")
                    writeString(5, "com.fourleaftime.cloverpad")
                    writeString(6, "1.0")
                }
                val configure = protoMessage {
                    writeVarint(1, 622)
                    writeBytes(2, deviceInfo)
                }
                writeDelimited(output, protoMessage { writeBytes(1, configure) })
                configured = true
            }
            if (fields.containsKey(2)) { // remote_set_active
                val setActive = protoMessage { writeVarint(1, 622) }
                writeDelimited(output, protoMessage { writeBytes(2, setActive) })
                activeSet = true
            }
            if (fields.containsKey(8)) { // remote_ping_request
                handlePingRequest(fields[8]!!, output)
            }
        }

        socket.soTimeout = 0 // Keep-alive reader waits indefinitely for pings
        remoteSocket = socket
        remoteOut = output
        connectedHost = targetHost
        isConfigured = true

        readerJob = ioScope.launch {
            try {
                while (isActive && !socket.isClosed) {
                    val frame = readDelimited(input)
                    val fields = parseTopLevelFields(frame)
                    val pingBytes = fields[8]
                    if (pingBytes != null) {
                        sendMutex.withLock {
                            handlePingRequest(pingBytes, output)
                        }
                    }
                }
            } catch (_: Exception) {
                closeRemoteConnection()
            }
        }
    }

    private fun handlePingRequest(pingPayload: ByteArray, output: OutputStream) {
        val pingFields = parseTopLevelVarints(pingPayload)
        val val1 = pingFields[1] ?: 0L
        val response = protoMessage { writeVarint(1, val1) }
        writeDelimited(output, protoMessage { writeBytes(9, response) }) // remote_ping_response
    }

    private suspend fun sendKeyCode(keyCode: Int) {
        val keyInject = protoMessage {
            writeVarint(1, keyCode.toLong())
            writeVarint(2, 3) // SHORT press
        }
        val msg = protoMessage {
            writeBytes(10, keyInject) // remote_key_inject
        }
        sendRawRemoteMessage(msg)
    }

    private suspend fun sendRawRemoteMessage(msg: ByteArray) = sendMutex.withLock {
        val out = remoteOut ?: throw IllegalStateException("Not connected to Android TV")
        writeDelimited(out, msg)
    }

    private fun openPinnedTlsSocket(ip: String, port: Int, allowNewPin: Boolean): SSLSocket {
        ensureClientKeyPairExists()
        val keyStore = KeyStore.getInstance(ANDROID_KEYSTORE).apply { load(null) }
        val kmf = KeyManagerFactory.getInstance(KeyManagerFactory.getDefaultAlgorithm()).apply {
            init(keyStore, null)
        }

        val tofuTrustManager = object : X509TrustManager {
            override fun checkClientTrusted(chain: Array<out X509Certificate>?, authType: String?) {
                throw CertificateException("Client certificates are not supported")
            }

            override fun checkServerTrusted(chain: Array<out X509Certificate>?, authType: String?) {
                if (chain.isNullOrEmpty()) {
                    throw CertificateException("Empty server certificate chain")
                }
                if (!WifiRemoteTransport.isPrivateLanIp(ip)) {
                    throw CertificateException("Refusing TLS connection outside private LAN: $ip")
                }
                val fingerprint = sha256Hex(chain[0].encoded)
                val pinKey = "atv_cert_pin_$ip"
                val savedPin = prefs.getString(pinKey, null)

                if (savedPin == null) {
                    if (!allowNewPin) {
                        throw CertificateException("Android TV is not paired yet. Please pair first.")
                    }
                    prefs.edit().putString(pinKey, fingerprint).apply()
                } else {
                    val matches = MessageDigest.isEqual(
                        savedPin.toByteArray(Charsets.UTF_8),
                        fingerprint.toByteArray(Charsets.UTF_8)
                    )
                    if (!matches) {
                        if (allowNewPin) {
                            prefs.edit().putString(pinKey, fingerprint).apply()
                        } else {
                            throw CertificateException(
                                "Android TV certificate changed for $ip. Use Settings → Re-pair TV."
                            )
                        }
                    }
                }
            }

            override fun getAcceptedIssuers(): Array<X509Certificate> = emptyArray()
        }

        val sslContext = SSLContext.getInstance("TLS").apply {
            init(kmf.keyManagers, arrayOf<TrustManager>(tofuTrustManager), SecureRandom())
        }

        val socket = sslContext.socketFactory.createSocket() as SSLSocket
        socket.connect(InetSocketAddress(ip, port), 5_000)
        socket.soTimeout = 10_000
        socket.startHandshake()
        return socket
    }

    private fun ensureClientKeyPairExists() {
        val keyStore = KeyStore.getInstance(ANDROID_KEYSTORE).apply { load(null) }
        if (keyStore.containsAlias(CLIENT_CERT_ALIAS)) return

        val start = Calendar.getInstance()
        val end = Calendar.getInstance().apply { add(Calendar.YEAR, 20) }
        val spec = KeyGenParameterSpec.Builder(
            CLIENT_CERT_ALIAS,
            KeyProperties.PURPOSE_SIGN or KeyProperties.PURPOSE_VERIFY or KeyProperties.PURPOSE_DECRYPT
        )
            .setKeySize(2048)
            .setCertificateSubject(X500Principal("CN=CloverPad, O=FourLeafTime"))
            .setCertificateNotBefore(start.time)
            .setCertificateNotAfter(end.time)
            .setDigests(
                KeyProperties.DIGEST_NONE,
                KeyProperties.DIGEST_SHA256,
                KeyProperties.DIGEST_SHA384,
                KeyProperties.DIGEST_SHA512
            )
            .setSignaturePaddings(
                KeyProperties.SIGNATURE_PADDING_RSA_PKCS1,
                KeyProperties.SIGNATURE_PADDING_RSA_PSS
            )
            .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_RSA_PKCS1)
            .build()

        val kpg = KeyPairGenerator.getInstance(KeyProperties.KEY_ALGORITHM_RSA, ANDROID_KEYSTORE)
        kpg.initialize(spec)
        kpg.generateKeyPair()
    }

    private fun getOrCreateClientCertificate(): X509Certificate {
        ensureClientKeyPairExists()
        val keyStore = KeyStore.getInstance(ANDROID_KEYSTORE).apply { load(null) }
        return keyStore.getCertificate(CLIENT_CERT_ALIAS) as X509Certificate
    }

    private fun closePairingConnection() {
        try {
            pairingSocket?.close()
        } catch (_: Exception) {
        }
        pairingSocket = null
        pairingHost = null
    }

    private fun closeRemoteConnection() {
        isConfigured = false
        readerJob?.cancel()
        readerJob = null
        try {
            remoteSocket?.close()
        } catch (_: Exception) {
        }
        remoteSocket = null
        remoteOut = null
    }

    private fun wrapPairingMessage(fieldNumber: Int, innerPayload: ByteArray): ByteArray = protoMessage {
        writeVarint(1, 2)   // protocol_version = 2
        writeVarint(2, 200) // STATUS_OK = 200
        writeBytes(fieldNumber, innerPayload)
    }

    private fun ensurePairingStatusOk(messageBytes: ByteArray, errorMessage: String) {
        val varints = parseTopLevelVarints(messageBytes)
        val status = varints[2] ?: 0L
        if (status != 200L) {
            throw IllegalStateException("$errorMessage (status $status)")
        }
    }

    private fun stripLeadingZeros(bytes: ByteArray): ByteArray {
        var i = 0
        while (i < bytes.size - 1 && bytes[i] == 0.toByte()) {
            i++
        }
        return if (i == 0) bytes else bytes.copyOfRange(i, bytes.size)
    }

    private fun sha256Hex(bytes: ByteArray): String {
        val digest = MessageDigest.getInstance("SHA-256").digest(bytes)
        return digest.joinToString("") { "%02x".format(it) }
    }

    private fun charToAndroidKeyCode(ch: Char): Int? = when (ch.lowercaseChar()) {
        in 'a'..'z' -> 29 + (ch.lowercaseChar() - 'a')
        in '0'..'9' -> 7 + (ch - '0')
        ' ' -> 62
        '.' -> 56
        ',' -> 55
        '-' -> 69
        '@' -> 77
        '/' -> 76
        else -> null
    }

    // --- Minimal Protobuf Wire Codec (Length-Delimited Varint Framing) ---

    private class ProtoWriter {
        private val out = ByteArrayOutputStream()

        fun writeVarint(fieldNumber: Int, value: Long) {
            writeRawVarint((fieldNumber.toLong() shl 3) or 0L)
            writeRawVarint(value)
        }

        fun writeBytes(fieldNumber: Int, bytes: ByteArray) {
            writeRawVarint((fieldNumber.toLong() shl 3) or 2L)
            writeRawVarint(bytes.size.toLong())
            out.write(bytes)
        }

        fun writeString(fieldNumber: Int, value: String) {
            writeBytes(fieldNumber, value.toByteArray(Charsets.UTF_8))
        }

        fun toByteArray(): ByteArray = out.toByteArray()

        private fun writeRawVarint(v: Long) {
            var value = v
            while (true) {
                if ((value and 0x7FL.inv()) == 0L) {
                    out.write(value.toInt())
                    return
                }
                out.write(((value.toInt() and 0x7F) or 0x80))
                value = value ushr 7
            }
        }
    }

    private fun protoMessage(block: ProtoWriter.() -> Unit): ByteArray =
        ProtoWriter().apply(block).toByteArray()

    private fun writeDelimited(output: OutputStream, payload: ByteArray) {
        val header = ByteArrayOutputStream()
        var len = payload.size
        while (true) {
            if ((len and 0x7F.inv()) == 0) {
                header.write(len)
                break
            }
            header.write((len and 0x7F) or 0x80)
            len = len ushr 7
        }
        output.write(header.toByteArray())
        output.write(payload)
        output.flush()
    }

    private fun readDelimited(input: InputStream): ByteArray {
        val length = readRawVarint(input).toInt()
        if (length < 0 || length > 1024 * 1024) {
            throw IllegalStateException("Invalid message length: $length")
        }
        val buf = ByteArray(length)
        var offset = 0
        while (offset < length) {
            val read = input.read(buf, offset, length - offset)
            if (read < 0) throw EOFException("TV closed connection")
            offset += read
        }
        return buf
    }

    private fun readRawVarint(input: InputStream): Long {
        var result = 0L
        var shift = 0
        while (shift < 64) {
            val b = input.read()
            if (b < 0) throw EOFException("TV closed connection")
            result = result or ((b and 0x7F).toLong() shl shift)
            if ((b and 0x80) == 0) return result
            shift += 7
        }
        throw IllegalStateException("Malformed varint")
    }

    private fun parseTopLevelFields(data: ByteArray): Map<Int, ByteArray> {
        val result = HashMap<Int, ByteArray>()
        var pos = 0
        while (pos < data.size) {
            val (tag, nextPos) = readVarintFromArray(data, pos)
            pos = nextPos
            val fieldNumber = (tag ushr 3).toInt()
            val wireType = (tag and 7L).toInt()
            when (wireType) {
                0 -> {
                    val (_, p) = readVarintFromArray(data, pos)
                    pos = p
                }
                1 -> pos += 8
                2 -> {
                    val (len, p) = readVarintFromArray(data, pos)
                    val end = (p + len.toInt()).coerceAtMost(data.size)
                    result[fieldNumber] = data.copyOfRange(p, end)
                    pos = end
                }
                5 -> pos += 4
                else -> break
            }
        }
        return result
    }

    private fun parseTopLevelVarints(data: ByteArray): Map<Int, Long> {
        val result = HashMap<Int, Long>()
        var pos = 0
        while (pos < data.size) {
            val (tag, nextPos) = readVarintFromArray(data, pos)
            pos = nextPos
            val fieldNumber = (tag ushr 3).toInt()
            val wireType = (tag and 7L).toInt()
            when (wireType) {
                0 -> {
                    val (v, p) = readVarintFromArray(data, pos)
                    result[fieldNumber] = v
                    pos = p
                }
                1 -> pos += 8
                2 -> {
                    val (len, p) = readVarintFromArray(data, pos)
                    pos = (p + len.toInt()).coerceAtMost(data.size)
                }
                5 -> pos += 4
                else -> break
            }
        }
        return result
    }

    private fun readVarintFromArray(data: ByteArray, start: Int): Pair<Long, Int> {
        var result = 0L
        var shift = 0
        var pos = start
        while (pos < data.size && shift < 64) {
            val b = data[pos++].toInt() and 0xFF
            result = result or ((b and 0x7F).toLong() shl shift)
            if ((b and 0x80) == 0) return result to pos
            shift += 7
        }
        return result to pos
    }

    companion object {
        private const val PREFS_NAME = "lg_webos_prefs"
        private const val KEY_SAVED_ATV_HOST = "saved_atv_host"
        private const val KEY_SAVED_ATV_NAME = "saved_atv_name"
        private const val ANDROID_KEYSTORE = "AndroidKeyStore"
        private const val CLIENT_CERT_ALIAS = "cloverpad_atv_client_cert"
        private const val PAIRING_PORT = 6467
        private const val REMOTE_PORT = 6466

        val DEFAULT_ANDROID_TV_APPS: List<TvApp> = listOf(
            TvApp("https://www.netflix.com/title", "Netflix"),
            TvApp("https://www.youtube.com", "YouTube"),
            TvApp("https://app.primevideo.com", "Prime Video"),
            TvApp("https://www.disneyplus.com", "Disney+"),
            TvApp("https://play.max.com", "Max"),
            TvApp("https://www.hulu.com", "Hulu"),
            TvApp("https://open.spotify.com", "Spotify"),
            TvApp("plex://", "Plex"),
            TvApp("https://www.twitch.tv", "Twitch"),
            TvApp("https://play.google.com/store", "Google Play Store")
        )
    }
}
