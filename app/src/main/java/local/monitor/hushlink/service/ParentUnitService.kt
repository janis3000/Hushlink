package local.monitor.hushlink.service

import android.app.NotificationManager
import android.app.Service
import android.content.Context
import android.content.Intent
import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioTrack
import android.media.MediaPlayer
import android.media.Ringtone
import android.media.RingtoneManager
import android.net.wifi.WifiManager
import android.os.Build
import android.os.IBinder
import android.os.PowerManager
import android.os.VibrationEffect
import android.os.Vibrator
import android.os.VibratorManager
import android.util.Log
import kotlinx.coroutines.CancellationException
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
import local.monitor.hushlink.audio.CryAlertTrigger
import local.monitor.hushlink.audio.CryDecisionConfig
import local.monitor.hushlink.audio.CryDetectorEngine
import local.monitor.hushlink.audio.WindAudioProcessor
import local.monitor.hushlink.model.ActiveAlertBanner
import local.monitor.hushlink.model.MonitorRepository
import local.monitor.hushlink.model.ParentConnectionStatus
import local.monitor.hushlink.model.ServiceCommand
import local.monitor.hushlink.network.PacketProtocol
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
import java.net.InetSocketAddress
import java.net.Socket

class ParentUnitService : Service() {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private lateinit var repository: MonitorRepository
    private var notificationManager: NotificationManager? = null

    private var wakeLock: PowerManager.WakeLock? = null
    private var wifiLock: WifiManager.WifiLock? = null

    private val audioTrackLock = Any()
    private var audioTrack: AudioTrack? = null
    private val playbackQueue = Channel<ByteArray>(
        capacity = 6,
        onBufferOverflow = BufferOverflow.DROP_OLDEST
    )
    private var playbackJob: Job? = null

    private var cryDetector: CryDetectorEngine? = null
    private val windProcessor = WindAudioProcessor()
    private var connectionJob: Job? = null
    private var uiTickerJob: Job? = null
    private var alertBannerClearJob: Job? = null

    @Volatile
    private var activeSocket: Socket? = null

    @Volatile
    private var activeOutput: DataOutputStream? = null

    @Volatile
    private var activeCipher: SessionCipher? = null

    private val socketWriteLock = Any()

    @Volatile
    private var isMuted: Boolean = false

    @Volatile
    private var userDisconnecting: Boolean = false

    @Volatile
    private var targetHost: String = ""

    @Volatile
    private var targetPort: Int = PacketProtocol.DEFAULT_PORT

    @Volatile
    private var targetPin: String = ""

    @Volatile
    private var targetDeviceName: String = "Baby Unit"

    private var sessionStartMs: Long = 0L

    private var alarmPlayer: MediaPlayer? = null
    private var fallbackRingtone: Ringtone? = null
    private var vibrator: Vibrator? = null

    @Volatile
    private var isAlarmRinging: Boolean = false

    override fun onCreate() {
        super.onCreate()
        isRunning = true
        repository = MonitorRepository.getInstance(this)
        notificationManager = getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager
        vibrator = getVibrator()
        acquireLocks()
        initAudioTrack()
        startPlaybackLoop()
        initCryDetector()

        scope.launch {
            repository.commands.collect { command ->
                when (command) {
                    is ServiceCommand.ToggleMute -> setMuted(!isMuted)
                    is ServiceCommand.Unmute -> setMuted(false)
                    is ServiceCommand.Snooze5Min -> {
                        cryDetector?.snooze()
                        updateSnoozeRemaining(refreshNotification = true)
                    }

                    is ServiceCommand.CancelSnooze -> {
                        cryDetector?.cancelSnooze()
                        updateSnoozeRemaining(refreshNotification = true)
                    }

                    is ServiceCommand.SilenceAlarm -> stopAlarm()
                    is ServiceCommand.DisconnectParent -> {
                        userDisconnecting = true
                        stopAlarm()
                        sendGoodbyeAndStop()
                    }

                    is ServiceCommand.StopBabyUnit -> Unit
                }
            }
        }
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent == null) {
            stopSelf()
            return START_NOT_STICKY
        }

