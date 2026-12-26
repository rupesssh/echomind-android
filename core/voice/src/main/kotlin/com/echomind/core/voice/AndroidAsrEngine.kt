package com.echomind.core.voice

import android.content.Context
import android.content.Intent
import android.os.Build
import android.os.Bundle
import android.speech.RecognitionListener
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import com.echomind.core.model.AsrEngine
import com.echomind.core.model.AsrResult
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import java.util.Locale
import kotlin.coroutines.resume

/**
 * Resilient English speech recognizer wrapping Android SpeechRecognizer.
 *
 * Fixes real-device immediate-error issues:
 * 1. Matches the device's English locale (e.g., en-IN, en-GB, en-US) instead of forcing en-US.
 * 2. Tries on-device recognition first when available, and automatically falls back to
 *    standard SpeechRecognizer if the device lacks the downloaded offline pack instead of
 *    failing instantly with "No answer heard".
 * 3. Creates a clean SpeechRecognizer per attempt to avoid OEM ERROR_RECOGNIZER_BUSY / stale states.
 * 4. Gives generous listening/silence windows and emits live mic-ready + partial transcripts.
 */
class AndroidAsrEngine(
    private val context: Context
) : AsrEngine {

    private var activeRecognizer: SpeechRecognizer? = null
    private val partialFlow = MutableSharedFlow<String>(extraBufferCapacity = 16)
    private val listeningActiveFlow = MutableStateFlow(false)

    override val engineName: String = "Android Speech Recognition"

    override val isOfflineAvailable: Boolean
        get() = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            SpeechRecognizer.isOnDeviceRecognitionAvailable(context)
        } else {
            SpeechRecognizer.isRecognitionAvailable(context)
        }

    override fun observePartial(): Flow<String> = partialFlow.asSharedFlow()

    override fun observeListeningActive(): Flow<Boolean> = listeningActiveFlow.asStateFlow()

    private fun resolveEnglishLocaleTag(): String {
        val def = Locale.getDefault()
        return if (def.language.equals("en", ignoreCase = true) && def.country.isNotBlank()) {
            def.toLanguageTag()
        } else {
            "en-US"
        }
    }

    override suspend fun listenOnce(maxListenMs: Long, preferOffline: Boolean): AsrResult {
        val effectiveMaxMs = maxListenMs.coerceAtLeast(8_000L)
        val localeTag = resolveEnglishLocaleTag()

        // Attempt 1: Prefer on-device recognition when supported
        val canTryOnDevice = preferOffline &&
            Build.VERSION.SDK_INT >= Build.VERSION_CODES.S &&
            SpeechRecognizer.isOnDeviceRecognitionAvailable(context)

        if (canTryOnDevice) {
            val first = listenWithConfig(
                useOnDeviceFactory = true,
                preferOfflineExtra = true,
                localeTag = localeTag,
                maxListenMs = effectiveMaxMs
            )
            // If it succeeded or timed out genuinely after waiting, return it
            if (first is AsrResult.Final || first is AsrResult.Timeout) {
                return first
            }
            // If on-device immediately errored (e.g. pack not downloaded), seamlessly fall back
            delay(180L)
        }

        // Attempt 2: Standard SpeechRecognizer with offline preference flag
        val second = listenWithConfig(
            useOnDeviceFactory = false,
            preferOfflineExtra = preferOffline,
            localeTag = localeTag,
            maxListenMs = effectiveMaxMs
        )
        if (second is AsrResult.Final || second is AsrResult.Timeout) {
            return second
        }

        // Attempt 3: Standard SpeechRecognizer without forcing offline (handles phones with no pack downloaded)
        if (preferOffline && second is AsrResult.Error && second.isOfflinePackMissing) {
            delay(180L)
            return listenWithConfig(
                useOnDeviceFactory = false,
                preferOfflineExtra = false,
                localeTag = localeTag,
                maxListenMs = effectiveMaxMs
            )
        }

        return second
    }

    private suspend fun listenWithConfig(
        useOnDeviceFactory: Boolean,
        preferOfflineExtra: Boolean,
        localeTag: String,
        maxListenMs: Long
    ): AsrResult {
        val startedAt = System.currentTimeMillis()
        val result = withTimeoutOrNull(maxListenMs + 3_500L) {
            withContext(Dispatchers.Main.immediate) {
                suspendCancellableCoroutine<AsrResult> { cont ->
                    destroyCurrent()
                    listeningActiveFlow.value = false

                    val sr = runCatching {
                        if (useOnDeviceFactory && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                            SpeechRecognizer.createOnDeviceSpeechRecognizer(context)
                        } else if (SpeechRecognizer.isRecognitionAvailable(context)) {
                            SpeechRecognizer.createSpeechRecognizer(context)
                        } else {
                            null
                        }
                    }.getOrNull()

                    if (sr == null) {
                        cont.resume(
                            AsrResult.Error(
                                reason = "Speech recognition service is not available on this phone.",
                                isRecoverable = false,
                                isOfflinePackMissing = true
                            )
                        )
                        return@suspendCancellableCoroutine
                    }

                    activeRecognizer = sr
                    var readyAt: Long? = null
                    var firstSpeechAt: Long? = null
                    var finished = false

                    fun complete(value: AsrResult) {
                        if (finished) return
                        finished = true
                        listeningActiveFlow.value = false
                        runCatching { sr.destroy() }
                        if (activeRecognizer === sr) activeRecognizer = null
                        if (cont.isActive) cont.resume(value)
                    }

                    sr.setRecognitionListener(object : RecognitionListener {
                        override fun onReadyForSpeech(params: Bundle?) {
                            readyAt = System.currentTimeMillis()
                            listeningActiveFlow.value = true
                        }

                        override fun onBeginningOfSpeech() {
                            if (firstSpeechAt == null) {
                                firstSpeechAt = System.currentTimeMillis()
                            }
                        }

                        override fun onRmsChanged(rmsdB: Float) = Unit
                        override fun onBufferReceived(buffer: ByteArray?) = Unit
                        override fun onEndOfSpeech() {
                            listeningActiveFlow.value = false
                        }

                        override fun onError(error: Int) {
                            val elapsedSinceStart = System.currentTimeMillis() - startedAt
                            val isFastFailure = elapsedSinceStart < 1500L && readyAt == null

                            val isOfflineIssue = error == SpeechRecognizer.ERROR_LANGUAGE_UNAVAILABLE ||
                                error == SpeechRecognizer.ERROR_LANGUAGE_NOT_SUPPORTED ||
                                error == SpeechRecognizer.ERROR_CANNOT_CHECK_SUPPORT ||
                                error == SpeechRecognizer.ERROR_SERVER ||
                                error == SpeechRecognizer.ERROR_NETWORK ||
                                error == SpeechRecognizer.ERROR_NETWORK_TIMEOUT ||
                                (error == SpeechRecognizer.ERROR_CLIENT && isFastFailure)

                            val mapped = when {
                                error == SpeechRecognizer.ERROR_SPEECH_TIMEOUT -> AsrResult.Timeout
                                error == SpeechRecognizer.ERROR_NO_MATCH && !isFastFailure -> AsrResult.Timeout
                                else -> AsrResult.Error(
                                    reason = errorMessage(error),
                                    isRecoverable = error != SpeechRecognizer.ERROR_INSUFFICIENT_PERMISSIONS,
                                    isOfflinePackMissing = isOfflineIssue
                                )
                            }
                            complete(mapped)
                        }

                        override fun onResults(results: Bundle?) {
                            val matches = results?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION).orEmpty()
                            val scores = results?.getFloatArray(SpeechRecognizer.CONFIDENCE_SCORES)
                            val best = matches.firstOrNull().orEmpty().trim()
                            val conf = if (scores != null && scores.isNotEmpty() && scores[0] >= 0f) {
                                scores[0].coerceIn(0f, 1f)
                            } else {
                                if (best.isNotBlank()) 0.80f else 0f
                            }
                            val baseTime = readyAt ?: startedAt
                            val latency = ((firstSpeechAt ?: System.currentTimeMillis()) - baseTime).coerceAtLeast(0L)
                            if (best.isBlank()) {
                                complete(AsrResult.Timeout)
                            } else {
                                complete(
                                    AsrResult.Final(
                                        text = best,
                                        confidence = conf,
                                        latencyMs = latency,
                                        alternatives = matches.drop(1)
                                    )
                                )
                            }
                        }

                        override fun onPartialResults(partialResults: Bundle?) {
                            val partial = partialResults
                                ?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)
                                ?.firstOrNull()
                            if (!partial.isNullOrBlank()) {
                                partialFlow.tryEmit(partial)
                            }
                        }

                        override fun onEvent(eventType: Int, params: Bundle?) = Unit
                    })

                    val intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
                        putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
                        putExtra(RecognizerIntent.EXTRA_LANGUAGE, localeTag)
                        putExtra(RecognizerIntent.EXTRA_LANGUAGE_PREFERENCE, localeTag)
                        putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, true)
                        putExtra(RecognizerIntent.EXTRA_MAX_RESULTS, 3)
                        putExtra(RecognizerIntent.EXTRA_PREFER_OFFLINE, preferOfflineExtra)
                        // Generous windows so users have plenty of time to think and finish speaking
                        putExtra(RecognizerIntent.EXTRA_SPEECH_INPUT_MINIMUM_LENGTH_MILLIS, 4_500L)
                        putExtra(RecognizerIntent.EXTRA_SPEECH_INPUT_COMPLETE_SILENCE_LENGTH_MILLIS, 2_200L)
                        putExtra(RecognizerIntent.EXTRA_SPEECH_INPUT_POSSIBLY_COMPLETE_SILENCE_LENGTH_MILLIS, 1_800L)
                    }

                    cont.invokeOnCancellation {
                        listeningActiveFlow.value = false
                        runCatching { sr.cancel() }
                        runCatching { sr.destroy() }
                        if (activeRecognizer === sr) activeRecognizer = null
                    }

                    runCatching {
                        sr.startListening(intent)
                    }.onFailure { err ->
                        complete(
                            AsrResult.Error(
                                reason = err.message ?: "Unable to start microphone.",
                                isRecoverable = true,
                                isOfflinePackMissing = useOnDeviceFactory
                            )
                        )
                    }
                }
            }
        }
        return result ?: AsrResult.Timeout
    }

    private fun destroyCurrent() {
        val sr = activeRecognizer ?: return
        activeRecognizer = null
        listeningActiveFlow.value = false
        runCatching { sr.cancel() }
        runCatching { sr.destroy() }
    }

    override fun cancel() {
        destroyCurrent()
    }

    override fun release() {
        destroyCurrent()
    }

    private fun errorMessage(code: Int): String = when (code) {
        SpeechRecognizer.ERROR_AUDIO -> "Microphone audio issue — tap Retry"
        SpeechRecognizer.ERROR_INSUFFICIENT_PERMISSIONS -> "Microphone permission required"
        SpeechRecognizer.ERROR_NETWORK, SpeechRecognizer.ERROR_NETWORK_TIMEOUT -> "Voice recognizer needs offline pack or connection"
        SpeechRecognizer.ERROR_LANGUAGE_UNAVAILABLE, SpeechRecognizer.ERROR_LANGUAGE_NOT_SUPPORTED -> "English offline voice pack not downloaded yet"
        SpeechRecognizer.ERROR_RECOGNIZER_BUSY -> "Microphone was busy — tap Retry"
        SpeechRecognizer.ERROR_CLIENT -> "Speech service reset — tap Retry"
        else -> "Couldn't catch that — tap Retry"
    }
}
