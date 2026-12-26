package com.example.universalremote

import android.content.Context
import android.content.Intent
import android.media.AudioManager
import android.net.Uri
import android.os.Build
import android.os.VibrationEffect
import android.os.Vibrator
import android.os.VibratorManager
import android.provider.Settings
import java.util.Calendar
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.Input
import androidx.compose.material.icons.automirrored.rounded.VolumeOff
import androidx.compose.material.icons.automirrored.rounded.VolumeUp
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChange
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlin.math.abs
import kotlin.math.hypot
import kotlin.math.roundToInt

private const val SUPPORT_EMAIL = "Fourleaftime@gmail.com"
private const val APP_VERSION_LABEL = "CloverPad v1.0"

data class BacklitPreset(
    val id: String,
    val name: String,
    val primary: Color,
    val secondary: Color,
    val isHoliday: Boolean = false
)

private val BACKLIT_PRESETS = listOf(
    // Holiday & Seasonal Themes
    BacklitPreset("christmas", "Christmas Glow", Color(0xFF16A34A), Color(0xFFEF4444), isHoliday = true),
    BacklitPreset("new_years", "New Year's Gold", Color(0xFFFACC15), Color(0xFFE2E8F0), isHoliday = true),
    BacklitPreset("valentines", "Valentine's Rose", Color(0xFFF43F5E), Color(0xFFEC4899), isHoliday = true),
    BacklitPreset("st_patricks", "St. Patrick's Shamrock", Color(0xFF10B981), Color(0xFFFACC15), isHoliday = true),
    BacklitPreset("spring_bloom", "Spring Bloom", Color(0xFF34D399), Color(0xFFC084FC), isHoliday = true),
    BacklitPreset("july_4th", "Fireworks (July 4th)", Color(0xFF3B82F6), Color(0xFFEF4444), isHoliday = true),
    BacklitPreset("halloween", "Halloween Spook", Color(0xFFF97316), Color(0xFFA855F7), isHoliday = true),
    BacklitPreset("thanksgiving", "Autumn Harvest", Color(0xFFF59E0B), Color(0xFFDC2626), isHoliday = true),
    // Classic Themes
    BacklitPreset("emerald", "Emerald & Amber", Color(0xFF10B981), Color(0xFFF59E0B)),
    BacklitPreset("cyan", "Cyber Cyan", Color(0xFF06B6D4), Color(0xFF38BDF8)),
    BacklitPreset("crimson", "Crimson Pulse", Color(0xFFEF4444), Color(0xFFF97316)),
    BacklitPreset("violet", "Violet Glow", Color(0xFF8B5CF6), Color(0xFFEC4899)),
    BacklitPreset("arctic", "Arctic White", Color(0xFFE2E8F0), Color(0xFF94A3B8))
)

private fun resolveSeasonalHolidayPresetId(calendar: Calendar = Calendar.getInstance()): String {
    val month = calendar.get(Calendar.MONTH) + 1 // 1..12
    val day = calendar.get(Calendar.DAY_OF_MONTH)
    return when {
        (month == 12 && day == 31) || (month == 1 && day <= 3) -> "new_years"
        month == 2 && day in 10..15 -> "valentines"
        month == 3 && day in 14..18 -> "st_patricks"
        month == 4 && day in 1..22 -> "spring_bloom"
        month == 7 && day in 1..6 -> "july_4th"
        (month == 10 && day >= 15) || (month == 11 && day == 1) -> "halloween"
        month == 11 && day in 15..30 -> "thanksgiving"
        month == 12 && day in 1..30 -> "christmas"
        else -> "emerald"
    }
}

private val DEFAULT_TV_APPS = listOf(
    TvApp("netflix", "Netflix"),
    TvApp("youtube.leanback.v4", "YouTube"),
    TvApp("amazon", "Prime Video"),
    TvApp("com.disney.disneyplus-prod", "Disney+"),
    TvApp("com.hbo.hbomax", "Max"),
    TvApp("com.hulu.livingroomplus", "Hulu"),
    TvApp("com.apple.appletv", "Apple TV"),
    TvApp("spotify-beehive", "Spotify"),
    TvApp("cdp-30", "Plex"),
    TvApp("tv.twitch.tv.starshot.lg", "Twitch"),
    TvApp("com.webos.app.livetv", "Live TV"),
    TvApp("com.webos.app.browser", "Web Browser"),
    TvApp("com.palm.app.settings", "TV Settings")
)

private val DEFAULT_TV_INPUTS = listOf(
    TvInput("HDMI_1", "HDMI 1", "com.webos.app.hdmi1"),
    TvInput("HDMI_2", "HDMI 2", "com.webos.app.hdmi2"),
    TvInput("HDMI_3", "HDMI 3", "com.webos.app.hdmi3"),
    TvInput("HDMI_4", "HDMI 4", "com.webos.app.hdmi4"),
    TvInput("LIVE_TV", "Live TV", "com.webos.app.livetv")
)

private enum class FeedbackKind { CLICK, STRONG, TICK }

private val BgDark = Color(0xFF121417)
private val SurfaceDark = Color(0xFF1E2228)
private val SurfaceElevated = Color(0xFF252A32)
private val TextPrimary = Color(0xFFF1F5F9)
private val TextMuted = Color(0xFF94A3B8)
private val BorderSubtle = Color(0xFF333942)