        val host = intent.getStringExtra(EXTRA_HOST)?.trim().orEmpty()
        val port = intent.getIntExtra(EXTRA_PORT, PacketProtocol.DEFAULT_PORT)
        val pin = intent.getStringExtra(EXTRA_PIN)?.trim().orEmpty()
        val deviceName = intent.getStringExtra(EXTRA_DEVICE_NAME)?.takeIf { it.isNotBlank() } ?: host

        sessionStartMs = System.currentTimeMillis()
        isMuted = false
        repository.updateParentState { it.copy(isMuted = false) }

        val notification = NotificationFactory.buildParentServiceNotification(
            context = this,
            status = ParentConnectionStatus.CONNECTING,
            isMuted = false,
            deviceName = deviceName,
            snoozeRemainingMs = cryDetector?.remainingSnoozeMs() ?: 0L,
            startedAtMs = sessionStartMs
        )
        ServiceCompatHelper.startMediaPlaybackForeground(
            service = this,
            notificationId = NotificationChannels.NOTIFICATION_ID_PARENT_SERVICE,
            notification = notification
        )

        if (host.isBlank() || pin.length != 4) {
            repository.updateParentState {
                it.copy(
                    status = ParentConnectionStatus.DISCONNECTED,
                    errorMessage = "Please enter a valid IP address and 4-digit PIN.",
                    infoMessage = null
                )
            }
            stopSelf()
            return START_NOT_STICKY
        }

        targetHost = host
        targetPort = port
        targetPin = pin
        targetDeviceName = deviceName
        userDisconnecting = false

        repository.saveLastTarget(host, port)
        stopAlarm()
        connectionJob?.cancel()
        closeSocketQuietly()
        startTicker()
        startConnectionSupervisor()

