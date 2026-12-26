package com.echomind.core.voice

import android.content.Context
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import android.speech.tts.Voice
import com.echomind.core.model.TtsEngine
import com.echomind.core.model.TtsVoiceInfo
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.suspendCancellableCoroutine
import java.util.Locale
import java.util.UUID
import kotlin.coroutines.resume

/**
 * Curated Android TextToSpeech wrapper:
 * - Surfaces ONLY the top 4 American (en-US) and top 2 British (en-GB) voices (6 total max)
 *   with simple human-friendly names instead of dozens of confusing technical codes.
 * - Strongly prefers high-quality neural / wavenet / studio / enhanced voices over legacy compact voices.
 * - Uses warmer pitch (0.97x), calmer pacing (0.92x), and natural clause/sentence breathing pauses.
 */
class AndroidTtsEngine(context: Context) : TtsEngine, TextToSpeech.OnInitListener {
    private val readyFlow = MutableStateFlow(false)
    override val isReady: StateFlow<Boolean> = readyFlow.asStateFlow()

    private val voicesFlow = MutableStateFlow<List<TtsVoiceInfo>>(emptyList())
    override val availableVoices: StateFlow<List<TtsVoiceInfo>> = voicesFlow.asStateFlow()

    private val selectedIdFlow = MutableStateFlow<String?>(null)
    override val selectedVoiceId: StateFlow<String?> = selectedIdFlow.asStateFlow()

    private var rawVoicesById: Map<String, Voice> = emptyMap()
    private val tts: TextToSpeech = TextToSpeech(context.applicationContext, this)

    override fun onInit(status: Int) {
        if (status != TextToSpeech.SUCCESS) {
            readyFlow.value = false
            return
        }

        val langResult = tts.setLanguage(Locale.US)
        if (langResult == TextToSpeech.LANG_MISSING_DATA || langResult == TextToSpeech.LANG_NOT_SUPPORTED) {
            tts.setLanguage(Locale.ENGLISH)
        }

        val allVoices = runCatching { tts.voices.orEmpty() }.getOrDefault(emptyList())
        rawVoicesById = allVoices.associateBy { it.name }

        // Keep strictly top 4 distinct American (en-US) voices and top 2 British (en-GB) voices
        val usVoices = allVoices
            .filter { it.locale.language.equals("en", true) && it.locale.country.equals("US", true) }
            .sortedByDescending { scoreVoice(it) }
            .distinctBy { it.name }
            .take(4)

        val ukVoices = allVoices
            .filter { it.locale.language.equals("en", true) && it.locale.country.equals("GB", true) }
            .sortedByDescending { scoreVoice(it) }
            .distinctBy { it.name }
            .take(2)

        val usNames = listOf("US · Warm", "US · Calm", "US · Soft", "US · Clear")
        val ukNames = listOf("UK · Warm", "UK · Clear")

        val curated = buildList {
            usVoices.forEachIndexed { idx, voice ->
                add(
                    TtsVoiceInfo(
                        id = voice.name,
                        displayLabel = usNames.getOrElse(idx) { "US ${idx + 1}" },
                        localeTag = "en-US",
                        isOffline = !voice.isNetworkConnectionRequired,
                        qualityScore = scoreVoice(voice)
                    )
                )
            }
            ukVoices.forEachIndexed { idx, voice ->
                add(
                    TtsVoiceInfo(
                        id = voice.name,
                        displayLabel = ukNames.getOrElse(idx) { "UK ${idx + 1}" },
                        localeTag = "en-GB",
                        isOffline = !voice.isNetworkConnectionRequired,
                        qualityScore = scoreVoice(voice)
                    )
                )
            }
        }

        voicesFlow.value = curated

        val chosen = selectedIdFlow.value?.let { rawVoicesById[it] }
            ?: usVoices.firstOrNull()
            ?: ukVoices.firstOrNull()
        if (chosen != null) {
            runCatching { tts.voice = chosen }
            selectedIdFlow.value = chosen.name
        }

        readyFlow.value = true
    }