@OptIn(ExperimentalFoundationApi::class)
@Composable
fun RemoteScreen(
    transports: List<RemoteTransport>,
    modifier: Modifier = Modifier
) {
    val scope = rememberCoroutineScope()
    val context = LocalContext.current
    val themePrefs = remember {
        context.getSharedPreferences("remote_theme_prefs", Context.MODE_PRIVATE)
    }

    val webOsTransport = transports.filterIsInstance<WifiRemoteTransport>().firstOrNull()
    val androidTvTransport = transports.filterIsInstance<AndroidTvRemoteTransport>().firstOrNull()

    var activePlatform by remember {
        val saved = themePrefs.getString("active_platform", TvPlatform.WEBOS.name)
        mutableStateOf(
            if (saved == TvPlatform.ANDROID_TV.name && androidTvTransport != null) {
                TvPlatform.ANDROID_TV
            } else {
                TvPlatform.WEBOS
            }
        )
    }
    var activeTransport by remember {
        mutableStateOf<RemoteTransport>(
            when (activePlatform) {
                TvPlatform.ANDROID_TV -> androidTvTransport ?: transports.first()
                TvPlatform.WEBOS -> webOsTransport ?: transports.first()
            }
        )
    }
    var tvIp by remember {
        mutableStateOf(
            when (activePlatform) {
                TvPlatform.ANDROID_TV -> androidTvTransport?.host ?: ""
                TvPlatform.WEBOS -> webOsTransport?.host ?: ""
            }
        )
    }
    var tvName by remember {
        mutableStateOf(
            when (activePlatform) {
                TvPlatform.ANDROID_TV -> androidTvTransport?.tvName ?: ""
                TvPlatform.WEBOS -> webOsTransport?.tvName ?: ""
            }
        )
    }
    var statusText by remember {
        mutableStateOf(
            if (tvIp.isBlank()) {
                "Tap top bar to find webOS or Android TV"
            } else {
                "Ready • ${activePlatform.displayName}"
            }
        )
    }

    // Backlit theme & cursor preferences (persisted)
    val seasonalPresetId = remember { resolveSeasonalHolidayPresetId() }
    val seasonalPreset = remember(seasonalPresetId) {
        BACKLIT_PRESETS.find { it.id == seasonalPresetId } ?: BACKLIT_PRESETS.first()
    }
    var autoHolidayTheme by remember {
        mutableStateOf(themePrefs.getBoolean("auto_holiday_theme", true))
    }
    var selectedPresetId by remember {
        mutableStateOf(themePrefs.getString("preset_id", seasonalPresetId) ?: seasonalPresetId)
    }
    var backlitEnabled by remember {
        mutableStateOf(themePrefs.getBoolean("backlit_enabled", true))
    }
    var backlitIntensity by remember {
        mutableFloatStateOf(themePrefs.getFloat("backlit_intensity", 0.75f))
    }
    var cursorSpeed by remember {
        mutableFloatStateOf(themePrefs.getFloat("cursor_speed", 1.6f))
    }

    // Quick-launch shortcut preferences (Stream & Video)
    var streamAppId by remember {
        mutableStateOf(themePrefs.getString("stream_app_id", "netflix") ?: "netflix")
    }
    var streamAppTitle by remember {
        mutableStateOf(themePrefs.getString("stream_app_title", "Netflix") ?: "Netflix")
    }
    var videoAppId by remember {
        mutableStateOf(themePrefs.getString("video_app_id", "youtube.leanback.v4") ?: "youtube.leanback.v4")
    }
    var videoAppTitle by remember {
        mutableStateOf(themePrefs.getString("video_app_title", "YouTube") ?: "YouTube")
    }

    val audioManager = remember {
        context.applicationContext.getSystemService(Context.AUDIO_SERVICE) as? AudioManager
    }
    val vibrator = remember {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            (context.applicationContext.getSystemService(Context.VIBRATOR_MANAGER_SERVICE) as? VibratorManager)?.defaultVibrator
        } else {
            @Suppress("DEPRECATION")
            context.applicationContext.getSystemService(Context.VIBRATOR_SERVICE) as? Vibrator
        }
    }

    var hapticEnabled by remember {
        mutableStateOf(themePrefs.getBoolean("haptic_enabled", true))
    }
    var soundEnabled by remember {
        mutableStateOf(themePrefs.getBoolean("sound_enabled", true))
    }

    fun performButtonFeedback(kind: FeedbackKind = FeedbackKind.CLICK) {
        if (hapticEnabled && vibrator?.hasVibrator() == true) {
            try {
                val effect = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                    when (kind) {
                        FeedbackKind.STRONG -> VibrationEffect.createPredefined(VibrationEffect.EFFECT_HEAVY_CLICK)
                        FeedbackKind.TICK -> VibrationEffect.createPredefined(VibrationEffect.EFFECT_TICK)
                        FeedbackKind.CLICK -> VibrationEffect.createPredefined(VibrationEffect.EFFECT_CLICK)
                    }
                } else {
                    val durationMs = when (kind) {
                        FeedbackKind.STRONG -> 28L
                        FeedbackKind.TICK -> 10L
                        FeedbackKind.CLICK -> 16L
                    }
                    VibrationEffect.createOneShot(durationMs, VibrationEffect.DEFAULT_AMPLITUDE)
                }
                vibrator.vibrate(effect)
            } catch (_: Exception) {
            }
        }
        if (soundEnabled && audioManager != null) {
            try {
                if (audioManager.ringerMode == AudioManager.RINGER_MODE_NORMAL) {
                    val soundEffect = when (kind) {
                        FeedbackKind.TICK -> AudioManager.FX_KEYPRESS_STANDARD
                        else -> AudioManager.FX_KEY_CLICK
                    }
                    audioManager.playSoundEffect(soundEffect, 0.5f)
                }
            } catch (_: Exception) {
            }
        }
    }

    val effectivePresetId = if (autoHolidayTheme) seasonalPresetId else selectedPresetId
    val preset = BACKLIT_PRESETS.find { it.id == effectivePresetId } ?: BACKLIT_PRESETS.first()
    val glowAlpha = if (backlitEnabled) backlitIntensity.coerceIn(0f, 1f) else 0f
    val activeAccent = preset.primary
    val okAccent = preset.secondary
    val glowBorder = if (backlitEnabled) activeAccent.copy(alpha = 0.25f + (0.75f * glowAlpha)) else BorderSubtle
    val okBorder = if (backlitEnabled) okAccent.copy(alpha = 0.25f + (0.75f * glowAlpha)) else BorderSubtle

    var showThemeDialog by remember { mutableStateOf(false) }
    var showSettingsDialog by remember { mutableStateOf(false) }
    var showSupportDialog by remember { mutableStateOf(false) }
    var showTutorialDialog by remember {
        mutableStateOf(!themePrefs.getBoolean("has_seen_tutorial", false))
    }
    var tutorialStep by remember { mutableIntStateOf(0) }
    var resumeTutorialAtStep by remember { mutableStateOf<Int?>(null) }
    var showTvScanDialog by remember { mutableStateOf(false) }
    var manualIpInput by remember { mutableStateOf(tvIp) }
    var manualPlatform by remember { mutableStateOf(activePlatform) }
    var manualIpError by remember { mutableStateOf<String?>(null) }

    // Android TV 6-character PIN pairing dialog state
    var showAtvPinDialog by remember { mutableStateOf(false) }
    var atvPinInput by remember { mutableStateOf("") }
    var atvPinError by remember { mutableStateOf<String?>(null) }
    var isAtvPairingStarting by remember { mutableStateOf(false) }
    var isAtvPinSubmitting by remember { mutableStateOf(false) }

    // LG webOS 8-digit remote-free PIN pairing dialog state
    var showWebOsPinDialog by remember { mutableStateOf(false) }
    var webOsPinInput by remember { mutableStateOf("") }
    var webOsPinError by remember { mutableStateOf<String?>(null) }
    var webOsPairingMode by remember { mutableStateOf<WebOsPairingPromptMode?>(null) }
    var isWebOsPairingStarting by remember { mutableStateOf(false) }
    var isWebOsPinSubmitting by remember { mutableStateOf(false) }

    var showKeyboardDialog by remember { mutableStateOf(false) }
    var tvTextInput by remember { mutableStateOf("") }
    var activeMode by remember { mutableStateOf("D-Pad") }
    var isPadInteracting by remember { mutableStateOf(false) }

    // In-app TV Apps Launcher state
    var showAppsDialog by remember { mutableStateOf(false) }
    var assignShortcutSlot by remember { mutableStateOf<String?>(null) } // "stream", "video", or null
    var tvApps by remember { mutableStateOf<List<TvApp>>(DEFAULT_TV_APPS) }
    var isLoadingApps by remember { mutableStateOf(false) }
    var appsLoadNote by remember { mutableStateOf<String?>(null) }
    var appSearchQuery by remember { mutableStateOf("") }

    // In-app TV Input Picker state
    var showInputsDialog by remember { mutableStateOf(false) }
    var tvInputs by remember { mutableStateOf<List<TvInput>>(DEFAULT_TV_INPUTS) }
    var isLoadingInputs by remember { mutableStateOf(false) }
    var inputsLoadNote by remember { mutableStateOf<String?>(null) }

    var discoveredDevices by remember { mutableStateOf<List<DiscoveredDevice>>(emptyList()) }
    var isScanning by remember { mutableStateOf(false) }

    // Automatically resume the tutorial at the next step once TV scan, pairing, or app picker finishes
    LaunchedEffect(
        showTvScanDialog,
        showWebOsPinDialog,
        showAtvPinDialog,
        showAppsDialog,
        showThemeDialog,
        resumeTutorialAtStep
    ) {
        val nextStep = resumeTutorialAtStep
        if (nextStep != null &&
            !showTvScanDialog && !showWebOsPinDialog && !showAtvPinDialog && !showAppsDialog && !showThemeDialog
        ) {
            delay(180)
            if (resumeTutorialAtStep == nextStep &&
                !showTvScanDialog && !showWebOsPinDialog && !showAtvPinDialog && !showAppsDialog && !showThemeDialog
            ) {
                tutorialStep = nextStep
                resumeTutorialAtStep = null
                showTutorialDialog = true
            }
        }
    }

    fun startTvScan() {
        isScanning = true
        statusText = "Scanning Wi-Fi for webOS & Android TVs..."
        scope.launch {
            discoveredDevices = NetworkScanner.discoverLocalTvs(context) { err ->
                statusText = "Scan error: $err"
            }
            isScanning = false
        }
    }

    fun openTvScanDialog() {
        manualIpInput = tvIp
        manualPlatform = activePlatform
        manualIpError = null
        showTvScanDialog = true
        startTvScan()
    }

    fun beginAndroidTvPairing(ip: String, name: String) {
        val atv = androidTvTransport ?: return
        atvPinInput = ""
        atvPinError = null
        isAtvPairingStarting = true
        isAtvPinSubmitting = false
        showAtvPinDialog = true
        statusText = "Requesting pairing PIN on $name..."
        scope.launch {
            atv.startPairing(ip)
                .onSuccess {
                    isAtvPairingStarting = false
                    statusText = "Enter the 6-character code shown on $name"
                }
                .onFailure { err ->
                    isAtvPairingStarting = false
                    atvPinError = err.message ?: "Could not start pairing with Android TV"
                    statusText = "Pairing error: ${err.message}"
                }
        }
    }

    fun beginWebOsPairing(ip: String, name: String) {
        val webos = webOsTransport ?: return
        webOsPinInput = ""
        webOsPinError = null
        webOsPairingMode = null
        isWebOsPairingStarting = true
        isWebOsPinSubmitting = false
        showWebOsPinDialog = true
        statusText = "Requesting pairing PIN on $name..."
        scope.launch {
            webos.startPinPairing(ip)
                .onSuccess { mode ->
                    isWebOsPairingStarting = false
                    webOsPairingMode = mode
                    when (mode) {
                        WebOsPairingPromptMode.ALREADY_PAIRED -> {
                            showWebOsPinDialog = false
                            statusText = "Connected to $name (LG webOS)"
                        }
                        WebOsPairingPromptMode.PIN_REQUIRED -> {
                            statusText = "Enter the 8-digit PIN shown on $name"
                        }
                        WebOsPairingPromptMode.TV_PROMPT_REQUIRED -> {
                            statusText = "Accept the Yes prompt on $name"
                            webos.startPromptPairing(ip)
                                .onSuccess {
                                    showWebOsPinDialog = false
                                    performButtonFeedback(FeedbackKind.STRONG)
                                    statusText = "Paired with $name (LG webOS)"
                                }
                                .onFailure { err ->
                                    webOsPinError = err.message ?: "TV approval timed out"
                                }
                        }
                    }
                }
                .onFailure { err ->
                    isWebOsPairingStarting = false
                    webOsPinError = err.message ?: "Could not connect to LG TV"
                    statusText = "Pairing error: ${err.message}"
                }
        }
    }

    fun selectTvDevice(ip: String, name: String, platform: TvPlatform, mac: String? = null) {
        activePlatform = platform
        themePrefs.edit().putString("active_platform", platform.name).apply()
        tvIp = ip
        tvName = name
        when (platform) {
            TvPlatform.WEBOS -> {
                webOsTransport?.let { webos ->
                    webos.setTvTarget(ip, name, mac)
                    activeTransport = webos
                    if (!webos.isPaired(ip)) {
                        beginWebOsPairing(ip, name)
                    } else {
                        statusText = "Connected to $name (LG webOS)"
                    }
                }
            }
            TvPlatform.ANDROID_TV -> {
                androidTvTransport?.let { atv ->
                    atv.setTvTarget(ip, name)
                    activeTransport = atv
                    if (!atv.isPaired(ip)) {
                        beginAndroidTvPairing(ip, name)
                    } else {
                        statusText = "Connected to $name (Android TV)"
                    }
                }
            }
        }
    }

    fun trigger(cmd: RemoteCommand) {
        val kind = when (cmd) {
            RemoteCommand.POWER, RemoteCommand.OK -> FeedbackKind.STRONG
            RemoteCommand.VOLUME_UP, RemoteCommand.VOLUME_DOWN,
            RemoteCommand.CHANNEL_UP, RemoteCommand.CHANNEL_DOWN -> FeedbackKind.TICK
            else -> FeedbackKind.CLICK
        }
        performButtonFeedback(kind)
        scope.launch {
            statusText = if (cmd == RemoteCommand.POWER) "Toggling TV power..." else "Sending $cmd..."
            activeTransport.sendCommand(cmd)
                .onSuccess {
                    statusText = if (cmd == RemoteCommand.POWER) {
                        "Power signal sent to ${tvName.ifBlank { "TV" }}"
                    } else {
                        "Sent $cmd via ${activeTransport.name}"
                    }
                }
                .onFailure { statusText = "Error: ${it.message}" }
        }
    }

    fun resolveAndroidTvUrl(appIdOrUrl: String): String {
        if (appIdOrUrl.contains("://")) return appIdOrUrl
        return when (appIdOrUrl.lowercase()) {
            "netflix" -> "https://www.netflix.com/title"
            "youtube.leanback.v4", "youtube" -> "https://www.youtube.com"
            "amazon" -> "https://app.primevideo.com"
            "com.disney.disneyplus-prod" -> "https://www.disneyplus.com"
            "com.hbo.hbomax" -> "https://play.max.com"
            "com.hulu.livingroomplus" -> "https://www.hulu.com"
            "spotify-beehive" -> "https://open.spotify.com"
            "cdp-30" -> "plex://"
            "tv.twitch.tv.starshot.lg" -> "https://www.twitch.tv"
            else -> appIdOrUrl
        }
    }

    fun launchTvApp(appId: String, title: String) {
        when (val transport = activeTransport) {
            is WifiRemoteTransport -> {
                scope.launch {
                    statusText = "Opening $title on TV..."
                    transport.launchApp(appId)
                        .onSuccess { statusText = "Launched $title on TV" }
                        .onFailure { statusText = "Failed to launch $title: ${it.message}" }
                }
            }
            is AndroidTvRemoteTransport -> {
                val url = resolveAndroidTvUrl(appId)
                scope.launch {
                    statusText = "Opening $title on Android TV..."
                    transport.launchAppLink(url)
                        .onSuccess { statusText = "Launched $title on Android TV" }
                        .onFailure { statusText = "Failed to launch $title: ${it.message}" }
                }
            }
            else -> statusText = "App launching is only supported over Wi-Fi"
        }
    }

    fun loadTvApps() {
        when (val transport = activeTransport) {
            is AndroidTvRemoteTransport -> {
                tvApps = AndroidTvRemoteTransport.DEFAULT_ANDROID_TV_APPS
                appsLoadNote = "Android TV app shortcuts"
                isLoadingApps = false
            }
            is WifiRemoteTransport -> {
                isLoadingApps = true
                appsLoadNote = null
                scope.launch {
                    transport.listApps()
                        .onSuccess { fetched ->
                            if (fetched.isNotEmpty()) {
                                tvApps = fetched
                                appsLoadNote = "${fetched.size} apps loaded from TV"
                            } else {
                                tvApps = DEFAULT_TV_APPS
                                appsLoadNote = "Showing popular LG TV apps"
                            }
                        }
                        .onFailure { err ->
                            tvApps = DEFAULT_TV_APPS
                            appsLoadNote = "Showing preset apps (${err.message ?: "re-pair TV to load all"})"
                        }
                    isLoadingApps = false
                }
            }
            else -> {
                tvApps = DEFAULT_TV_APPS
                appsLoadNote = "Switch to Wi-Fi to load installed TV apps"
            }
        }
    }

    fun openAppsDialog(slot: String? = null) {
        assignShortcutSlot = slot
        appSearchQuery = ""
        showAppsDialog = true
        loadTvApps()
    }

    fun loadTvInputs() {
        val wifiTransport = activeTransport as? WifiRemoteTransport
        if (wifiTransport == null) {
            tvInputs = DEFAULT_TV_INPUTS
            inputsLoadNote = "Switch to Wi-Fi to query TV inputs"
            return
        }
        isLoadingInputs = true
        inputsLoadNote = null
        scope.launch {
            wifiTransport.listInputs()
                .onSuccess { fetched ->
                    if (fetched.isNotEmpty()) {
                        tvInputs = fetched + TvInput("LIVE_TV", "Live TV", "com.webos.app.livetv")
                        inputsLoadNote = "${fetched.size} external inputs detected"
                    } else {
                        tvInputs = DEFAULT_TV_INPUTS
                        inputsLoadNote = "Showing standard HDMI & Live TV inputs"
                    }
                }
                .onFailure { err ->
                    tvInputs = DEFAULT_TV_INPUTS
                    inputsLoadNote = "Showing standard inputs (${err.message ?: "re-pair TV for live list"})"
                }
            isLoadingInputs = false
        }
    }

    fun openInputsDialog() {
        if (activeTransport is AndroidTvRemoteTransport) {
            trigger(RemoteCommand.INPUT)
            return
        }
        showInputsDialog = true
        loadTvInputs()
    }

    fun openCastOrScreenShare() {
        try {
            context.startActivity(Intent(Settings.ACTION_CAST_SETTINGS))
            statusText = "Opened Android Cast settings"
        } catch (_: Exception) {
            launchTvApp("com.webos.app.miracast", "Screen Share")
        }
    }

    fun submitTvText() {
        val transport = activeTransport
        if (transport !is WifiRemoteTransport && transport !is AndroidTvRemoteTransport) {
            statusText = "Keyboard is only supported over Wi-Fi"
            showKeyboardDialog = false
            return
        }
        scope.launch {
            if (tvTextInput.isNotEmpty()) {
                val textResult = when (transport) {
                    is WifiRemoteTransport -> transport.sendText(tvTextInput)
                    is AndroidTvRemoteTransport -> transport.sendText(tvTextInput)
                    else -> Result.success(Unit)
                }
                textResult.onFailure {
                    statusText = "Error sending text: ${it.message}"
                    return@launch
                }
            }
            val enterResult = when (transport) {
                is WifiRemoteTransport -> transport.sendEnterKey()
                is AndroidTvRemoteTransport -> transport.sendEnterKey()
                else -> Result.success(Unit)
            }
            enterResult
                .onSuccess {
                    statusText = if (tvTextInput.isNotEmpty()) {
                        "Sent \"$tvTextInput\" to TV"
                    } else {
                        "Sent Enter key to TV"
                    }
                    tvTextInput = ""
                    showKeyboardDialog = false
                }
                .onFailure { statusText = "Error: ${it.message}" }
        }
    }

    Box(
        modifier = modifier
            .fillMaxSize()
            .background(BgDark)
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .statusBarsPadding()
                .navigationBarsPadding()
                .verticalScroll(rememberScrollState(), enabled = !isPadInteracting)
                .padding(horizontal = 18.dp, vertical = 14.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            // --- Top Header ---
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Surface(
                    shape = CircleShape,
                    color = SurfaceDark,
                    border = BorderStroke(1.dp, BorderSubtle),
                    modifier = Modifier
                        .size(44.dp)
                        .clickable { trigger(RemoteCommand.POWER) }
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        Icon(
                            imageVector = Icons.Rounded.PowerSettingsNew,
                            contentDescription = "Power",
                            tint = Color(0xFFF87171),
                            modifier = Modifier.size(22.dp)
                        )
                    }
                }

                Box(
                    modifier = Modifier
                        .size(8.dp)
                        .clip(CircleShape)
                        .background(if (tvIp.isNotBlank()) activeAccent else TextMuted.copy(alpha = 0.5f))
                )

                Column(
                    modifier = Modifier
                        .weight(1f)
                        .clickable { openTvScanDialog() }
                ) {
                    Text(
                        text = tvName.ifBlank {
                            if (tvIp.isNotBlank()) "Smart TV" else "Connect TV"
                        },
                        color = TextPrimary,
                        fontSize = 14.sp,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Text(
                        text = tvIp.ifBlank { "Tap to scan" },
                        color = TextMuted,
                        fontSize = 11.sp,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }

                Surface(
                    shape = RoundedCornerShape(50),
                    color = activeAccent.copy(alpha = 0.14f),
                    border = BorderStroke(1.dp, activeAccent.copy(alpha = 0.5f)),
                    modifier = Modifier.clickable { openTvScanDialog() }
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Wifi,
                            contentDescription = "Connection",
                            tint = activeAccent,
                            modifier = Modifier.size(14.dp)
                        )
                        Text(
                            text = when (activePlatform) {
                                TvPlatform.ANDROID_TV -> "Android TV"
                                TvPlatform.WEBOS -> "webOS"
                            },
                            color = activeAccent,
                            fontSize = 11.sp,
                            fontWeight = FontWeight.Medium,
                            maxLines = 1
                        )
                    }
                }

                Surface(
                    shape = CircleShape,
                    color = SurfaceDark,
                    border = BorderStroke(1.dp, glowBorder.copy(alpha = 0.6f)),
                    modifier = Modifier
                        .size(38.dp)
                        .clickable {
                            performButtonFeedback(FeedbackKind.CLICK)
                            showThemeDialog = true
                        }
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        Icon(
                            imageVector = Icons.Rounded.Palette,
                            contentDescription = "Theme",
                            tint = Color(0xFFA78BFA),
                            modifier = Modifier.size(20.dp)
                        )
                    }
                }

                Surface(
                    shape = CircleShape,
                    color = SurfaceDark,
                    border = BorderStroke(1.dp, BorderSubtle),
                    modifier = Modifier
                        .size(38.dp)
                        .clickable {
                            performButtonFeedback(FeedbackKind.CLICK)
                            showSettingsDialog = true
                        }
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        Icon(
                            imageVector = Icons.Rounded.Settings,
                            contentDescription = "Settings",
                            tint = TextPrimary,
                            modifier = Modifier.size(20.dp)
                        )
                    }
                }
            }

            // --- Quick Launch Row ---
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                QuickPill(
                    label = "Stream",
                    subtitle = streamAppTitle,
                    modifier = Modifier.weight(1f),
                    onClick = {
                        performButtonFeedback(FeedbackKind.CLICK)
                        launchTvApp(streamAppId, streamAppTitle)
                    },
                    onLongClick = {
                        performButtonFeedback(FeedbackKind.STRONG)
                        openAppsDialog(slot = "stream")
                    },
                    iconContent = {
                        QuickAppIcon(appId = streamAppId, title = streamAppTitle)
                    }
                )
                QuickPill(
                    label = "Video",
                    subtitle = videoAppTitle,
                    modifier = Modifier.weight(1f),
                    onClick = {
                        performButtonFeedback(FeedbackKind.CLICK)
                        launchTvApp(videoAppId, videoAppTitle)
                    },
                    onLongClick = {
                        performButtonFeedback(FeedbackKind.STRONG)
                        openAppsDialog(slot = "video")
                    },
                    iconContent = {
                        QuickAppIcon(appId = videoAppId, title = videoAppTitle)
                    }
                )
                QuickPill(
                    label = "Apps",
                    subtitle = "Launcher",
                    modifier = Modifier.weight(1f),
                    onClick = {
                        performButtonFeedback(FeedbackKind.CLICK)
                        openAppsDialog(slot = null)
                    },
                    iconContent = {
                        AppsGridIcon(
                            tint = Color(0xFFA78BFA),
                            modifier = Modifier.size(20.dp)
                        )
                    }
                )
            }

            // --- Mode Toggle + Keyboard Row ---
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Surface(
                    shape = RoundedCornerShape(50),
                    color = SurfaceDark,
                    border = BorderStroke(1.dp, BorderSubtle),
                    modifier = Modifier.weight(1f)
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(3.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        val dpadSelected = activeMode == "D-Pad"
                        val touchSelected = activeMode == "Touch"
                        val cursorSelected = activeMode == "Cursor"

                        // D-Pad segment (text-only pill like reference design)
                        Surface(
                            shape = RoundedCornerShape(50),
                            color = if (dpadSelected) activeAccent else Color.Transparent,
                            modifier = Modifier
                                .weight(1f)
                                .clickable {
                                    performButtonFeedback(FeedbackKind.TICK)
                                    activeMode = "D-Pad"
                                    statusText = "D-Pad mode selected"
                                }
                        ) {
                            Box(
                                modifier = Modifier.padding(horizontal = 6.dp, vertical = 7.dp),
                                contentAlignment = Alignment.Center
                            ) {
                                Text(
                                    text = "D-Pad",
                                    color = if (dpadSelected) Color(0xFF0A0F0D) else TextMuted,
                                    fontSize = 11.sp,
                                    fontWeight = if (dpadSelected) FontWeight.Bold else FontWeight.Medium,
                                    maxLines = 1,
                                    softWrap = false
                                )
                            }
                        }

                        if (!dpadSelected && !touchSelected) {
                            Box(
                                modifier = Modifier
                                    .width(1.dp)
                                    .height(16.dp)
                                    .background(BorderSubtle)
                            )
                        }

                        // Touch segment
                        Surface(
                            shape = RoundedCornerShape(50),
                            color = if (touchSelected) activeAccent else Color.Transparent,
                            modifier = Modifier
                                .weight(1.1f)
                                .clickable {
                                    performButtonFeedback(FeedbackKind.TICK)
                                    activeMode = "Touch"
                                    statusText = "Touchpad: swipe to navigate, tap for OK"
                                }
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 4.dp, vertical = 7.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.Center
                            ) {
                                val tint = if (touchSelected) Color(0xFF0A0F0D) else TextMuted
                                Icon(
                                    imageVector = Icons.Rounded.TouchApp,
                                    contentDescription = "Touch",
                                    tint = tint,
                                    modifier = Modifier.size(13.dp)
                                )
                                Spacer(modifier = Modifier.width(3.dp))
                                Text(
                                    text = "Touch",
                                    color = tint,
                                    fontSize = 11.sp,
                                    fontWeight = if (touchSelected) FontWeight.Bold else FontWeight.Medium,
                                    maxLines = 1,
                                    softWrap = false
                                )
                            }
                        }

                        if (!touchSelected && !cursorSelected) {
                            Box(
                                modifier = Modifier
                                    .width(1.dp)
                                    .height(16.dp)
                                    .background(BorderSubtle)
                            )
                        }

                        // Cursor segment
                        Surface(
                            shape = RoundedCornerShape(50),
                            color = if (cursorSelected) activeAccent else Color.Transparent,
                            modifier = Modifier
                                .weight(1.15f)
                                .clickable {
                                    performButtonFeedback(FeedbackKind.TICK)
                                    activeMode = "Cursor"
                                    statusText = "Cursor: drag to move TV pointer, tap to click"
                                }
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 4.dp, vertical = 7.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.Center
                            ) {
                                val tint = if (cursorSelected) Color(0xFF0A0F0D) else TextMuted
                                CursorArrowIcon(
                                    tint = tint,
                                    modifier = Modifier.size(13.dp)
                                )
                                Spacer(modifier = Modifier.width(3.dp))
                                Text(
                                    text = "Cursor",
                                    color = tint,
                                    fontSize = 11.sp,
                                    fontWeight = if (cursorSelected) FontWeight.Bold else FontWeight.Medium,
                                    maxLines = 1,
                                    softWrap = false
                                )
                            }
                        }
                    }
                }

                Surface(
                    shape = RoundedCornerShape(50),
                    color = SurfaceDark,
                    border = BorderStroke(1.dp, Color(0xFFA78BFA).copy(alpha = 0.65f)),
                    modifier = Modifier.clickable {
                        performButtonFeedback(FeedbackKind.CLICK)
                        showKeyboardDialog = true
                    }
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 9.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(5.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Keyboard,
                            contentDescription = "Keyboard",
                            tint = Color(0xFFA78BFA),
                            modifier = Modifier.size(15.dp)
                        )
                        Text(
                            text = "Keyboard",
                            color = Color(0xFFA78BFA),
                            fontSize = 11.sp,
                            fontWeight = FontWeight.Medium,
                            maxLines = 1,
                            softWrap = false
                        )
                    }
                }
            }

            // --- Primary Navigation Area (D-Pad / Touch / Cursor) ---
            when (activeMode) {
                "Touch" -> {
                    TouchpadSurface(
                        activeAccent = activeAccent,
                        okAccent = okAccent,
                        glowBorder = glowBorder,
                        backlitEnabled = backlitEnabled,
                        glowAlpha = glowAlpha,
                        onInteractionChanged = { isPadInteracting = it },
                        onCommand = { cmd -> trigger(cmd) }
                    )
                }
                "Cursor" -> {
                    CursorTrackpadSurface(
                        activeTransport = activeTransport,
                        cursorSpeed = cursorSpeed,
                        activeAccent = activeAccent,
                        okAccent = okAccent,
                        glowBorder = glowBorder,
                        backlitEnabled = backlitEnabled,
                        glowAlpha = glowAlpha,
                        onInteractionChanged = { isPadInteracting = it },
                        onFeedback = { kind -> performButtonFeedback(kind) },
                        onStatus = { statusText = it }
                    )
                }
                else -> {
                    // Squircle Backlit D-Pad
                    Box(
                        contentAlignment = Alignment.Center,
                        modifier = Modifier
                            .padding(vertical = 4.dp)
                            .size(258.dp)
                            .shadow(
                                elevation = if (backlitEnabled) (18f * glowAlpha).dp else 0.dp,
                                shape = RoundedCornerShape(56.dp),
                                ambientColor = activeAccent,
                                spotColor = activeAccent
                            )
                            .clip(RoundedCornerShape(56.dp))
                            .background(SurfaceDark)
                            .border(2.dp, glowBorder, RoundedCornerShape(56.dp))
                    ) {
                        IconButton(
                            onClick = { trigger(RemoteCommand.UP) },
                            modifier = Modifier
                                .align(Alignment.TopCenter)
                                .padding(top = 12.dp)
                                .size(72.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.KeyboardArrowUp,
                                contentDescription = "Up",
                                tint = TextPrimary,
                                modifier = Modifier.size(34.dp)
                            )
                        }
                        IconButton(
                            onClick = { trigger(RemoteCommand.DOWN) },
                            modifier = Modifier
                                .align(Alignment.BottomCenter)
                                .padding(bottom = 12.dp)
                                .size(72.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.KeyboardArrowDown,
                                contentDescription = "Down",
                                tint = TextPrimary,
                                modifier = Modifier.size(34.dp)
                            )
                        }
                        IconButton(
                            onClick = { trigger(RemoteCommand.LEFT) },
                            modifier = Modifier
                                .align(Alignment.CenterStart)
                                .padding(start = 12.dp)
                                .size(72.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.KeyboardArrowLeft,
                                contentDescription = "Left",
                                tint = TextPrimary,
                                modifier = Modifier.size(34.dp)
                            )
                        }
                        IconButton(
                            onClick = { trigger(RemoteCommand.RIGHT) },
                            modifier = Modifier
                                .align(Alignment.CenterEnd)
                                .padding(end = 12.dp)
                                .size(72.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.KeyboardArrowRight,
                                contentDescription = "Right",
                                tint = TextPrimary,
                                modifier = Modifier.size(34.dp)
                            )
                        }

                        // Squircle OK Button
                        Surface(
                            shape = RoundedCornerShape(28.dp),
                            color = SurfaceElevated,
                            border = BorderStroke(2.dp, okBorder),
                            modifier = Modifier
                                .size(92.dp)
                                .shadow(
                                    elevation = if (backlitEnabled) (12f * glowAlpha).dp else 0.dp,
                                    shape = RoundedCornerShape(28.dp),
                                    ambientColor = okAccent,
                                    spotColor = okAccent
                                )
                                .clickable { trigger(RemoteCommand.OK) }
                        ) {
                            Box(contentAlignment = Alignment.Center) {
                                Text(
                                    text = "OK",
                                    color = TextPrimary,
                                    fontSize = 20.sp,
                                    fontWeight = FontWeight.Bold
                                )
                            }
                        }
                    }
                }
            }

            // --- Bottom Control Grid ---
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                // Vertical Volume Rocker
                Surface(
                    shape = RoundedCornerShape(30.dp),
                    color = SurfaceDark,
                    border = BorderStroke(1.5.dp, glowBorder.copy(alpha = 0.7f)),
                    modifier = Modifier
                        .width(60.dp)
                        .height(126.dp)
                ) {
                    Column(
                        modifier = Modifier.fillMaxSize(),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.SpaceEvenly
                    ) {
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .weight(1f)
                                .clickable { trigger(RemoteCommand.VOLUME_UP) },
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Add,
                                contentDescription = "Volume Up",
                                tint = TextPrimary,
                                modifier = Modifier.size(22.dp)
                            )
                        }
                        Icon(
                            imageVector = Icons.AutoMirrored.Rounded.VolumeUp,
                            contentDescription = "Volume",
                            tint = Color(0xFF2DD4BF),
                            modifier = Modifier.size(18.dp)
                        )
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .weight(1f)
                                .clickable { trigger(RemoteCommand.VOLUME_DOWN) },
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Remove,
                                contentDescription = "Volume Down",
                                tint = TextPrimary,
                                modifier = Modifier.size(22.dp)
                            )
                        }
                    }
                }

                // 2x3 Center Utility Grid
                Column(
                    modifier = Modifier.weight(1f),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        GridKey(Icons.AutoMirrored.Rounded.ArrowBack, "BACK", TextPrimary, Modifier.weight(1f)) { trigger(RemoteCommand.BACK) }
                        GridKey(Icons.Rounded.Home, "HOME", Color(0xFF38BDF8), Modifier.weight(1f)) { trigger(RemoteCommand.HOME) }
                        GridKey(Icons.Rounded.Menu, "MENU", TextPrimary, Modifier.weight(1f)) { trigger(RemoteCommand.MENU) }
                    }
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        GridKey(Icons.AutoMirrored.Rounded.VolumeOff, "MUTE", Color(0xFFFB923C), Modifier.weight(1f)) { trigger(RemoteCommand.MUTE) }
                        GridKey(Icons.AutoMirrored.Rounded.Input, "INPUT", Color(0xFFFBBF24), Modifier.weight(1f)) {
                            performButtonFeedback(FeedbackKind.CLICK)
                            openInputsDialog()
                        }
                        GridKey(Icons.Rounded.Cast, "CAST", Color(0xFF2DD4BF), Modifier.weight(1f)) {
                            performButtonFeedback(FeedbackKind.CLICK)
                            openCastOrScreenShare()
                        }
                    }
                }

                // Vertical Channel Rocker
                Surface(
                    shape = RoundedCornerShape(30.dp),
                    color = SurfaceDark,
                    border = BorderStroke(1.dp, BorderSubtle),
                    modifier = Modifier
                        .width(60.dp)
                        .height(126.dp)
                ) {
                    Column(
                        modifier = Modifier.fillMaxSize(),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.SpaceEvenly
                    ) {
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .weight(1f)
                                .clickable { trigger(RemoteCommand.CHANNEL_UP) },
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.KeyboardArrowUp,
                                contentDescription = "Channel Up",
                                tint = TextPrimary,
                                modifier = Modifier.size(24.dp)
                            )
                        }
                        Text("CH", color = TextMuted, fontSize = 11.sp, fontWeight = FontWeight.SemiBold)
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .weight(1f)
                                .clickable { trigger(RemoteCommand.CHANNEL_DOWN) },
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.KeyboardArrowDown,
                                contentDescription = "Channel Down",
                                tint = TextPrimary,
                                modifier = Modifier.size(24.dp)
                            )
                        }
                    }
                }
            }

            // --- Media Playback Row ---
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                MediaPill(Icons.Rounded.FastRewind, "Rewind", TextPrimary, Modifier.weight(1f)) { trigger(RemoteCommand.REWIND) }
                MediaPill(Icons.Rounded.PlayArrow, "Play", Color(0xFF4ADE80), Modifier.weight(1f)) { trigger(RemoteCommand.PLAY) }
                MediaPill(Icons.Rounded.Pause, "Pause", Color(0xFF4ADE80), Modifier.weight(1f)) { trigger(RemoteCommand.PAUSE) }
                MediaPill(Icons.Rounded.FastForward, "Fast-forward", TextPrimary, Modifier.weight(1f)) { trigger(RemoteCommand.FAST_FORWARD) }
            }

            // --- Status Pill ---
            Surface(
                shape = RoundedCornerShape(50),
                color = SurfaceDark,
                border = BorderStroke(1.dp, BorderSubtle)
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Box(
                        modifier = Modifier
                            .size(8.dp)
                            .clip(CircleShape)
                            .background(activeAccent)
                    )
                    Text(
                        text = statusText,
                        color = TextMuted,
                        fontSize = 12.sp,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
        }
    }

    // --- App & TV Settings Dialog ---
    if (showSettingsDialog) {
        AlertDialog(
            onDismissRequest = { showSettingsDialog = false },
            containerColor = SurfaceDark,
            titleContentColor = TextPrimary,
            textContentColor = TextMuted,
            title = { Text("Remote Settings") },
            text = {
                Column(
                    modifier = Modifier.verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(14.dp)
                ) {
                    Text("Connection Transport", color = TextPrimary, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
                    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        transports.forEach { transport ->
                            val isSelected = transport == activeTransport
                            Surface(
                                shape = RoundedCornerShape(12.dp),
                                color = if (isSelected) SurfaceElevated else BgDark,
                                border = BorderStroke(
                                    width = if (isSelected) 1.5.dp else 1.dp,
                                    color = if (isSelected) activeAccent else BorderSubtle
                                ),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clickable {
                                        activeTransport = transport
                                        when (transport) {
                                            is WifiRemoteTransport -> {
                                                activePlatform = TvPlatform.WEBOS
                                                themePrefs.edit().putString("active_platform", TvPlatform.WEBOS.name).apply()
                                                tvIp = transport.host
                                                tvName = transport.tvName
                                            }
                                            is AndroidTvRemoteTransport -> {
                                                activePlatform = TvPlatform.ANDROID_TV
                                                themePrefs.edit().putString("active_platform", TvPlatform.ANDROID_TV.name).apply()
                                                tvIp = transport.host
                                                tvName = transport.tvName
                                            }
                                        }
                                        statusText = "Switched to ${transport.name}"
                                    }
                            ) {
                                Row(
                                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.SpaceBetween
                                ) {
                                    Text(transport.name, color = TextPrimary, fontSize = 14.sp)
                                    Text(
                                        text = when {
                                            isSelected -> "Active"
                                            transport.isAvailable -> "Available"
                                            else -> "Unavailable"
                                        },
                                        color = if (isSelected) activeAccent else TextMuted,
                                        fontSize = 12.sp
                                    )
                                }
                            }
                        }
                    }

                    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Text(
                            text = "Cursor Speed: ${"%.1f".format(cursorSpeed)}x",
                            color = TextPrimary,
                            fontSize = 13.sp
                        )
                        Slider(
                            value = cursorSpeed,
                            onValueChange = {
                                cursorSpeed = it
                                themePrefs.edit().putFloat("cursor_speed", it).apply()
                            },
                            valueRange = 0.5f..3.0f
                        )
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text("Button Vibration", color = TextPrimary, fontSize = 13.sp, fontWeight = FontWeight.Medium)
                        Switch(
                            checked = hapticEnabled,
                            onCheckedChange = {
                                hapticEnabled = it
                                themePrefs.edit().putBoolean("haptic_enabled", it).apply()
                                if (it) performButtonFeedback(FeedbackKind.CLICK)
                            }
                        )
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text("Button Click Sound", color = TextPrimary, fontSize = 13.sp, fontWeight = FontWeight.Medium)
                            Text("Plays only when phone sound is on", color = TextMuted, fontSize = 11.sp)
                        }
                        Switch(
                            checked = soundEnabled,
                            onCheckedChange = {
                                soundEnabled = it
                                themePrefs.edit().putBoolean("sound_enabled", it).apply()
                                if (it) performButtonFeedback(FeedbackKind.CLICK)
                            }
                        )
                    }

                    HorizontalDivider(color = BorderSubtle)

                    if (activeTransport is WifiRemoteTransport && tvIp.isNotBlank()) {
                        val savedMac = remember(showSettingsDialog, tvIp) {
                            webOsTransport?.getSavedMacs(tvIp)?.firstOrNull() ?: ""
                        }
                        var macInput by remember(savedMac) { mutableStateOf(savedMac) }
                        var macError by remember { mutableStateOf<String?>(null) }

                        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            Text(
                                text = "Wake-on-LAN MAC (Power On)",
                                color = TextPrimary,
                                fontSize = 13.sp,
                                fontWeight = FontWeight.Medium
                            )
                            Text(
                                text = if (savedMac.isNotBlank()) {
                                    "Auto-detected from TV ($savedMac)"
                                } else {
                                    "Auto-detected once connected, or enter manually"
                                },
                                color = TextMuted,
                                fontSize = 11.sp
                            )
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                OutlinedTextField(
                                    value = macInput,
                                    onValueChange = {
                                        macInput = it.uppercase()
                                        macError = null
                                    },
                                    label = { Text("AA:BB:CC:DD:EE:FF") },
                                    singleLine = true,
                                    isError = macError != null,
                                    colors = darkTextFieldColors(activeAccent),
                                    modifier = Modifier.weight(1f)
                                )
                                TextButton(
                                    onClick = {
                                        webOsTransport?.setManualMac(macInput, tvIp)
                                            ?.onSuccess {
                                                statusText = "Saved Wake-on-LAN MAC"
                                                macError = null
                                            }
                                            ?.onFailure { err ->
                                                macError = err.message
                                            }
                                    }
                                ) {
                                    Text("Save", color = activeAccent, fontWeight = FontWeight.SemiBold)
                                }
                            }
                            if (macError != null) {
                                Text(macError ?: "", color = Color(0xFFF87171), fontSize = 11.sp)
                            }
                        }

                        HorizontalDivider(color = BorderSubtle)
                    }

                    OutlinedButton(
                        onClick = {
                            showSettingsDialog = false
                            openTvScanDialog()
                        },
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text(
                            text = if (tvIp.isNotBlank()) "Find / Change TV ($tvIp)" else "Find TV on Wi-Fi",
                            color = TextPrimary
                        )
                    }

                    OutlinedButton(
                        onClick = {
                            showSettingsDialog = false
                            showThemeDialog = true
                        },
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text("Button Backlit Colors", color = TextPrimary)
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        OutlinedButton(
                            onClick = {
                                showSettingsDialog = false
                                openAppsDialog(slot = "stream")
                            },
                            modifier = Modifier.weight(1f),
                            contentPadding = PaddingValues(horizontal = 8.dp, vertical = 8.dp)
                        ) {
                            Text(
                                text = "Quick 1: $streamAppTitle",
                                color = TextPrimary,
                                fontSize = 11.sp,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                        OutlinedButton(
                            onClick = {
                                showSettingsDialog = false
                                openAppsDialog(slot = "video")
                            },
                            modifier = Modifier.weight(1f),
                            contentPadding = PaddingValues(horizontal = 8.dp, vertical = 8.dp)
                        ) {
                            Text(
                                text = "Quick 2: $videoAppTitle",
                                color = TextPrimary,
                                fontSize = 11.sp,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }

                    OutlinedButton(
                        onClick = {
                            showSettingsDialog = false
                            launchTvApp("com.palm.app.settings", "TV Settings")
                        },
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text("Open LG TV Settings", color = TextPrimary)
                    }

                    OutlinedButton(
                        onClick = {
                            when (val transport = activeTransport) {
                                is WifiRemoteTransport -> {
                                    showSettingsDialog = false
                                    if (transport.host.isBlank()) {
                                        openTvScanDialog()
                                    } else {
                                        scope.launch {
                                            transport.clearPairing()
                                            beginWebOsPairing(transport.host, tvName.ifBlank { "LG webOS TV" })
                                        }
                                    }
                                }
                                is AndroidTvRemoteTransport -> {
                                    showSettingsDialog = false
                                    if (transport.host.isBlank()) {
                                        openTvScanDialog()
                                    } else {
                                        scope.launch {
                                            transport.resetPairing()
                                            beginAndroidTvPairing(transport.host, tvName.ifBlank { "Android TV" })
                                        }
                                    }
                                }
                                else -> statusText = "Re-pair is only for Wi-Fi TVs"
                            }
                        },
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text("Re-pair TV (Refresh Permissions)", color = okAccent)
                    }

                    HorizontalDivider(color = BorderSubtle)

                    OutlinedButton(
                        onClick = {
                            showSettingsDialog = false
                            tutorialStep = 0
                            showTutorialDialog = true
                        },
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text("Quick Setup Tutorial", color = TextPrimary)
                    }

                    OutlinedButton(
                        onClick = {
                            showSettingsDialog = false
                            showSupportDialog = true
                        },
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text("Help & Support", color = activeAccent)
                    }
                }
            },
            confirmButton = {
                Button(
                    onClick = { showSettingsDialog = false },
                    colors = ButtonDefaults.buttonColors(containerColor = activeAccent, contentColor = BgDark)
                ) {
                    Text("Done", fontWeight = FontWeight.Bold)
                }
            }
        )
    }

    // --- Help & Support Dialog ---
    if (showSupportDialog) {
        AlertDialog(
            onDismissRequest = { showSupportDialog = false },
            containerColor = SurfaceDark,
            titleContentColor = TextPrimary,
            textContentColor = TextMuted,
            title = { Text("Help & Support") },
            text = {
                Column(
                    modifier = Modifier.verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    Text(
                        text = "TV Not Showing Up?",
                        color = TextPrimary,
                        fontSize = 14.sp,
                        fontWeight = FontWeight.SemiBold
                    )
                    Text(
                        text = "• Make sure your phone and TV are on the same home Wi-Fi (not mobile data or Guest Wi-Fi).\n" +
                            "• Temporarily turn off any VPN on your phone — VPNs block local-network TV discovery.\n" +
                            "• Make sure your TV is turned on (most TVs sleep their Wi-Fi when powered off).",
                        color = TextMuted,
                        fontSize = 12.sp,
                        lineHeight = 18.sp
                    )

                    HorizontalDivider(color = BorderSubtle)

                    Text(
                        text = "LG webOS Setup",
                        color = TextPrimary,
                        fontSize = 14.sp,
                        fontWeight = FontWeight.SemiBold
                    )
                    Text(
                        text = "• On your LG TV, enable: Settings → General → Devices → External Devices → LG Connect Apps.\n" +
                            "• To power your LG TV back ON over Wi-Fi, enable: TV On With Mobile → Turn On via Wi-Fi (CloverPad auto-saves your TV's Wake-on-LAN MAC address once connected).\n" +
                            "• Remote-free pairing: CloverPad automatically requests an 8-digit on-screen PIN so you can pair directly from your phone without a physical LG remote.\n" +
                            "• Older LG TV showing a Yes/No prompt instead? Plug in any standard USB mouse to click Yes once, or use the small physical joystick button hidden under the LG logo on the bottom bezel of your TV.\n" +
                            "• If Apps or Inputs don't load, tap Settings → Re-pair TV to refresh permissions.",
                        color = TextMuted,
                        fontSize = 12.sp,
                        lineHeight = 18.sp
                    )

                    HorizontalDivider(color = BorderSubtle)

                    Text(
                        text = "Android TV / Google TV Setup",
                        color = TextPrimary,
                        fontSize = 14.sp,
                        fontWeight = FontWeight.SemiBold
                    )
                    Text(
                        text = "• Remote-free pairing: Tap your TV in Find Nearby TVs and type the 6-character code shown on screen into your phone (no physical TV remote needed).\n" +
                            "• If the code doesn't appear, make sure \"Android TV Remote Service\" is enabled on your TV.\n" +
                            "• Use D-Pad or Touch mode for Android TV (Magic Cursor is for LG webOS).",
                        color = TextMuted,
                        fontSize = 12.sp,
                        lineHeight = 18.sp
                    )

                    HorizontalDivider(color = BorderSubtle)

                    Text(
                        text = "Privacy",
                        color = TextPrimary,
                        fontSize = 14.sp,
                        fontWeight = FontWeight.SemiBold
                    )
                    Text(
                        text = "CloverPad communicates 100% locally over your Wi-Fi network. No ads, no analytics, and TV pairing keys never leave your phone.",
                        color = TextMuted,
                        fontSize = 12.sp,
                        lineHeight = 18.sp
                    )

                    OutlinedButton(
                        onClick = {
                            val mailIntent = Intent(Intent.ACTION_SENDTO).apply {
                                data = Uri.parse("mailto:")
                                putExtra(Intent.EXTRA_EMAIL, arrayOf(SUPPORT_EMAIL))
                                putExtra(Intent.EXTRA_SUBJECT, "$APP_VERSION_LABEL Support")
                                putExtra(
                                    Intent.EXTRA_TEXT,
                                    "Device: ${Build.MANUFACTURER} ${Build.MODEL} (Android ${Build.VERSION.RELEASE})\n" +
                                        "Active Platform: ${activePlatform.displayName}\n\n" +
                                        "How can we help?\n"
                                )
                            }
                            try {
                                context.startActivity(mailIntent)
                            } catch (_: Exception) {
                                statusText = "Contact us at $SUPPORT_EMAIL"
                            }
                        },
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Email,
                            contentDescription = null,
                            tint = activeAccent,
                            modifier = Modifier.size(16.dp)
                        )
                        Spacer(modifier = Modifier.width(8.dp))
                        Text("Contact Support", color = activeAccent)
                    }

                    OutlinedButton(
                        onClick = {
                            showSupportDialog = false
                            tutorialStep = 0
                            showTutorialDialog = true
                        },
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text("Replay Quick Tutorial", color = TextPrimary)
                    }

                    Text(
                        text = "$APP_VERSION_LABEL • $SUPPORT_EMAIL",
                        color = TextMuted.copy(alpha = 0.7f),
                        fontSize = 11.sp
                    )
                }
            },
            confirmButton = {
                Button(
                    onClick = { showSupportDialog = false },
                    colors = ButtonDefaults.buttonColors(containerColor = activeAccent, contentColor = BgDark)
                ) {
                    Text("Close", fontWeight = FontWeight.Bold)
                }
            }
        )
    }

    // --- First-Launch Interactive Quick Tutorial ---
    if (showTutorialDialog) {
        fun dismissTutorial() {
            resumeTutorialAtStep = null
            themePrefs.edit().putBoolean("has_seen_tutorial", true).apply()
            showTutorialDialog = false
        }

        val stepIcon = when (tutorialStep) {
            0 -> Icons.Rounded.AutoAwesome
            1 -> Icons.Rounded.Wifi
            2 -> Icons.Rounded.Apps
            else -> Icons.Rounded.Palette
        }
        val stepTitle = when (tutorialStep) {
            0 -> "Welcome to CloverPad"
            1 -> "1. Connect to Your TV"
            2 -> "2. Quick Action Apps"
            else -> "3. Customize Colors & Modes"
        }

        AlertDialog(
            onDismissRequest = { dismissTutorial() },
            containerColor = SurfaceDark,
            titleContentColor = TextPrimary,
            textContentColor = TextMuted,
            title = {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Icon(
                        imageVector = stepIcon,
                        contentDescription = null,
                        tint = activeAccent,
                        modifier = Modifier.size(24.dp)
                    )
                    Text(stepTitle, fontSize = 18.sp, fontWeight = FontWeight.SemiBold)
                }
            },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    when (tutorialStep) {
                        0 -> {
                            Text(
                                text = "Control your LG webOS or Android TV directly over your home Wi-Fi with backlit buttons, haptics, and zero cloud tracking.",
                                color = TextMuted,
                                fontSize = 13.sp,
                                lineHeight = 19.sp
                            )
                            Surface(
                                shape = RoundedCornerShape(12.dp),
                                color = BgDark,
                                border = BorderStroke(1.dp, activeAccent.copy(alpha = 0.55f)),
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Row(
                                    modifier = Modifier.padding(12.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                                ) {
                                    Box(
                                        modifier = Modifier
                                            .size(16.dp)
                                            .clip(CircleShape)
                                            .background(activeAccent)
                                    )
                                    Box(
                                        modifier = Modifier
                                            .size(12.dp)
                                            .clip(CircleShape)
                                            .background(okAccent)
                                    )
                                    Column {
                                        Text(
                                            text = if (seasonalPreset.isHoliday) {
                                                "Holiday Theme Active: ${seasonalPreset.name}"
                                            } else {
                                                "Active Theme: ${preset.name}"
                                            },
                                            color = TextPrimary,
                                            fontSize = 13.sp,
                                            fontWeight = FontWeight.Medium
                                        )
                                        Text(
                                            text = "Colors automatically update for major holidays — or pick your own anytime.",
                                            color = TextMuted,
                                            fontSize = 11.sp
                                        )
                                    }
                                }
                            }
                        }
                        1 -> {
                            Text(
                                text = "• Tap the top bar (TV name / Wi-Fi pill) to scan your Wi-Fi for nearby LG webOS and Android TVs.\n" +
                                    "• No TV remote needed: Both LG webOS (8-digit PIN) and Android TV (6-character PIN) display a code on screen that you type right into CloverPad.\n" +
                                    "• Older LG TVs that ask for Yes/No can also be approved with a USB mouse or the button under the LG logo.",
                                color = TextMuted,
                                fontSize = 13.sp,
                                lineHeight = 19.sp
                            )
                            OutlinedButton(
                                onClick = {
                                    performButtonFeedback(FeedbackKind.CLICK)
                                    resumeTutorialAtStep = 2
                                    showTutorialDialog = false
                                    openTvScanDialog()
                                },
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.Wifi,
                                    contentDescription = null,
                                    tint = activeAccent,
                                    modifier = Modifier.size(16.dp)
                                )
                                Spacer(modifier = Modifier.width(8.dp))
                                Text("Scan for TV Now", color = activeAccent)
                            }
                        }
                        2 -> {
                            Text(
                                text = "Prefer Disney+, Prime Video, Hulu, or Plex instead of Netflix & YouTube? Customize your two quick-launch buttons right now — or long-press them anytime later.",
                                color = TextMuted,
                                fontSize = 13.sp,
                                lineHeight = 19.sp
                            )
                            Surface(
                                shape = RoundedCornerShape(12.dp),
                                color = BgDark,
                                border = BorderStroke(1.dp, BorderSubtle),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clickable {
                                        performButtonFeedback(FeedbackKind.CLICK)
                                        resumeTutorialAtStep = 2
                                        showTutorialDialog = false
                                        openAppsDialog(slot = "stream")
                                    }
                            ) {
                                Row(
                                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 11.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                                ) {
                                    QuickAppIcon(appId = streamAppId, title = streamAppTitle)
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text("Quick Button 1 (Stream)", color = TextMuted, fontSize = 11.sp)
                                        Text(
                                            text = streamAppTitle,
                                            color = TextPrimary,
                                            fontSize = 14.sp,
                                            fontWeight = FontWeight.SemiBold,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                    }
                                    Text("Change", color = activeAccent, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                                }
                            }
                            Surface(
                                shape = RoundedCornerShape(12.dp),
                                color = BgDark,
                                border = BorderStroke(1.dp, BorderSubtle),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clickable {
                                        performButtonFeedback(FeedbackKind.CLICK)
                                        resumeTutorialAtStep = 2
                                        showTutorialDialog = false
                                        openAppsDialog(slot = "video")
                                    }
                            ) {
                                Row(
                                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 11.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                                ) {
                                    QuickAppIcon(appId = videoAppId, title = videoAppTitle)
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text("Quick Button 2 (Video)", color = TextMuted, fontSize = 11.sp)
                                        Text(
                                            text = videoAppTitle,
                                            color = TextPrimary,
                                            fontSize = 14.sp,
                                            fontWeight = FontWeight.SemiBold,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                    }
                                    Text("Change", color = activeAccent, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                                }
                            }
                        }
                        else -> {
                            Text(
                                text = "• Tap the Palette icon in the top right to choose Holiday or Classic glow colors, adjust brightness, or toggle Auto Holiday Themes.\n" +
                                    "• Switch between D-Pad, Touch swipe pad, and Magic Cursor anytime.\n" +
                                    "• Visit Settings (⚙) anytime to tweak haptics, sound, or replay this guide.",
                                color = TextMuted,
                                fontSize = 13.sp,
                                lineHeight = 19.sp
                            )
                            OutlinedButton(
                                onClick = {
                                    dismissTutorial()
                                    showThemeDialog = true
                                },
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.Palette,
                                    contentDescription = null,
                                    tint = Color(0xFFA78BFA),
                                    modifier = Modifier.size(16.dp)
                                )
                                Spacer(modifier = Modifier.width(8.dp))
                                Text("Browse Backlit Colors", color = TextPrimary)
                            }
                        }
                    }

                    // Step indicator dots
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(top = 4.dp),
                        horizontalArrangement = Arrangement.Center,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        repeat(4) { index ->
                            val isCurrent = index == tutorialStep
                            Box(
                                modifier = Modifier
                                    .padding(horizontal = 4.dp)
                                    .size(if (isCurrent) 10.dp else 7.dp)
                                    .clip(CircleShape)
                                    .background(if (isCurrent) activeAccent else BorderSubtle)
                            )
                        }
                    }
                }
            },
            confirmButton = {
                Button(
                    onClick = {
                        performButtonFeedback(FeedbackKind.CLICK)
                        if (tutorialStep < 3) {
                            tutorialStep++
                        } else {
                            dismissTutorial()
                        }
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = activeAccent, contentColor = BgDark)
                ) {
                    Text(if (tutorialStep < 3) "Next" else "Get Started", fontWeight = FontWeight.Bold)
                }
            },
            dismissButton = {
                if (tutorialStep > 0) {
                    TextButton(onClick = { tutorialStep-- }) {
                        Text("Back", color = TextMuted)
                    }
                } else {
                    TextButton(onClick = { dismissTutorial() }) {
                        Text("Skip", color = TextMuted)
                    }
                }
            }
        )
    }

    // --- In-App TV Apps Launcher Dialog ---
    if (showAppsDialog) {
        val filteredApps = remember(tvApps, appSearchQuery) {
            if (appSearchQuery.isBlank()) tvApps
            else tvApps.filter {
                it.title.contains(appSearchQuery, ignoreCase = true) ||
                    it.id.contains(appSearchQuery, ignoreCase = true)
            }
        }
        val dialogTitle = when (assignShortcutSlot) {
            "stream" -> "Choose App for Stream Button"
            "video" -> "Choose App for Video Button"
            else -> "TV Apps"
        }

        AlertDialog(
            onDismissRequest = {
                showAppsDialog = false
                assignShortcutSlot = null
            },
            containerColor = SurfaceDark,
            titleContentColor = TextPrimary,
            textContentColor = TextMuted,
            title = { Text(dialogTitle) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    OutlinedTextField(
                        value = appSearchQuery,
                        onValueChange = { appSearchQuery = it },
                        label = { Text("Search apps") },
                        singleLine = true,
                        colors = darkTextFieldColors(activeAccent),
                        modifier = Modifier.fillMaxWidth()
                    )

                    if (isLoadingApps) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            CircularProgressIndicator(
                                modifier = Modifier.size(18.dp),
                                strokeWidth = 2.dp,
                                color = activeAccent
                            )
                            Text("Loading apps from TV...", color = TextMuted, fontSize = 12.sp)
                        }
                    } else if (appsLoadNote != null) {
                        Text(appsLoadNote ?: "", color = TextMuted, fontSize = 12.sp)
                    }

                    if (assignShortcutSlot == null) {
                        Text(
                            text = "Tip: Long-press Stream or Video to reassign its app.",
                            color = TextMuted,
                            fontSize = 11.sp
                        )
                    }

                    LazyColumn(
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(max = 280.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        items(filteredApps, key = { it.id }) { app ->
                            Surface(
                                shape = RoundedCornerShape(12.dp),
                                color = BgDark,
                                border = BorderStroke(1.dp, BorderSubtle),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clickable {
                                        when (assignShortcutSlot) {
                                            "stream" -> {
                                                streamAppId = app.id
                                                streamAppTitle = app.title
                                                themePrefs.edit()
                                                    .putString("stream_app_id", app.id)
                                                    .putString("stream_app_title", app.title)
                                                    .apply()
                                                statusText = "Stream button set to ${app.title}"
                                            }
                                            "video" -> {
                                                videoAppId = app.id
                                                videoAppTitle = app.title
                                                themePrefs.edit()
                                                    .putString("video_app_id", app.id)
                                                    .putString("video_app_title", app.title)
                                                    .apply()
                                                statusText = "Video button set to ${app.title}"
                                            }
                                            else -> {
                                                launchTvApp(app.id, app.title)
                                            }
                                        }
                                        showAppsDialog = false
                                        assignShortcutSlot = null
                                    }
                            ) {
                                Row(
                                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                                ) {
                                    Box(
                                        modifier = Modifier.width(26.dp),
                                        contentAlignment = Alignment.Center
                                    ) {
                                        QuickAppIcon(
                                            appId = app.id,
                                            title = app.title,
                                            iconColorHex = app.iconColor
                                        )
                                    }
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text(
                                            text = app.title,
                                            color = TextPrimary,
                                            fontSize = 14.sp,
                                            fontWeight = FontWeight.Medium,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                        Text(
                                            text = app.id,
                                            color = TextMuted,
                                            fontSize = 11.sp,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                    }
                                    if (assignShortcutSlot != null) {
                                        Text(
                                            text = "Select",
                                            color = activeAccent,
                                            fontSize = 13.sp,
                                            fontWeight = FontWeight.SemiBold
                                        )
                                    } else {
                                        Icon(
                                            imageVector = Icons.Rounded.PlayArrow,
                                            contentDescription = "Launch ${app.title}",
                                            tint = activeAccent,
                                            modifier = Modifier.size(20.dp)
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { loadTvApps() }) {
                    Text("Refresh", color = activeAccent)
                }
            },
            dismissButton = {
                TextButton(onClick = {
                    showAppsDialog = false
                    assignShortcutSlot = null
                }) {
                    Text("Close", color = TextMuted)
                }
            }
        )
    }

    // --- In-App TV Input Source Picker Dialog ---
    if (showInputsDialog) {
        AlertDialog(
            onDismissRequest = { showInputsDialog = false },
            containerColor = SurfaceDark,
            titleContentColor = TextPrimary,
            textContentColor = TextMuted,
            title = { Text("Select TV Input") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    if (isLoadingInputs) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            CircularProgressIndicator(
                                modifier = Modifier.size(18.dp),
                                strokeWidth = 2.dp,
                                color = activeAccent
                            )
                            Text("Loading inputs from TV...", color = TextMuted, fontSize = 12.sp)
                        }
                    } else if (inputsLoadNote != null) {
                        Text(inputsLoadNote ?: "", color = TextMuted, fontSize = 12.sp)
                    }

                    LazyColumn(
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(max = 260.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        items(tvInputs, key = { it.id }) { input ->
                            Surface(
                                shape = RoundedCornerShape(12.dp),
                                color = BgDark,
                                border = BorderStroke(
                                    1.dp,
                                    if (input.connected) activeAccent.copy(alpha = 0.6f) else BorderSubtle
                                ),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clickable {
                                        val wifi = activeTransport as? WifiRemoteTransport
                                        if (wifi == null) {
                                            statusText = "Input switching requires Wi-Fi"
                                        } else {
                                            scope.launch {
                                                statusText = "Switching to ${input.label}..."
                                                val result = if (input.id == "LIVE_TV") {
                                                    wifi.launchApp(input.appId)
                                                } else {
                                                    wifi.switchInput(input.id, input.appId)
                                                }
                                                result
                                                    .onSuccess { statusText = "Switched input to ${input.label}" }
                                                    .onFailure { statusText = "Input error: ${it.message}" }
                                            }
                                        }
                                        showInputsDialog = false
                                    }
                            ) {
                                Row(
                                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 12.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.SpaceBetween
                                ) {
                                    Row(
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                                    ) {
                                        Box(
                                            modifier = Modifier
                                                .size(8.dp)
                                                .clip(CircleShape)
                                                .background(if (input.connected) activeAccent else BorderSubtle)
                                        )
                                        Text(
                                            text = input.label,
                                            color = TextPrimary,
                                            fontSize = 14.sp,
                                            fontWeight = FontWeight.Medium
                                        )
                                    }
                                    Text(
                                        text = if (input.connected) "Connected" else input.id,
                                        color = if (input.connected) activeAccent else TextMuted,
                                        fontSize = 11.sp
                                    )
                                }
                            }
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = {
                    showInputsDialog = false
                    trigger(RemoteCommand.INPUT)
                }) {
                    Text("TV Input Hub", color = okAccent)
                }
            },
            dismissButton = {
                TextButton(onClick = { showInputsDialog = false }) {
                    Text("Close", color = TextMuted)
                }
            }
        )
    }

    // --- Backlit Color Picker Dialog ---
    if (showThemeDialog) {
        val holidayPresets = remember { BACKLIT_PRESETS.filter { it.isHoliday } }
        val classicPresets = remember { BACKLIT_PRESETS.filter { !it.isHoliday } }

        AlertDialog(
            onDismissRequest = { showThemeDialog = false },
            containerColor = SurfaceDark,
            titleContentColor = TextPrimary,
            textContentColor = TextMuted,
            title = { Text("Button Backlit Colors") },
            text = {
                Column(
                    modifier = Modifier.verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text("Backlit Glow", color = TextPrimary, fontWeight = FontWeight.Medium)
                        Switch(
                            checked = backlitEnabled,
                            onCheckedChange = {
                                backlitEnabled = it
                                themePrefs.edit().putBoolean("backlit_enabled", it).apply()
                            }
                        )
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text("Auto Holiday Theme", color = TextPrimary, fontWeight = FontWeight.Medium)
                            Text(
                                text = "Today: ${seasonalPreset.name}",
                                color = TextMuted,
                                fontSize = 11.sp
                            )
                        }
                        Switch(
                            checked = autoHolidayTheme,
                            onCheckedChange = { enabled ->
                                autoHolidayTheme = enabled
                                themePrefs.edit().putBoolean("auto_holiday_theme", enabled).apply()
                                if (enabled) {
                                    selectedPresetId = seasonalPresetId
                                    themePrefs.edit().putString("preset_id", seasonalPresetId).apply()
                                }
                            }
                        )
                    }

                    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Text(
                            text = "Brightness: ${(backlitIntensity * 100).toInt()}%",
                            color = TextPrimary,
                            fontSize = 13.sp
                        )
                        Slider(
                            value = backlitIntensity,
                            onValueChange = {
                                backlitIntensity = it
                                themePrefs.edit().putFloat("backlit_intensity", it).apply()
                            },
                            valueRange = 0.2f..1f,
                            enabled = backlitEnabled
                        )
                    }

                    Text("Holiday Themes", color = TextPrimary, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)

                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        holidayPresets.forEach { item ->
                            val isSelected = item.id == effectivePresetId
                            Surface(
                                shape = RoundedCornerShape(14.dp),
                                color = if (isSelected) SurfaceElevated else BgDark,
                                border = BorderStroke(
                                    width = if (isSelected) 2.dp else 1.dp,
                                    color = if (isSelected) item.primary else BorderSubtle
                                ),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clickable {
                                        performButtonFeedback(FeedbackKind.TICK)
                                        autoHolidayTheme = false
                                        selectedPresetId = item.id
                                        themePrefs.edit()
                                            .putBoolean("auto_holiday_theme", false)
                                            .putString("preset_id", item.id)
                                            .apply()
                                    }
                            ) {
                                Row(
                                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                                ) {
                                    Box(
                                        modifier = Modifier
                                            .size(20.dp)
                                            .clip(CircleShape)
                                            .background(item.primary)
                                    )
                                    Box(
                                        modifier = Modifier
                                            .size(14.dp)
                                            .clip(CircleShape)
                                            .background(item.secondary)
                                    )
                                    Text(
                                        text = item.name,
                                        color = TextPrimary,
                                        fontSize = 14.sp,
                                        modifier = Modifier.weight(1f)
                                    )
                                    if (isSelected) {
                                        Icon(
                                            imageVector = Icons.Rounded.Check,
                                            contentDescription = "Selected",
                                            tint = item.primary,
                                            modifier = Modifier.size(18.dp)
                                        )
                                    }
                                }
                            }
                        }
                    }

                    Text("Classic Themes", color = TextPrimary, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)

                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        classicPresets.forEach { item ->
                            val isSelected = item.id == effectivePresetId
                            Surface(
                                shape = RoundedCornerShape(14.dp),
                                color = if (isSelected) SurfaceElevated else BgDark,
                                border = BorderStroke(
                                    width = if (isSelected) 2.dp else 1.dp,
                                    color = if (isSelected) item.primary else BorderSubtle
                                ),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clickable {
                                        performButtonFeedback(FeedbackKind.TICK)
                                        autoHolidayTheme = false
                                        selectedPresetId = item.id
                                        themePrefs.edit()
                                            .putBoolean("auto_holiday_theme", false)
                                            .putString("preset_id", item.id)
                                            .apply()
                                    }
                            ) {
                                Row(
                                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                                ) {
                                    Box(
                                        modifier = Modifier
                                            .size(20.dp)
                                            .clip(CircleShape)
                                            .background(item.primary)
                                    )
                                    Box(
                                        modifier = Modifier
                                            .size(14.dp)
                                            .clip(CircleShape)
                                            .background(item.secondary)
                                    )
                                    Text(
                                        text = item.name,
                                        color = TextPrimary,
                                        fontSize = 14.sp,
                                        modifier = Modifier.weight(1f)
                                    )
                                    if (isSelected) {
                                        Icon(
                                            imageVector = Icons.Rounded.Check,
                                            contentDescription = "Selected",
                                            tint = item.primary,
                                            modifier = Modifier.size(18.dp)
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            },
            confirmButton = {
                Button(
                    onClick = { showThemeDialog = false },
                    colors = ButtonDefaults.buttonColors(containerColor = activeAccent, contentColor = BgDark)
                ) {
                    Text("Done", fontWeight = FontWeight.Bold)
                }
            }
        )
    }

    // --- Keyboard Input Dialog ---
    if (showKeyboardDialog) {
        AlertDialog(
            onDismissRequest = { showKeyboardDialog = false },
            containerColor = SurfaceDark,
            titleContentColor = TextPrimary,
            title = { Text("Type on TV") },
            text = {
                OutlinedTextField(
                    value = tvTextInput,
                    onValueChange = { tvTextInput = it },
                    label = { Text("Search / text") },
                    singleLine = true,
                    colors = darkTextFieldColors(activeAccent),
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Send),
                    keyboardActions = KeyboardActions(onSend = { submitTvText() })
                )
            },
            confirmButton = {
                Button(
                    onClick = { submitTvText() },
                    colors = ButtonDefaults.buttonColors(containerColor = activeAccent, contentColor = BgDark)
                ) {
                    Text("Send", fontWeight = FontWeight.Bold)
                }
            },
            dismissButton = {
                TextButton(
                    onClick = {
                        scope.launch {
                            val result = when (val transport = activeTransport) {
                                is WifiRemoteTransport -> transport.sendBackspace(1)
                                is AndroidTvRemoteTransport -> transport.sendBackspace(1)
                                else -> return@launch
                            }
                            result.onFailure { statusText = "Error: ${it.message}" }
                        }
                    }
                ) {
                    Text("Backspace", color = okAccent)
                }
            }
        )
    }

    // --- Local Wi-Fi TV Discovery Dialog (LG webOS & Android TV) ---
    if (showTvScanDialog) {
        AlertDialog(
            onDismissRequest = { showTvScanDialog = false },
            containerColor = SurfaceDark,
            titleContentColor = TextPrimary,
            textContentColor = TextMuted,
            title = { Text("Find Nearby TVs") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    if (isScanning) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            CircularProgressIndicator(
                                modifier = Modifier.size(18.dp),
                                strokeWidth = 2.dp,
                                color = activeAccent
                            )
                            Text("Scanning Wi-Fi for webOS & Android TVs...", color = TextMuted, fontSize = 12.sp)
                        }
                    } else if (discoveredDevices.isNotEmpty()) {
                        Text("Detected TVs", color = TextPrimary, fontSize = 13.sp, fontWeight = FontWeight.Medium)
                        LazyColumn(
                            modifier = Modifier
                                .fillMaxWidth()
                                .heightIn(max = 180.dp),
                            verticalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            items(discoveredDevices, key = { "${it.platform}_${it.ip}" }) { device ->
                                val isCurrent = device.ip == tvIp && device.platform == activePlatform
                                val badgeColor = if (device.platform == TvPlatform.ANDROID_TV) {
                                    Color(0xFF38BDF8)
                                } else {
                                    activeAccent
                                }
                                Surface(
                                    shape = RoundedCornerShape(12.dp),
                                    color = BgDark,
                                    border = BorderStroke(
                                        1.dp,
                                        if (isCurrent) activeAccent else BorderSubtle
                                    ),
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .clickable {
                                            showTvScanDialog = false
                                            selectTvDevice(device.ip, device.name, device.platform, device.mac)
                                        }
                                ) {
                                    Row(
                                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                                    ) {
                                        Column(modifier = Modifier.weight(1f)) {
                                            Text(
                                                text = device.name,
                                                color = TextPrimary,
                                                fontSize = 14.sp,
                                                fontWeight = FontWeight.Medium,
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis
                                            )
                                            Text(device.ip, color = TextMuted, fontSize = 12.sp)
                                        }
                                        Surface(
                                            shape = RoundedCornerShape(50),
                                            color = badgeColor.copy(alpha = 0.16f),
                                            border = BorderStroke(1.dp, badgeColor.copy(alpha = 0.5f))
                                        ) {
                                            Text(
                                                text = device.platform.displayName,
                                                color = badgeColor,
                                                fontSize = 10.sp,
                                                fontWeight = FontWeight.SemiBold,
                                                modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    } else {
                        Text(
                            text = "No webOS or Android TVs found automatically. Make sure your phone and TV are on the same Wi-Fi, or enter the TV's IP below.",
                            color = TextMuted,
                            fontSize = 12.sp
                        )
                    }

                    HorizontalDivider(color = BorderSubtle)

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        TvPlatform.entries.forEach { platform ->
                            val selected = manualPlatform == platform
                            Surface(
                                shape = RoundedCornerShape(10.dp),
                                color = if (selected) activeAccent.copy(alpha = 0.18f) else BgDark,
                                border = BorderStroke(1.dp, if (selected) activeAccent else BorderSubtle),
                                modifier = Modifier
                                    .weight(1f)
                                    .clickable { manualPlatform = platform }
                            ) {
                                Box(
                                    modifier = Modifier.padding(vertical = 8.dp),
                                    contentAlignment = Alignment.Center
                                ) {
                                    Text(
                                        text = platform.displayName,
                                        color = if (selected) activeAccent else TextMuted,
                                        fontSize = 12.sp,
                                        fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium
                                    )
                                }
                            }
                        }
                    }

                    OutlinedTextField(
                        value = manualIpInput,
                        onValueChange = {
                            manualIpInput = it
                            manualIpError = null
                        },
                        label = { Text("Local TV IP (e.g. 192.168.1.50)") },
                        singleLine = true,
                        isError = manualIpError != null,
                        supportingText = manualIpError?.let { err -> { Text(err) } },
                        colors = darkTextFieldColors(activeAccent),
                        modifier = Modifier.fillMaxWidth()
                    )
                }
            },
            confirmButton = {
                Button(
                    onClick = {
                        val candidate = manualIpInput.trim()
                        if (!WifiRemoteTransport.isPrivateLanIp(candidate)) {
                            manualIpError = "Enter a valid local Wi-Fi IP (192.168.x.x, 10.x.x.x, or 172.16–31.x.x)"
                            return@Button
                        }
                        showTvScanDialog = false
                        selectTvDevice(
                            ip = candidate,
                            name = manualPlatform.displayName,
                            platform = manualPlatform
                        )
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = activeAccent, contentColor = BgDark)
                ) {
                    Text("Connect", fontWeight = FontWeight.Bold)
                }
            },
            dismissButton = {
                Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    TextButton(onClick = { startTvScan() }, enabled = !isScanning) {
                        Text("Rescan", color = activeAccent)
                    }
                    TextButton(onClick = { showTvScanDialog = false }) {
                        Text("Cancel", color = TextMuted)
                    }
                }
            }
        )
    }

    // --- Android TV 6-Character PIN Pairing Dialog ---
    if (showAtvPinDialog) {
        AlertDialog(
            onDismissRequest = {
                androidTvTransport?.cancelPairing()
                showAtvPinDialog = false
            },
            containerColor = SurfaceDark,
            titleContentColor = TextPrimary,
            textContentColor = TextMuted,
            title = { Text("Pair Android TV") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    if (isAtvPairingStarting) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            CircularProgressIndicator(
                                modifier = Modifier.size(18.dp),
                                strokeWidth = 2.dp,
                                color = activeAccent
                            )
                            Text("Waiting for pairing code on TV...", color = TextMuted, fontSize = 13.sp)
                        }
                    } else {
                        Text(
                            text = "Enter the 6-character code shown on your Android TV screen:",
                            color = TextMuted,
                            fontSize = 13.sp
                        )
                        OutlinedTextField(
                            value = atvPinInput,
                            onValueChange = { raw ->
                                atvPinInput = raw.uppercase().filter { it in '0'..'9' || it in 'A'..'F' }.take(6)
                                atvPinError = null
                            },
                            label = { Text("6-character PIN (e.g. A1B2C3)") },
                            singleLine = true,
                            isError = atvPinError != null,
                            supportingText = atvPinError?.let { err -> { Text(err) } },
                            colors = darkTextFieldColors(activeAccent),
                            modifier = Modifier.fillMaxWidth()
                        )
                    }
                }
            },
            confirmButton = {
                Button(
                    enabled = !isAtvPairingStarting && !isAtvPinSubmitting && atvPinInput.length == 6,
                    onClick = {
                        val atv = androidTvTransport ?: return@Button
                        isAtvPinSubmitting = true
                        atvPinError = null
                        scope.launch {
                            atv.submitPairingPin(atvPinInput)
                                .onSuccess {
                                    isAtvPinSubmitting = false
                                    showAtvPinDialog = false
                                    statusText = "Paired with ${tvName.ifBlank { "Android TV" }}"
                                }
                                .onFailure { err ->
                                    isAtvPinSubmitting = false
                                    atvPinError = err.message ?: "Pairing failed"
                                }
                        }
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = activeAccent, contentColor = BgDark)
                ) {
                    Text(if (isAtvPinSubmitting) "Pairing..." else "Pair", fontWeight = FontWeight.Bold)
                }
            },
            dismissButton = {
                TextButton(
                    onClick = {
                        androidTvTransport?.cancelPairing()
                        showAtvPinDialog = false
                    }
                ) {
                    Text("Cancel", color = TextMuted)
                }
            }
        )
    }

    // --- LG webOS Remote-Free 8-Digit PIN Pairing Dialog ---
    if (showWebOsPinDialog) {
        AlertDialog(
            onDismissRequest = {
                webOsTransport?.cancelPairing()
                showWebOsPinDialog = false
            },
            containerColor = SurfaceDark,
            titleContentColor = TextPrimary,
            textContentColor = TextMuted,
            title = { Text("Pair LG webOS TV") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    if (isWebOsPairingStarting) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            CircularProgressIndicator(
                                modifier = Modifier.size(18.dp),
                                strokeWidth = 2.dp,
                                color = activeAccent
                            )
                            Text("Requesting pairing PIN from LG TV...", color = TextMuted, fontSize = 13.sp)
                        }
                    } else if (webOsPairingMode == WebOsPairingPromptMode.TV_PROMPT_REQUIRED) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            CircularProgressIndicator(
                                modifier = Modifier.size(18.dp),
                                strokeWidth = 2.dp,
                                color = activeAccent
                            )
                            Text(
                                text = "Select \"Yes\" on your TV screen to finish pairing.",
                                color = TextPrimary,
                                fontSize = 13.sp
                            )
                        }
                        Text(
                            text = "No LG remote? Plug in any USB mouse to click Yes once, or press the physical joystick button hidden under the LG logo on the bottom of your TV.",
                            color = TextMuted,
                            fontSize = 12.sp,
                            lineHeight = 17.sp
                        )
                        if (webOsPinError != null) {
                            Text(webOsPinError ?: "", color = Color(0xFFF87171), fontSize = 12.sp)
                        }
                    } else {
                        Text(
                            text = "No LG remote needed — enter the 8-digit PIN displayed on your TV screen:",
                            color = TextMuted,
                            fontSize = 13.sp
                        )
                        OutlinedTextField(
                            value = webOsPinInput,
                            onValueChange = { raw ->
                                webOsPinInput = raw.filter { it.isDigit() }.take(8)
                                webOsPinError = null
                            },
                            label = { Text("8-digit LG TV PIN") },
                            singleLine = true,
                            isError = webOsPinError != null,
                            supportingText = webOsPinError?.let { err -> { Text(err) } },
                            colors = darkTextFieldColors(activeAccent),
                            modifier = Modifier.fillMaxWidth()
                        )
                        TextButton(
                            onClick = {
                                val webos = webOsTransport ?: return@TextButton
                                webOsPinError = null
                                webOsPairingMode = WebOsPairingPromptMode.TV_PROMPT_REQUIRED
                                scope.launch {
                                    webos.startPromptPairing(tvIp)
                                        .onSuccess {
                                            showWebOsPinDialog = false
                                            performButtonFeedback(FeedbackKind.STRONG)
                                            statusText = "Paired with ${tvName.ifBlank { "LG webOS TV" }}"
                                        }
                                        .onFailure { err ->
                                            webOsPinError = err.message ?: "TV approval timed out"
                                        }
                                }
                            }
                        ) {
                            Text("Use TV Yes/No prompt instead", color = okAccent, fontSize = 12.sp)
                        }
                    }
                }
            },
            confirmButton = {
                if (webOsPairingMode == WebOsPairingPromptMode.PIN_REQUIRED) {
                    Button(
                        enabled = !isWebOsPairingStarting && !isWebOsPinSubmitting && webOsPinInput.length >= 4,
                        onClick = {
                            val webos = webOsTransport ?: return@Button
                            isWebOsPinSubmitting = true
                            webOsPinError = null
                            scope.launch {
                                webos.submitWebOsPin(webOsPinInput)
                                    .onSuccess {
                                        isWebOsPinSubmitting = false
                                        showWebOsPinDialog = false
                                        performButtonFeedback(FeedbackKind.STRONG)
                                        statusText = "Paired with ${tvName.ifBlank { "LG webOS TV" }}"
                                    }
                                    .onFailure { err ->
                                        isWebOsPinSubmitting = false
                                        webOsPinError = err.message ?: "Incorrect PIN — check your TV screen"
                                    }
                            }
                        },
                        colors = ButtonDefaults.buttonColors(containerColor = activeAccent, contentColor = BgDark)
                    ) {
                        Text(if (isWebOsPinSubmitting) "Pairing..." else "Pair", fontWeight = FontWeight.Bold)
                    }
                }
            },
            dismissButton = {
                TextButton(
                    onClick = {
                        webOsTransport?.cancelPairing()
                        showWebOsPinDialog = false
                    }
                ) {
                    Text("Cancel", color = TextMuted)
                }
            }
        )
    }
}

