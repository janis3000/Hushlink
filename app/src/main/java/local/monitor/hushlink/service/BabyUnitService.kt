package local.monitor.hushlink.service

import android.annotation.SuppressLint
import android.app.NotificationManager
import android.app.Service
import android.content.Context
import android.content.Intent
import android.media.AudioFormat
import android.media.AudioManager
import android.media.AudioRecord
import android.media.MediaRecorder
import android.net.wifi.WifiManager
import android.os.Build
import android.os.IBinder
import android.os.PowerManager
import android.util.Log
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.channels.BufferOverflow
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import local.monitor.hushlink.audio.AudioMath
import local.monitor.hushlink.audio.WindAudioProcessor
import local.monitor.hushlink.model.BabyStatus
import local.monitor.hushlink.model.MonitorRepository
import local.monitor.hushlink.model.ServiceCommand
import local.monitor.hushlink.network.LanDiscoveryProtocol
import local.monitor.hushlink.network.NetworkUtils
import local.monitor.hushlink.network.NsdDiscoveryManager
import local.monitor.hushlink.network.PacketProtocol
import local.monitor.hushlink.network.PinRateLimiter
import local.monitor.hushlink.network.SessionCipher
import local.monitor.hushlink.network.SessionCrypto
import local.monitor.hushlink.network.SessionRole
import local.monitor.hushlink.notification.NotificationChannels
import local.monitor.hushlink.notification.NotificationFactory
import java.io.BufferedInputStream
import java.io.BufferedOutputStream
import java.io.DataInputStream
import java.io.DataOutputStream
import java.io.IOException
import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.InetSocketAddress
import java.net.ServerSocket
import java.net.Socket
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicReference

class BabyUnitService : Service() {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private lateinit var repository: MonitorRepository
    private lateinit var nsdManager: NsdDiscoveryManager
    private var notificationManager: NotificationManager? = null

    private var wakeLock: PowerManager.WakeLock? = null
    private var wifiLock: WifiManager.WifiLock? = null
    private var multicastLock: WifiManager.MulticastLock? = null

    private var serverSocket: ServerSocket? = null
    private var discoverySocket: DatagramSocket? = null
    private val activeClientRef = AtomicReference<ClientSession?>(null)
    private var audioRecord: AudioRecord? = null
    private val windProcessor = WindAudioProcessor()
    private val pinRateLimiter = PinRateLimiter()

    private var serverJob: Job? = null
    private var discoveryResponderJob: Job? = null
    private var captureJob: Job? = null
    private var currentPin: String = "0000"
    private var listeningPort: Int = PacketProtocol.DEFAULT_PORT
    private var sessionStartMs: Long = 0L
    private val goodbyeSent = AtomicBoolean(false)

