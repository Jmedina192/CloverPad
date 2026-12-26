package com.example.universalremote

import android.content.Context
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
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

    private val prefs = context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
    private val client = buildPinnedLanOkHttpClient()
    private val msgId = AtomicInteger(1)
    private val connectMutex = Mutex()
    private val pointerMutex = Mutex()
    private val pendingRequests = ConcurrentHashMap<String, CompletableDeferred<JSONObject>>()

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

    fun setTvTarget(ip: String, name: String? = null): Result<Unit> {
        val cleaned = ip.trim()
        if (!isPrivateLanIp(cleaned)) {
            return Result.failure(IllegalArgumentException("Please enter a valid local Wi-Fi IP (e.g. 192.168.x.x)"))
        }
        host = cleaned
        val resolvedName = name?.trim().orEmpty().ifBlank { "LG webOS TV" }
        tvName = resolvedName
        prefs.edit().putString(KEY_SAVED_TV_NAME, resolvedName).apply()
        return Result.success(Unit)
    }

    fun isPaired(targetIp: String = host): Boolean {
        val cleaned = targetIp.trim()
        return cleaned.isNotEmpty() && !prefs.getString("client_key_$cleaned", null).isNullOrBlank()
    }

    /**
     * Starts remote-free LG webOS PIN pairing (displays an 8-digit PIN on the TV so the user
     * can type it into their phone without needing a physical LG remote to click "Yes").
     * Automatically falls back to TV_PROMPT_REQUIRED on older LG models that don't support PIN mode.
     */
    suspend fun startPinPairing(targetIp: String = host): Result<WebOsPairingPromptMode> = withContext(Dispatchers.IO) {
        try {
            val mode = openWebOsRegistration(targetIp.trim(), pairingType = "PIN")
            Result.success(mode)
        } catch (_: Exception) {
            // Fallback for older webOS TVs that reject pairingType = "PIN"
            try {
                val fallbackMode = openWebOsRegistration(targetIp.trim(), pairingType = "PROMPT")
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

    override suspend fun sendCommand(command: RemoteCommand): Result<Unit> = withContext(Dispatchers.IO) {
        try {
            ensureConnected()
            when (command) {
                RemoteCommand.POWER -> sendSsap("ssap://system/turnOff")
                RemoteCommand.VOLUME_UP -> sendSsap("ssap://audio/volumeUp")
                RemoteCommand.VOLUME_DOWN -> sendSsap("ssap://audio/volumeDown")
                RemoteCommand.MUTE -> sendPointerButton("MUTE")
                RemoteCommand.HOME -> sendPointerButton("HOME")
                RemoteCommand.BACK -> sendPointerButton("BACK")
                RemoteCommand.MENU -> sendPointerButton("MENU")
                RemoteCommand.INPUT -> sendSsap("ssap://system.launcher/launch", JSONObject().put("id", "com.webos.app.homeconnect"))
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
            Result.success(Unit)
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    suspend fun moveCursor(dx: Int, dy: Int): Result<Unit> = withContext(Dispatchers.IO) {
        if (dx == 0 && dy == 0) return@withContext Result.success(Unit)
        try {
            val fastSocket = pointerSocket
            if (fastSocket != null && connectedHost == host && isRegistered) {
                fastSocket.send("type:move\ndx:$dx\ndy:$dy\ndown:0\n\n")
                return@withContext Result.success(Unit)
            }
            ensureConnected()
            ensurePointerConnected()
            pointerSocket?.send("type:move\ndx:$dx\ndy:$dy\ndown:0\n\n")
            Result.success(Unit)
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    suspend fun clickCursor(): Result<Unit> = withContext(Dispatchers.IO) {
        try {
            ensureConnected()
            ensurePointerConnected()
            pointerSocket?.send("type:click\n\n")
            Result.success(Unit)
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    suspend fun scrollCursor(dx: Int, dy: Int): Result<Unit> = withContext(Dispatchers.IO) {
        if (dx == 0 && dy == 0) return@withContext Result.success(Unit)
        try {
            ensureConnected()
            ensurePointerConnected()
            pointerSocket?.send("type:scroll\ndx:$dx\ndy:$dy\n\n")
            Result.success(Unit)
        } catch (e: Exception) {
            Result.failure(e)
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
            Result.failure(e)
        }
    }

    suspend fun launchApp(appId: String): Result<Unit> = withContext(Dispatchers.IO) {
        try {
            ensureConnected()
            sendSsapRequest(
                "ssap://system.launcher/launch",
                JSONObject().put("id", appId)
            )
            Result.success(Unit)
        } catch (e: Exception) {
            Result.failure(e)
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
            Result.failure(e)
        }
    }

    suspend fun switchInput(inputId: String, fallbackAppId: String? = null): Result<Unit> = withContext(Dispatchers.IO) {
        try {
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
            Result.success(Unit)
        } catch (e: Exception) {
            Result.failure(e)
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
        try {
            ensureConnected()
            val payload = JSONObject()
                .put("text", text)
                .put("replace", 0)
            sendSsap("ssap://com.webos.service.ime/insertText", payload)
            Result.success(Unit)
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    suspend fun sendBackspace(count: Int = 1): Result<Unit> = withContext(Dispatchers.IO) {
        try {
            ensureConnected()
            val payload = JSONObject().put("count", count)
            sendSsap("ssap://com.webos.service.ime/deleteCharacters", payload)
            Result.success(Unit)
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    suspend fun sendEnterKey(): Result<Unit> = withContext(Dispatchers.IO) {
        try {
            ensureConnected()
            sendSsap("ssap://com.webos.service.ime/sendEnterKey")
            Result.success(Unit)
        } catch (e: Exception) {
            Result.failure(e)
        }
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
                stageDeferred.completeExceptionally(t)
                regDeferred.completeExceptionally(t)
                failAllPending(t)
            }

            override fun onClosed(webSocket: WebSocket, code: Int, reason: String) {
                isRegistered = false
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
                "READ_INPUT_DEVICE_LIST"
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

    private fun sendSsap(uri: String, payload: JSONObject? = null) {
        val msg = JSONObject()
            .put("id", "cmd_${msgId.getAndIncrement()}")
            .put("type", "request")
            .put("uri", uri)
        if (payload != null) {
            msg.put("payload", payload)
        }
        webSocket?.send(msg.toString())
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
                pointerSocket = null
                openDeferred.completeExceptionally(t)
            }

            override fun onClosed(webSocket: WebSocket, code: Int, reason: String) {
                pointerSocket = null
            }
        })
        withTimeout(5_000) { openDeferred.await() }
    }

    private suspend fun sendPointerButton(buttonName: String) {
        ensurePointerConnected()
        pointerSocket?.send("type:button\nname:$buttonName\n\n")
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
            .connectTimeout(10, TimeUnit.SECONDS)
            .readTimeout(0, TimeUnit.MILLISECONDS)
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