@Composable
private fun darkTextFieldColors(accent: Color) = OutlinedTextFieldDefaults.colors(
    focusedTextColor = TextPrimary,
    unfocusedTextColor = TextPrimary,
    cursorColor = accent,
    focusedBorderColor = accent,
    unfocusedBorderColor = BorderSubtle,
    focusedLabelColor = accent,
    unfocusedLabelColor = TextMuted,
    focusedPlaceholderColor = TextMuted,
    unfocusedPlaceholderColor = TextMuted,
    focusedContainerColor = BgDark,
    unfocusedContainerColor = BgDark,
    errorTextColor = TextPrimary,
    errorSupportingTextColor = Color(0xFFF87171)
)

@Composable
private fun TouchpadSurface(
    activeAccent: Color,
    okAccent: Color,
    glowBorder: Color,
    backlitEnabled: Boolean,
    glowAlpha: Float,
    onInteractionChanged: (Boolean) -> Unit,
    onCommand: (RemoteCommand) -> Unit
) {
    val density = LocalDensity.current
    val swipeStepPx = with(density) { 44.dp.toPx() }
    val tapSlopPx = with(density) { 14.dp.toPx() }
    val currentOnCommand by rememberUpdatedState(onCommand)
    val currentOnInteraction by rememberUpdatedState(onInteractionChanged)

    var feedbackSymbol by remember { mutableStateOf<String?>(null) }
    var feedbackTick by remember { mutableIntStateOf(0) }
    var touchPoint by remember { mutableStateOf<Offset?>(null) }

    LaunchedEffect(feedbackTick) {
        if (feedbackTick > 0) {
            delay(450)
            feedbackSymbol = null
        }
    }

    Box(
        contentAlignment = Alignment.Center,
        modifier = Modifier
            .padding(vertical = 4.dp)
            .fillMaxWidth()
            .height(258.dp)
            .shadow(
                elevation = if (backlitEnabled) (18f * glowAlpha).dp else 0.dp,
                shape = RoundedCornerShape(36.dp),
                ambientColor = activeAccent,
                spotColor = activeAccent
            )
            .clip(RoundedCornerShape(36.dp))
            .background(SurfaceDark)
            .border(2.dp, glowBorder, RoundedCornerShape(36.dp))
            .pointerInput(swipeStepPx, tapSlopPx) {
                awaitEachGesture {
                    val down = awaitFirstDown(requireUnconsumed = false)
                    currentOnInteraction(true)
                    touchPoint = down.position
                    var totalX = 0f
                    var totalY = 0f
                    var stepX = 0f
                    var stepY = 0f
                    var didSwipe = false

                    try {
                        while (true) {
                            val event = awaitPointerEvent()
                            val change = event.changes.firstOrNull { it.id == down.id } ?: break
                            if (!change.pressed) {
                                change.consume()
                                break
                            }
                            val delta = change.positionChange()
                            touchPoint = change.position
                            if (delta != Offset.Zero) {
                                change.consume()
                                totalX += delta.x
                                totalY += delta.y
                                stepX += delta.x
                                stepY += delta.y

                                if (abs(stepX) >= swipeStepPx || abs(stepY) >= swipeStepPx) {
                                    didSwipe = true
                                    val cmd = if (abs(stepX) > abs(stepY)) {
                                        if (stepX > 0) RemoteCommand.RIGHT else RemoteCommand.LEFT
                                    } else {
                                        if (stepY > 0) RemoteCommand.DOWN else RemoteCommand.UP
                                    }
                                    feedbackSymbol = when (cmd) {
                                        RemoteCommand.UP -> "▲"
                                        RemoteCommand.DOWN -> "▼"
                                        RemoteCommand.LEFT -> "◀"
                                        RemoteCommand.RIGHT -> "▶"
                                        else -> "OK"
                                    }
                                    feedbackTick++
                                    currentOnCommand(cmd)
                                    stepX = 0f
                                    stepY = 0f
                                }
                            }
                        }

                        if (!didSwipe && hypot(totalX, totalY) < tapSlopPx) {
                            feedbackSymbol = "OK"
                            feedbackTick++
                            currentOnCommand(RemoteCommand.OK)
                        }
                    } finally {
                        touchPoint = null
                        currentOnInteraction(false)
                    }
                }
            }
    ) {
        Icon(
            imageVector = Icons.Rounded.KeyboardArrowUp,
            contentDescription = null,
            tint = TextMuted.copy(alpha = 0.45f),
            modifier = Modifier
                .align(Alignment.TopCenter)
                .padding(top = 10.dp)
                .size(22.dp)
        )
        Icon(
            imageVector = Icons.Rounded.KeyboardArrowDown,
            contentDescription = null,
            tint = TextMuted.copy(alpha = 0.45f),
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .padding(bottom = 10.dp)
                .size(22.dp)
        )
        Icon(
            imageVector = Icons.Rounded.KeyboardArrowLeft,
            contentDescription = null,
            tint = TextMuted.copy(alpha = 0.45f),
            modifier = Modifier
                .align(Alignment.CenterStart)
                .padding(start = 12.dp)
                .size(22.dp)
        )
        Icon(
            imageVector = Icons.Rounded.KeyboardArrowRight,
            contentDescription = null,
            tint = TextMuted.copy(alpha = 0.45f),
            modifier = Modifier
                .align(Alignment.CenterEnd)
                .padding(end = 12.dp)
                .size(22.dp)
        )

        touchPoint?.let { pos ->
            Box(
                modifier = Modifier
                    .align(Alignment.TopStart)
                    .offset { IntOffset((pos.x - 24f).roundToInt(), (pos.y - 24f).roundToInt()) }
                    .size(48.dp)
                    .clip(CircleShape)
                    .background(activeAccent.copy(alpha = 0.22f))
                    .border(1.5.dp, activeAccent.copy(alpha = 0.65f), CircleShape)
            )
        }

        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            if (feedbackSymbol != null) {
                when (feedbackSymbol) {
                    "▲" -> Icon(Icons.Rounded.KeyboardArrowUp, contentDescription = "Up", tint = activeAccent, modifier = Modifier.size(44.dp))
                    "▼" -> Icon(Icons.Rounded.KeyboardArrowDown, contentDescription = "Down", tint = activeAccent, modifier = Modifier.size(44.dp))
                    "◀" -> Icon(Icons.Rounded.KeyboardArrowLeft, contentDescription = "Left", tint = activeAccent, modifier = Modifier.size(44.dp))
                    "▶" -> Icon(Icons.Rounded.KeyboardArrowRight, contentDescription = "Right", tint = activeAccent, modifier = Modifier.size(44.dp))
                    else -> Text(
                        text = feedbackSymbol ?: "",
                        color = okAccent,
                        fontSize = 32.sp,
                        fontWeight = FontWeight.Bold
                    )
                }
            } else {
                Icon(
                    imageVector = Icons.Rounded.TouchApp,
                    contentDescription = null,
                    tint = activeAccent,
                    modifier = Modifier.size(28.dp)
                )
                Spacer(modifier = Modifier.height(6.dp))
                Text(
                    text = "TOUCHPAD",
                    color = TextPrimary.copy(alpha = 0.75f),
                    fontSize = 14.sp,
                    fontWeight = FontWeight.SemiBold,
                    letterSpacing = 2.sp
                )
                Spacer(modifier = Modifier.height(6.dp))
                Text(
                    text = "Swipe to navigate • Tap for OK",
                    color = TextMuted,
                    fontSize = 12.sp
                )
            }
        }
    }
}

