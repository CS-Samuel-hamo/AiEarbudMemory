package com.aiearbudmemory

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.aiearbudmemory.providers.EmbeddingRequest
import com.aiearbudmemory.providers.LocalBgeEmbeddingProvider
import kotlin.math.sqrt
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class LocalBgeEmbeddingInstrumentedTest {
    @Test
    fun localEmbeddingRanksBluetoothMemoryAboveUnrelatedText() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val provider = LocalBgeEmbeddingProvider(context)
        val result = provider.embed(
            EmbeddingRequest(
                model = "bge-small-zh-v1.5",
                input = listOf(
                    "query: 蓝牙耳机 AI 助手 语音 对话 记忆",
                    "passage: 我们做一个蓝牙耳机 AI 助手，可以保存对话记忆。",
                    "passage: 今天午饭吃番茄鸡蛋面。"
                )
            )
        )

        assertEquals(512, result.dimensions)
        assertEquals(3, result.vectors.size)
        val relevant = cosine(result.vectors[0], result.vectors[1])
        val unrelated = cosine(result.vectors[0], result.vectors[2])
        assertTrue("Expected relevant=$relevant > unrelated=$unrelated", relevant > unrelated)
    }

    private fun cosine(left: FloatArray, right: FloatArray): Float {
        var dot = 0.0
        var leftNorm = 0.0
        var rightNorm = 0.0
        for (index in left.indices) {
            dot += left[index] * right[index]
            leftNorm += left[index] * left[index]
            rightNorm += right[index] * right[index]
        }
        return (dot / (sqrt(leftNorm) * sqrt(rightNorm))).toFloat()
    }
}