    private inner class ClientSession(
        val socket: Socket,
        val input: DataInputStream,
        val output: DataOutputStream,
        val remoteIp: String,
        val cipher: SessionCipher
    ) {
        private val writeLock = Any()
        private val closed = AtomicBoolean(false)
        val audioQueue = Channel<ByteArray>(
            capacity = 12,
            onBufferOverflow = BufferOverflow.DROP_OLDEST
        )
        var writerJob: Job? = null
        var heartbeatJob: Job? = null
        var readerJob: Job? = null

        fun enqueueAudio(pcmBytes: ByteArray) {
            if (!closed.get()) {
                audioQueue.trySend(pcmBytes)
            }
        }

        fun sendPacketDirect(type: Byte, payload: ByteArray): Boolean {
            if (closed.get()) return false
            return try {
                synchronized(writeLock) {
                    PacketProtocol.writeEncryptedPacket(output, cipher, type, payload)
                }
                true
            } catch (_: IOException) {
                false
            }
        }

        fun sendGoodbyeAndClose() {
            if (closed.compareAndSet(false, true)) {
                audioQueue.close()
                writerJob?.cancel()
                heartbeatJob?.cancel()
                readerJob?.cancel()
                try {
                    synchronized(writeLock) {
                        PacketProtocol.writeEncryptedPacket(
                            output,
                            cipher,
                            PacketProtocol.TYPE_GOODBYE,
                            PacketProtocol.goodbyePayload()
                        )
                    }
                    try {
                        socket.shutdownOutput()
                    } catch (_: Exception) {
                    }
                    try {
                        Thread.sleep(100L)
                    } catch (_: InterruptedException) {
                    }
                } catch (_: Exception) {
                }
                try {
                    socket.close()
                } catch (_: Exception) {
                }
            }
        }

        fun startPumps(onDisconnect: (ClientSession) -> Unit) {
            writerJob = scope.launch(Dispatchers.IO) {
                try {
                    for (pcm in audioQueue) {
                        if (!sendPacketDirect(PacketProtocol.TYPE_PCM_AUDIO, pcm)) {
                            onDisconnect(this@ClientSession)
                            break
                        }
                    }
                } catch (_: Exception) {
                    onDisconnect(this@ClientSession)
                }
            }

            heartbeatJob = scope.launch(Dispatchers.IO) {
                while (isActive && !closed.get()) {
                    delay(PacketProtocol.HEARTBEAT_INTERVAL_MS)
                    if (closed.get()) break
                    if (!sendPacketDirect(PacketProtocol.TYPE_HEARTBEAT, PacketProtocol.heartbeatPayload())) {
                        onDisconnect(this@ClientSession)
                        break
                    }
                }
            }

            readerJob = scope.launch(Dispatchers.IO) {
                try {
                    while (isActive && !closed.get()) {
                        val packet = PacketProtocol.readEncryptedPacket(input, cipher)
                        when (packet.type) {
                            PacketProtocol.TYPE_HEARTBEAT -> {
                                // Keepalive from Parent Unit — keeps Wi-Fi radio responsive
                            }

                            PacketProtocol.TYPE_GOODBYE -> {
                                Log.i(TAG, "Parent Unit $remoteIp turned off gracefully")
                                onDisconnect(this@ClientSession)
                                break
                            }
                        }
                    }
                } catch (_: Exception) {
                    onDisconnect(this@ClientSession)
                }
            }
        }

        fun closeQuietly() {
            if (closed.compareAndSet(false, true)) {
                audioQueue.close()
                writerJob?.cancel()
                heartbeatJob?.cancel()
                readerJob?.cancel()
                try {
                    socket.close()
                } catch (_: Exception) {
                }
            }
        }
    }

    override fun onCreate() {
        super.onCreate()
        isRunning = true
        repository = MonitorRepository.getInstance(this)
        nsdManager = NsdDiscoveryManager(this)
        notificationManager = getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager
        acquireLocks()

        scope.launch {
            repository.commands.collect { command ->
                if (command is ServiceCommand.StopBabyUnit) {
                    sendGoodbyeAndStop()
                }
            }
        }
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        currentPin = repository.babyState.value.pin
        if (sessionStartMs == 0L) {
            sessionStartMs = System.currentTimeMillis()
        }
        goodbyeSent.set(false)

        val currentStatus = repository.babyState.value.status
            .takeIf { it != BabyStatus.STOPPED }
            ?: BabyStatus.WAITING_FOR_PARENT

        val notification = NotificationFactory.buildBabyServiceNotification(
            context = this,
            status = currentStatus,
            pin = currentPin,
            port = listeningPort,
            startedAtMs = sessionStartMs
        )
        ServiceCompatHelper.startMicrophoneForeground(
            service = this,
            notificationId = NotificationChannels.NOTIFICATION_ID_BABY_SERVICE,
            notification = notification
        )

        if (serverJob?.isActive != true) {
            startMonitoring()
        }
        return START_STICKY
    }

    override fun onBind(intent: Intent?): IBinder? = null

    private fun sendGoodbyeAndStop() {
        if (goodbyeSent.compareAndSet(false, true)) {
            val session = activeClientRef.getAndSet(null)
            scope.launch(Dispatchers.IO) {
                session?.sendGoodbyeAndClose()
                stopSelf()
            }
        } else {
            stopSelf()
        }
    }