@Composable
private fun CursorTrackpadSurface(
    activeTransport: RemoteTransport,
    cursorSpeed: Float,
    activeAccent: Color,
    okAccent: Color,
    glowBorder: Color,
    backlitEnabled: Boolean,
    glowAlpha: Float,
    onInteractionChanged: (Boolean) -> Unit,
    onFeedback: (FeedbackKind) -> Unit,
    onStatus: (String) -> Unit
) {
    val scope = rememberCoroutineScope()
    val density = LocalDensity.current
    val tapSlopPx = with(density) { 14.dp.toPx() }
    val currentTransport by rememberUpdatedState(activeTransport)
    val currentSpeed by rememberUpdatedState(cursorSpeed)
    val currentOnInteraction by rememberUpdatedState(onInteractionChanged)
    val currentOnFeedback by rememberUpdatedState(onFeedback)
    val currentOnStatus by rememberUpdatedState(onStatus)

    var touchPoint by remember { mutableStateOf<Offset?>(null) }

    Row(
        modifier = Modifier
            .padding(vertical = 4.dp)
            .fillMaxWidth()
            .height(258.dp)
            .shadow(
                elevation = if (backlitEnabled) (18f * glowAlpha).dp else 0.dp,
                shape = RoundedCornerShape(36.dp),
                ambientColor = activeAccent,
                spotColor = activeAccent
            )
            .clip(RoundedCornerShape(36.dp))
            .background(SurfaceDark)
            .border(2.dp, glowBorder, RoundedCornerShape(36.dp))
    ) {
        // Main Pointer Trackpad
        Box(
            contentAlignment = Alignment.Center,
            modifier = Modifier
                .weight(1f)
                .fillMaxHeight()
                .pointerInput(tapSlopPx) {
                    awaitEachGesture {
                        val down = awaitFirstDown(requireUnconsumed = false)
                        currentOnInteraction(true)
                        touchPoint = down.position
                        var totalX = 0f
                        var totalY = 0f
                        var accX = 0f
                        var accY = 0f

                        try {
                            while (true) {
                                val event = awaitPointerEvent()
                                val change = event.changes.firstOrNull { it.id == down.id } ?: break
                                if (!change.pressed) {
                                    change.consume()
                                    break
                                }
                                val delta = change.positionChange()
                                touchPoint = change.position
                                if (delta != Offset.Zero) {
                                    change.consume()
                                    totalX += delta.x
                                    totalY += delta.y
                                    accX += delta.x * currentSpeed
                                    accY += delta.y * currentSpeed

                                    val sendX = accX.toInt()
                                    val sendY = accY.toInt()
                                    if (sendX != 0 || sendY != 0) {
                                        accX -= sendX
                                        accY -= sendY
                                        val wifi = currentTransport as? WifiRemoteTransport
                                        if (wifi != null) {
                                            scope.launch {
                                                wifi.moveCursor(sendX, sendY)
                                                    .onFailure { currentOnStatus("Cursor error: ${it.message}") }
                                            }
                                        }
                                    }
                                }
                            }

                            if (hypot(totalX, totalY) < tapSlopPx) {
                                currentOnFeedback(FeedbackKind.STRONG)
                                val wifi = currentTransport as? WifiRemoteTransport
                                if (wifi == null) {
                                    currentOnStatus("Magic Cursor is for LG webOS — use D-Pad or Touch for Android TV")
                                } else {
                                    scope.launch {
                                        wifi.clickCursor()
                                            .onSuccess { currentOnStatus("Cursor click sent") }
                                            .onFailure { currentOnStatus("Click error: ${it.message}") }
                                    }
                                }
                            }
                        } finally {
                            touchPoint = null
                            currentOnInteraction(false)
                        }
                    }
                }
        ) {
            touchPoint?.let { pos ->
                Box(
                    modifier = Modifier
                        .align(Alignment.TopStart)
                        .offset { IntOffset((pos.x - 20f).roundToInt(), (pos.y - 20f).roundToInt()) }
                        .size(40.dp)
                        .clip(CircleShape)
                        .background(okAccent.copy(alpha = 0.25f))
                        .border(1.5.dp, okAccent.copy(alpha = 0.8f), CircleShape)
                )
            }

            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                Icon(
                    imageVector = Icons.Rounded.NearMe,
                    contentDescription = null,
                    tint = activeAccent,
                    modifier = Modifier.size(28.dp)
                )
                Spacer(modifier = Modifier.height(6.dp))
                Text(
                    text = "MAGIC CURSOR",
                    color = TextPrimary.copy(alpha = 0.8f),
                    fontSize = 13.sp,
                    fontWeight = FontWeight.SemiBold,
                    letterSpacing = 2.sp
                )
                Spacer(modifier = Modifier.height(4.dp))
                Text(
                    text = "Drag to move • Tap to click",
                    color = TextMuted,
                    fontSize = 11.sp
                )
            }
        }

        // Right Vertical Scroll Strip
        Box(
            modifier = Modifier
                .width(1.dp)
                .fillMaxHeight()
                .background(BorderSubtle)
        )
        Column(
            modifier = Modifier
                .width(54.dp)
                .fillMaxHeight()
                .background(SurfaceElevated.copy(alpha = 0.6f))
                .pointerInput(Unit) {
                    awaitEachGesture {
                        val down = awaitFirstDown(requireUnconsumed = false)
                        currentOnInteraction(true)
                        var accY = 0f
                        var moved = false
                        try {
                            while (true) {
                                val event = awaitPointerEvent()
                                val change = event.changes.firstOrNull { it.id == down.id } ?: break
                                if (!change.pressed) {
                                    change.consume()
                                    break
                                }
                                val dy = change.positionChange().y
                                if (dy != 0f) {
                                    change.consume()
                                    moved = true
                                    accY += dy
                                    if (abs(accY) >= 18f) {
                                        val scrollAmount = (-accY * 2f).roundToInt()
                                        accY = 0f
                                        currentOnFeedback(FeedbackKind.TICK)
                                        val wifi = currentTransport as? WifiRemoteTransport
                                        if (wifi != null) {
                                            scope.launch {
                                                wifi.scrollCursor(0, scrollAmount)
                                            }
                                        }
                                    }
                                }
                            }
                            if (!moved) {
                                currentOnFeedback(FeedbackKind.TICK)
                                val isTopHalf = down.position.y < size.height / 2f
                                val scrollAmount = if (isTopHalf) 120 else -120
                                val wifi = currentTransport as? WifiRemoteTransport
                                if (wifi != null) {
                                    scope.launch {
                                        wifi.scrollCursor(0, scrollAmount)
                                            .onSuccess { currentOnStatus(if (isTopHalf) "Scrolled up" else "Scrolled down") }
                                    }
                                }
                            }
                        } finally {
                            currentOnInteraction(false)
                        }
                    }
                },
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.SpaceBetween
        ) {
            Icon(
                imageVector = Icons.Rounded.KeyboardArrowUp,
                contentDescription = "Scroll Up",
                tint = TextMuted,
                modifier = Modifier
                    .padding(top = 14.dp)
                    .size(20.dp)
            )
            Text("SCR", color = TextMuted.copy(alpha = 0.7f), fontSize = 10.sp, fontWeight = FontWeight.SemiBold)
            Icon(
                imageVector = Icons.Rounded.KeyboardArrowDown,
                contentDescription = "Scroll Down",
                tint = TextMuted,
                modifier = Modifier
                    .padding(bottom = 14.dp)
                    .size(20.dp)
            )
        }
    }
}

