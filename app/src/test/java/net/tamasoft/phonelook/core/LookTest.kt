package net.tamasoft.phonelook.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.time.Instant
import java.time.ZoneId
import java.util.Base64

class LookTest {
    @Test fun aTallScreenIsScaledByItsLongSideAndASmallOneIsLeftAlone() {
        assertEquals(720 to 1600, Look.fit(1080, 2400))
        assertEquals(1600 to 720, Look.fit(2400, 1080))
        assertEquals(800 to 1280, Look.fit(800, 1280))
        assertEquals(1600 to 1, Look.fit(100_000, 10))
    }

    @Test fun aLineSaysWhenForWhomAndWhat() {
        val at = Instant.parse("2026-11-29T17:05:09Z")
        val prague = ZoneId.of("Europe/Prague")
        assertEquals("29. 11. 18:05:09 test: picture taken, 720×1600 (200 kB) of a 1080×2400 screen",
            Look.line(at, false, Outcome.Taken(720, 1600, 204_800, 1080, 2400), zone = prague))
        assertEquals("29. 11. 18:05:09 for my.server: picture taken, 720×1600 (200 kB) of a 1080×2400 screen, " +
            "mostly black: the app on screen blocks screenshots. It could not be sent (no network)",
            Look.line(at, false, Outcome.Taken(720, 1600, 204_800, 1080, 2400, black = true), "my.server",
                "It could not be sent (no network)", prague))
        assertEquals("29. 11. 18:05:09 for my.server (locked): the phone was locked",
            Look.line(at, true, Outcome.Locked, "my.server", zone = prague))
        assertEquals("29. 11. 18:05:09 test: you said no", Look.line(at, false, Outcome.Denied, zone = prague))
    }

    @Test fun theQuestionNamesTheAgentOrElseTheServer() {
        assertEquals("Show your screen to Antigravity?", Look.question(Look.asker("Antigravity"), "my.server"))
        assertEquals("Show your screen to my.server?", Look.question(Look.asker(null), "my.server"))
        assertEquals(null, Look.asker(" \n "))
        assertEquals("Codex", Look.asker(" Co\ndex "))
        assertEquals(40, Look.asker("x".repeat(99))!!.length)
        assertEquals("Codex (my.server)", Look.forWhom("Codex", "my.server"))
        assertEquals("my.server", Look.forWhom(null, "my.server"))
    }

    @Test fun everyOutcomeHasTheNameTheServerKnows() {
        assertEquals(listOf("taken", "refused", "denied", "unanswered", "locked"),
            listOf(Outcome.Taken(1, 1, 1, 1, 1), Outcome.Refused("x"), Outcome.Denied, Outcome.Unanswered, Outcome.Locked)
                .map { it.wire() })
    }

    @Test fun aBlockedAppsPictureIsRecognisedByItsBlackness() {
        val black = 0xFF000000.toInt(); val nearBlack = 0xFF0A0A0A.toInt(); val white = 0xFFFFFFFF.toInt()
        assertTrue(Look.mostlyBlack(IntArray(100) { if (it < 95) black else white }))      // a label at the bottom
        assertTrue(Look.mostlyBlack(IntArray(100) { nearBlack }))
        assertFalse(Look.mostlyBlack(IntArray(100) { if (it < 60) black else white }))     // a dark-themed app
        assertFalse(Look.mostlyBlack(IntArray(100) { 0xFF202020.toInt() }))                // dark grey is not black
        assertFalse(Look.mostlyBlack(IntArray(0)))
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

class ServerTest {
    private val json = """{"v":1,"url":"https://my.server.ts.net:8443/","token":"abcDEF123_-abcDEF123"}"""
    private val code = Base64.getUrlEncoder().withoutPadding().encodeToString(json.toByteArray())

    @Test fun aLinkACodeAndTheJsonAllPair() {
        for (input in listOf("phonelook://pair?c=$code", code, json, "  phonelook://pair?c=$code&x=1 ")) {
            val s = Server.parse(input)
            assertEquals("https://my.server.ts.net:8443", s.url)
            assertEquals("my.server.ts.net", s.host)
            assertEquals("https://my.server.ts.net:8443/phonelook/abcDEF123_-abcDEF123/wait", s.waitUrl)
            assertEquals("https://my.server.ts.net:8443/phonelook/abcDEF123_-abcDEF123/result/q1", s.resultUrl("q1"))
            assertEquals(s, Server.parse(s.toJson()))
        }
    }

    @Test fun whatIsNotAPairingCodeIsRefused() {
        for (bad in listOf(
            """{"v":2,"url":"https://a.b","token":"abcDEF123_-abcDEF123"}""",
            """{"v":1,"url":"http://a.b","token":"abcDEF123_-abcDEF123"}""",
            """{"v":1,"url":"https://a.b","token":"short"}""",
            """{"v":1,"url":"https://a.b","token":"abcDEF123/../abcDEF123"}""",
            """{"v":1,"url":"https://a.b"}""",
            "lifelog://pair?c=$code".replace(code, "bm90IGpzb24"))) {
            try { Server.parse(bad); throw AssertionError("accepted: $bad") } catch (e: AssertionError) { throw e } catch (e: Exception) { }
        }
    }
}
