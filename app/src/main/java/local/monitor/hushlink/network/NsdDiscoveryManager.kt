package local.monitor.hushlink.network

import android.content.Context
import android.net.nsd.NsdManager
import android.net.nsd.NsdServiceInfo
import android.net.wifi.WifiManager
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.util.Log
import local.monitor.hushlink.model.DiscoveredBabyUnit
import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.Inet4Address
import java.net.InetAddress
import java.net.SocketTimeoutException
import java.util.ArrayDeque
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicBoolean

class NsdDiscoveryManager(context: Context) {

    private val appContext = context.applicationContext
    private val nsdManager = appContext.getSystemService(Context.NSD_SERVICE) as? NsdManager
    private val wifiManager = appContext.getSystemService(Context.WIFI_SERVICE) as? WifiManager
    private val mainHandler = Handler(Looper.getMainLooper())

    private val stateLock = Any()
    private var registrationListener: NsdManager.RegistrationListener? = null
    private var discoveryListener: NsdManager.DiscoveryListener? = null
    private var multicastLock: WifiManager.MulticastLock? = null
    private var isDiscovering = false
    private val wantDiscovering = AtomicBoolean(false)
    private var hasRetriedStart = false
    private var retryRunnable: Runnable? = null

    private val executor = Executors.newSingleThreadExecutor()
    private val mdnsDiscoveredMap = ConcurrentHashMap<String, DiscoveredBabyUnit>()
    private val udpDiscoveredMap = ConcurrentHashMap<String, TimestampedUnit>()
    private val serviceInfoCallbacks = ConcurrentHashMap<String, NsdManager.ServiceInfoCallback>()

    // UDP active scanner (works reliably even when mDNS stalls after disconnect)
    private var udpSocket: DatagramSocket? = null
    private var udpThread: Thread? = null

    // Legacy serialized resolve queue for API 29-33
    private val resolveQueue = ArrayDeque<NsdServiceInfo>()
    private var isResolvingLegacy = false

    @Volatile
    private var onUnitsChangedCallback: ((List<DiscoveredBabyUnit>) -> Unit)? = null

    @Volatile
    private var lastKnownHostHint: String? = null

    private data class TimestampedUnit(
        val unit: DiscoveredBabyUnit,
        val lastSeenMs: Long
    )

    fun registerBabyUnit(port: Int) {
        unregisterBabyUnit()
        val manager = nsdManager ?: return
        val deviceName = Build.MODEL?.takeIf { it.isNotBlank() } ?: "Android"
        val serviceInfo = NsdServiceInfo().apply {
            serviceName = "Hushlink - $deviceName"
            serviceType = SERVICE_TYPE
            setPort(port)
        }
        val listener = object : NsdManager.RegistrationListener {
            override fun onServiceRegistered(info: NsdServiceInfo) {
                Log.i(TAG, "NSD registered: ${info.serviceName} on port $port")
            }

            override fun onRegistrationFailed(info: NsdServiceInfo, errorCode: Int) {
                Log.w(TAG, "NSD registration failed: errorCode=$errorCode")
            }

            override fun onServiceUnregistered(info: NsdServiceInfo) {
                Log.i(TAG, "NSD unregistered: ${info.serviceName}")
            }

            override fun onUnregistrationFailed(info: NsdServiceInfo, errorCode: Int) {
                Log.w(TAG, "NSD unregistration failed: errorCode=$errorCode")
            }
        }
        registrationListener = listener
        try {
            manager.registerService(serviceInfo, NsdManager.PROTOCOL_DNS_SD, listener)
        } catch (e: Exception) {
            Log.w(TAG, "Failed to register NSD service", e)
            registrationListener = null
        }
    }

    fun unregisterBabyUnit() {
        val manager = nsdManager ?: return
        val listener = registrationListener ?: return
        registrationListener = null
        try {
            manager.unregisterService(listener)
        } catch (e: Exception) {
            Log.w(TAG, "Failed to unregister NSD service", e)
        }
    }

    fun startParentDiscovery(
        lastKnownHost: String? = null,
        onUnitsChanged: (List<DiscoveredBabyUnit>) -> Unit
    ) {
        stopParentDiscovery()
        synchronized(stateLock) {
            wantDiscovering.set(true)
            hasRetriedStart = false
            lastKnownHostHint = lastKnownHost?.trim()?.takeIf { it.isNotBlank() }
            onUnitsChangedCallback = onUnitsChanged
            mdnsDiscoveredMap.clear()
            udpDiscoveredMap.clear()
        }
        onUnitsChanged(emptyList())

        acquireMulticastLock()
        startMdnsDiscovery()
        startUdpScanner(lastKnownHostHint)
    }

