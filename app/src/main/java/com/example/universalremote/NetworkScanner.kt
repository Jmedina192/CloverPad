package com.example.universalremote

import android.content.Context
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import android.net.nsd.NsdManager
import android.net.nsd.NsdServiceInfo
import android.net.wifi.WifiManager
import android.os.Build
import android.util.Log
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import java.net.DatagramPacket
import java.net.Inet4Address
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.MulticastSocket
import java.net.NetworkInterface
import java.net.Socket
import java.net.SocketTimeoutException
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.Executors

enum class TvPlatform(val displayName: String) {
    WEBOS("LG webOS"),
    ANDROID_TV("Android TV")
}

data class DiscoveredDevice(
    val name: String,
    val ip: String,
    val platform: TvPlatform,
    val mac: String? = null
)

object NetworkScanner {

    private const val TAG = "TVScan"
    private const val ANDROID_TV_NSD_TYPE = "_androidtvremote2._tcp."

    suspend fun discoverLocalTvs(
        context: Context,
        onError: (String) -> Unit = {}
    ): List<DiscoveredDevice> = withContext(Dispatchers.IO) {
        val appContext = context.applicationContext
        val wifiManager = appContext.getSystemService(Context.WIFI_SERVICE) as WifiManager
        val cm = appContext.getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager

        val wifiNetwork = cm.activeNetwork?.takeIf { network ->
            cm.getNetworkCapabilities(network)
                ?.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) == true
        }

        val found = ConcurrentHashMap<String, DiscoveredDevice>()

        fun record(device: DiscoveredDevice, preferExistingName: Boolean = false) {
            found.compute(device.ip) { _, existing ->
                when {
                    existing == null -> device
                    preferExistingName -> existing.copy(mac = existing.mac ?: device.mac)
                    else -> device.copy(mac = device.mac ?: existing.mac)
                }
            }
        }

        coroutineScope {
            // 1. mDNS / NSD discovery for Android TV & Google TV (_androidtvremote2._tcp.)
            val nsdJob = async {
                discoverAndroidTvsViaNsd(appContext) { device ->
                    record(device, preferExistingName = false)
                }
            }

            // 2. SSDP multicast discovery for LG webOS TVs
            val ssdpJob = async {
                discoverWebOsViaSsdp(wifiManager, wifiNetwork) { device ->
                    record(device, preferExistingName = true)
                }
            }

            // 3. Parallel unicast TCP fallback for both LG webOS (3001/3000) & Android TV (6466)
            val tcpJob = async {
                val localIpv4 = getWifiIpv4Address(cm, wifiNetwork)
                if (localIpv4 == null) {
                    onError("Not connected to Wi-Fi")
                    return@async
                }
                val subnet = localIpv4.substringBeforeLast('.')
                val targetPorts = listOf(
                    3001 to TvPlatform.WEBOS,
                    6466 to TvPlatform.ANDROID_TV,
                    3000 to TvPlatform.WEBOS
                )
                coroutineScope {
                    (1..254).map { host ->
                        async {
                            val ip = "$subnet.$host"
                            if (ip == localIpv4) return@async
                            for ((port, platform) in targetPorts) {
                                try {
                                    Socket().use { socket ->
                                        wifiNetwork?.bindSocket(socket)
                                        socket.connect(InetSocketAddress(ip, port), 450)
                                    }
                                    val label = when (platform) {
                                        TvPlatform.WEBOS -> "LG webOS TV"
                                        TvPlatform.ANDROID_TV -> "Android TV"
                                    }
                                    record(DiscoveredDevice(label, ip, platform), preferExistingName = true)
                                    break
                                } catch (_: Exception) {
                                }
                            }
                        }
                    }.awaitAll()
                }
            }

            nsdJob.await()
            ssdpJob.await()
            tcpJob.await()
        }

