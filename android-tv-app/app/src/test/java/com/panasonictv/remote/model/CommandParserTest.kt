package com.panasonictv.remote.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class CommandParserTest {

    @Test
    fun parsesMinimalBackwardCompatiblePayload() {
        val parser = CommandParser()
        val outcome = parser.parse("""{"action": "volume_up", "step": 3}""")
        assertTrue(outcome is ParseOutcome.Valid)
        val cmd = (outcome as ParseOutcome.Valid).command
        assertEquals("volume_up", cmd.action)
        assertEquals(3, cmd.step)
    }

    @Test
    fun clampsVolumeStepAndPercent() {
        val parser = CommandParser()
        val highStep = parser.parse("""{"action":"volume_up","step":99}""") as ParseOutcome.Valid
        assertEquals(15, highStep.command.step)

        val lowPercent = parser.parse("""{"action":"volume_set","percent":-10}""") as ParseOutcome.Valid
        assertEquals(0, lowPercent.command.percent)

        val highPercent = parser.parse("""{"action":"volume_set","percent":250}""") as ParseOutcome.Valid
        assertEquals(100, highPercent.command.percent)
    }

    @Test
    fun ignoresExpiredCommandsBeyond30Seconds() {
        val parser = CommandParser(maxAgeSeconds = 30L)
        val outcome = parser.parse(
            rawJson = """{"action":"power_off","cmd_id":"abc1","ts":1000}""",
            nowEpochSeconds = 1045L
        )
        assertTrue(outcome is ParseOutcome.Ignored)
    }

    @Test
    fun deduplicatesRepeatedCmdIds() {
        val parser = CommandParser()
        val first = parser.parse(
            rawJson = """{"action":"mute","cmd_id":"dup-1","ts":2000}""",
            nowEpochSeconds = 2002L
        )
        val second = parser.parse(
            rawJson = """{"action":"mute","cmd_id":"dup-1","ts":2000}""",
            nowEpochSeconds = 2003L
        )
        assertTrue(first is ParseOutcome.Valid)
        assertTrue(second is ParseOutcome.Ignored)
    }

    @Test
    fun rejectsMalformedJsonAndMissingAction() {
        val parser = CommandParser()
        assertTrue(parser.parse("{invalid") is ParseOutcome.Invalid)
        assertTrue(parser.parse("""{"step":3}""") is ParseOutcome.Invalid)
        assertTrue(parser.parse("   ") is ParseOutcome.Invalid)
    }
}
