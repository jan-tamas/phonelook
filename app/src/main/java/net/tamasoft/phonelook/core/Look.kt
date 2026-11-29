package net.tamasoft.phonelook.core

import java.io.File
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter

/** What came of one request to look at the screen. */
sealed class Outcome {
    /** A picture was taken: its size as sent, and the screen's own size. */
    data class Taken(val width: Int, val height: Int, val bytes: Int, val screenWidth: Int, val screenHeight: Int) : Outcome()
    /** Android refused the capture, and why, in plain words. */
    data class Refused(val why: String) : Outcome()
    object Denied : Outcome()          // "Not now" was tapped, or the notification swiped away
    object Unanswered : Outcome()      // nobody tapped within the time allowed
    object ServiceOff : Outcome()      // the accessibility service is not switched on

    fun words(): String = when (this) {
        is Taken -> "picture taken, ${width}×${height} (${bytes / 1024} kB) of a ${screenWidth}×${screenHeight} screen"
        is Refused -> "Android refused: $why"
        Denied -> "you said no"
        Unanswered -> "not answered"
        ServiceOff -> "the service is switched off"
    }
}

object Look {
    /** The longest side a picture is sent at; the Mac's screen tool uses the same. */
    const val MAX_SIDE = 1600
    /** After the Allow tap, long enough for the notification to slide away. */
    const val SETTLE_MS = 1000L
    /** How long the question waits for an answer. */
    const val ANSWER_MS = 60_000L

    /** A [w]×[h] screen scaled so its longer side is at most [max]; never enlarged. */
    fun fit(w: Int, h: Int, max: Int = MAX_SIDE): Pair<Int, Int> {
        require(w > 0 && h > 0)
        val long = maxOf(w, h)
        if (long <= max) return w to h
        return maxOf(1, Math.round(w.toDouble() * max / long).toInt()) to maxOf(1, Math.round(h.toDouble() * max / long).toInt())
    }

    private val clock = DateTimeFormatter.ofPattern("d. M. HH:mm:ss")

    /** One line of the list the app shows: when, whether the phone was locked, and what came of it. */
    fun line(at: Instant, locked: Boolean, outcome: Outcome, zone: ZoneId = ZoneId.systemDefault()): String =
        "${clock.format(at.atZone(zone))}${if (locked) " (locked)" else ""}: ${outcome.words()}"
}

/** The last [keep] results, newest first, as lines in one small file. Never a picture. */
class ResultLog(private val file: File, private val keep: Int = 30) {
    @Synchronized fun add(line: String) {
        val lines = listOf(line.replace('\n', ' ')) + read()
        file.writeText(lines.take(keep).joinToString("\n"))
    }

    @Synchronized fun read(): List<String> =
        if (file.exists()) file.readLines().filter { it.isNotBlank() } else emptyList()

    @Synchronized fun clear() { file.delete() }
}