    override fun onDestroy() {
        Log.i(TAG, "BabyUnitService destroying")
        isRunning = false
        serverJob?.cancel()
        discoveryResponderJob?.cancel()
        captureJob?.cancel()

        nsdManager.unregisterBabyUnit()
        try {
            discoverySocket?.close()
        } catch (_: Exception) {
        }
        discoverySocket = null
        val remaining = activeClientRef.getAndSet(null)
        if (remaining != null) {
            if (goodbyeSent.compareAndSet(false, true)) {
                Thread({
                    remaining.sendGoodbyeAndClose()
                }, "Hushlink-BabyGoodbye").apply {
                    isDaemon = true
                    start()
                }
            } else {
                remaining.closeQuietly()
            }
        }

        try {
            serverSocket?.close()
        } catch (_: Exception) {
        }
        serverSocket = null

        stopAndReleaseAudioRecord()
        releaseLocks()
        scope.cancel()

        repository.updateBabyState {
            it.copy(
                status = BabyStatus.STOPPED,
                rmsDbfs = AudioMath.MIN_DBFS,
                isWindDetected = false,
                connectedClientIp = null
            )
        }
        super.onDestroy()
    }

    private fun startMonitoring() {
        val opened = openServerSocket()
        if (opened == null) {
            repository.updateBabyState {
                it.copy(
                    status = BabyStatus.STOPPED,
                    errorMessage = "Could not open local server port."
                )
            }
            stopSelf()
            return
        }
        serverSocket = opened
        listeningPort = opened.localPort
        val localIp = NetworkUtils.getLocalIpv4Address().orEmpty()

        repository.updateBabyState {
            it.copy(
                status = BabyStatus.WAITING_FOR_PARENT,
                localIp = localIp,
                port = listeningPort,
                errorMessage = null,
                connectedClientIp = null
            )
        }
        updateServiceNotification(BabyStatus.WAITING_FOR_PARENT)
        nsdManager.registerBabyUnit(listeningPort)
        startUdpDiscoveryResponder(listeningPort)

        if (!startAudioCapture()) {
            repository.updateBabyState {
                it.copy(
                    status = BabyStatus.STOPPED,
                    errorMessage = "Microphone unavailable or permission denied."
                )
            }
            stopSelf()
            return
        }

        startAcceptLoop(opened)
    }

    private fun openServerSocket(): ServerSocket? {
        return try {
            ServerSocket(PacketProtocol.DEFAULT_PORT).apply { reuseAddress = true }
        } catch (e: IOException) {
            Log.w(TAG, "Port ${PacketProtocol.DEFAULT_PORT} busy, falling back to ephemeral port", e)
            try {
                ServerSocket(0).apply { reuseAddress = true }
            } catch (e2: IOException) {
                Log.e(TAG, "Failed to open ephemeral ServerSocket", e2)
                null
            }
        }
    }