@Composable
private fun QuickAppIcon(
    appId: String,
    title: String,
    iconColorHex: String? = null
) {
    val idLower = appId.lowercase()
    val titleLower = title.trim().lowercase()
    when {
        // Major Streaming Brands
        idLower.contains("netflix") || titleLower.contains("netflix") -> {
            NetflixLogoIcon(modifier = Modifier.size(22.dp))
        }
        idLower.contains("youtube.tv") || titleLower.contains("youtube tv") -> {
            BrandIconTile(bg = Color(0xFFFF0000)) {
                Text("YTV", color = Color.White, fontSize = 7.sp, fontWeight = FontWeight.ExtraBold, maxLines = 1, softWrap = false)
            }
        }
        idLower.contains("youtube") || titleLower.contains("youtube") -> {
            YouTubeLogoIcon(modifier = Modifier.size(width = 24.dp, height = 17.dp))
        }
        idLower == "amazon" || idLower.contains("primevideo") || idLower.contains("amazon.avod") || titleLower.contains("prime video") -> {
            PrimeVideoLogoIcon(modifier = Modifier.size(22.dp))
        }
        idLower.contains("disney") || titleLower.contains("disney") -> {
            DisneyPlusLogoIcon(modifier = Modifier.size(22.dp))
        }
        idLower.contains("hbomax") || idLower.contains("wbd.stream") || titleLower == "max" || titleLower.contains("hbo") -> {
            MaxLogoIcon(modifier = Modifier.size(22.dp))
        }
        idLower.contains("hulu") || titleLower.contains("hulu") -> {
            HuluLogoIcon(modifier = Modifier.size(22.dp))
        }
        idLower.contains("spotify") || titleLower.contains("spotify") -> {
            SpotifyLogoIcon(modifier = Modifier.size(22.dp))
        }
        idLower.contains("plex") || idLower == "cdp-30" || titleLower.contains("plex") -> {
            PlexLogoIcon(modifier = Modifier.size(22.dp))
        }
        idLower.contains("twitch") || titleLower.contains("twitch") -> {
            TwitchLogoIcon(modifier = Modifier.size(22.dp))
        }
        idLower.contains("appletv") || titleLower.contains("apple tv") -> {
            AppleTvLogoIcon(modifier = Modifier.size(22.dp))
        }
        idLower.contains("paramount") || titleLower.contains("paramount") -> {
            ParamountLogoIcon(modifier = Modifier.size(22.dp))
        }
        idLower.contains("peacock") || titleLower.contains("peacock") -> {
            PeacockLogoIcon(modifier = Modifier.size(22.dp))
        }
        idLower.contains("tubi") || titleLower.contains("tubi") -> {
            BrandIconTile(bg = Color(0xFF6B1BFF)) {
                Text("tubi", color = Color(0xFFFFD600), fontSize = 8.sp, fontWeight = FontWeight.ExtraBold, maxLines = 1, softWrap = false)
            }
        }
        idLower.contains("pluto") || titleLower.contains("pluto") -> {
            BrandIconTile(bg = Color(0xFF111827), borderColor = Color(0xFFFACC15)) {
                Text("pluto", color = Color(0xFFFACC15), fontSize = 6.5.sp, fontWeight = FontWeight.ExtraBold, maxLines = 1, softWrap = false)
            }
        }
        idLower.contains("crunchyroll") || titleLower.contains("crunchyroll") -> {
            BrandIconTile(bg = Color(0xFFF47521)) {
                Text("CR", color = Color.White, fontSize = 9.sp, fontWeight = FontWeight.ExtraBold, maxLines = 1)
            }
        }
        idLower.contains("sling") || titleLower.contains("sling") -> {
            BrandIconTile(bg = Color(0xFF0072CE)) {
                Text("sling", color = Color.White, fontSize = 6.5.sp, fontWeight = FontWeight.ExtraBold, maxLines = 1, softWrap = false)
            }
        }
        idLower.contains("espn") || titleLower.contains("espn") -> {
            BrandIconTile(bg = Color(0xFFCC0000)) {
                Text("ESPN", color = Color.White, fontSize = 6.5.sp, fontWeight = FontWeight.ExtraBold, maxLines = 1, softWrap = false)
            }
        }
        idLower.contains("play.google.com") || titleLower.contains("play store") -> {
            PlayStoreLogoIcon(modifier = Modifier.size(22.dp))
        }
        // Sports Apps (checked BEFORE settings so com.webos.app.sportsettings never gets a gear icon!)
        idLower.contains("sport") || titleLower.contains("sport") ||
            titleLower.contains("nfl") || titleLower.contains("nba") ||
            titleLower.contains("mlb") || titleLower.contains("nhl") ||
            titleLower.contains("dazn") || titleLower.contains("fubo") ||
            titleLower.contains("soccer") || titleLower.contains("football") -> {
            BrandIconTile(bg = Color(0xFF16A34A)) {
                Icon(Icons.Rounded.SportsBasketball, contentDescription = title, tint = Color.White, modifier = Modifier.size(14.dp))
            }
        }
        // Gaming / Cloud Gaming
        idLower.contains("game") || titleLower.contains("game") ||
            titleLower.contains("xbox") || titleLower.contains("geforce") ||
            titleLower.contains("luna") || titleLower.contains("arcade") -> {
            BrandIconTile(bg = Color(0xFF7C3AED)) {
                Icon(Icons.Rounded.SportsEsports, contentDescription = title, tint = Color.White, modifier = Modifier.size(14.dp))
            }
        }
        // Music & Radio
        idLower.contains("music") || titleLower.contains("music") ||
            titleLower.contains("pandora") || titleLower.contains("tidal") ||
            titleLower.contains("iheart") || titleLower.contains("radio") ||
            titleLower.contains("deezer") || titleLower.contains("soundcloud") -> {
            BrandIconTile(bg = Color(0xFFDB2777)) {
                Icon(Icons.Rounded.MusicNote, contentDescription = title, tint = Color.White, modifier = Modifier.size(14.dp))
            }
        }
        // Live TV & Channels
        idLower.contains("livetv") || idLower.contains("lgchannels") ||
            titleLower.contains("live tv") || titleLower.contains("channels") -> {
            BrandIconTile(bg = Color(0xFF0F766E)) {
                Icon(Icons.Rounded.LiveTv, contentDescription = title, tint = Color.White, modifier = Modifier.size(14.dp))
            }
        }
        // Web Browser
        idLower.contains("browser") || titleLower.contains("browser") || titleLower.contains("internet") -> {
            BrandIconTile(bg = Color(0xFF0284C7)) {
                Icon(Icons.Rounded.Language, contentDescription = title, tint = Color.White, modifier = Modifier.size(14.dp))
            }
        }
        // Photos, Gallery, Media Player, USB
        idLower.contains("photovideo") || idLower.contains("mediadiscovery") ||
            titleLower.contains("photo") || titleLower.contains("gallery") ||
            titleLower.contains("media") || titleLower.contains("usb") -> {
            BrandIconTile(bg = Color(0xFFD97706)) {
                Icon(Icons.Rounded.PhotoLibrary, contentDescription = title, tint = Color.White, modifier = Modifier.size(14.dp))
            }
        }
        // Home Dashboard, ThinQ, AirPlay, Screen Share, Inputs
        idLower.contains("homeconnect") || idLower.contains("miracast") || idLower.contains("airplay") ||
            titleLower.contains("dashboard") || titleLower.contains("home hub") ||
            titleLower.contains("airplay") || titleLower.contains("screen share") ||
            titleLower.contains("thinq") -> {
            BrandIconTile(bg = Color(0xFF0891B2)) {
                Icon(Icons.Rounded.Cast, contentDescription = title, tint = Color.White, modifier = Modifier.size(14.dp))
            }
        }
        // App Store / Content Store
        idLower.contains("discovery") || titleLower.contains("apps") || titleLower.contains("store") -> {
            BrandIconTile(bg = Color(0xFF9333EA)) {
                Icon(Icons.Rounded.Storefront, contentDescription = title, tint = Color.White, modifier = Modifier.size(14.dp))
            }
        }
        // Exact TV Settings match only (prevents sportsettings, etc. from getting a gear!)
        idLower == "com.palm.app.settings" || titleLower == "settings" || titleLower == "tv settings" -> {
            BrandIconTile(bg = Color(0xFF475569)) {
                Icon(Icons.Rounded.Settings, contentDescription = title, tint = Color.White, modifier = Modifier.size(14.dp))
            }
        }
        // Clean, vibrant monogram fallback using webOS iconColor or deterministic color
        else -> {
            val parsedBg = parseHexColorOrNull(iconColorHex) ?: fallbackAppTileColor(title)
            val monogram = buildAppMonogram(title)
            BrandIconTile(bg = parsedBg) {
                Text(
                    text = monogram,
                    color = Color.White,
                    fontSize = if (monogram.length > 1) 8.5.sp else 11.sp,
                    fontWeight = FontWeight.ExtraBold,
                    maxLines = 1,
                    softWrap = false
                )
            }
        }
    }
}