        found.values
            .sortedWith(compareBy<DiscoveredDevice> { it.platform.ordinal }.thenBy { it.name.lowercase() })
    }

    private suspend fun discoverAndroidTvsViaNsd(
        context: Context,
        onFound: (DiscoveredDevice) -> Unit
    ) {
        val nsdManager = context.getSystemService(Context.NSD_SERVICE) as? NsdManager ?: return
        val executor = Executors.newSingleThreadExecutor()

        val discoveryListener = object : NsdManager.DiscoveryListener {
            override fun onStartDiscoveryFailed(serviceType: String, errorCode: Int) {
                Log.w(TAG, "NSD start failed: $errorCode")
            }

            override fun onStopDiscoveryFailed(serviceType: String, errorCode: Int) {}
            override fun onDiscoveryStarted(serviceType: String) {}
            override fun onDiscoveryStopped(serviceType: String) {}
            override fun onServiceLost(serviceInfo: NsdServiceInfo) {}

            override fun onServiceFound(serviceInfo: NsdServiceInfo) {
                resolveNsdService(nsdManager, executor, serviceInfo, onFound)
            }
        }

        try {
            nsdManager.discoverServices(ANDROID_TV_NSD_TYPE, NsdManager.PROTOCOL_DNS_SD, discoveryListener)
            delay(2500)
        } catch (e: Exception) {
            Log.w(TAG, "NSD discovery error: ${e.message}")
        } finally {
            try {
                nsdManager.stopServiceDiscovery(discoveryListener)
            } catch (_: Exception) {
            }
            executor.shutdownNow()
        }
    }

    @Suppress("DEPRECATION")
    private fun resolveNsdService(
        nsdManager: NsdManager,
        executor: java.util.concurrent.Executor,
        serviceInfo: NsdServiceInfo,
        onFound: (DiscoveredDevice) -> Unit
    ) {
        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
                val callback = object : NsdManager.ServiceInfoCallback {
                    override fun onServiceInfoCallbackRegistrationFailed(errorCode: Int) {}
                    override fun onServiceLost() {}
                    override fun onServiceInfoCallbackUnregistered() {}
                    override fun onServiceUpdated(info: NsdServiceInfo) {
                        val ip = info.hostAddresses
                            .filterIsInstance<Inet4Address>()
                            .mapNotNull { it.hostAddress }
                            .firstOrNull { WifiRemoteTransport.isPrivateLanIp(it) }
                        if (ip != null) {
                            val friendlyName = info.serviceName.trim().ifBlank { "Android TV" }
                            onFound(DiscoveredDevice(friendlyName, ip, TvPlatform.ANDROID_TV))
                            try {
                                nsdManager.unregisterServiceInfoCallback(this)
                            } catch (_: Exception) {
                            }
                        }
                    }
                }
                nsdManager.registerServiceInfoCallback(serviceInfo, executor, callback)
            } else {
                nsdManager.resolveService(
                    serviceInfo,
                    object : NsdManager.ResolveListener {
                        override fun onResolveFailed(info: NsdServiceInfo, errorCode: Int) {}
                        override fun onServiceResolved(info: NsdServiceInfo) {
                            val ip = info.host?.hostAddress ?: return
                            if (WifiRemoteTransport.isPrivateLanIp(ip)) {
                                val friendlyName = info.serviceName.trim().ifBlank { "Android TV" }
                                onFound(DiscoveredDevice(friendlyName, ip, TvPlatform.ANDROID_TV))
                            }
                        }
                    }
                )
            }
        } catch (e: Exception) {
            Log.w(TAG, "NSD resolve error: ${e.message}")
        }
    }

    private fun discoverWebOsViaSsdp(
        wifiManager: WifiManager,
        wifiNetwork: Network?,
        onFound: (DiscoveredDevice) -> Unit
    ) {
        val multicastLock = wifiManager.createMulticastLock("tv_ssdp_lock").apply {
            setReferenceCounted(true)
            acquire()
        }
        try {
            val queries = listOf(
                buildString {
                    append("M-SEARCH * HTTP/1.1\r\n")
                    append("HOST: 239.255.255.250:1900\r\n")
                    append("MAN: \"ssdp:discover\"\r\n")
                    append("MX: 2\r\n")
                    append("ST: urn:dial-multiscreen-org:service:dial:1\r\n")
                    append("\r\n")
                }.toByteArray(),
                buildString {
                    append("M-SEARCH * HTTP/1.1\r\n")
                    append("HOST: 239.255.255.250:1900\r\n")
                    append("MAN: \"ssdp:discover\"\r\n")
                    append("MX: 2\r\n")
                    append("ST: ssdp:all\r\n")
                    append("\r\n")
                }.toByteArray()
            )

            MulticastSocket().use { socket ->
                socket.reuseAddress = true
                socket.soTimeout = 1800
                wifiNetwork?.bindSocket(socket)

                val wifiIface = NetworkInterface.getByName("wlan0")
                if (wifiIface != null && wifiIface.isUp) {
                    socket.networkInterface = wifiIface
                }

                val group = InetAddress.getByName("239.255.255.250")
                queries.forEach { queryBytes ->
                    socket.send(DatagramPacket(queryBytes, queryBytes.size, group, 1900))
                }

                val buffer = ByteArray(4096)
                val endTime = System.currentTimeMillis() + 2300
                while (System.currentTimeMillis() < endTime) {
                    try {
                        val responsePacket = DatagramPacket(buffer, buffer.size)
                        socket.receive(responsePacket)
                        val response = String(responsePacket.data, 0, responsePacket.length)
                        val ip = responsePacket.address.hostAddress ?: continue
                        if (!WifiRemoteTransport.isPrivateLanIp(ip)) continue
                        val lower = response.lowercase()
                        val wakeupMac = WifiRemoteTransport.extractMacFromSsdp(response)
                        if (lower.contains("webos") || lower.contains("lge") || lower.contains("lg smart tv") || wakeupMac != null) {
                            if (lower.contains("webos") || lower.contains("lge") || lower.contains("lg smart tv")) {
                                onFound(DiscoveredDevice("LG webOS TV", ip, TvPlatform.WEBOS, mac = wakeupMac))
                            }
                        }
                    } catch (_: SocketTimeoutException) {
                        break
                    }
                }
            }
        } catch (e: Exception) {
            Log.w(TAG, "SSDP blocked (${e.message})")
        } finally {
            if (multicastLock.isHeld) multicastLock.release()
        }
    }

    private fun getWifiIpv4Address(
        cm: ConnectivityManager,
        wifiNetwork: Network?
    ): String? {
        if (wifiNetwork != null) {
            val linkProps = cm.getLinkProperties(wifiNetwork)
            val addr = linkProps?.linkAddresses
                ?.mapNotNull { it.address as? Inet4Address }
                ?.firstOrNull { !it.isLoopbackAddress && WifiRemoteTransport.isPrivateLanIp(it.hostAddress.orEmpty()) }
                ?.hostAddress
            if (addr != null) return addr
        }
        return try {
            NetworkInterface.getNetworkInterfaces()?.toList()
                ?.asSequence()
                ?.filter { it.isUp && !it.isLoopback }
                ?.flatMap { it.inetAddresses.toList().asSequence() }
                ?.filterIsInstance<Inet4Address>()
                ?.mapNotNull { it.hostAddress }
                ?.firstOrNull { WifiRemoteTransport.isPrivateLanIp(it) }
        } catch (_: Exception) {
            null
        }
    }
}
