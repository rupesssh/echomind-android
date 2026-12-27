package com.echomind.core.aisemantic

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class AiSemanticUnitTests {

    private val miniVocab = mapOf(
        "[PAD]" to 0,
        "[UNK]" to 100,
        "[CLS]" to 101,
        "[SEP]" to 102,
        "blue" to 2630,
        "coat" to 5435,
        "un" to 4895,
        "##known" to 4241,
        "." to 1012
    )

    @Test
    fun wordPieceTokenizerEncodesSubwordsAndPadding() {
        val tok = WordPieceTokenizer(miniVocab, maxSeqLength = 10)
        val enc = tok.encode("Blue coat unknown.")
        assertEquals(10, enc.inputIds.size)
        assertEquals(101L, enc.inputIds[0]) // [CLS]
        assertEquals(2630L, enc.inputIds[1]) // blue
        assertEquals(5435L, enc.inputIds[2]) // coat
        assertEquals(4895L, enc.inputIds[3]) // un
        assertEquals(4241L, enc.inputIds[4]) // ##known
        assertEquals(1012L, enc.inputIds[5]) // .
        assertEquals(102L, enc.inputIds[6]) // [SEP]
        assertEquals(0L, enc.inputIds[7]) // [PAD]
        assertEquals(1L, enc.attentionMask[6])
        assertEquals(0L, enc.attentionMask[7])
    }

    @Test
    fun meanPoolAndCosineSimilarityWorkCorrectly() {
        val emb = arrayOf(
            floatArrayOf(1f, 0f, 0f),
            floatArrayOf(0f, 1f, 0f),
            floatArrayOf(99f, 99f, 99f) // masked padding token must be ignored!
        )
        val mask = longArrayOf(1L, 1L, 0L)
        val pooled = OnDeviceSemanticMatcher.meanPoolAndNormalize(emb, mask)
        assertEquals(0.7071f, pooled[0], 0.01f)
        assertEquals(0.7071f, pooled[1], 0.01f)
        assertEquals(0f, pooled[2], 0.001f)

        assertEquals(1f, OnDeviceSemanticMatcher.cosineSimilarity(pooled, pooled), 0.001f)
        assertEquals(0f, OnDeviceSemanticMatcher.cosineSimilarity(floatArrayOf(1f, 0f), floatArrayOf(0f, 1f)), 0.001f)
    }

    @Test
    fun calibrateMiniLmCosineMapsRangesSensibly() {
        assertEquals(0f, OnDeviceSemanticMatcher.calibrateMiniLmCosine(0.20f), 0.001f)
        assertTrue(OnDeviceSemanticMatcher.calibrateMiniLmCosine(0.55f) in 0.45f..0.65f)
        assertEquals(1f, OnDeviceSemanticMatcher.calibrateMiniLmCosine(0.78f), 0.001f)
    }
}