    @SuppressLint("MissingPermission")
    private fun startAudioCapture(): Boolean {
        val minBuffer = AudioRecord.getMinBufferSize(
            AudioMath.SAMPLE_RATE_HZ,
            AudioFormat.CHANNEL_IN_MONO,
            AudioFormat.ENCODING_PCM_16BIT
        )
        if (minBuffer <= 0) {
            Log.e(TAG, "Invalid AudioRecord min buffer size: $minBuffer")
            return false
        }
        val bufferSize = maxOf(minBuffer, AudioMath.CHUNK_BYTES * 4)

        val audioManager = getSystemService(Context.AUDIO_SERVICE) as? AudioManager
        val supportsUnprocessed =
            audioManager?.getProperty(AudioManager.PROPERTY_SUPPORT_AUDIO_SOURCE_UNPROCESSED) == "true"

        val preferredSources = if (supportsUnprocessed) {
            listOf(MediaRecorder.AudioSource.UNPROCESSED, MediaRecorder.AudioSource.MIC)
        } else {
            listOf(MediaRecorder.AudioSource.MIC)
        }

        var record: AudioRecord? = null
        for (source in preferredSources) {
            try {
                val candidate = AudioRecord(
                    source,
                    AudioMath.SAMPLE_RATE_HZ,
                    AudioFormat.CHANNEL_IN_MONO,
                    AudioFormat.ENCODING_PCM_16BIT,
                    bufferSize
                )
                if (candidate.state == AudioRecord.STATE_INITIALIZED) {
                    record = candidate
                    Log.i(
                        TAG,
                        "AudioRecord initialized with source=${if (source == MediaRecorder.AudioSource.UNPROCESSED) "UNPROCESSED" else "MIC"}"
                    )
                    break
                } else {
                    candidate.release()
                }
            } catch (e: Exception) {
                Log.w(TAG, "AudioSource $source failed to initialize", e)
            }
        }

        if (record == null) {
            return false
        }

        audioRecord = record
        try {
            record.startRecording()
        } catch (e: Exception) {
            Log.e(TAG, "AudioRecord.startRecording failed", e)
            stopAndReleaseAudioRecord()
            return false
        }

        captureJob = scope.launch(Dispatchers.IO) {
            val shortChunk = ShortArray(AudioMath.CHUNK_SAMPLES)
            var lastUiUpdateMs = 0L

            while (isActive) {
                var filled = 0
                while (filled < shortChunk.size && isActive) {
                    val read = record.read(
                        shortChunk,
                        filled,
                        shortChunk.size - filled,
                        AudioRecord.READ_BLOCKING
                    )
                    if (read > 0) {
                        filled += read
                    } else if (read == 0) {
                        delay(5)
                    } else {
                        Log.w(TAG, "AudioRecord.read error: $read")
                        delay(20)
                        break
                    }
                }
                if (filled <= 0) continue

                val now = System.currentTimeMillis()
                val chunkCopy = if (filled == shortChunk.size) shortChunk else shortChunk.copyOf(filled)
                val windResult = windProcessor.processChunk(chunkCopy, now)
                if (now - lastUiUpdateMs >= 80L) {
                    lastUiUpdateMs = now
                    val outdoorFilter = repository.babyState.value.outdoorFilterEnabled
                    val displayRms = if (outdoorFilter) windResult.filteredRmsDbfs else windResult.rawRmsDbfs
                    repository.updateBabyState {
                        it.copy(
                            rmsDbfs = displayRms,
                            isWindDetected = windResult.isWindDetected
                        )
                    }
                }

                // Always stream raw unfiltered PCM so Parent Unit controls wind filtering & detection
                val session = activeClientRef.get() ?: continue
                val pcmBytes = AudioMath.shortsToPcm16Le(shortChunk, filled)
                session.enqueueAudio(pcmBytes)
            }
        }
        return true
    }

    private fun startUdpDiscoveryResponder(tcpPort: Int) {
        discoveryResponderJob?.cancel()
        try {
            discoverySocket?.close()
        } catch (_: Exception) {
        }
        val socket = try {
            DatagramSocket(null).apply {
                reuseAddress = true
                broadcast = true
                bind(InetSocketAddress(LanDiscoveryProtocol.DISCOVERY_UDP_PORT))
            }
        } catch (e: Exception) {
            Log.w(TAG, "Could not bind UDP discovery responder on port ${LanDiscoveryProtocol.DISCOVERY_UDP_PORT}", e)
            return
        }
        discoverySocket = socket
        val deviceName = Build.MODEL?.takeIf { it.isNotBlank() } ?: "Android"
        val responseBytes = LanDiscoveryProtocol.buildResponse(tcpPort, "Hushlink - $deviceName")

        discoveryResponderJob = scope.launch(Dispatchers.IO) {
            val recvBuf = ByteArray(512)
            while (isActive && !socket.isClosed) {
                try {
                    val packet = DatagramPacket(recvBuf, recvBuf.size)
                    socket.receive(packet)
                    if (LanDiscoveryProtocol.isProbeMessage(packet.data, packet.length)) {
                        val reply = DatagramPacket(
                            responseBytes,
                            responseBytes.size,
                            packet.address,
                            packet.port
                        )
                        socket.send(reply)
                    }
                } catch (_: IOException) {
                    if (!isActive || socket.isClosed) break
                } catch (_: Exception) {
                }
            }
        }
    }

    private fun startAcceptLoop(server: ServerSocket) {
        serverJob = scope.launch(Dispatchers.IO) {
            while (isActive && !server.isClosed) {
                val clientSocket = try {
                    server.accept()
                } catch (e: IOException) {
                    if (isActive && !server.isClosed) {
                        Log.w(TAG, "ServerSocket.accept failed", e)
                    }
                    break
                }

                scope.launch(Dispatchers.IO) {
                    handleIncomingClient(clientSocket)
                }
            }
        }
    }