private fun parseHexColorOrNull(hex: String?): Color? {
    if (hex.isNullOrBlank()) return null
    return try {
        val cleaned = hex.trim().removePrefix("#")
        val value = cleaned.toLong(16)
        when (cleaned.length) {
            6 -> Color(0xFF000000L or value)
            8 -> Color(value)
            else -> null
        }
    } catch (_: Exception) {
        null
    }
}

private fun fallbackAppTileColor(title: String): Color {
    val palette = listOf(
        Color(0xFF2563EB),
        Color(0xFF7C3AED),
        Color(0xFF0891B2),
        Color(0xFF059669),
        Color(0xFFD97706),
        Color(0xFFDC2626),
        Color(0xFFDB2777),
        Color(0xFF4F46E5)
    )
    val index = (title.lowercase().hashCode() and 0x7FFFFFFF) % palette.size
    return palette[index]
}

private fun buildAppMonogram(title: String): String {
    val words = title.trim().split(Regex("\\s+")).filter { it.any { c -> c.isLetterOrDigit() } }
    return when {
        words.isEmpty() -> "TV"
        words.size == 1 -> words[0].filter { it.isLetterOrDigit() }.take(2).uppercase()
        else -> "${words[0].first { it.isLetterOrDigit() }}${words[1].first { it.isLetterOrDigit() }}".uppercase()
    }
}

