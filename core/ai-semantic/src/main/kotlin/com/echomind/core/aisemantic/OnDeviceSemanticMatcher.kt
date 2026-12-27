package com.echomind.core.aisemantic

import ai.onnxruntime.OnnxTensor
import ai.onnxruntime.OrtEnvironment
import ai.onnxruntime.OrtSession
import com.echomind.core.engine.grader.RuleBasedSemanticMatcher
import com.echomind.core.model.SemanticMatcher
import java.nio.LongBuffer
import java.util.LinkedHashMap
import kotlin.math.sqrt

/**
 * Real on-device neural SemanticMatcher powered by quantized all-MiniLM-L6-v2 (ONNX Runtime).
 *
 * - Runs 100% offline once downloaded (~5–15 ms per phrase on arm64-v8a).
 * - Uses mean pooling over attention_mask + L2 normalization + cosine similarity.
 * - Keeps a 128-entry LRU embedding cache for instant repeat comparisons.
 * - Seamlessly falls back to [RuleBasedSemanticMatcher] when not yet downloaded,
 *   and takes max(neural, ruleBased) so exact stems/synonyms never regress.
 */
class OnDeviceSemanticMatcher(
    private val modelManager: MiniLmModelManager,
    private val fallback: RuleBasedSemanticMatcher = RuleBasedSemanticMatcher()
) : SemanticMatcher {

    @Volatile
    private var ortEnv: OrtEnvironment? = null

    @Volatile
    private var ortSession: OrtSession? = null

    @Volatile
    private var tokenizer: WordPieceTokenizer? = null

    @Volatile
    private var lastLoadedModelSize: Long = -1L

    private val lock = Any()
    private val embeddingCache = object : LinkedHashMap<String, FloatArray>(128, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, FloatArray>?): Boolean =
            size > 128
    }

    override fun similarity(expectedPhrase: String, actualTranscript: String): Float {
        val ruleScore = fallback.similarity(expectedPhrase, actualTranscript)
        if (expectedPhrase.isBlank() || actualTranscript.isBlank()) return ruleScore
        if (!modelManager.isReadyOnDisk()) {
            releaseIfLoaded()
            return ruleScore
        }

        return try {
            ensureLoaded()
            val embA = embed(expectedPhrase)
            val embB = embed(actualTranscript)
            if (embA == null || embB == null) return ruleScore

            val cosine = cosineSimilarity(embA, embB)
            val calibrated = calibrateMiniLmCosine(cosine)
            maxOf(ruleScore, calibrated)
        } catch (_: Throwable) {
            ruleScore
        }
    }

    private fun ensureLoaded() {
        val size = modelManager.modelFile.length()
        if (ortSession != null && tokenizer != null && lastLoadedModelSize == size) return
        synchronized(lock) {
            if (ortSession != null && tokenizer != null && lastLoadedModelSize == size) return
            releaseLocked()
            val env = OrtEnvironment.getEnvironment()
            val opts = OrtSession.SessionOptions().apply {
                setIntraOpNumThreads(2)
            }
            val session = env.createSession(modelManager.modelFile.absolutePath, opts)
            val tok = WordPieceTokenizer.fromVocabFile(modelManager.vocabFile, maxSeqLength = 64)
            ortEnv = env
            ortSession = session
            tokenizer = tok
            lastLoadedModelSize = size
            embeddingCache.clear()
        }
    }

    private fun embed(text: String): FloatArray? {
        val key = text.lowercase().trim()
        synchronized(lock) {
            embeddingCache[key]?.let { return it }
        }
        val env = ortEnv ?: return null
        val session = ortSession ?: return null
        val tok = tokenizer ?: return null

        val enc = tok.encode(key)
        val seqLen = enc.inputIds.size.toLong()
        val shape = longArrayOf(1L, seqLen)

        var inputIdsTensor: OnnxTensor? = null
        var attentionTensor: OnnxTensor? = null
        var tokenTypeTensor: OnnxTensor? = null
        try {
            inputIdsTensor = OnnxTensor.createTensor(env, LongBuffer.wrap(enc.inputIds), shape)
            attentionTensor = OnnxTensor.createTensor(env, LongBuffer.wrap(enc.attentionMask), shape)
            val inputs = HashMap<String, OnnxTensor>(3)
            inputs["input_ids"] = inputIdsTensor
            inputs["attention_mask"] = attentionTensor
            if (session.inputNames.contains("token_type_ids")) {
                tokenTypeTensor = OnnxTensor.createTensor(env, LongBuffer.wrap(enc.tokenTypeIds), shape)
                inputs["token_type_ids"] = tokenTypeTensor
            }

            session.run(inputs).use { result ->
                val raw = result[0].value
                @Suppress("UNCHECKED_CAST")
                val tokenEmbeddings = (raw as Array<Array<FloatArray>>)[0]
                val pooled = meanPoolAndNormalize(tokenEmbeddings, enc.attentionMask)
                synchronized(lock) {
                    embeddingCache[key] = pooled
                }
                return pooled
            }
        } finally {
            inputIdsTensor?.close()
            attentionTensor?.close()
            tokenTypeTensor?.close()
        }
    }

    private fun releaseIfLoaded() {
        if (ortSession != null) {
            synchronized(lock) { releaseLocked() }
        }
    }

    private fun releaseLocked() {
        runCatching { ortSession?.close() }
        ortSession = null
        tokenizer = null
        lastLoadedModelSize = -1L
        embeddingCache.clear()
    }

    companion object {
        /**
         * Mean pooling over non-padding tokens followed by L2 normalization.
         */
        fun meanPoolAndNormalize(tokenEmbeddings: Array<FloatArray>, attentionMask: LongArray): FloatArray {
            val hidden = if (tokenEmbeddings.isNotEmpty()) tokenEmbeddings[0].size else 384
            val sum = FloatArray(hidden)
            var count = 0f
            for (t in tokenEmbeddings.indices) {
                if (t < attentionMask.size && attentionMask[t] == 0L) continue
                val vec = tokenEmbeddings[t]
                for (d in 0 until hidden) sum[d] += vec[d]
                count += 1f
            }
            if (count <= 0f) return sum
            var normSq = 0f
            for (d in 0 until hidden) {
                sum[d] /= count
                normSq += sum[d] * sum[d]
            }
            val norm = sqrt(normSq)
            if (norm > 1e-6f) {
                for (d in 0 until hidden) sum[d] /= norm
            }
            return sum
        }

        fun cosineSimilarity(a: FloatArray, b: FloatArray): Float {
            val n = minOf(a.size, b.size)
            if (n == 0) return 0f
            var dot = 0f
            var na = 0f
            var nb = 0f
            for (i in 0 until n) {
                dot += a[i] * b[i]
                na += a[i] * a[i]
                nb += b[i] * b[i]
            }
            val denom = sqrt(na) * sqrt(nb)
            return if (denom > 1e-6f) (dot / denom).coerceIn(-1f, 1f) else 0f
        }

        /**
         * Calibrates raw MiniLM-L6-v2 cosine similarity onto EchoMind's 0..1 grading scale:
         * - <= 0.35 (unrelated) -> 0.0
         * - ~0.55–0.75 (paraphrases / synonyms) -> 0.50–1.0
         * - >= 0.72 -> 1.0
         */
        fun calibrateMiniLmCosine(cosine: Float): Float = when {
            cosine <= 0.35f -> 0f
            cosine >= 0.72f -> 1f
            else -> ((cosine - 0.35f) / (0.72f - 0.35f)).coerceIn(0f, 1f)
        }
    }
}
