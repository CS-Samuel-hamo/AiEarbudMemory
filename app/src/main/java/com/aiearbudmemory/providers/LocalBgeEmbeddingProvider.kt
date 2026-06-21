package com.aiearbudmemory.providers

import android.content.Context
import com.aiearbudmemory.settings.ProviderConfigException
import java.io.File
import java.nio.LongBuffer
import java.text.Normalizer
import ai.onnxruntime.OnnxTensor
import ai.onnxruntime.OrtEnvironment
import ai.onnxruntime.OrtSession
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

class LocalBgeEmbeddingProvider(
    context: Context
) : EmbeddingProvider {
    private val appContext = context.applicationContext
    private val environment: OrtEnvironment by lazy { OrtEnvironment.getEnvironment() }
    private val tokenizer: BertWordPieceTokenizer by lazy {
        BertWordPieceTokenizer(loadVocab())
    }
    private val session: OrtSession by lazy {
        val modelDir = prepareModelFiles()
        environment.createSession(
            File(modelDir, "onnx/model_quantized.onnx").absolutePath,
            OrtSession.SessionOptions()
        )
    }

    override suspend fun embed(request: EmbeddingRequest): EmbeddingResult =
        withContext(Dispatchers.IO) {
            if (request.input.isEmpty()) {
                return@withContext EmbeddingResult(vectors = emptyList(), dimensions = EMBEDDING_DIM)
            }
            val encoded = tokenizer.encodeBatch(request.input, MAX_SEQUENCE_LENGTH)
            val shape = longArrayOf(encoded.batchSize.toLong(), encoded.sequenceLength.toLong())
            OnnxTensor.createTensor(environment, LongBuffer.wrap(encoded.inputIds), shape).use { inputIds ->
                OnnxTensor.createTensor(environment, LongBuffer.wrap(encoded.attentionMask), shape).use { attentionMask ->
                    OnnxTensor.createTensor(environment, LongBuffer.wrap(encoded.tokenTypeIds), shape).use { tokenTypeIds ->
                        val inputs = mapOf(
                            "input_ids" to inputIds,
                            "attention_mask" to attentionMask,
                            "token_type_ids" to tokenTypeIds
                        )
                        session.run(inputs).use { result ->
                            val value = result.get("sentence_embedding")
                                .orElseThrow { ProviderConfigException("Local embedding output is missing sentence_embedding.") }
                                .value
                            @Suppress("UNCHECKED_CAST")
                            val rows = value as Array<FloatArray>
                            EmbeddingResult(
                                vectors = rows.map { it.normalized() },
                                dimensions = rows.firstOrNull()?.size ?: EMBEDDING_DIM
                            )
                        }
                    }
                }
            }
        }

    private fun loadVocab(): Map<String, Int> =
        appContext.assets.open("$ASSET_ROOT/vocab.txt").bufferedReader(Charsets.UTF_8).useLines { lines ->
            lines.mapIndexed { index, token -> token to index }.toMap()
        }

    private fun prepareModelFiles(): File {
        val modelDir = File(appContext.filesDir, "models/bge-small-zh-v1.5")
        val files = listOf(
            "config.json",
            "vocab.txt",
            "onnx/model_quantized.onnx",
            "onnx/model_quantized.onnx_data"
        )
        files.forEach { relativePath ->
            val target = File(modelDir, relativePath)
            if (!target.exists() || target.length() == 0L) {
                target.parentFile?.mkdirs()
                appContext.assets.open("$ASSET_ROOT/$relativePath").use { input ->
                    target.outputStream().use { output -> input.copyTo(output) }
                }
            }
        }
        return modelDir
    }

    private fun FloatArray.normalized(): FloatArray {
        var sum = 0.0
        for (value in this) sum += value * value
        val norm = kotlin.math.sqrt(sum).toFloat()
        if (norm <= 0f) return this
        return FloatArray(size) { index -> this[index] / norm }
    }

    companion object {
        private const val ASSET_ROOT = "models/bge-small-zh-v1.5"
        private const val MAX_SEQUENCE_LENGTH = 128
        private const val EMBEDDING_DIM = 512
    }
}

