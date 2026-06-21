package com.aiearbudmemory

import com.aiearbudmemory.voice.TurnAssembler
import com.aiearbudmemory.voice.TurnAssemblyDecision
import com.aiearbudmemory.voice.TurnAssemblyInput
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class TurnAssemblerTest {
    @Test
    fun punctuationOnlyTranscriptIsIgnored() {
        val assembler = TurnAssembler()

        val decision = assembler.submit(TurnAssemblyInput(transcript = "。", confidence = 0.9f, durationMs = 900))

        assertTrue(decision is TurnAssemblyDecision.Ignore)
        assertEquals("empty_or_punctuation", (decision as TurnAssemblyDecision.Ignore).reason)
    }

    @Test
    fun oneCharacterTranscriptIsIgnoredBySignalLengthNotPhraseList() {
        val assembler = TurnAssembler()

        val decision = assembler.submit(TurnAssemblyInput(transcript = "嗯", confidence = 0.95f, durationMs = 700))

        assertTrue(decision is TurnAssemblyDecision.Ignore)
        assertEquals("too_little_signal", (decision as TurnAssemblyDecision.Ignore).reason)
    }

    @Test
    fun shortUnfinishedFragmentIsHeldAndCombinedWithNextInput() {
        val assembler = TurnAssembler()

        val first = assembler.submit(
            TurnAssemblyInput(
                transcript = "我在问你的是",
                confidence = 0.9f,
                durationMs = 1_200
            )
        )
        val second = assembler.submit(
            TurnAssemblyInput(
                transcript = "这些物理理论对应什么现象",
                confidence = 0.9f,
                durationMs = 2_100
            )
        )

        assertTrue(first is TurnAssemblyDecision.Hold)
        assertTrue(second is TurnAssemblyDecision.Send)
        assertEquals(
            "我在问你的是，这些物理理论对应什么现象",
            (second as TurnAssemblyDecision.Send).text
        )
        assertTrue(second.usedPending)
    }

    @Test
    fun longQuestionIsSentWithoutExplicitPunctuation() {
        val assembler = TurnAssembler()

        val decision = assembler.submit(
            TurnAssemblyInput(
                transcript = "你知道最基础的物理理论有哪些吗",
                confidence = 0.86f,
                durationMs = 2_400
            )
        )

        assertTrue(decision is TurnAssemblyDecision.Send)
        assertEquals("你知道最基础的物理理论有哪些吗", (decision as TurnAssemblyDecision.Send).text)
    }

    @Test
    fun shortCommandBypassesFragmentHold() {
        val assembler = TurnAssembler { it == "记住这个" }

        val decision = assembler.submit(
            TurnAssemblyInput(
                transcript = "记住这个",
                confidence = 0.8f,
                durationMs = 900
            )
        )

        assertTrue(decision is TurnAssemblyDecision.Send)
        assertEquals("command", (decision as TurnAssemblyDecision.Send).reason)
    }

    @Test
    fun resetDropsPendingFragment() {
        val assembler = TurnAssembler()

        assembler.submit(TurnAssemblyInput(transcript = "我在问你的是", confidence = 0.9f, durationMs = 1_200))
        assembler.reset()
        val decision = assembler.submit(
            TurnAssemblyInput(
                transcript = "物理现象",
                confidence = 0.9f,
                durationMs = 900
            )
        )

        assertTrue(decision is TurnAssemblyDecision.Hold)
        assertEquals("物理现象", (decision as TurnAssemblyDecision.Hold).pendingText)
    }
}