    override fun selectVoice(voiceId: String?) {
        selectedIdFlow.value = voiceId
        val target = voiceId?.let { rawVoicesById[it] } ?: return
        runCatching { tts.voice = target }
    }

    override suspend fun speak(text: String, rate: Float, pitch: Float) {
        if (text.isBlank()) return
        var waitCount = 0
        while (!readyFlow.value && waitCount < 20) {
            delay(100L)
            waitCount++
        }
        if (!readyFlow.value) return

        // Break into natural phrases on "..." and sentence ends so pacing feels calm & human
        val majorSegments = text
            .split(Regex("\\s*\\.\\.\\.\\s*"))
            .map { it.trim() }
            .filter { it.isNotEmpty() }

        majorSegments.forEachIndexed { mIdx, block ->
            val sentences = block
                .split(Regex("(?<=[.?!])\\s+"))
                .map { it.trim() }
                .filter { it.isNotEmpty() }

            sentences.forEachIndexed { sIdx, sentence ->
                speakSegment(
                    segment = sentence,
                    rate = (rate * 0.92f).coerceIn(0.70f, 1.24f),
                    pitch = (pitch * 0.97f).coerceIn(0.86f, 1.08f)
                )
                if (sIdx < sentences.lastIndex) {
                    delay(260L)
                }
            }
            if (mIdx < majorSegments.lastIndex) {
                delay(460L)
            }
        }
    }

    private suspend fun speakSegment(segment: String, rate: Float, pitch: Float) {
        suspendCancellableCoroutine<Unit> { cont ->
            val utteranceId = UUID.randomUUID().toString()
            tts.setSpeechRate(rate)
            tts.setPitch(pitch)
            tts.setOnUtteranceProgressListener(object : UtteranceProgressListener() {
                override fun onStart(id: String?) = Unit
                override fun onDone(id: String?) {
                    if (id == utteranceId && cont.isActive) cont.resume(Unit)
                }

                @Deprecated("Deprecated in Java")
                override fun onError(id: String?) {
                    if (id == utteranceId && cont.isActive) cont.resume(Unit)
                }

                override fun onError(id: String?, errorCode: Int) {
                    if (id == utteranceId && cont.isActive) cont.resume(Unit)
                }
            })
            cont.invokeOnCancellation { runCatching { tts.stop() } }
            val result = tts.speak(segment, TextToSpeech.QUEUE_FLUSH, null, utteranceId)
            if (result != TextToSpeech.SUCCESS && cont.isActive) {
                cont.resume(Unit)
            }
        }
    }

    /**
     * Ranks warmth and naturalness first (neural/studio/wavenet/very-high quality),
     * penalizing robotic legacy/compact/espeak engines.
     */
    private fun scoreVoice(voice: Voice): Int {
        var score = 0
        val nameLower = voice.name.lowercase()
        score += when {
            voice.quality >= Voice.QUALITY_VERY_HIGH -> 140
            voice.quality >= Voice.QUALITY_HIGH -> 95
            voice.quality >= Voice.QUALITY_NORMAL -> 35
            else -> 5
        }
        // Favor Google's warmer neural/enhanced voices strongly
        if (listOf("neural", "wavenet", "studio", "natural", "enhanced", "sfg", "iom", "iog", "iol", "tpd").any { it in nameLower }) {
            score += 65
        }
        // Network voices on Android are often dramatically warmer/more human than tiny local fallbacks
        if (voice.isNetworkConnectionRequired && voice.quality >= Voice.QUALITY_HIGH) {
            score += 30
        } else if (!voice.isNetworkConnectionRequired && voice.quality >= Voice.QUALITY_HIGH) {
            score += 20
        }
        if (listOf("compact", "pico", "legacy", "espeak", "robot").any { it in nameLower }) {
            score -= 100
        }
        return score
    }

    override fun stop() {
        runCatching { tts.stop() }
    }

    override fun release() {
        runCatching {
            tts.stop()
            tts.shutdown()
        }
    }
}
