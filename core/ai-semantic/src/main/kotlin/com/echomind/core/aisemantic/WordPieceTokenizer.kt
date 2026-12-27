package com.echomind.core.aisemantic

import java.io.File

/**
 * Minimal BERT-compatible lowercase WordPiece tokenizer for all-MiniLM-L6-v2.
 * Pure Kotlin (no Android deps) for fast JVM unit testing.
 */
class WordPieceTokenizer(
    private val vocab: Map<String, Int>,
    private val maxSeqLength: Int = 64
) {
    private val unkId: Int = vocab["[UNK]"] ?: 100
    private val clsId: Int = vocab["[CLS]"] ?: 101
    private val sepId: Int = vocab["[SEP]"] ?: 102
    private val padId: Int = vocab["[PAD]"] ?: 0

    data class Encoded(
        val inputIds: LongArray,
        val attentionMask: LongArray,
        val tokenTypeIds: LongArray
    )

    fun encode(text: String): Encoded {
        val ids = mutableListOf<Int>()
        ids.add(clsId)

        val words = basicTokenize(text)
        val maxWordTokens = (maxSeqLength - 2).coerceAtLeast(1)
        for (word in words) {
            if (ids.size >= maxWordTokens + 1) break
            val subTokens = wordPiece(word)
            for (tok in subTokens) {
                if (ids.size >= maxWordTokens + 1) break
                ids.add(tok)
            }
        }
        ids.add(sepId)

        val inputIds = LongArray(maxSeqLength) { padId.toLong() }
        val attentionMask = LongArray(maxSeqLength) { 0L }
        val tokenTypeIds = LongArray(maxSeqLength) { 0L }

        for (i in ids.indices) {
            inputIds[i] = ids[i].toLong()
            attentionMask[i] = 1L
        }
        return Encoded(inputIds, attentionMask, tokenTypeIds)
    }

    internal fun basicTokenize(text: String): List<String> {
        val cleaned = StringBuilder()
        for (ch in text.lowercase()) {
            if (ch.isLetterOrDigit() || ch.isWhitespace()) {
                cleaned.append(ch)
            } else {
                cleaned.append(' ').append(ch).append(' ')
            }
        }
        return cleaned.toString()
            .split(Regex("\\s+"))
            .filter { it.isNotBlank() }
    }

    private fun wordPiece(word: String): List<Int> {
        if (word.length > 40) return listOf(unkId)
        val full = vocab[word]
        if (full != null) return listOf(full)

        val output = mutableListOf<Int>()
        var start = 0
        while (start < word.length) {
            var end = word.length
            var curId: Int? = null
            while (start < end) {
                val substr = if (start == 0) word.substring(start, end) else "##" + word.substring(start, end)
                val id = vocab[substr]
                if (id != null) {
                    curId = id
                    break
                }
                end--
            }
            if (curId == null) {
                return listOf(unkId)
            }
            output.add(curId)
            start = end
        }
        return output
    }

    companion object {
        fun fromVocabFile(file: File, maxSeqLength: Int = 64): WordPieceTokenizer {
            val map = HashMap<String, Int>(32000)
            file.useLines(Charsets.UTF_8) { lines ->
                var idx = 0
                for (line in lines) {
                    map[line] = idx++
                }
            }
            return WordPieceTokenizer(map, maxSeqLength)
        }
    }
}