    private fun startMdnsDiscovery() {
        val manager = nsdManager ?: return
        if (!wantDiscovering.get()) return

        val listener = object : NsdManager.DiscoveryListener {
            override fun onDiscoveryStarted(serviceType: String) {
                synchronized(stateLock) {
                    isDiscovering = true
                }
                Log.i(TAG, "NSD discovery started for $serviceType")
            }

            override fun onServiceFound(serviceInfo: NsdServiceInfo) {
                if (!wantDiscovering.get()) return
                val type = serviceInfo.serviceType ?: return
                if (!type.contains("_hushlink._tcp")) return
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
                    resolveServiceApi34(manager, serviceInfo)
                } else {
                    enqueueLegacyResolve(manager, serviceInfo)
                }
            }

            override fun onServiceLost(serviceInfo: NsdServiceInfo) {
                val name = serviceInfo.serviceName ?: return
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
                    serviceInfoCallbacks.remove(name)?.let { cb ->
                        try {
                            manager.unregisterServiceInfoCallback(cb)
                        } catch (_: Exception) {
                        }
                    }
                }
                if (mdnsDiscoveredMap.remove(name) != null) {
                    emitUnits()
                }
            }

            override fun onDiscoveryStopped(serviceType: String) {
                synchronized(stateLock) {
                    isDiscovering = false
                }
                Log.i(TAG, "NSD discovery stopped")
            }

            override fun onStartDiscoveryFailed(serviceType: String, errorCode: Int) {
                synchronized(stateLock) {
                    isDiscovering = false
                    if (discoveryListener === this) {
                        discoveryListener = null
                    }
                }
                Log.w(TAG, "NSD start discovery failed: $errorCode")
                scheduleSingleMdnsRetry()
            }