@Composable
private fun BrandIconTile(
    bg: Color,
    borderColor: Color? = null,
    modifier: Modifier = Modifier.size(22.dp),
    content: @Composable BoxScope.() -> Unit
) {
    Box(
        contentAlignment = Alignment.Center,
        modifier = modifier
            .clip(RoundedCornerShape(6.dp))
            .background(bg)
            .then(
                if (borderColor != null) Modifier.border(1.dp, borderColor, RoundedCornerShape(6.dp))
                else Modifier
            ),
        content = content
    )
}

@Composable
private fun PrimeVideoLogoIcon(modifier: Modifier = Modifier) {
    Canvas(modifier = modifier) {
        val w = size.width
        val h = size.height
        drawRoundRect(
            color = Color(0xFF00A8E1),
            topLeft = Offset.Zero,
            size = Size(w, h),
            cornerRadius = CornerRadius(w * 0.26f, w * 0.26f)
        )
        // Curved Prime smile arrow
        val smile = Path().apply {
            moveTo(w * 0.20f, h * 0.56f)
            quadraticTo(w * 0.50f, h * 0.80f, w * 0.80f, h * 0.54f)
        }
        drawPath(
            path = smile,
            color = Color.White,
            style = Stroke(width = w * 0.11f, cap = StrokeCap.Round)
        )
        // Arrowhead tip
        val tip = Path().apply {
            moveTo(w * 0.72f, h * 0.48f)
            lineTo(w * 0.84f, h * 0.52f)
            lineTo(w * 0.79f, h * 0.65f)
        }
        drawPath(
            path = tip,
            color = Color.White,
            style = Stroke(width = w * 0.09f, cap = StrokeCap.Round, join = StrokeJoin.Round)
        )
        // Small play dot/triangle above smile
        val play = Path().apply {
            moveTo(w * 0.43f, h * 0.22f)
            lineTo(w * 0.43f, h * 0.46f)
            lineTo(w * 0.62f, h * 0.34f)
            close()
        }
        drawPath(path = play, color = Color.White)
    }
}

