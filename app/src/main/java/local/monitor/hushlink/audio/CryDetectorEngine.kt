package local.monitor.hushlink.audio

import android.content.Context
import android.util.Log
import com.google.mediapipe.tasks.audio.audioclassifier.AudioClassifier
import com.google.mediapipe.tasks.audio.core.RunningMode
import com.google.mediapipe.tasks.components.containers.AudioData
import com.google.mediapipe.tasks.components.containers.AudioData.AudioDataFormat
import com.google.mediapipe.tasks.core.BaseOptions
import com.google.mediapipe.tasks.core.Delegate
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.channels.BufferOverflow
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import local.monitor.hushlink.model.YamnetDebugInfo
import kotlin.math.min

class CryDetectorEngine(
    context: Context,
    private val configProvider: () -> CryDecisionConfig,
    private val clockMs: () -> Long = { System.currentTimeMillis() }
) {
    private val appContext = context.applicationContext
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val decisionEngine = CryDecisionEngine(clockMs)

    private data class AudioChunkItem(
        val samples: ShortArray,
        val isDspWindDetected: Boolean
    )

    private val chunkChannel = Channel<AudioChunkItem>(
        capacity = 32,
        onBufferOverflow = BufferOverflow.DROP_OLDEST
    )

    private val _alerts = MutableSharedFlow<CryAlertTrigger>(extraBufferCapacity = 16)
    val alerts: SharedFlow<CryAlertTrigger> = _alerts.asSharedFlow()

    private val _yamnetDebug = MutableStateFlow(YamnetDebugInfo())
    val yamnetDebug: StateFlow<YamnetDebugInfo> = _yamnetDebug.asStateFlow()

    @Volatile
    private var yamnetWindHoldUntilMs: Long = 0L

    private var audioClassifier: AudioClassifier? = null
    private var audioData: AudioData? = null
    private val windowBuffer = ShortArray(AudioMath.YAMNET_WINDOW_SAMPLES)
    private val floatBuffer = FloatArray(AudioMath.YAMNET_WINDOW_SAMPLES)
    private var windowWritePos = 0

    init {
        scope.launch {
            initializeClassifier()
            processLoop()
        }
    }

    fun submitPcmChunk(samples: ShortArray, isDspWindDetected: Boolean = false) {
        if (samples.isEmpty()) return
        chunkChannel.trySend(AudioChunkItem(samples, isDspWindDetected))
    }

    fun snooze(durationMs: Long = CryDetectorConfig.DEFAULT_SNOOZE_DURATION_MS) {
        decisionEngine.snooze(durationMs)
    }

    fun cancelSnooze() {
        decisionEngine.cancelSnooze()
    }

    fun remainingSnoozeMs(): Long = decisionEngine.remainingSnoozeMs()

    fun isSnoozed(): Boolean = decisionEngine.isSnoozed()

    fun reset() {
        decisionEngine.reset()
        windowWritePos = 0
        yamnetWindHoldUntilMs = 0L
    }

    fun close() {
        chunkChannel.close()
        scope.cancel()
        try {
            audioClassifier?.close()
        } catch (e: Exception) {
            Log.w(TAG, "Error closing AudioClassifier", e)
        } finally {
            audioClassifier = null
            audioData = null
        }
    }

    private fun initializeClassifier() {
        try {
            val baseOptions = BaseOptions.builder()
                .setModelAssetPath(MODEL_ASSET_NAME)
                .setDelegate(Delegate.CPU)
                .build()

            val options = AudioClassifier.AudioClassifierOptions.builder()
                .setBaseOptions(baseOptions)
                .setRunningMode(RunningMode.AUDIO_CLIPS)
                .build()

            audioClassifier = AudioClassifier.createFromOptions(appContext, options)
            val format = AudioDataFormat.builder()
                .setSampleRate(AudioMath.SAMPLE_RATE_HZ.toFloat())
                .setNumOfChannels(1)
                .build()
            audioData = AudioData.create(format, AudioMath.YAMNET_WINDOW_SAMPLES)
            Log.i(TAG, "MediaPipe YAMNet AudioClassifier initialized on CPU")
        } catch (e: Exception) {
            Log.e(TAG, "Failed to initialize YAMNet AudioClassifier", e)
            _yamnetDebug.value = YamnetDebugInfo(
                topLabel = "Model unavailable",
                topScore = 0f,
                cryScore = 0f,
                windowRmsDbfs = AudioMath.MIN_DBFS,
                isBelowNoiseGate = true
            )
        }
    }

    private suspend fun processLoop() {
        for (item in chunkChannel) {
            val chunk = item.samples
            val config = configProvider()
            val chunkDurationMs = ((chunk.size * 1_000L) / AudioMath.SAMPLE_RATE_HZ).coerceAtLeast(1L)
            val chunkRms = AudioMath.computeRmsDbfs(chunk)
            val now = clockMs()
            val isWindActive = item.isDspWindDetected || now < yamnetWindHoldUntilMs

            // 1. Sustained-noise fallback runs independently on every incoming chunk
            //    (suppressed during wind in Outdoor Mode while cry detection stays 100% active)
            val noiseTrigger = decisionEngine.recordNoiseChunk(
                rmsDbfs = chunkRms,
                chunkDurationMs = chunkDurationMs,
                config = config,
                isWindSuppressed = isWindActive
            )
            if (noiseTrigger != null) {
                _alerts.tryEmit(noiseTrigger)
            }

            // 2. Accumulate into 15,600-sample (~975 ms) sliding window for YAMNet
            var offset = 0
            while (offset < chunk.size) {
                val spaceLeft = windowBuffer.size - windowWritePos
                val toCopy = min(spaceLeft, chunk.size - offset)
                chunk.copyInto(
                    destination = windowBuffer,
                    destinationOffset = windowWritePos,
                    startIndex = offset,
                    endIndex = offset + toCopy
                )
                windowWritePos += toCopy
                offset += toCopy

                if (windowWritePos >= windowBuffer.size) {
                    analyzeFullWindow(config, item.isDspWindDetected)
                    windowWritePos = 0
                }
            }
        }
    }

    private fun analyzeFullWindow(config: CryDecisionConfig, isDspWindDetected: Boolean) {
        val windowRms = AudioMath.computeRmsDbfs(windowBuffer)
        val now = clockMs()
        if (windowRms < config.noiseGateDbfs) {
            _yamnetDebug.value = YamnetDebugInfo(
                topLabel = "Below noise gate",
                topScore = 0f,
                cryScore = 0f,
                windScore = 0f,
                isWindDetected = isDspWindDetected || now < yamnetWindHoldUntilMs,
                windowRmsDbfs = windowRms,
                isBelowNoiseGate = true
            )
            decisionEngine.recordCryWindow(0f, config)
            return
        }

        val classifier = audioClassifier
        val dataContainer = audioData
        if (classifier == null || dataContainer == null) {
            return
        }

        try {
            for (i in windowBuffer.indices) {
                floatBuffer[i] = windowBuffer[i] / 32768f
            }
            dataContainer.load(floatBuffer)
            val result = classifier.classify(dataContainer)

            var topLabel = "Silence"
            var topScore = 0f
            var maxCryScore = 0f
            var maxWindScore = 0f

            for (classificationResult in result.classificationResults()) {
                for (classification in classificationResult.classifications()) {
                    for (category in classification.categories()) {
                        val score = category.score()
                        val display = category.displayName()
                        val name = category.categoryName()
                        val label = display?.takeIf { it.isNotBlank() }
                            ?: name?.takeIf { it.isNotBlank() }
                            ?: "Class ${category.index()}"

                        if (score > topScore) {
                            topScore = score
                            topLabel = label
                        }
                        if (CryDetectorConfig.isCryCategory(category.index(), name, display)) {
                            if (score > maxCryScore) {
                                maxCryScore = score
                            }
                        }
                        if (CryDetectorConfig.isWindCategory(category.index(), name, display)) {
                            if (score > maxWindScore) {
                                maxWindScore = score
                            }
                        }
                    }
                }
            }

            if (maxWindScore >= CryDetectorConfig.WIND_SCORE_THRESHOLD) {
                yamnetWindHoldUntilMs = now + WindAudioProcessor.WIND_HOLD_MS
            }
            val windDetected = isDspWindDetected ||
                maxWindScore >= CryDetectorConfig.WIND_SCORE_THRESHOLD ||
                now < yamnetWindHoldUntilMs

            _yamnetDebug.value = YamnetDebugInfo(
                topLabel = topLabel,
                topScore = topScore,
                cryScore = maxCryScore,
                windScore = maxWindScore,
                isWindDetected = windDetected,
                windowRmsDbfs = windowRms,
                isBelowNoiseGate = false
            )

            val cryTrigger = decisionEngine.recordCryWindow(maxCryScore, config)
            if (cryTrigger != null) {
                _alerts.tryEmit(cryTrigger)
            }
        } catch (e: Exception) {
            Log.w(TAG, "YAMNet inference error", e)
        }
    }

    companion object {
        private const val TAG = "CryDetectorEngine"
        private const val MODEL_ASSET_NAME = "yamnet.tflite"
    }
}