            override fun onStopDiscoveryFailed(serviceType: String, errorCode: Int) {
                synchronized(stateLock) {
                    isDiscovering = false
                }
                Log.w(TAG, "NSD stop discovery failed: $errorCode")
            }
        }

        synchronized(stateLock) {
            if (!wantDiscovering.get()) return
            discoveryListener = listener
        }
        try {
            manager.discoverServices(SERVICE_TYPE, NsdManager.PROTOCOL_DNS_SD, listener)
        } catch (e: Exception) {
            Log.w(TAG, "Failed to start NSD discovery", e)
            synchronized(stateLock) {
                if (discoveryListener === listener) {
                    discoveryListener = null
                }
            }
            scheduleSingleMdnsRetry()
        }
    }

    private fun scheduleSingleMdnsRetry() {
        val shouldRetry = synchronized(stateLock) {
            if (!wantDiscovering.get() || hasRetriedStart) {
                false
            } else {
                hasRetriedStart = true
                true
            }
        }
        if (!shouldRetry) return
        val runnable = Runnable {
            if (wantDiscovering.get()) {
                Log.i(TAG, "Retrying NSD discovery once after start failure")
                startMdnsDiscovery()
            }
        }
        synchronized(stateLock) {
            retryRunnable = runnable
        }
        mainHandler.postDelayed(runnable, 600L)
    }

    private fun startUdpScanner(lastKnownHost: String?) {
        val socket = try {
            DatagramSocket().apply {
                broadcast = true
                soTimeout = UDP_SOCKET_TIMEOUT_MS
            }
        } catch (e: Exception) {
            Log.w(TAG, "Could not open UDP discovery socket", e)
            return
        }

        udpSocket = socket
        val thread = Thread({
            val probeData = LanDiscoveryProtocol.probeBytes()
            val recvBuf = ByteArray(1024)
            var lastProbeAtMs = 0L

            while (wantDiscovering.get() && !socket.isClosed) {
                val now = System.currentTimeMillis()
                if (now - lastProbeAtMs >= UDP_PROBE_INTERVAL_MS) {
                    lastProbeAtMs = now
                    sendUdpProbes(socket, probeData, lastKnownHost)
                    pruneStaleUdpUnits(now)
                }

                try {
                    val packet = DatagramPacket(recvBuf, recvBuf.size)
                    socket.receive(packet)
                    val senderIp = packet.address?.hostAddress ?: continue
                    val unit = LanDiscoveryProtocol.parseResponse(
                        data = packet.data,
                        length = packet.length,
                        senderHost = senderIp
                    ) ?: continue
                    val key = "${unit.host}:${unit.port}"
                    udpDiscoveredMap[key] = TimestampedUnit(unit, System.currentTimeMillis())
                    emitUnits()
                } catch (_: SocketTimeoutException) {
                    // Normal polling timeout
                } catch (e: Exception) {
                    if (wantDiscovering.get() && !socket.isClosed) {
                        Log.w(TAG, "UDP discovery receive error: ${e.message}")
                    }
                    break
                }
            }
        }, "Hushlink-UdpDiscovery").apply {
            isDaemon = true
            start()
        }
        udpThread = thread
    }

    private fun sendUdpProbes(
        socket: DatagramSocket,
        probeData: ByteArray,
        lastKnownHost: String?
    ) {
        for (addr in LanDiscoveryProtocol.getLanBroadcastAddresses()) {
            try {
                val pkt = DatagramPacket(
                    probeData,
                    probeData.size,
                    addr,
                    LanDiscoveryProtocol.DISCOVERY_UDP_PORT
                )
                socket.send(pkt)
            } catch (_: Exception) {
            }
        }
        if (!lastKnownHost.isNullOrBlank()) {
            try {
                val target = InetAddress.getByName(lastKnownHost)
                val pkt = DatagramPacket(
                    probeData,
                    probeData.size,
                    target,
                    LanDiscoveryProtocol.DISCOVERY_UDP_PORT
                )
                socket.send(pkt)
            } catch (_: Exception) {
            }
        }
    }

    private fun pruneStaleUdpUnits(nowMs: Long) {
        var removed = false
        val iterator = udpDiscoveredMap.entries.iterator()
        while (iterator.hasNext()) {
            val entry = iterator.next()
            if (nowMs - entry.value.lastSeenMs > UDP_STALE_TIMEOUT_MS) {
                iterator.remove()
                removed = true
            }
        }
        if (removed) {
            emitUnits()
        }
    }

    fun stopParentDiscovery() {
        val manager = nsdManager
        val listenerToStop: NsdManager.DiscoveryListener?
        val runnableToCancel: Runnable?
        val socketToClose: DatagramSocket?
        val threadToInterrupt: Thread?

        synchronized(stateLock) {
            wantDiscovering.set(false)
            runnableToCancel = retryRunnable
            retryRunnable = null
            listenerToStop = discoveryListener
            discoveryListener = null
            isDiscovering = false
            onUnitsChangedCallback = null
            socketToClose = udpSocket
            udpSocket = null
            threadToInterrupt = udpThread
            udpThread = null
        }

        if (runnableToCancel != null) {
            mainHandler.removeCallbacks(runnableToCancel)
        }

        try {
            socketToClose?.close()
        } catch (_: Exception) {
        }
        threadToInterrupt?.interrupt()

        if (manager != null && Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            serviceInfoCallbacks.values.forEach { cb ->
                try {
                    manager.unregisterServiceInfoCallback(cb)
                } catch (_: Exception) {
                }
            }
            serviceInfoCallbacks.clear()
        }
        synchronized(resolveQueue) {
            resolveQueue.clear()
            isResolvingLegacy = false
        }
        if (manager != null && listenerToStop != null) {
            try {
                manager.stopServiceDiscovery(listenerToStop)
            } catch (e: Exception) {
                Log.w(TAG, "Failed to stop NSD discovery", e)
            }
        }
        releaseMulticastLock()
    }

    private fun resolveServiceApi34(manager: NsdManager, serviceInfo: NsdServiceInfo) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.UPSIDE_DOWN_CAKE) return
        val key = serviceInfo.serviceName ?: return
        if (serviceInfoCallbacks.containsKey(key)) return

        val callback = object : NsdManager.ServiceInfoCallback {
            override fun onServiceInfoCallbackRegistrationFailed(errorCode: Int) {
                serviceInfoCallbacks.remove(key)
            }

            override fun onServiceUpdated(updatedInfo: NsdServiceInfo) {
                val host = updatedInfo.hostAddresses
                    .filterIsInstance<Inet4Address>()
                    .firstOrNull { !it.isLoopbackAddress }
                    ?.hostAddress
                    ?: updatedInfo.hostAddresses.firstOrNull { !it.isLoopbackAddress }?.hostAddress
                    ?: return
                val port = updatedInfo.port
                if (port <= 0) return
                mdnsDiscoveredMap[updatedInfo.serviceName] = DiscoveredBabyUnit(
                    serviceName = updatedInfo.serviceName,
                    host = host,
                    port = port
                )
                emitUnits()
            }

            override fun onServiceLost() {
                if (mdnsDiscoveredMap.remove(key) != null) {
                    emitUnits()
                }
            }

            override fun onServiceInfoCallbackUnregistered() {
                serviceInfoCallbacks.remove(key)
            }
        }

        serviceInfoCallbacks[key] = callback
        try {
            manager.registerServiceInfoCallback(serviceInfo, executor, callback)
        } catch (e: Exception) {
            serviceInfoCallbacks.remove(key)
            Log.w(TAG, "registerServiceInfoCallback failed", e)
        }
    }

    private fun enqueueLegacyResolve(manager: NsdManager, serviceInfo: NsdServiceInfo) {
        synchronized(resolveQueue) {
            resolveQueue.addLast(serviceInfo)
            if (!isResolvingLegacy) {
                resolveNextLegacy(manager)
            }
        }
    }

    @Suppress("DEPRECATION")
    private fun resolveNextLegacy(manager: NsdManager) {
        val next = synchronized(resolveQueue) {
            if (resolveQueue.isEmpty() || !wantDiscovering.get()) {
                isResolvingLegacy = false
                return
            }
            isResolvingLegacy = true
            resolveQueue.removeFirst()
        }
        try {
            manager.resolveService(next, object : NsdManager.ResolveListener {
                override fun onResolveFailed(info: NsdServiceInfo, errorCode: Int) {
                    Log.w(TAG, "Legacy NSD resolve failed for ${info.serviceName}: $errorCode")
                    resolveNextLegacy(manager)
                }

                override fun onServiceResolved(resolved: NsdServiceInfo) {
                    val host = resolved.host?.hostAddress
                    val port = resolved.port
                    if (!host.isNullOrBlank() && port > 0) {
                        mdnsDiscoveredMap[resolved.serviceName] = DiscoveredBabyUnit(
                            serviceName = resolved.serviceName,
                            host = host,
                            port = port
                        )
                        emitUnits()
                    }
                    resolveNextLegacy(manager)
                }
            })
        } catch (e: Exception) {
            Log.w(TAG, "Legacy resolveService threw", e)
            resolveNextLegacy(manager)
        }
    }

    private fun emitUnits() {
        val callback = onUnitsChangedCallback ?: return
        val merged = LinkedHashMap<String, DiscoveredBabyUnit>()
        mdnsDiscoveredMap.values.forEach { unit ->
            merged["${unit.host}:${unit.port}"] = unit
        }
        udpDiscoveredMap.values.forEach { tsUnit ->
            val key = "${tsUnit.unit.host}:${tsUnit.unit.port}"
            if (!merged.containsKey(key)) {
                merged[key] = tsUnit.unit
            }
        }
        val sorted = merged.values.sortedBy { it.serviceName.lowercase() }
        callback.invoke(sorted)
    }

    private fun acquireMulticastLock() {
        try {
            val lock = multicastLock ?: wifiManager?.createMulticastLock("hushlink_nsd_lock")?.apply {
                setReferenceCounted(false)
            }.also { multicastLock = it }
            if (lock != null && !lock.isHeld) {
                lock.acquire()
            }
        } catch (e: Exception) {
            Log.w(TAG, "Could not acquire MulticastLock", e)
        }
    }

    private fun releaseMulticastLock() {
        try {
            multicastLock?.let {
                if (it.isHeld) {
                    it.release()
                }
            }
        } catch (e: Exception) {
            Log.w(TAG, "Could not release MulticastLock", e)
        }
    }

    companion object {
        private const val TAG = "NsdDiscoveryManager"
        const val SERVICE_TYPE = "_hushlink._tcp."
        private const val UDP_SOCKET_TIMEOUT_MS = 600
        private const val UDP_PROBE_INTERVAL_MS = 2_000L
        private const val UDP_STALE_TIMEOUT_MS = 8_000L
    }
}