@Composable
private fun DisneyPlusLogoIcon(modifier: Modifier = Modifier) {
    BrandIconTile(bg = Color(0xFF113CCF), modifier = modifier) {
        Canvas(modifier = Modifier.fillMaxSize()) {
            val w = size.width
            val h = size.height
            val arc = Path().apply {
                moveTo(w * 0.16f, h * 0.34f)
                quadraticTo(w * 0.52f, h * 0.08f, w * 0.84f, h * 0.36f)
            }
            drawPath(
                path = arc,
                color = Color(0xFF67E8F9),
                style = Stroke(width = w * 0.08f, cap = StrokeCap.Round)
            )
        }
        Text(
            text = "D+",
            color = Color.White,
            fontSize = 10.sp,
            fontWeight = FontWeight.ExtraBold,
            modifier = Modifier.padding(top = 3.dp)
        )
    }
}

@Composable
private fun MaxLogoIcon(modifier: Modifier = Modifier) {
    BrandIconTile(bg = Color(0xFF002BE7), modifier = modifier) {
        Text(
            text = "max",
            color = Color.White,
            fontSize = 8.sp,
            fontWeight = FontWeight.ExtraBold,
            maxLines = 1,
            softWrap = false
        )
    }
}

@Composable
private fun HuluLogoIcon(modifier: Modifier = Modifier) {
    BrandIconTile(bg = Color(0xFF1CE783), modifier = modifier) {
        Text(
            text = "hulu",
            color = Color(0xFF04140B),
            fontSize = 8.sp,
            fontWeight = FontWeight.ExtraBold,
            maxLines = 1,
            softWrap = false
        )
    }
}

@Composable
private fun AppleTvLogoIcon(modifier: Modifier = Modifier) {
    BrandIconTile(
        bg = Color(0xFF16181D),
        borderColor = Color(0xFF64748B),
        modifier = modifier
    ) {
        Text(
            text = "tv",
            color = Color.White,
            fontSize = 11.sp,
            fontWeight = FontWeight.Bold,
            maxLines = 1
        )
    }
}

@Composable
private fun SpotifyLogoIcon(modifier: Modifier = Modifier) {
    Canvas(modifier = modifier) {
        val w = size.width
        val h = size.height
        drawCircle(color = Color(0xFF1DB954))
        val stroke1 = Stroke(width = w * 0.10f, cap = StrokeCap.Round)
        val stroke2 = Stroke(width = w * 0.085f, cap = StrokeCap.Round)
        val stroke3 = Stroke(width = w * 0.075f, cap = StrokeCap.Round)

        val wave1 = Path().apply {
            moveTo(w * 0.22f, h * 0.36f)
            quadraticTo(w * 0.52f, h * 0.26f, w * 0.78f, h * 0.40f)
        }
        val wave2 = Path().apply {
            moveTo(w * 0.27f, h * 0.52f)
            quadraticTo(w * 0.52f, h * 0.44f, w * 0.73f, h * 0.56f)
        }
        val wave3 = Path().apply {
            moveTo(w * 0.32f, h * 0.68f)
            quadraticTo(w * 0.51f, h * 0.62f, w * 0.68f, h * 0.71f)
        }
        drawPath(wave1, Color(0xFF08120B), style = stroke1)
        drawPath(wave2, Color(0xFF08120B), style = stroke2)
        drawPath(wave3, Color(0xFF08120B), style = stroke3)
    }
}

@Composable
private fun PlexLogoIcon(modifier: Modifier = Modifier) {
    Canvas(modifier = modifier) {
        val w = size.width
        val h = size.height
        drawRoundRect(
            color = Color(0xFF282A2D),
            topLeft = Offset.Zero,
            size = Size(w, h),
            cornerRadius = CornerRadius(w * 0.26f, w * 0.26f)
        )
        val chevron = Path().apply {
            moveTo(w * 0.30f, h * 0.20f)
            lineTo(w * 0.52f, h * 0.20f)
            lineTo(w * 0.74f, h * 0.50f)
            lineTo(w * 0.52f, h * 0.80f)
            lineTo(w * 0.30f, h * 0.80f)
            lineTo(w * 0.52f, h * 0.50f)
            close()
        }
        drawPath(path = chevron, color = Color(0xFFE5A00D))
    }
}

@Composable
private fun TwitchLogoIcon(modifier: Modifier = Modifier) {
    Canvas(modifier = modifier) {
        val w = size.width
        val h = size.height
        // Twitch purple chat bubble silhouette
        val bubble = Path().apply {
            moveTo(w * 0.18f, h * 0.12f)
            lineTo(w * 0.88f, h * 0.12f)
            lineTo(w * 0.88f, h * 0.64f)
            lineTo(w * 0.68f, h * 0.82f)
            lineTo(w * 0.48f, h * 0.82f)
            lineTo(w * 0.34f, h * 0.92f)
            lineTo(w * 0.34f, h * 0.82f)
            lineTo(w * 0.12f, h * 0.82f)
            lineTo(w * 0.12f, h * 0.24f)
            close()
        }
        drawPath(path = bubble, color = Color(0xFF9146FF))
        // White inner face cutout
        drawRect(
            color = Color.White,
            topLeft = Offset(w * 0.24f, h * 0.22f),
            size = Size(w * 0.54f, h * 0.42f)
        )
        // Two purple eyes
        drawRect(
            color = Color(0xFF9146FF),
            topLeft = Offset(w * 0.42f, h * 0.31f),
            size = Size(w * 0.08f, h * 0.20f)
        )
        drawRect(
            color = Color(0xFF9146FF),
            topLeft = Offset(w * 0.59f, h * 0.31f),
            size = Size(w * 0.08f, h * 0.20f)
        )
    }
}

@Composable
private fun ParamountLogoIcon(modifier: Modifier = Modifier) {
    Canvas(modifier = modifier) {
        val w = size.width
        val h = size.height
        drawRoundRect(
            color = Color(0xFF0064FF),
            topLeft = Offset.Zero,
            size = Size(w, h),
            cornerRadius = CornerRadius(w * 0.26f, w * 0.26f)
        )
        val mountain = Path().apply {
            moveTo(w * 0.22f, h * 0.76f)
            lineTo(w * 0.50f, h * 0.26f)
            lineTo(w * 0.78f, h * 0.76f)
            close()
        }
        drawPath(path = mountain, color = Color.White)
    }
}

@Composable
private fun PeacockLogoIcon(modifier: Modifier = Modifier) {
    Canvas(modifier = modifier) {
        val w = size.width
        val h = size.height
        drawRoundRect(
            color = Color(0xFF16181D),
            topLeft = Offset.Zero,
            size = Size(w, h),
            cornerRadius = CornerRadius(w * 0.26f, w * 0.26f)
        )
        val r = w * 0.10f
        val dots = listOf(
            Offset(w * 0.32f, h * 0.28f) to Color(0xFFFACC15),
            Offset(w * 0.32f, h * 0.50f) to Color(0xFFF97316),
            Offset(w * 0.32f, h * 0.72f) to Color(0xFFEF4444),
            Offset(w * 0.66f, h * 0.28f) to Color(0xFF22C55E),
            Offset(w * 0.66f, h * 0.50f) to Color(0xFF3B82F6),
            Offset(w * 0.66f, h * 0.72f) to Color(0xFFA855F7)
        )
        dots.forEach { (center, color) ->
            drawCircle(color = color, radius = r, center = center)
        }
    }
}

@Composable
private fun PlayStoreLogoIcon(modifier: Modifier = Modifier) {
    Canvas(modifier = modifier) {
        val w = size.width
        val h = size.height
        val tri = Path().apply {
            moveTo(w * 0.18f, h * 0.14f)
            lineTo(w * 0.86f, h * 0.50f)
            lineTo(w * 0.18f, h * 0.86f)
            close()
        }
        drawPath(path = tri, color = Color(0xFF34D399))
        val lower = Path().apply {
            moveTo(w * 0.18f, h * 0.86f)
            lineTo(w * 0.86f, h * 0.50f)
            lineTo(w * 0.52f, h * 0.50f)
            close()
        }
        drawPath(path = lower, color = Color(0xFF38BDF8))
        val tip = Path().apply {
            moveTo(w * 0.52f, h * 0.50f)
            lineTo(w * 0.86f, h * 0.50f)
            lineTo(w * 0.66f, h * 0.39f)
            close()
        }
        drawPath(path = tip, color = Color(0xFFFACC15))
    }
}

@Composable
private fun NetflixLogoIcon(modifier: Modifier = Modifier) {
    Canvas(modifier = modifier) {
        val w = size.width
        val h = size.height
        val barWidth = w * 0.27f
        val leftX = w * 0.14f
        val rightX = w - leftX - barWidth

        // Left & right vertical bars (slightly deeper Netflix crimson)
        drawRect(
            color = Color(0xFFB20710),
            topLeft = Offset(leftX, h * 0.06f),
            size = Size(barWidth, h * 0.88f)
        )
        drawRect(
            color = Color(0xFFB20710),
            topLeft = Offset(rightX, h * 0.06f),
            size = Size(barWidth, h * 0.88f)
        )

        // Bright red diagonal ribbon connecting top-left to bottom-right
        val ribbon = Path().apply {
            moveTo(leftX, h * 0.06f)
            lineTo(leftX + barWidth, h * 0.06f)
            lineTo(rightX + barWidth, h * 0.94f)
            lineTo(rightX, h * 0.94f)
            close()
        }
        drawPath(path = ribbon, color = Color(0xFFE50914))
    }
}

@Composable
private fun YouTubeLogoIcon(modifier: Modifier = Modifier) {
    Canvas(modifier = modifier) {
        val w = size.width
        val h = size.height
        drawRoundRect(
            color = Color(0xFFFF0000),
            topLeft = Offset.Zero,
            size = Size(w, h),
            cornerRadius = CornerRadius(h * 0.28f, h * 0.28f)
        )
        val playTriangle = Path().apply {
            moveTo(w * 0.40f, h * 0.27f)
            lineTo(w * 0.40f, h * 0.73f)
            lineTo(w * 0.68f, h * 0.50f)
            close()
        }
        drawPath(path = playTriangle, color = Color.White)
    }
}

@Composable
private fun AppsGridIcon(
    tint: Color,
    modifier: Modifier = Modifier
) {
    Canvas(modifier = modifier) {
        val stroke = Stroke(width = size.minDimension * 0.11f, join = StrokeJoin.Round)
        val gap = size.minDimension * 0.16f
        val pad = size.minDimension * 0.08f
        val cell = (size.minDimension - pad * 2f - gap) / 2f
        val cr = CornerRadius(cell * 0.24f, cell * 0.24f)

        val positions = listOf(
            Offset(pad, pad),
            Offset(pad + cell + gap, pad),
            Offset(pad, pad + cell + gap),
            Offset(pad + cell + gap, pad + cell + gap)
        )
        positions.forEach { topLeft ->
            drawRoundRect(
                color = tint,
                topLeft = topLeft,
                size = Size(cell, cell),
                cornerRadius = cr,
                style = stroke
            )
        }
    }
}

@Composable
private fun CursorArrowIcon(
    tint: Color,
    modifier: Modifier = Modifier
) {
    Canvas(modifier = modifier) {
        val w = size.width
        val h = size.height
        val pointer = Path().apply {
            moveTo(w * 0.16f, h * 0.10f)
            lineTo(w * 0.86f, h * 0.44f)
            lineTo(w * 0.55f, h * 0.56f)
            lineTo(w * 0.43f, h * 0.88f)
            close()
        }
        drawPath(
            path = pointer,
            color = tint,
            style = Stroke(
                width = size.minDimension * 0.12f,
                cap = StrokeCap.Round,
                join = StrokeJoin.Round
            )
        )
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun QuickPill(
    label: String,
    subtitle: String? = null,
    modifier: Modifier = Modifier,
    onClick: () -> Unit,
    onLongClick: (() -> Unit)? = null,
    iconContent: @Composable () -> Unit
) {
    Surface(
        shape = RoundedCornerShape(14.dp),
        color = SurfaceDark,
        border = BorderStroke(1.dp, BorderSubtle),
        modifier = modifier
            .height(50.dp)
            .combinedClickable(
                onClick = onClick,
                onLongClick = onLongClick
            )
    ) {
        Row(
            modifier = Modifier
                .fillMaxSize()
                .padding(horizontal = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.Center
        ) {
            iconContent()
            Spacer(modifier = Modifier.width(6.dp))
            Column(
                horizontalAlignment = Alignment.Start,
                verticalArrangement = Arrangement.Center
            ) {
                Text(
                    text = label,
                    color = TextPrimary,
                    fontSize = 12.sp,
                    fontWeight = FontWeight.Medium,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                if (!subtitle.isNullOrBlank()) {
                    Text(
                        text = subtitle,
                        color = TextMuted,
                        fontSize = 10.sp,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
        }
    }
}

@Composable
private fun GridKey(
    icon: ImageVector,
    label: String,
    iconTint: Color = TextPrimary,
    modifier: Modifier = Modifier,
    onClick: () -> Unit
) {
    Surface(
        shape = RoundedCornerShape(14.dp),
        color = SurfaceDark,
        border = BorderStroke(1.dp, BorderSubtle),
        modifier = modifier
            .height(58.dp)
            .clickable(onClick = onClick)
    ) {
        Column(
            modifier = Modifier.fillMaxSize(),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center
        ) {
            Icon(
                imageVector = icon,
                contentDescription = label,
                tint = iconTint,
                modifier = Modifier.size(22.dp)
            )
            Spacer(modifier = Modifier.height(2.dp))
            Text(text = label, color = TextMuted, fontSize = 10.sp, maxLines = 1)
        }
    }
}

@Composable
private fun MediaPill(
    icon: ImageVector,
    contentDescription: String,
    iconTint: Color = TextPrimary,
    modifier: Modifier = Modifier,
    onClick: () -> Unit
) {
    Surface(
        shape = RoundedCornerShape(12.dp),
        color = SurfaceDark,
        border = BorderStroke(1.dp, BorderSubtle),
        modifier = modifier
            .height(42.dp)
            .clickable(onClick = onClick)
    ) {
        Box(contentAlignment = Alignment.Center) {
            Icon(
                imageVector = icon,
                contentDescription = contentDescription,
                tint = iconTint,
                modifier = Modifier.size(22.dp)
            )
        }
    }
}
