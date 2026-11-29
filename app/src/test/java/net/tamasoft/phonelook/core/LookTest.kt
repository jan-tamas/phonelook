package net.tamasoft.phonelook.core

import org.junit.Assert.assertEquals
import org.junit.Test
import java.io.File
import java.time.Instant
import java.time.ZoneId

class LookTest {
    @Test fun aTallScreenIsScaledByItsLongSideAndASmallOneIsLeftAlone() {
        assertEquals(720 to 1600, Look.fit(1080, 2400))
        assertEquals(1600 to 720, Look.fit(2400, 1080))
        assertEquals(800 to 1280, Look.fit(800, 1280))
        assertEquals(1600 to 1, Look.fit(100_000, 10))
    }

    @Test fun aLineSaysWhenAndWhatAndWhetherThePhoneWasLocked() {
        val at = Instant.parse("2026-11-29T17:05:09Z")
        val prague = ZoneId.of("Europe/Prague")
        assertEquals("29. 11. 18:05:09: picture taken, 720×1600 (200 kB) of a 1080×2400 screen",
            Look.line(at, false, Outcome.Taken(720, 1600, 204_800, 1080, 2400), prague))
        assertEquals("29. 11. 18:05:09 (locked): Android refused: the app on screen does not allow screenshots",
            Look.line(at, true, Outcome.Refused("the app on screen does not allow screenshots"), prague))
        assertEquals("29. 11. 18:05:09: you said no", Look.line(at, false, Outcome.Denied, prague))
    }

    @Test fun theLogKeepsTheNewestFirstAndOnlySoMany() {
        val f = File.createTempFile("results", ".txt").also { it.delete() }
        val log = ResultLog(f, keep = 3)
        assertEquals(emptyList<String>(), log.read())
        for (i in 1..5) log.add("run $i")
        assertEquals(listOf("run 5", "run 4", "run 3"), log.read())
        log.clear()
        assertEquals(emptyList<String>(), log.read())
    }
}
