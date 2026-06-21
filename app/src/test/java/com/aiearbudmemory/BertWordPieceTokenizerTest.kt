package com.aiearbudmemory

import com.aiearbudmemory.providers.BertWordPieceTokenizer
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class BertWordPieceTokenizerTest {
    @Test
    fun tokenizerSplitsChineseCharactersWithoutUnknowns() {
        val vocab = listOf(
            "[PAD]",
            "[UNK]",
            "[CLS]",
            "[SEP]",
            "蓝",
            "牙",
            "耳",
            "机",
            "ai"
        ).mapIndexed { index, token -> token to index }.toMap()
        val tokenizer = BertWordPieceTokenizer(vocab)

        val encoded = tokenizer.encodeBatch(listOf("蓝牙耳机 ai"), maxLength = 16)

        assertEquals(1, encoded.batchSize)
        assertEquals(7, encoded.sequenceLength)
        assertEquals(2L, encoded.inputIds[0])
        assertTrue(encoded.inputIds.drop(1).take(5).none { it == 1L })
        assertEquals(3L, encoded.inputIds[6])
    }
}
