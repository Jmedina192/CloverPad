package com.example.universalremote

import android.content.Context
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import okhttp3.WebSocket
import okhttp3.WebSocketListener
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.Socket
import java.net.URI
import java.security.MessageDigest
import java.security.SecureRandom
import java.security.cert.CertificateException
import java.security.cert.X509Certificate
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger
import javax.net.ssl.SSLContext
import javax.net.ssl.TrustManager
import javax.net.ssl.X509TrustManager

data class TvApp(
    val id: String,
    val title: String,
    val iconColor: String? = null
)

data class TvInput(
    val id: String,
    val label: String,
    val appId: String,
    val connected: Boolean = false
)

enum class WebOsPairingPromptMode {
    ALREADY_PAIRED,
    PIN_REQUIRED,
    TV_PROMPT_REQUIRED
}

class WifiRemoteTransport(
    context: Context,
    initialHost: String = "",
    private val port: Int = 3001
) : RemoteTransport {

    override val name: String = "Wi-Fi (LG webOS)"
    override val isAvailable: Boolean = true

    private val appContext = context.applicationContext
    private val prefs = appContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
    private val client = buildPinnedLanOkHttpClient()
    private val msgId = AtomicInteger(1)
    private val connectMutex = Mutex()
    private val pointerMutex = Mutex()
    private val pendingRequests = ConcurrentHashMap<String, CompletableDeferred<JSONObject>>()
    private val bgScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    var host: String = initialHost.ifBlank { prefs.getString(KEY_SAVED_HOST, "") ?: "" }
        set(value) {
            val cleaned = value.trim()
            if (field != cleaned) {
                field = cleaned
                prefs.edit().putString(KEY_SAVED_HOST, cleaned).apply()
                closeConnections()
            }
        }

    var tvName: String = prefs.getString(KEY_SAVED_TV_NAME, "") ?: ""
        private set

    @Volatile
    private var webSocket: WebSocket? = null

    @Volatile
    private var pointerSocket: WebSocket? = null

    @Volatile
    private var connectedHost: String? = null

    @Volatile
    private var isRegistered: Boolean = false

    private var registerDeferred: CompletableDeferred<Boolean>? = null
    private var pairingStageDeferred: CompletableDeferred<WebOsPairingPromptMode>? = null

    fun setTvTarget(ip: String, name: String? = null, mac: String? = null): Result<Unit> {
        val cleaned = ip.trim()
        if (!isPrivateLanIp(cleaned)) {
            return Result.failure(IllegalArgumentException("Please enter a valid local Wi-Fi IP (e.g. 192.168.x.x)"))
        }
        host = cleaned
        val resolvedName = name?.trim().orEmpty().ifBlank { "LG webOS TV" }
        tvName = resolvedName
        prefs.edit().putString(KEY_SAVED_TV_NAME, resolvedName).apply()
        normalizeMac(mac)?.let { validMac ->
            saveMacAddresses(cleaned, listOf(validMac) + getSavedMacs(cleaned))
        }
        return Result.success(Unit)
    }

    fun isPaired(targetIp: String = host): Boolean {
        val cleaned = targetIp.trim()
        return cleaned.isNotEmpty() && !prefs.getString("client_key_$cleaned", null).isNullOrBlank()
    }

    fun getSavedMacs(targetIp: String = host): List<String> {
        val cleaned = targetIp.trim()
        if (cleaned.isEmpty()) return emptyList()
        val raw = prefs.getString("tv_macs_$cleaned", "").orEmpty()
        return raw.split(',')
            .mapNotNull { normalizeMac(it) }
            .distinct()
    }

    fun setManualMac(mac: String, targetIp: String = host): Result<Unit> {
        val cleanedIp = targetIp.trim()
        if (cleanedIp.isEmpty()) {
            return Result.failure(IllegalStateException("Connect to a TV first"))
        }
        val normalized = normalizeMac(mac)
            ?: return Result.failure(IllegalArgumentException("Enter a valid MAC address (e.g. AA:BB:CC:DD:EE:FF)"))
        saveMacAddresses(cleanedIp, listOf(normalized) + getSavedMacs(cleanedIp))
        return Result.success(Unit)
    }

    /**
     * Starts remote-free LG webOS PIN pairing (displays an 8-digit PIN on the TV so the user
     * can type it into their phone without needing a physical LG remote to click "Yes").
     * Automatically falls back to TV_PROMPT_REQUIRED on older LG models that don't support PIN mode.
     */
    suspend fun startPinPairing(targetIp: String = host): Result<WebOsPairingPromptMode> = withContext(Dispatchers.IO) {
        try {
            val mode = openWebOsRegistration(targetIp.trim(), pairingType = "PIN")
            if (mode == WebOsPairingPromptMode.ALREADY_PAIRED) {
                bgScope.launch { fetchAndCacheMacAddresses(targetIp.trim()) }
            }
            Result.success(mode)
        } catch (_: Exception) {
            try {
                val fallbackMode = openWebOsRegistration(targetIp.trim(), pairingType = "PROMPT")
                if (fallbackMode == WebOsPairingPromptMode.ALREADY_PAIRED) {
                    bgScope.launch { fetchAndCacheMacAddresses(targetIp.trim()) }
                }
                Result.success(fallbackMode)
            } catch (fallbackErr: Exception) {
                closeConnections()
                Result.failure(fallbackErr)
            }
        }
    }

    /**
     * Submits the 8-digit PIN displayed on the LG TV screen via ssap://pairing/setPin.
     */
    suspend fun submitWebOsPin(pin: String): Result<Unit> = withContext(Dispatchers.IO) {
        try {
            val cleaned = pin.trim().filter { it.isDigit() }
            if (cleaned.length < 4) {
                return@withContext Result.failure(IllegalArgumentException("Enter the PIN shown on your LG TV"))
            }
            if (webSocket == null) {
                return@withContext Result.failure(IllegalStateException("Pairing session expired. Please try pairing again."))
            }
            sendSsapRequest("ssap://pairing/setPin", JSONObject().put("pin", cleaned))
            withTimeout(10_000) {
                registerDeferred?.await()
            }
            if (!isRegistered) {
                throw IllegalStateException("TV did not complete registration. Check the PIN and try again.")
            }
            bgScope.launch { fetchAndCacheMacAddresses(host) }
            Result.success(Unit)
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    /**
     * Initiates standard on-TV "Yes / No" prompt pairing and waits for approval.
     */
    suspend fun startPromptPairing(targetIp: String = host): Result<Unit> = withContext(Dispatchers.IO) {
        try {
            val mode = openWebOsRegistration(targetIp.trim(), pairingType = "PROMPT")
            if (mode != WebOsPairingPromptMode.ALREADY_PAIRED) {
                withTimeout(30_000) {
                    registerDeferred?.await()
                }
            }
            bgScope.launch { fetchAndCacheMacAddresses(targetIp.trim()) }
            Result.success(Unit)
        } catch (e: Exception) {
            closeConnections()
            Result.failure(e)
        }
    }

    fun cancelPairing() {
        if (!isRegistered) {
            closeConnections()
        }
    }

    /**
     * Sends Wake-on-LAN (WoL) 102-byte Magic Packets over UDP ports 9 & 7
     * to turn a sleeping LG webOS TV back on.
     */
    suspend fun wakeTv(targetIp: String = host): Result<Unit> = withContext(Dispatchers.IO) {
        val ip = targetIp.trim()
        if (ip.isEmpty()) {
            return@withContext Result.failure(IllegalStateException("No TV selected. Tap the top bar to scan."))
        }
        if (!isPrivateLanIp(ip)) {
            return@withContext Result.failure(SecurityException("Blocked non-local IP address: $ip"))
        }
        val macs = getSavedMacs(ip)
        if (macs.isEmpty()) {
            return@withContext Result.failure(
                IllegalStateException("TV is off and no MAC address is saved yet. Turn TV on once while connected, or add its MAC in Settings.")
            )
        }

        try {
            val cm = appContext.getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager
            val wifiNetwork = cm.activeNetwork?.takeIf { network ->
                cm.getNetworkCapabilities(network)?.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) == true
            }
            val subnetBroadcast = "${ip.substringBeforeLast('.')}.255"
            val destinations = listOfNotNull(
                runCatching { InetAddress.getByName(subnetBroadcast) }.getOrNull(),
                runCatching { InetAddress.getByName("255.255.255.255") }.getOrNull(),
                runCatching { InetAddress.getByName(ip) }.getOrNull()
            )
            val ports = listOf(9, 7)

            DatagramSocket().use { socket ->
                socket.broadcast = true
                wifiNetwork?.bindSocket(socket)

                repeat(3) { attempt ->
                    for (mac in macs) {
                        val packetBytes = buildWolMagicPacket(mac) ?: continue
                        for (dest in destinations) {
                            for (wolPort in ports) {
                                runCatching {
                                    socket.send(DatagramPacket(packetBytes, packetBytes.size, dest, wolPort))
                                }
                            }
                        }
                    }
                    if (attempt < 2) delay(150)
                }
            }
            Result.success(Unit)
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    override suspend fun sendCommand(command: RemoteCommand): Result<Unit> = withContext(Dispatchers.IO) {
        if (command == RemoteCommand.POWER) {
            return@withContext handlePowerToggle()
        }
        executeWithReconnectRetry {
            ensureConnected()
            when (command) {
                RemoteCommand.POWER -> Unit
                RemoteCommand.VOLUME_UP -> sendSsapOrThrow("ssap://audio/volumeUp")
                RemoteCommand.VOLUME_DOWN -> sendSsapOrThrow("ssap://audio/volumeDown")
                RemoteCommand.MUTE -> sendPointerButton("MUTE")
                RemoteCommand.HOME -> sendPointerButton("HOME")
                RemoteCommand.BACK -> sendPointerButton("BACK")
                RemoteCommand.MENU -> sendPointerButton("MENU")
                RemoteCommand.INPUT -> sendSsapOrThrow("ssap://system.launcher/launch", JSONObject().put("id", "com.webos.app.homeconnect"))
                RemoteCommand.UP -> sendPointerButton("UP")
                RemoteCommand.DOWN -> sendPointerButton("DOWN")
                RemoteCommand.LEFT -> sendPointerButton("LEFT")
                RemoteCommand.RIGHT -> sendPointerButton("RIGHT")
                RemoteCommand.OK -> sendPointerButton("ENTER")
                RemoteCommand.CHANNEL_UP -> sendPointerButton("CHANNELUP")
                RemoteCommand.CHANNEL_DOWN -> sendPointerButton("CHANNELDOWN")
                RemoteCommand.PLAY_PAUSE -> sendPointerButton("PAUSE")
                RemoteCommand.PLAY -> sendPointerButton("PLAY")
                RemoteCommand.PAUSE -> sendPointerButton("PAUSE")
                RemoteCommand.REWIND -> sendPointerButton("REWIND")
                RemoteCommand.FAST_FORWARD -> sendPointerButton("FASTFORWARD")
            }
        }
    }

    /**
     * Smart Power toggle:
     * - If TV port 3001 is unreachable: TV is in standby -> sends Wake-on-LAN Magic Packets!
     * - If TV port 3001 IS reachable: checks getPowerState (handles Quick Start+ / Always Ready standby).
     *   - If screen is off / standby: wakes via turnOnScreen + Wake-on-LAN.
     *   - If TV is active: caches its MAC (via SSDP WAKEUP + SSAP) first, then sends turnOff & closes sockets.
     */
    private suspend fun handlePowerToggle(): Result<Unit> {
        val targetIp = host.trim()
        if (targetIp.isEmpty()) {
            return Result.failure(IllegalStateException("No TV connected. Tap the top bar to scan your Wi-Fi."))
        }
        if (!isPrivateLanIp(targetIp)) {
            return Result.failure(SecurityException("Blocked non-local IP address: $targetIp"))
        }

        val reachable = isTvPortReachable(targetIp, port, timeoutMs = 700)
        if (!reachable) {
            closeConnections()
            return wakeTv(targetIp)
        }

        return try {
            ensureConnected()
            // Capture MAC address before powering off so Wake-on-LAN works right away!
            if (getSavedMacs(targetIp).isEmpty()) {
                fetchAndCacheMacAddresses(targetIp)
            }

            // On LG webOS with Quick Start+ / Always Ready, port 3001 can remain open while screen is off.
            val powerState = runCatching {
                sendSsapRequest("ssap://com.webos.service.tvpower/power/getPowerState")
                    .optString("state")
                    .lowercase()
            }.getOrDefault("")

            if (powerState.contains("screen off") || powerState.contains("standby") || powerState.contains("suspend")) {
                runCatching {
                    sendSsapRequest("ssap://com.webos.service.tvpower/power/turnOnScreen")
                }
                if (getSavedMacs(targetIp).isNotEmpty()) {
                    wakeTv(targetIp)
                }
                return Result.success(Unit)
            }

            sendSsapOrThrow("ssap://system/turnOff")
            delay(180)
            closeConnections()
            Result.success(Unit)
        } catch (_: Exception) {
            closeConnections()
            if (getSavedMacs(targetIp).isNotEmpty()) {
                wakeTv(targetIp)
            } else {
                Result.failure(IllegalStateException("TV is off and no MAC address was found. Turn TV on once, or enter its MAC in Settings."))
            }
        }
    }

    private suspend fun executeWithReconnectRetry(action: suspend () -> Unit): Result<Unit> {
        return try {
            action()
            Result.success(Unit)
        } catch (firstErr: Exception) {
            // Stale socket after TV power cycle/sleep — reset and retry once cleanly
            closeConnections()
            try {
                action()
                Result.success(Unit)
            } catch (retryErr: Exception) {
                closeConnections()
                Result.failure(retryErr)
            }
        }
    }

    suspend fun moveCursor(dx: Int, dy: Int): Result<Unit> = withContext(Dispatchers.IO) {
        if (dx == 0 && dy == 0) return@withContext Result.success(Unit)
        try {
            val fastSocket = pointerSocket
            if (fastSocket != null && connectedHost == host && isRegistered) {
                if (fastSocket.send("type:move\ndx:$dx\ndy:$dy\ndown:0\n\n")) {
                    return@withContext Result.success(Unit)
                }
                pointerSocket = null
            }
            ensureConnected()
            ensurePointerConnected()
            if (pointerSocket?.send("type:move\ndx:$dx\ndy:$dy\ndown:0\n\n") != true) {
                closeConnections()
                throw IllegalStateException("Pointer socket closed")
            }
            Result.success(Unit)
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    suspend fun clickCursor(): Result<Unit> = withContext(Dispatchers.IO) {
        executeWithReconnectRetry {
            ensureConnected()
            ensurePointerConnected()
            if (pointerSocket?.send("type:click\n\n") != true) {
                throw IllegalStateException("Pointer socket closed")
            }
        }
    }

    suspend fun scrollCursor(dx: Int, dy: Int): Result<Unit> = withContext(Dispatchers.IO) {
        if (dx == 0 && dy == 0) return@withContext Result.success(Unit)
        executeWithReconnectRetry {
            ensureConnected()
            ensurePointerConnected()
            if (pointerSocket?.send("type:scroll\ndx:$dx\ndy:$dy\n\n") != true) {
                throw IllegalStateException("Pointer socket closed")
            }
        }
    }

    suspend fun listApps(): Result<List<TvApp>> = withContext(Dispatchers.IO) {
        try {
            ensureConnected()
            val payload = sendSsapRequest("ssap://com.webos.applicationManager/listLaunchPoints")
            val launchPoints = payload.optJSONArray("launchPoints") ?: JSONArray()
            val apps = mutableListOf<TvApp>()
            val seen = HashSet<String>()
            for (i in 0 until launchPoints.length()) {
                val obj = launchPoints.optJSONObject(i) ?: continue
                val id = obj.optString("id").trim()
                val title = obj.optString("title").trim()
                val iconColor = obj.optString("iconColor").trim().takeIf { it.isNotEmpty() }
                if (id.isNotEmpty() && title.isNotEmpty() && seen.add(id)) {
                    apps.add(TvApp(id = id, title = title, iconColor = iconColor))
                }
            }
            Result.success(apps.sortedBy { it.title.lowercase() })
        } catch (e: Exception) {
            closeConnections()
            Result.failure(e)
        }
    }

    suspend fun launchApp(appId: String): Result<Unit> = withContext(Dispatchers.IO) {
        executeWithReconnectRetry {
            ensureConnected()
            sendSsapRequest(
                "ssap://system.launcher/launch",
                JSONObject().put("id", appId)
            )
        }
    }

    suspend fun listInputs(): Result<List<TvInput>> = withContext(Dispatchers.IO) {
        try {
            ensureConnected()
            val payload = sendSsapRequest("ssap://tv/getExternalInputList")
            val devices = payload.optJSONArray("devices") ?: JSONArray()
            val inputs = mutableListOf<TvInput>()
            for (i in 0 until devices.length()) {
                val obj = devices.optJSONObject(i) ?: continue
                val id = obj.optString("id").trim()
                val label = obj.optString("label").ifBlank { id }
                val appId = obj.optString("appId").trim()
                val connected = obj.optBoolean("connected", false)
                if (id.isNotEmpty()) {
                    inputs.add(TvInput(id = id, label = label, appId = appId, connected = connected))
                }
            }
            Result.success(inputs)
        } catch (e: Exception) {
            closeConnections()
            Result.failure(e)
        }
    }

    suspend fun switchInput(inputId: String, fallbackAppId: String? = null): Result<Unit> = withContext(Dispatchers.IO) {
        executeWithReconnectRetry {
            ensureConnected()
            try {
                sendSsapRequest("ssap://tv/switchInput", JSONObject().put("inputId", inputId))
            } catch (e: Exception) {
                if (!fallbackAppId.isNullOrBlank()) {
                    sendSsapRequest("ssap://system.launcher/launch", JSONObject().put("id", fallbackAppId))
                } else {
                    throw e
                }
            }
        }
    }

    suspend fun clearPairing(): Result<Unit> = withContext(Dispatchers.IO) {
        if (host.isBlank()) {
            return@withContext Result.failure(IllegalStateException("No TV selected. Tap the top bar to scan."))
        }
        prefs.edit()
            .remove("client_key_$host")
            .remove("cert_pin_$host")
            .apply()
        closeConnections()
        Result.success(Unit)
    }

    suspend fun sendText(text: String): Result<Unit> = withContext(Dispatchers.IO) {
        executeWithReconnectRetry {
            ensureConnected()
            val payload = JSONObject()
                .put("text", text)
                .put("replace", 0)
            sendSsapOrThrow("ssap://com.webos.service.ime/insertText", payload)
        }
    }

    suspend fun sendBackspace(count: Int = 1): Result<Unit> = withContext(Dispatchers.IO) {
        executeWithReconnectRetry {
            ensureConnected()
            val payload = JSONObject().put("count", count)
            sendSsapOrThrow("ssap://com.webos.service.ime/deleteCharacters", payload)
        }
    }

    suspend fun sendEnterKey(): Result<Unit> = withContext(Dispatchers.IO) {
        executeWithReconnectRetry {
            ensureConnected()
            sendSsapOrThrow("ssap://com.webos.service.ime/sendEnterKey")
        }
    }

    private suspend fun fetchAndCacheMacAddresses(targetIp: String) {
        if (targetIp.isBlank()) return
        val discovered = LinkedHashSet<String>()
        discovered.addAll(getSavedMacs(targetIp))

        // 1. Unicast SSDP DIAL query directly to TV:1900 -> extracts "WAKEUP: MAC=xx:xx:xx:xx:xx:xx"
        // Works on all Android versions (9-17) without requiring extra webOS pairing permissions!
        queryMacViaUnicastSsdp(targetIp)?.let { discovered.add(it) }

        // 2. LG webOS getCurrentSWInformation -> device_id is often the TV's MAC address
        runCatching {
            val swInfo = sendSsapRequest("ssap://com.webos.service.update/getCurrentSWInformation")
            normalizeMac(swInfo.optString("device_id"))?.let { discovered.add(it) }
        }

        // 3. LG webOS connectionmanager/getstatus -> wired & wifi MAC addresses (if exposed)
        runCatching {
            val netStatus = sendSsapRequest("ssap://com.webos.service.connectionmanager/getstatus")
            normalizeMac(netStatus.optJSONObject("wifi")?.optString("macAddress"))?.let { discovered.add(it) }
            normalizeMac(netStatus.optJSONObject("wired")?.optString("macAddress"))?.let { discovered.add(it) }
        }

        // 4. Fallback: /proc/net/arp (works on Android 9/10 devices)
        runCatching {
            val arpFile = File("/proc/net/arp")
            if (arpFile.exists() && arpFile.canRead()) {
                arpFile.readLines().forEach { line ->
                    val cols = line.trim().split(Regex("\\s+"))
                    if (cols.size >= 4 && cols[0] == targetIp) {
                        normalizeMac(cols[3])?.let { discovered.add(it) }
                    }
                }
            }
        }

        if (discovered.isNotEmpty()) {
            saveMacAddresses(targetIp, discovered.toList())
        }
    }

    private fun queryMacViaUnicastSsdp(targetIp: String): String? {
        return try {
            val cm = appContext.getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager
            val wifiNetwork = cm.activeNetwork?.takeIf { network ->
                cm.getNetworkCapabilities(network)?.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) == true
            }
            val queries = listOf(
                buildString {
                    append("M-SEARCH * HTTP/1.1\r\n")
                    append("HOST: 239.255.255.250:1900\r\n")
                    append("MAN: \"ssdp:discover\"\r\n")
                    append("MX: 1\r\n")
                    append("ST: urn:dial-multiscreen-org:service:dial:1\r\n")
                    append("\r\n")
                }.toByteArray(),
                buildString {
                    append("M-SEARCH * HTTP/1.1\r\n")
                    append("HOST: 239.255.255.250:1900\r\n")
                    append("MAN: \"ssdp:discover\"\r\n")
                    append("MX: 1\r\n")
                    append("ST: urn:lge-com:service:webos-second-screen:1\r\n")
                    append("\r\n")
                }.toByteArray()
            )

            DatagramSocket().use { socket ->
                socket.soTimeout = 1200
                wifiNetwork?.bindSocket(socket)
                val targetAddr = InetAddress.getByName(targetIp)
                val multicastAddr = InetAddress.getByName("239.255.255.250")
                queries.forEach { q ->
                    runCatching { socket.send(DatagramPacket(q, q.size, targetAddr, 1900)) }
                    runCatching { socket.send(DatagramPacket(q, q.size, multicastAddr, 1900)) }
                }

                val buffer = ByteArray(4096)
                val deadline = System.currentTimeMillis() + 1400
                while (System.currentTimeMillis() < deadline) {
                    try {
                        val resp = DatagramPacket(buffer, buffer.size)
                        socket.receive(resp)
                        if (resp.address.hostAddress != targetIp) continue
                        val text = String(resp.data, 0, resp.length)
                        val mac = extractMacFromSsdp(text)
                        if (mac != null) return mac
                    } catch (_: Exception) {
                        break
                    }
                }
            }
            null
        } catch (_: Exception) {
            null
        }
    }

    private fun saveMacAddresses(targetIp: String, macs: List<String>) {
        val cleaned = macs.mapNotNull { normalizeMac(it) }.distinct()
        if (cleaned.isNotEmpty()) {
            prefs.edit().putString("tv_macs_$targetIp", cleaned.joinToString(",")).apply()
        }
    }

    private fun isTvPortReachable(ip: String, targetPort: Int, timeoutMs: Int): Boolean {
        return try {
            val cm = appContext.getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager
            val wifiNetwork = cm.activeNetwork?.takeIf { network ->
                cm.getNetworkCapabilities(network)?.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) == true
            }
            Socket().use { socket ->
                wifiNetwork?.bindSocket(socket)
                socket.connect(InetSocketAddress(ip, targetPort), timeoutMs)
            }
            true
        } catch (_: Exception) {
            false
        }
    }

    private fun buildWolMagicPacket(mac: String): ByteArray? {
        val normalized = normalizeMac(mac) ?: return null
        val macBytes = normalized.split(':').map { it.toInt(16).toByte() }.toByteArray()
        if (macBytes.size != 6) return null
        val packet = ByteArray(6 + 16 * 6)
        for (i in 0 until 6) {
            packet[i] = 0xFF.toByte()
        }
        for (i in 0 until 16) {
            System.arraycopy(macBytes, 0, packet, 6 + i * 6, 6)
        }
        return packet
    }

    private suspend fun openWebOsRegistration(
        targetHost: String,
        pairingType: String
    ): WebOsPairingPromptMode = connectMutex.withLock {
        if (targetHost.isEmpty()) {
            throw IllegalStateException("No TV connected. Tap the top bar to scan your Wi-Fi.")
        }
        if (!isPrivateLanIp(targetHost)) {
            throw SecurityException("Blocked non-local IP address: $targetHost")
        }
        if (webSocket != null && connectedHost == targetHost && isRegistered) {
            return@withLock WebOsPairingPromptMode.ALREADY_PAIRED
        }

        closeConnections()
        connectedHost = targetHost
        isRegistered = false
        val regDeferred = CompletableDeferred<Boolean>()
        val stageDeferred = CompletableDeferred<WebOsPairingPromptMode>()
        registerDeferred = regDeferred
        pairingStageDeferred = stageDeferred

        val request = Request.Builder()
            .url("wss://$targetHost:$port")
            .build()

        webSocket = client.newWebSocket(request, object : WebSocketListener() {
            override fun onOpen(webSocket: WebSocket, response: Response) {
                sendRegisterPayload(webSocket, targetHost, pairingType)
            }

            override fun onMessage(webSocket: WebSocket, text: String) {
                val json = try {
                    JSONObject(text)
                } catch (_: Exception) {
                    return
                }
                val id = json.optString("id")
                val type = json.optString("type")
                val payload = json.optJSONObject("payload")

                val pending = if (id.isNotEmpty()) pendingRequests.remove(id) else null
                if (pending != null) {
                    if (type == "error") {
                        pending.completeExceptionally(
                            IllegalStateException(json.optString("error", "LG TV command failed"))
                        )
                    } else {
                        pending.complete(payload ?: JSONObject())
                    }
                    return
                }

                when (type) {
                    "response" -> {
                        val returnedPairingType = payload?.optString("pairingType").orEmpty()
                        if (returnedPairingType.equals("PIN", ignoreCase = true)) {
                            stageDeferred.complete(WebOsPairingPromptMode.PIN_REQUIRED)
                        } else if (returnedPairingType.equals("PROMPT", ignoreCase = true)) {
                            stageDeferred.complete(WebOsPairingPromptMode.TV_PROMPT_REQUIRED)
                        }
                    }
                    "registered" -> {
                        val key = payload?.optString("client-key")
                        if (!key.isNullOrBlank()) {
                            prefs.edit().putString("client_key_$targetHost", key).apply()
                        }
                        isRegistered = true
                        stageDeferred.complete(WebOsPairingPromptMode.ALREADY_PAIRED)
                        regDeferred.complete(true)
                        bgScope.launch { fetchAndCacheMacAddresses(targetHost) }
                    }
                    "error" -> {
                        val err = IllegalStateException(json.optString("error", "LG TV rejected pairing"))
                        stageDeferred.completeExceptionally(err)
                        regDeferred.completeExceptionally(err)
                    }
                }
            }

            override fun onFailure(webSocket: WebSocket, t: Throwable, response: Response?) {
                isRegistered = false
                if (this@WifiRemoteTransport.webSocket === webSocket) {
                    this@WifiRemoteTransport.webSocket = null
                }
                stageDeferred.completeExceptionally(t)
                regDeferred.completeExceptionally(t)
                failAllPending(t)
            }

            override fun onClosed(webSocket: WebSocket, code: Int, reason: String) {
                isRegistered = false
                if (this@WifiRemoteTransport.webSocket === webSocket) {
                    this@WifiRemoteTransport.webSocket = null
                }
                val err = IllegalStateException("Connection closed: $reason")
                stageDeferred.completeExceptionally(err)
                regDeferred.completeExceptionally(err)
                failAllPending(err)
            }
        })

        withTimeout(12_000) {
            stageDeferred.await()
        }
    }

    private suspend fun ensureConnected() {
        val targetHost = host.trim()
        if (webSocket != null && connectedHost == targetHost && isRegistered) return

        val mode = openWebOsRegistration(targetHost, pairingType = "PROMPT")
        if (mode != WebOsPairingPromptMode.ALREADY_PAIRED) {
            withTimeout(20_000) {
                registerDeferred?.await()
            }
        }
    }

    private fun sendRegisterPayload(ws: WebSocket, targetHost: String, pairingType: String) {
        val savedKey = prefs.getString("client_key_$targetHost", null)
        val permissions = JSONArray(
            listOf(
                "LAUNCH",
                "CONTROL_AUDIO",
                "CONTROL_DISPLAY",
                "CONTROL_INPUT_JOYSTICK",
                "CONTROL_INPUT_MEDIA_PLAYBACK",
                "CONTROL_INPUT_MEDIA_RECORDING",
                "CONTROL_INPUT_TV",
                "CONTROL_POWER",
                "CONTROL_INPUT_TEXT",
                "CONTROL_MOUSE_AND_KEYBOARD",
                "CONTROL_CHANNEL",
                "READ_INSTALLED_APPS",
                "READ_INPUT_DEVICE_LIST",
                "READ_NETWORK_STATE",
                "READ_UPDATE_INFO",
                "READ_POWER_STATE"
            )
        )
        val manifest = JSONObject()
            .put("manifestVersion", 1)
            .put("permissions", permissions)

        val payload = JSONObject()
            .put("forcePairing", false)
            .put("pairingType", pairingType)
            .put("manifest", manifest)

        if (!savedKey.isNullOrBlank()) {
            payload.put("client-key", savedKey)
        }

        val register = JSONObject()
            .put("id", "register_${msgId.getAndIncrement()}")
            .put("type", "register")
            .put("payload", payload)

        ws.send(register.toString())
    }

    private fun sendSsapOrThrow(uri: String, payload: JSONObject? = null) {
        val msg = JSONObject()
            .put("id", "cmd_${msgId.getAndIncrement()}")
            .put("type", "request")
            .put("uri", uri)
        if (payload != null) {
            msg.put("payload", payload)
        }
        val sent = webSocket?.send(msg.toString()) == true
        if (!sent) {
            throw IllegalStateException("TV connection lost")
        }
    }

    private suspend fun sendSsapRequest(uri: String, payload: JSONObject? = null): JSONObject {
        val id = "req_${msgId.getAndIncrement()}"
        val deferred = CompletableDeferred<JSONObject>()
        pendingRequests[id] = deferred

        val msg = JSONObject()
            .put("id", id)
            .put("type", "request")
            .put("uri", uri)
        if (payload != null) {
            msg.put("payload", payload)
        }

        val sent = webSocket?.send(msg.toString()) == true
        if (!sent) {
            pendingRequests.remove(id)
            throw IllegalStateException("Not connected to LG TV")
        }

        return try {
            withTimeout(5_000) { deferred.await() }
        } finally {
            pendingRequests.remove(id)
        }
    }

    private suspend fun ensurePointerConnected() = pointerMutex.withLock {
        if (pointerSocket != null) return@withLock

        val payload = sendSsapRequest("ssap://com.webos.service.networkinput/getPointerInputSocket")
        val socketPath = payload.optString("socketPath")
        if (socketPath.isBlank()) {
            throw IllegalStateException("TV did not return a pointer socket path")
        }

        val parsedUri = try {
            URI(socketPath)
        } catch (_: Exception) {
            throw SecurityException("Invalid pointer socket URI from TV")
        }
        if (!parsedUri.scheme.equals("wss", ignoreCase = true) || parsedUri.host != host) {
            throw SecurityException("Blocked unexpected pointer socket target: ${parsedUri.host}")
        }

        val openDeferred = CompletableDeferred<Boolean>()
        val req = Request.Builder().url(socketPath).build()
        pointerSocket = client.newWebSocket(req, object : WebSocketListener() {
            override fun onOpen(webSocket: WebSocket, response: Response) {
                openDeferred.complete(true)
            }

            override fun onFailure(webSocket: WebSocket, t: Throwable, response: Response?) {
                if (pointerSocket === webSocket) pointerSocket = null
                openDeferred.completeExceptionally(t)
            }

            override fun onClosed(webSocket: WebSocket, code: Int, reason: String) {
                if (pointerSocket === webSocket) pointerSocket = null
            }
        })
        withTimeout(5_000) { openDeferred.await() }
    }

    private suspend fun sendPointerButton(buttonName: String) {
        ensurePointerConnected()
        val sent = pointerSocket?.send("type:button\nname:$buttonName\n\n") == true
        if (!sent) {
            pointerSocket = null
            throw IllegalStateException("Pointer socket disconnected")
        }
    }

    private fun failAllPending(t: Throwable) {
        val keys = pendingRequests.keys.toList()
        for (key in keys) {
            pendingRequests.remove(key)?.completeExceptionally(t)
        }
    }

    private fun closeConnections() {
        pointerSocket?.close(1000, null)
        pointerSocket = null
        webSocket?.close(1000, null)
        webSocket = null
        isRegistered = false
        failAllPending(IllegalStateException("Disconnected"))
    }

    /**
     * Trust-On-First-Use (TOFU) certificate pinning restricted strictly to the paired private-LAN TV IP.
     * On first connection to a TV IP, its SHA-256 certificate fingerprint is pinned locally.
     * Subsequent connections fail if the TV certificate changes unexpectedly.
     */
    private fun buildPinnedLanOkHttpClient(): OkHttpClient {
        val tofuTrustManager = object : X509TrustManager {
            override fun checkClientTrusted(chain: Array<out X509Certificate>?, authType: String?) {
                throw CertificateException("Client certificates are not supported")
            }

            override fun checkServerTrusted(chain: Array<out X509Certificate>?, authType: String?) {
                if (chain.isNullOrEmpty()) {
                    throw CertificateException("Empty server certificate chain")
                }
                val targetHost = connectedHost ?: host
                if (!isPrivateLanIp(targetHost)) {
                    throw CertificateException("Refusing TLS connection outside private LAN: $targetHost")
                }

                val leaf = chain[0]
                val fingerprint = sha256Hex(leaf.encoded)
                val pinKey = "cert_pin_$targetHost"
                val savedPin = prefs.getString(pinKey, null)

                if (savedPin == null) {
                    prefs.edit().putString(pinKey, fingerprint).apply()
                } else {
                    val matches = MessageDigest.isEqual(
                        savedPin.toByteArray(Charsets.UTF_8),
                        fingerprint.toByteArray(Charsets.UTF_8)
                    )
                    if (!matches) {
                        throw CertificateException(
                            "TV certificate changed for $targetHost. Use Settings → Re-pair TV if you replaced your TV."
                        )
                    }
                }
            }

            override fun getAcceptedIssuers(): Array<X509Certificate> = emptyArray()
        }

        val sslContext = SSLContext.getInstance("TLS").apply {
            init(null, arrayOf<TrustManager>(tofuTrustManager), SecureRandom())
        }

        return OkHttpClient.Builder()
            .sslSocketFactory(sslContext.socketFactory, tofuTrustManager)
            .hostnameVerifier { hostname, _ ->
                val expectedHost = connectedHost ?: host
                hostname == expectedHost && isPrivateLanIp(hostname)
            }
            .connectTimeout(6, TimeUnit.SECONDS)
            .readTimeout(0, TimeUnit.MILLISECONDS)
            .pingInterval(15, TimeUnit.SECONDS)
            .build()
    }

    private fun sha256Hex(bytes: ByteArray): String {
        val digest = MessageDigest.getInstance("SHA-256").digest(bytes)
        return digest.joinToString("") { "%02x".format(it) }
    }

    companion object {
        private const val PREFS_NAME = "lg_webos_prefs"
        private const val KEY_SAVED_HOST = "saved_tv_host"
        private const val KEY_SAVED_TV_NAME = "saved_tv_name"

        private val SSDP_WAKEUP_MAC_REGEX = Regex(
            """(?:WAKEUP\s*:.*?MAC\s*=|MAC\s*=)\s*([0-9A-Fa-f]{2}(?:[:-][0-9A-Fa-f]{2}){5})""",
            RegexOption.IGNORE_CASE
        )

        fun extractMacFromSsdp(ssdpResponse: String): String? {
            val match = SSDP_WAKEUP_MAC_REGEX.find(ssdpResponse) ?: return null
            return normalizeMac(match.groupValues.getOrNull(1))
        }

        fun normalizeMac(raw: String?): String? {
            if (raw.isNullOrBlank()) return null
            val hex = raw.trim().uppercase().replace(":", "").replace("-", "").replace(".", "")
            if (hex.length != 12 || hex.any { it !in '0'..'9' && it !in 'A'..'F' }) return null
            if (hex == "000000000000" || hex == "FFFFFFFFFFFF") return null
            return hex.chunked(2).joinToString(":")
        }

        fun isPrivateLanIp(ip: String): Boolean {
            val parts = ip.trim().split('.')
            if (parts.size != 4) return false
            val octets = parts.map { it.toIntOrNull() ?: return false }
            if (octets.any { it !in 0..255 }) return false
            val (a, b, _, _) = octets
            return when {
                a == 10 -> true
                a == 172 && b in 16..31 -> true
                a == 192 && b == 168 -> true
                else -> false
            }
        }
    }
}