internal class BertWordPieceTokenizer(
    private val vocab: Map<String, Int>
) {
    private val padId = vocab.getValue("[PAD]")
    private val unkId = vocab.getValue("[UNK]")
    private val clsId = vocab.getValue("[CLS]")
    private val sepId = vocab.getValue("[SEP]")

    fun encodeBatch(texts: List<String>, maxLength: Int): EncodedBatch {
        val ids = texts.map { encode(it, maxLength) }
        val sequenceLength = ids.maxOfOrNull { it.size } ?: 0
        val inputIds = LongArray(texts.size * sequenceLength)
        val attentionMask = LongArray(texts.size * sequenceLength)
        val tokenTypeIds = LongArray(texts.size * sequenceLength)
        ids.forEachIndexed { rowIndex, row ->
            val offset = rowIndex * sequenceLength
            for (index in 0 until sequenceLength) {
                val id = row.getOrNull(index) ?: padId
                inputIds[offset + index] = id.toLong()
                attentionMask[offset + index] = if (index < row.size) 1L else 0L
                tokenTypeIds[offset + index] = 0L
            }
        }
        return EncodedBatch(
            inputIds = inputIds,
            attentionMask = attentionMask,
            tokenTypeIds = tokenTypeIds,
            batchSize = texts.size,
            sequenceLength = sequenceLength
        )
    }

    private fun encode(text: String, maxLength: Int): List<Int> {
        val tokenIds = mutableListOf(clsId)
        val budget = (maxLength - 2).coerceAtLeast(0)
        for (token in basicTokenize(text)) {
            if (tokenIds.size >= budget + 1) break
            for (piece in wordPiece(token)) {
                if (tokenIds.size >= budget + 1) break
                tokenIds.add(vocab[piece] ?: unkId)
            }
        }
        tokenIds.add(sepId)
        return tokenIds
    }

    private fun basicTokenize(text: String): List<String> {
        val spaced = StringBuilder()
        text.forEach { char ->
            when {
                char.isControlToken() -> Unit
                char.isWhitespace() -> spaced.append(' ')
                char.isChineseChar() || char.isPunctuation() -> {
                    spaced.append(' ')
                    spaced.append(char)
                    spaced.append(' ')
                }

                else -> spaced.append(char)
            }
        }
        return spaced.toString()
            .split(Regex("\\s+"))
            .asSequence()
            .filter { it.isNotBlank() }
            .map { stripAccentsIfNeeded(it) }
            .toList()
    }

    private fun wordPiece(token: String): List<String> {
        if (token.length > MAX_INPUT_CHARS_PER_WORD) return listOf("[UNK]")
        val pieces = mutableListOf<String>()
        var start = 0
        while (start < token.length) {
            var end = token.length
            var current: String? = null
            while (start < end) {
                val piece = if (start == 0) token.substring(start, end) else "##${token.substring(start, end)}"
                if (vocab.containsKey(piece)) {
                    current = piece
                    break
                }
                end -= 1
            }
            if (current == null) return listOf("[UNK]")
            pieces.add(current)
            start = end
        }
        return pieces
    }

    private fun stripAccentsIfNeeded(token: String): String =
        Normalizer.normalize(token, Normalizer.Form.NFD)
            .filter { Character.getType(it) != Character.NON_SPACING_MARK.toInt() }

    private fun Char.isControlToken(): Boolean =
        Character.getType(this) == Character.CONTROL.toInt() ||
            Character.getType(this) == Character.FORMAT.toInt()

    private fun Char.isWhitespace(): Boolean =
        this == ' ' || this == '\t' || this == '\n' || this == '\r' || Character.getType(this) == Character.SPACE_SEPARATOR.toInt()

    private fun Char.isChineseChar(): Boolean {
        val code = code
        return code in 0x4E00..0x9FFF ||
            code in 0x3400..0x4DBF ||
            code in 0x20000..0x2A6DF ||
            code in 0x2A700..0x2B73F ||
            code in 0x2B740..0x2B81F ||
            code in 0x2B820..0x2CEAF ||
            code in 0xF900..0xFAFF ||
            code in 0x2F800..0x2FA1F
    }

    private fun Char.isPunctuation(): Boolean {
        val type = Character.getType(this)
        return type == Character.CONNECTOR_PUNCTUATION.toInt() ||
            type == Character.DASH_PUNCTUATION.toInt() ||
            type == Character.START_PUNCTUATION.toInt() ||
            type == Character.END_PUNCTUATION.toInt() ||
            type == Character.INITIAL_QUOTE_PUNCTUATION.toInt() ||
            type == Character.FINAL_QUOTE_PUNCTUATION.toInt() ||
            type == Character.OTHER_PUNCTUATION.toInt() ||
            code in 33..47 ||
            code in 58..64 ||
            code in 91..96 ||
            code in 123..126
    }

    companion object {
        private const val MAX_INPUT_CHARS_PER_WORD = 100
    }
}

internal data class EncodedBatch(
    val inputIds: LongArray,
    val attentionMask: LongArray,
    val tokenTypeIds: LongArray,
    val batchSize: Int,
    val sequenceLength: Int
)
