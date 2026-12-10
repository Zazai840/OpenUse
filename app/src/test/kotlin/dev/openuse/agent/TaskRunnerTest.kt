package dev.openuse.agent

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Test
import java.io.BufferedReader
import java.io.StringReader

/** Intent: a task stated on the phone shows Claude's steps and answer, and never looks finished when the relay dropped. */
class TaskRunnerTest {
    private fun read(s: String): List<String> = mutableListOf<String>().also { TaskRunner.read(BufferedReader(StringReader(s)), it::add) }
    private fun answered(s: String) = TaskRunner.read(BufferedReader(StringReader(s))) { }

    @Test fun stepsThenAnswer() {
        val out = read("{\"type\":\"step\",\"text\":\"observe_screen\"}\n{\"type\":\"done\",\"text\":\"Alarm set for 7:30.\"}\n")
        assertEquals(listOf("· observe_screen", "Alarm set for 7:30."), out)
    }

    @Test fun relayErrorIsShownAsAnError() {
        assertEquals(listOf("error: error_max_turns"), read("{\"type\":\"error\",\"text\":\"error_max_turns\"}\n"))
    }

    @Test fun onlyAnAnswerCountsAsOk() {
        assertEquals(true, answered("{\"type\":\"done\",\"text\":\"ok\"}\n"))
        assertEquals(false, answered("{\"type\":\"error\",\"text\":\"error_max_turns\"}\n"))
    }

    @Test fun streamEndingWithoutAnAnswerFails() {
        assertThrows(IllegalStateException::class.java) { read("{\"type\":\"step\",\"text\":\"tap\"}\n") }
    }

    @Test fun garbageLinesAreSkipped() {
        assertNull(parseTaskEvent("not json"))
        assertEquals(TaskEvent("done", "ok"), parseTaskEvent("{\"type\":\"done\",\"text\":\"ok\"}"))
    }
}