    private fun handleIncomingClient(socket: Socket) {
        try {
            socket.tcpNoDelay = true
            socket.keepAlive = true
            socket.sendBufferSize = 65_536
            socket.receiveBufferSize = 65_536
            // Short timeout only for initial encrypted handshake
            socket.soTimeout = 5_000

            val remoteIp = socket.inetAddress?.hostAddress.orEmpty()
            val input = DataInputStream(BufferedInputStream(socket.getInputStream()))
            val output = DataOutputStream(BufferedOutputStream(socket.getOutputStream()))

            // 1. Read Parent's ephemeral ECDH public key + nonce
            val parentHello = PacketProtocol.readPacket(input)
            if (parentHello.type != PacketProtocol.TYPE_KEY_EXCHANGE) {
                PacketProtocol.writePacket(
                    output,
                    PacketProtocol.TYPE_AUTH_RESPONSE,
                    PacketProtocol.authResponsePayload(false)
                )
                socket.close()
                return
            }

            // Rate-limit repeated incorrect PIN attempts per client IP
            if (pinRateLimiter.isLockedOut(remoteIp)) {
                Log.w(TAG, "Rate-limited connection attempt from $remoteIp")
                PacketProtocol.writePacket(
                    output,
                    PacketProtocol.TYPE_AUTH_RESPONSE,
                    byteArrayOf(PacketProtocol.AUTH_RATE_LIMITED)
                )
                socket.close()
                return
            }

            val parsedParentHello = PacketProtocol.parseKeyExchangePayload(parentHello.payload)
            if (parsedParentHello == null) {
                socket.close()
                return
            }
            val (parentNonce, parentPubEncoded) = parsedParentHello
            val parentPublicKey = SessionCrypto.decodePublicKey(parentPubEncoded)

            // 2. Generate Baby's ephemeral ECDH keypair + nonce and respond
            val babyKeyPair = SessionCrypto.generateEphemeralKeyPair()
            val babyPubEncoded = babyKeyPair.public.encoded
            val babyNonce = SessionCrypto.generateNonce()
            PacketProtocol.writePacket(
                output,
                PacketProtocol.TYPE_KEY_EXCHANGE,
                PacketProtocol.keyExchangePayload(babyNonce, babyPubEncoded)
            )

            // 3. Derive mutual auth + AES-256-GCM session keys bound to PIN + ECDH secret
            val sharedSecret = SessionCrypto.computeSharedSecret(babyKeyPair.private, parentPublicKey)
            val material = SessionCrypto.deriveSessionMaterial(
                sharedSecret = sharedSecret,
                pin = currentPin,
                parentPubEncoded = parentPubEncoded,
                parentNonce = parentNonce,
                babyPubEncoded = babyPubEncoded,
                babyNonce = babyNonce
            )

            // 4. Verify Parent's HMAC-SHA256 PIN proof (PIN is never sent in plaintext)
            val authReq = PacketProtocol.readPacket(input)
            val isAuthorized = authReq.type == PacketProtocol.TYPE_AUTH_REQUEST &&
                SessionCrypto.verifyProof(material.parentProof, authReq.payload)

            if (!isAuthorized) {
                val lockedOut = pinRateLimiter.recordFailure(remoteIp)
                Log.w(
                    TAG,
                    "Rejected unauthorized Parent Unit from $remoteIp (lockedOut=$lockedOut)"
                )
                PacketProtocol.writePacket(
                    output,
                    PacketProtocol.TYPE_AUTH_RESPONSE,
                    byteArrayOf(
                        if (lockedOut) PacketProtocol.AUTH_RATE_LIMITED
                        else PacketProtocol.AUTH_REJECTED
                    )
                )
                socket.close()
                return
            }

            pinRateLimiter.recordSuccess(remoteIp)
            PacketProtocol.writePacket(
                output,
                PacketProtocol.TYPE_AUTH_RESPONSE,
                PacketProtocol.authResponseOkPayload(material.babyProof)
            )

            // Authenticated: disable read timeout so reader can idle safely between keepalives
            socket.soTimeout = 0

            val cipher = SessionCipher(SessionRole.BABY, material)
            val newSession = ClientSession(socket, input, output, remoteIp, cipher)

            // Replace any previous client cleanly without tearing down AudioRecord
            val previous = activeClientRef.getAndSet(newSession)
            previous?.closeQuietly()

            newSession.startPumps(::disconnectSession)

            Log.i(TAG, "Encrypted Parent Unit session established from $remoteIp")
            repository.updateBabyState {
                it.copy(
                    status = BabyStatus.LISTENING,
                    connectedClientIp = remoteIp,
                    errorMessage = null
                )
            }
            updateServiceNotification(BabyStatus.LISTENING)
        } catch (e: Exception) {
            Log.w(TAG, "Failed handling encrypted client handshake", e)
            try {
                socket.close()
            } catch (_: Exception) {
            }
        }
    }