        return START_NOT_STICKY
    }

    override fun onBind(intent: Intent?): IBinder? = null

    private fun sendGoodbyeAndStop() {
        scope.launch(Dispatchers.IO) {
            sendGoodbyePacketQuietly()
            try {
                activeSocket?.shutdownOutput()
            } catch (_: Exception) {
            }
            delay(80L)
            closeSocketQuietly()
            stopSelf()
        }
    }

    private fun sendGoodbyePacketQuietly() {
        val out = activeOutput ?: return
        val cipher = activeCipher ?: return
        try {
            synchronized(socketWriteLock) {
                PacketProtocol.writeEncryptedPacket(
                    out,
                    cipher,
                    PacketProtocol.TYPE_GOODBYE,
                    PacketProtocol.goodbyePayload()
                )
            }
        } catch (_: Exception) {
        }
    }

    override fun onDestroy() {
        Log.i(TAG, "ParentUnitService destroying")
        isRunning = false
        userDisconnecting = true
        connectionJob?.cancel()
        playbackJob?.cancel()
        playbackQueue.close()
        uiTickerJob?.cancel()
        alertBannerClearJob?.cancel()
        stopAlarm()
        closeSocketQuietly()
        releaseAudioTrack()
        cryDetector?.close()
        cryDetector = null
        releaseLocks()
        scope.cancel()

        notificationManager?.cancel(NotificationChannels.NOTIFICATION_ID_CRY_ALERT)
        notificationManager?.cancel(NotificationChannels.NOTIFICATION_ID_CONNECTION_LOST)

        repository.updateParentState {
            it.copy(
                status = ParentConnectionStatus.DISCONNECTED,
                reconnectAttempt = 0,
                isMuted = false,
                isAlarmRinging = false,
                rmsDbfs = AudioMath.MIN_DBFS,
                rawRmsDbfs = AudioMath.MIN_DBFS,
                isWindDetected = false,
                equalizerBars = List(24) { 0.06f },
                activeAlert = ActiveAlertBanner.None,
                snoozeRemainingMs = 0L
            )
        }
        super.onDestroy()
    }

    private fun initAudioTrack() {
        synchronized(audioTrackLock) {
            val minBuf = AudioTrack.getMinBufferSize(
                AudioMath.SAMPLE_RATE_HZ,
                AudioFormat.CHANNEL_OUT_MONO,
                AudioFormat.ENCODING_PCM_16BIT
            ).coerceAtLeast(AudioMath.CHUNK_BYTES)

            val attributes = AudioAttributes.Builder()
                .setUsage(AudioAttributes.USAGE_MEDIA)
                .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
                .build()

            val format = AudioFormat.Builder()
                .setSampleRate(AudioMath.SAMPLE_RATE_HZ)
                .setChannelMask(AudioFormat.CHANNEL_OUT_MONO)
                .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                .build()

            try {
                audioTrack = AudioTrack.Builder()
                    .setAudioAttributes(attributes)
                    .setAudioFormat(format)
                    .setBufferSizeInBytes(maxOf(minBuf * 2, AudioMath.CHUNK_BYTES * 5))
                    .setTransferMode(AudioTrack.MODE_STREAM)
                    .setPerformanceMode(AudioTrack.PERFORMANCE_MODE_NONE)
                    .build()
                    .apply {
                        if (!isMuted) {
                            play()
                        }
                    }
            } catch (e: Exception) {
                Log.e(TAG, "Failed to initialize AudioTrack", e)
            }
        }
    }

    private fun startPlaybackLoop() {
        playbackJob?.cancel()
        playbackJob = scope.launch(Dispatchers.IO) {
            for (pcmBytes in playbackQueue) {
                if (isMuted) continue
                var needsReinit = false
                synchronized(audioTrackLock) {
                    val track = audioTrack
                    if (track == null) {
                        needsReinit = true
                    } else {
                        try {
                            val written = track.write(
                                pcmBytes,
                                0,
                                pcmBytes.size,
                                AudioTrack.WRITE_BLOCKING
                            )
                            if (written == AudioTrack.ERROR_DEAD_OBJECT) {
                                Log.w(TAG, "AudioTrack dead object; reinitializing")
                                needsReinit = true
                            } else if (written < 0) {
                                Log.w(TAG, "AudioTrack.write returned $written")
                            }
                        } catch (e: Exception) {
                            Log.w(TAG, "AudioTrack write error", e)
                            needsReinit = true
                        }
                    }
                }
                if (needsReinit) {
                    releaseAudioTrack()
                    initAudioTrack()
                }
            }
        }
    }

    private fun initCryDetector() {
        val detector = CryDetectorEngine(
            context = this,
            configProvider = {
                val s = repository.alertSettings.value
                CryDecisionConfig(
                    cryThreshold = s.cryThreshold,
                    noiseGateDbfs = s.noiseGateDbfs,
                    sustainedNoiseEnabled = s.sustainedNoiseEnabled,
                    sustainedNoiseThresholdDbfs = s.sustainedNoiseThresholdDbfs,
                    cooldownSeconds = s.cooldownSeconds,
                    outdoorModeEnabled = s.outdoorModeEnabled
                )
            }
        )
        cryDetector = detector

        scope.launch {
            detector.yamnetDebug.collect { debug ->
                repository.updateParentState { it.copy(yamnetDebug = debug) }
            }
        }
        scope.launch {
            detector.alerts.collect { trigger ->
                handleCryOrNoiseAlert(trigger)
            }
        }
    }

    private fun handleCryOrNoiseAlert(trigger: CryAlertTrigger) {
        val settings = repository.alertSettings.value
        if (settings.autoUnmuteOnAlert && isMuted) {
            setMuted(false)
        }

        val banner = when (trigger) {
            is CryAlertTrigger.BabyCry -> ActiveAlertBanner.BabyCry(trigger.confidence)
            is CryAlertTrigger.SustainedNoise -> ActiveAlertBanner.SustainedNoise(trigger.rmsDbfs)
        }
        repository.updateParentState { it.copy(activeAlert = banner) }

        val notification = NotificationFactory.buildCryAlertNotification(this, trigger)
        notificationManager?.notify(NotificationChannels.NOTIFICATION_ID_CRY_ALERT, notification)

        alertBannerClearJob?.cancel()
        alertBannerClearJob = scope.launch {
            delay(15_000L)
            repository.updateParentState { it.copy(activeAlert = ActiveAlertBanner.None) }
        }
    }

    private fun setMuted(muted: Boolean) {
        isMuted = muted
        if (muted) {
            while (playbackQueue.tryReceive().isSuccess) {
                // Drain queued audio frames immediately for instant silence
            }
        }
        synchronized(audioTrackLock) {
            try {
                if (muted) {
                    audioTrack?.pause()
                    audioTrack?.flush()
                } else {
                    audioTrack?.play()
                }
            } catch (_: Exception) {
            }
        }
        repository.updateParentState { it.copy(isMuted = muted) }
        updateServiceNotification(repository.parentState.value.status)
    }

    private fun startTicker() {
        uiTickerJob?.cancel()
        uiTickerJob = scope.launch {
            var lastWasSnoozed = (cryDetector?.remainingSnoozeMs() ?: 0L) > 0L
            while (isActive) {
                delay(1_000L)
                val now = System.currentTimeMillis()
                val lastPacket = repository.parentState.value.lastPacketAtMs
                val age = if (lastPacket > 0L) ((now - lastPacket) / 1_000L).coerceAtLeast(0L) else 0L
                val snooze = cryDetector?.remainingSnoozeMs() ?: 0L
                val isSnoozed = snooze > 0L
                repository.updateParentState {
                    it.copy(
                        lastPacketAgeSeconds = age,
                        snoozeRemainingMs = snooze
                    )
                }
                if (isSnoozed != lastWasSnoozed) {
                    lastWasSnoozed = isSnoozed
                    updateServiceNotification(repository.parentState.value.status)
                }
            }
        }
    }

    private fun updateSnoozeRemaining(refreshNotification: Boolean = false) {
        val remaining = cryDetector?.remainingSnoozeMs() ?: 0L
        repository.updateParentState { it.copy(snoozeRemainingMs = remaining) }
        if (refreshNotification) {
            updateServiceNotification(repository.parentState.value.status)
        }
    }

    private sealed class StreamResult {
        data object AuthRejected : StreamResult()
        data object RateLimited : StreamResult()
        data object ProtocolMismatch : StreamResult()
        data object BabyUnitTurnedOff : StreamResult()
        data class ConnectionError(val reason: String) : StreamResult()
    }

    private fun startConnectionSupervisor() {
        connectionJob = scope.launch(Dispatchers.IO) {
            val onAuthenticated = {
                stopAlarm()
                repository.updateParentState {
                    it.copy(
                        status = ParentConnectionStatus.CONNECTED,
                        reconnectAttempt = 0,
                        lastPacketAtMs = System.currentTimeMillis(),
                        lastPacketAgeSeconds = 0L,
                        isAlarmRinging = false,
                        errorMessage = null,
                        infoMessage = null
                    )
                }
                updateServiceNotification(ParentConnectionStatus.CONNECTED)
            }

            // 1. Initial connection attempt
            repository.updateParentState {
                it.copy(
                    status = ParentConnectionStatus.CONNECTING,
                    targetHost = targetHost,
                    targetPort = targetPort,
                    connectedDeviceName = targetDeviceName,
                    reconnectAttempt = 0,
                    errorMessage = null,
                    infoMessage = null
                )
            }
            updateServiceNotification(ParentConnectionStatus.CONNECTING)

            var hasEverConnected = false
            val initialResult = connectAndStream {
                hasEverConnected = true
                onAuthenticated()
            }

            if (userDisconnecting || !isActive) return@launch

            when (initialResult) {
                is StreamResult.BabyUnitTurnedOff -> {
                    handleBabyUnitTurnedOff()
                    return@launch
                }

                is StreamResult.RateLimited -> {
                    handleAuthRejected("Too many incorrect PIN attempts. Wait 30 seconds and try again.")
                    return@launch
                }

                is StreamResult.ProtocolMismatch -> {
                    handleAuthRejected("Update Hushlink on both phones to enable encrypted streaming.")
                    return@launch
                }

                is StreamResult.AuthRejected -> {
                    handleAuthRejected("PIN rejected by Baby Unit. Please verify the 4-digit PIN.")
                    return@launch
                }

                is StreamResult.ConnectionError -> {
                    if (!hasEverConnected) {
                        repository.updateParentState {
                            it.copy(
                                status = ParentConnectionStatus.DISCONNECTED,
                                errorMessage = initialResult.reason,
                                infoMessage = null,
                                lastDisconnectReason = initialResult.reason
                            )
                        }
                        stopSelf()
                        return@launch
                    }
                    repository.updateParentState {
                        it.copy(lastDisconnectReason = initialResult.reason)
                    }
                }
            }

            // 2. Recovery loop after initial session was established (never shows 0/3)
            while (isActive && !userDisconnecting) {
                var reconnected = false
                for (attempt in 1..MAX_RECONNECT_ATTEMPTS) {
                    if (userDisconnecting || !isActive) return@launch
                    repository.updateParentState {
                        it.copy(
                            status = ParentConnectionStatus.RECONNECTING,
                            reconnectAttempt = attempt,
                            errorMessage = "Connection interrupted. Retrying ($attempt/$MAX_RECONNECT_ATTEMPTS)…"
                        )
                    }
                    updateServiceNotification(ParentConnectionStatus.RECONNECTING)
                    delay(if (attempt == 1) 350L else 2_000L)
                    if (userDisconnecting || !isActive) return@launch

                    val retryResult = connectAndStream {
                        reconnected = true
                        onAuthenticated()
                    }
                    if (userDisconnecting || !isActive) return@launch

                    when (retryResult) {
                        is StreamResult.BabyUnitTurnedOff -> {
                            handleBabyUnitTurnedOff()
                            return@launch
                        }

                        is StreamResult.RateLimited -> {
                            handleAuthRejected("Too many incorrect PIN attempts. Wait 30 seconds and try again.")
                            return@launch
                        }

                        is StreamResult.ProtocolMismatch -> {
                            handleAuthRejected("Update Hushlink on both phones to enable encrypted streaming.")
                            return@launch
                        }

                        is StreamResult.AuthRejected -> {
                            handleAuthRejected("PIN rejected by Baby Unit.")
                            return@launch
                        }

                        is StreamResult.ConnectionError -> {
                            repository.updateParentState {
                                it.copy(lastDisconnectReason = retryResult.reason)
                            }
                        }
                    }
                    if (reconnected) {
                        // Stream recovered and later dropped; restart fresh 1/3 cycle
                        break
                    }
                }

                if (reconnected) {
                    continue
                }

                // All 3 attempts failed: enter alarm state & retry quietly every 4s
                enterDisconnectedAlarmState()
                while (!userDisconnecting && isActive) {
                    delay(4_000L)
                    if (userDisconnecting || !isActive) return@launch
                    var recovered = false
                    val bgResult = connectAndStream {
                        recovered = true
                        onAuthenticated()
                    }
                    if (userDisconnecting || !isActive) return@launch

                    when (bgResult) {
                        is StreamResult.BabyUnitTurnedOff -> {
                            handleBabyUnitTurnedOff()
                            return@launch
                        }

                        is StreamResult.RateLimited -> {
                            handleAuthRejected("Too many incorrect PIN attempts. Wait 30 seconds and try again.")
                            return@launch
                        }

                        is StreamResult.ProtocolMismatch -> {
                            handleAuthRejected("Update Hushlink on both phones to enable encrypted streaming.")
                            return@launch
                        }

                        is StreamResult.AuthRejected -> {
                            handleAuthRejected("PIN rejected by Baby Unit.")
                            return@launch
                        }

                        is StreamResult.ConnectionError -> {
                            repository.updateParentState {
                                it.copy(lastDisconnectReason = bgResult.reason)
                            }
                        }
                    }
                    if (recovered) {
                        break
                    }
                }
            }
        }
    }

    private fun handleBabyUnitTurnedOff() {
        stopAlarm()
        repository.updateParentState {
            it.copy(
                status = ParentConnectionStatus.DISCONNECTED,
                errorMessage = null,
                infoMessage = "Baby Unit was turned off.",
                lastDisconnectReason = null
            )
        }
        stopSelf()
    }

    private fun handleAuthRejected(message: String) {
        stopAlarm()
        repository.updateParentState {
            it.copy(
                status = ParentConnectionStatus.DISCONNECTED,
                errorMessage = message,
                infoMessage = null
            )
        }
        stopSelf()
    }

    private suspend fun connectAndStream(onAuthenticated: () -> Unit): StreamResult {
        var socket: Socket? = null
        var keepaliveJob: Job? = null
        return try {
            socket = Socket().apply {
                tcpNoDelay = true
                keepAlive = true
                sendBufferSize = 65_536
                receiveBufferSize = 65_536
                soTimeout = PacketProtocol.SOCKET_TIMEOUT_MS
            }
            activeSocket = socket
            socket.connect(InetSocketAddress(targetHost, targetPort), 4_000)

            val output = DataOutputStream(BufferedOutputStream(socket.getOutputStream()))
            val input = DataInputStream(BufferedInputStream(socket.getInputStream()))
            activeOutput = output

            // 1. Send Parent's ephemeral ECDH public key + nonce
            val parentKeyPair = SessionCrypto.generateEphemeralKeyPair()
            val parentPubEncoded = parentKeyPair.public.encoded
            val parentNonce = SessionCrypto.generateNonce()
            synchronized(socketWriteLock) {
                PacketProtocol.writePacket(
                    output,
                    PacketProtocol.TYPE_KEY_EXCHANGE,
                    PacketProtocol.keyExchangePayload(parentNonce, parentPubEncoded)
                )
            }

            // 2. Receive Baby's ephemeral ECDH public key + nonce (or rate-limit rejection)
            val babyHello = PacketProtocol.readPacket(input)
            if (babyHello.type == PacketProtocol.TYPE_AUTH_RESPONSE) {
                return if (PacketProtocol.authResponseCode(babyHello.payload) == PacketProtocol.AUTH_RATE_LIMITED) {
                    StreamResult.RateLimited
                } else {
                    StreamResult.ProtocolMismatch
                }
            }
            if (babyHello.type != PacketProtocol.TYPE_KEY_EXCHANGE) {
                return StreamResult.ProtocolMismatch
            }
            val parsedBabyHello = PacketProtocol.parseKeyExchangePayload(babyHello.payload)
                ?: return StreamResult.ProtocolMismatch
            val (babyNonce, babyPubEncoded) = parsedBabyHello
            val babyPublicKey = try {
                SessionCrypto.decodePublicKey(babyPubEncoded)
            } catch (_: Exception) {
                return StreamResult.ProtocolMismatch
            }

            // 3. Derive mutual auth + AES-256-GCM session keys bound to PIN + ECDH secret
            val sharedSecret = SessionCrypto.computeSharedSecret(parentKeyPair.private, babyPublicKey)
            val material = SessionCrypto.deriveSessionMaterial(
                sharedSecret = sharedSecret,
                pin = targetPin,
                parentPubEncoded = parentPubEncoded,
                parentNonce = parentNonce,
                babyPubEncoded = babyPubEncoded,
                babyNonce = babyNonce
            )

            // 4. Send Parent's HMAC-SHA256 PIN proof (PIN never sent in plaintext)
            synchronized(socketWriteLock) {
                PacketProtocol.writePacket(
                    output,
                    PacketProtocol.TYPE_AUTH_REQUEST,
                    material.parentProof
                )
            }

            // 5. Verify Baby Unit's response & mutual proof (defends against spoofed Baby Unit)
            val authResponse = PacketProtocol.readPacket(input)
            if (authResponse.type != PacketProtocol.TYPE_AUTH_RESPONSE) {
                return StreamResult.ProtocolMismatch
            }
            val responseCode = PacketProtocol.authResponseCode(authResponse.payload)
            if (responseCode == PacketProtocol.AUTH_RATE_LIMITED) {
                return StreamResult.RateLimited
            }
            if (responseCode != PacketProtocol.AUTH_OK) {
                return StreamResult.AuthRejected
            }
            val babyProof = PacketProtocol.parseAuthResponseProof(authResponse.payload)
                ?: return StreamResult.ProtocolMismatch
            if (!SessionCrypto.verifyProof(material.babyProof, babyProof)) {
                return StreamResult.AuthRejected
            }

            val cipher = SessionCipher(SessionRole.PARENT, material)
            activeCipher = cipher

            onAuthenticated()
            windProcessor.reset()

            // Bidirectional encrypted keepalive prevents mobile Wi-Fi power-save stalls
            keepaliveJob = scope.launch(Dispatchers.IO) {
                while (isActive && !userDisconnecting) {
                    delay(PacketProtocol.PARENT_HEARTBEAT_INTERVAL_MS)
                    if (userDisconnecting) break
                    try {
                        synchronized(socketWriteLock) {
                            PacketProtocol.writeEncryptedPacket(
                                output,
                                cipher,
                                PacketProtocol.TYPE_HEARTBEAT,
                                PacketProtocol.heartbeatPayload()
                            )
                        }
                    } catch (_: IOException) {
                        break
                    }
                }
            }

            var lastUiPushMs = 0L
            var lastValidPacketMs = System.currentTimeMillis()
            while (!userDisconnecting) {
                val packet = PacketProtocol.readEncryptedPacket(input, cipher)
                val now = System.currentTimeMillis()
                when (packet.type) {
                    PacketProtocol.TYPE_PCM_AUDIO -> {
                        lastValidPacketMs = now
                        val rawSamples = AudioMath.pcm16LeToShorts(packet.payload)
                        val windResult = windProcessor.processChunk(rawSamples, now)
                        val outdoorMode = repository.alertSettings.value.outdoorModeEnabled
                        val activeSamples = if (outdoorMode) windResult.filteredSamples else rawSamples
                        val playbackBytes = if (outdoorMode) {
                            AudioMath.shortsToPcm16Le(windResult.filteredSamples)
                        } else {
                            packet.payload
                        }

                        // Decoupled playback: never block TCP reads on AudioTrack
                        if (!isMuted) {
                            playbackQueue.trySend(playbackBytes)
                        }
                        cryDetector?.submitPcmChunk(
                            samples = activeSamples,
                            isDspWindDetected = windResult.isWindDetected
                        )

                        if (now - lastUiPushMs >= 65L) {
                            lastUiPushMs = now
                            val rms = if (outdoorMode) windResult.filteredRmsDbfs else windResult.rawRmsDbfs
                            val bars = AudioMath.computeEqualizerBars(activeSamples, 24)
                            val yamnetWind = repository.parentState.value.yamnetDebug.isWindDetected
                            repository.updateParentState {
                                it.copy(
                                    lastPacketAtMs = now,
                                    lastPacketAgeSeconds = 0L,
                                    rmsDbfs = rms,
                                    rawRmsDbfs = windResult.rawRmsDbfs,
                                    isWindDetected = windResult.isWindDetected || yamnetWind,
                                    equalizerBars = bars
                                )
                            }
                        } else {
                            repository.updateParentState {
                                it.copy(lastPacketAtMs = now)
                            }
                        }
                    }

                    PacketProtocol.TYPE_HEARTBEAT -> {
                        lastValidPacketMs = now
                        repository.updateParentState {
                            it.copy(
                                lastPacketAtMs = now,
                                lastPacketAgeSeconds = 0L
                            )
                        }
                    }

                    PacketProtocol.TYPE_GOODBYE -> {
                        Log.i(TAG, "Received graceful goodbye from Baby Unit")
                        return StreamResult.BabyUnitTurnedOff
                    }

                    else -> {
                        if (now - lastValidPacketMs > PacketProtocol.SOCKET_TIMEOUT_MS) {
                            throw IOException("Packet watchdog timeout")
                        }
                    }
                }
            }
            StreamResult.ConnectionError("Disconnected")
        } catch (ce: CancellationException) {
            throw ce
        } catch (e: IOException) {
            Log.w(TAG, "Stream error: ${e.javaClass.simpleName}: ${e.message}")
            StreamResult.ConnectionError(e.message ?: e.javaClass.simpleName)
        } finally {
            keepaliveJob?.cancel()
            activeOutput = null
            activeCipher = null
            try {
                socket?.close()
            } catch (_: Exception) {
            }
            if (activeSocket === socket) {
                activeSocket = null
            }
        }
    }

    private fun enterDisconnectedAlarmState() {
        repository.updateParentState {
            it.copy(
                status = ParentConnectionStatus.DISCONNECTED_ALARM,
                isAlarmRinging = true,
                rmsDbfs = AudioMath.MIN_DBFS,
                equalizerBars = List(24) { 0.06f },
                errorMessage = "Lost connection to Baby Unit."
            )
        }
        updateServiceNotification(ParentConnectionStatus.DISCONNECTED_ALARM)
        notificationManager?.notify(
            NotificationChannels.NOTIFICATION_ID_CONNECTION_LOST,
            NotificationFactory.buildConnectionLostNotification(this)
        )
        startAlarm()
    }

    private fun startAlarm() {
        if (isAlarmRinging) return
        isAlarmRinging = true
        repository.updateParentState { it.copy(isAlarmRinging = true) }

        val alarmUri = RingtoneManager.getDefaultUri(RingtoneManager.TYPE_ALARM)
            ?: RingtoneManager.getDefaultUri(RingtoneManager.TYPE_RINGTONE)

        if (alarmUri != null) {
            try {
                val player = MediaPlayer().apply {
                    setAudioAttributes(
                        AudioAttributes.Builder()
                            .setUsage(AudioAttributes.USAGE_ALARM)
                            .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
                            .build()
                    )
                    setDataSource(applicationContext, alarmUri)
                    isLooping = true
                    prepare()
                    start()
                }
                alarmPlayer = player
            } catch (e: Exception) {
                Log.w(TAG, "MediaPlayer alarm failed, falling back to Ringtone", e)
                try {
                    fallbackRingtone = RingtoneManager.getRingtone(applicationContext, alarmUri)?.apply {
                        audioAttributes = AudioAttributes.Builder()
                            .setUsage(AudioAttributes.USAGE_ALARM)
                            .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
                            .build()
                        play()
                    }
                } catch (_: Exception) {
                }
            }
        }

        try {
            val pattern = longArrayOf(0, 600, 300)
            vibrator?.vibrate(VibrationEffect.createWaveform(pattern, 0))
        } catch (e: Exception) {
            Log.w(TAG, "Could not start alarm vibration", e)
        }
    }

    private fun stopAlarm() {
        isAlarmRinging = false
        repository.updateParentState { it.copy(isAlarmRinging = false) }
        try {
            alarmPlayer?.stop()
        } catch (_: Exception) {
        }
        try {
            alarmPlayer?.release()
        } catch (_: Exception) {
        }
        alarmPlayer = null

        try {
            fallbackRingtone?.stop()
        } catch (_: Exception) {
        }
        fallbackRingtone = null

        try {
            vibrator?.cancel()
        } catch (_: Exception) {
        }
        notificationManager?.cancel(NotificationChannels.NOTIFICATION_ID_CONNECTION_LOST)
    }

    private fun updateServiceNotification(status: ParentConnectionStatus) {
        val notification = NotificationFactory.buildParentServiceNotification(
            context = this,
            status = status,
            isMuted = isMuted,
            deviceName = targetDeviceName,
            snoozeRemainingMs = cryDetector?.remainingSnoozeMs() ?: 0L,
            startedAtMs = sessionStartMs
        )
        notificationManager?.notify(NotificationChannels.NOTIFICATION_ID_PARENT_SERVICE, notification)
    }

    private fun closeSocketQuietly() {
        activeOutput = null
        activeCipher = null
        try {
            activeSocket?.close()
        } catch (_: Exception) {
        }
        activeSocket = null
    }

    private fun releaseAudioTrack() {
        synchronized(audioTrackLock) {
            val track = audioTrack ?: return
            audioTrack = null
            try {
                track.pause()
                track.flush()
                track.stop()
            } catch (_: Exception) {
            }
            try {
                track.release()
            } catch (_: Exception) {
            }
        }
    }

    @Suppress("DEPRECATION")
    private fun getVibrator(): Vibrator? {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            val vm = getSystemService(Context.VIBRATOR_MANAGER_SERVICE) as? VibratorManager
            vm?.defaultVibrator
        } else {
            getSystemService(Context.VIBRATOR_SERVICE) as? Vibrator
        }
    }

    @Suppress("DEPRECATION")
    private fun acquireLocks() {
        try {
            val powerManager = getSystemService(Context.POWER_SERVICE) as? PowerManager
            wakeLock = powerManager?.newWakeLock(
                PowerManager.PARTIAL_WAKE_LOCK,
                "Hushlink::ParentUnitWakeLock"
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
            wifiLock = wifiManager?.createWifiLock(wifiMode, "Hushlink::ParentUnitWifiLock")?.apply {
                setReferenceCounted(false)
                acquire()
            }
        } catch (e: Exception) {
            Log.w(TAG, "Could not acquire WifiLock", e)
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
    }

    companion object {
        private const val TAG = "ParentUnitService"
        private const val MAX_RECONNECT_ATTEMPTS = 3

        @Volatile
        var isRunning: Boolean = false
            private set

        const val EXTRA_HOST = "extra_host"
        const val EXTRA_PORT = "extra_port"
        const val EXTRA_PIN = "extra_pin"
        const val EXTRA_DEVICE_NAME = "extra_device_name"

        fun createStartIntent(
            context: Context,
            host: String,
            port: Int,
            pin: String,
            deviceName: String
        ): Intent {
            return Intent(context, ParentUnitService::class.java).apply {
                putExtra(EXTRA_HOST, host)
                putExtra(EXTRA_PORT, port)
                putExtra(EXTRA_PIN, pin)
                putExtra(EXTRA_DEVICE_NAME, deviceName)
            }
        }
    }
}