    private fun disconnectSession(session: ClientSession) {
        if (activeClientRef.compareAndSet(session, null)) {
            session.closeQuietly()
            Log.i(TAG, "Parent Unit ${session.remoteIp} disconnected; waiting for reconnect")
            repository.updateBabyState {
                it.copy(
                    status = BabyStatus.WAITING_FOR_PARENT,
                    connectedClientIp = null
                )
            }
            updateServiceNotification(BabyStatus.WAITING_FOR_PARENT)
        }
    }

    private fun stopAndReleaseAudioRecord() {
        val rec = audioRecord ?: return
        audioRecord = null
        try {
            if (rec.recordingState == AudioRecord.RECORDSTATE_RECORDING) {
                rec.stop()
            }
        } catch (_: Exception) {
        }
        try {
            rec.release()
        } catch (_: Exception) {
        }
    }

    private fun updateServiceNotification(status: BabyStatus) {
        val notification = NotificationFactory.buildBabyServiceNotification(
            context = this,
            status = status,
            pin = currentPin,
            port = listeningPort,
            startedAtMs = sessionStartMs
        )
        notificationManager?.notify(NotificationChannels.NOTIFICATION_ID_BABY_SERVICE, notification)
    }

    @Suppress("DEPRECATION")
    private fun acquireLocks() {
        try {
            val powerManager = getSystemService(Context.POWER_SERVICE) as? PowerManager
            wakeLock = powerManager?.newWakeLock(
                PowerManager.PARTIAL_WAKE_LOCK,
                "Hushlink::BabyUnitWakeLock"
            )?.apply {
                setReferenceCounted(false)
                acquire()
            }
        } catch (e: Exception) {
            Log.w(TAG, "Could not acquire WakeLock", e)
        }

        try {
            val wifiManager = applicationContext.getSystemService(Context.WIFI_SERVICE) as? WifiManager
            val wifiMode = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                WifiManager.WIFI_MODE_FULL_LOW_LATENCY
            } else {
                WifiManager.WIFI_MODE_FULL_HIGH_PERF
            }
            wifiLock = wifiManager?.createWifiLock(wifiMode, "Hushlink::BabyUnitWifiLock")?.apply {
                setReferenceCounted(false)
                acquire()
            }
            // Hold MulticastLock so Baby Unit keeps answering incoming mDNS queries while dimmed/idle
            multicastLock = wifiManager?.createMulticastLock("Hushlink::BabyUnitMulticastLock")?.apply {
                setReferenceCounted(false)
                acquire()
            }
        } catch (e: Exception) {
            Log.w(TAG, "Could not acquire WifiLock / MulticastLock", e)
        }
    }

    private fun releaseLocks() {
        try {
            wakeLock?.let { if (it.isHeld) it.release() }
        } catch (_: Exception) {
        }
        wakeLock = null

        try {
            wifiLock?.let { if (it.isHeld) it.release() }
        } catch (_: Exception) {
        }
        wifiLock = null

        try {
            multicastLock?.let { if (it.isHeld) it.release() }
        } catch (_: Exception) {
        }
        multicastLock = null
    }

    companion object {
        private const val TAG = "BabyUnitService"

        @Volatile
        var isRunning: Boolean = false
            private set
    }
}
