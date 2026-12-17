package net.tamasoft.phonelook.core

import java.io.File
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter

/** What came of one request to look at the screen. */
sealed class Outcome {
    /** A picture was taken: its size as sent, the screen's own size, and whether it is mostly black. */
    data class Taken(val width: Int, val height: Int, val bytes: Int, val screenWidth: Int, val screenHeight: Int,
                     val black: Boolean = false) : Outcome()
    /** The capture did not happen, and why, in plain words. */
    data class Refused(val why: String) : Outcome()
    object Denied : Outcome()          // "Not now" was tapped, or the notification swiped away
    object Unanswered : Outcome()      // nobody tapped within the time allowed
    object Locked : Outcome()          // the phone was locked when the question arrived

    fun words(): String = when (this) {
        is Taken -> "picture taken, ${width}×${height} (${bytes / 1024} kB) of a ${screenWidth}×${screenHeight} screen" +
            if (black) ", mostly black: the app on screen blocks screenshots" else ""
        is Refused -> "no picture: $why"
        Denied -> "you said no"
        Unanswered -> "not answered"
        Locked -> "the phone was locked"
    }

    /** The name the server knows this outcome by (docs/CONTRACT.md). */
    fun wire(): String = when (this) {
        is Taken -> "taken"
        is Refused -> "refused"
        Denied -> "denied"
        Unanswered -> "unanswered"
        Locked -> "locked"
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

    /**
     * Is a picture mostly black? Android blacks out the window of an app that
     * blocks screenshots and reports success, so the picture itself is the
     * only sign. [pixels] are ARGB; black is every colour channel under 16.
     */
    fun mostlyBlack(pixels: IntArray, share: Double = 0.9): Boolean {
        if (pixels.isEmpty()) return false
        val dark = pixels.count { p -> (p shr 16 and 0xFF) < 16 && (p shr 8 and 0xFF) < 16 && (p and 0xFF) < 16 }
        return dark >= pixels.size * share
    }

    /** Who a question is from: the agent's name as the server gave it, cleaned; null if it gave none. */
    fun asker(who: String?): String? =
        who?.filter { !it.isISOControl() }?.trim()?.take(40)?.trim()?.ifEmpty { null }

    /** The question's title: the agent by name, or the server when it did not say who. */
    fun question(who: String?, host: String): String = "Show your screen to ${who ?: host}?"

    /** For whom, in the list the app shows. */
    fun forWhom(who: String?, host: String): String = if (who == null) host else "$who ($host)"

    private val clock = DateTimeFormatter.ofPattern("d. M. HH:mm:ss")

    /**
     * One line of the list the app shows: when, for whom ([asker]: the
     * agent and the server, or null for the app's own test button), whether the
     * phone was locked, what came of it, and [note] if sending it failed.
     */
    fun line(at: Instant, locked: Boolean, outcome: Outcome, asker: String? = null, note: String? = null,
             zone: ZoneId = ZoneId.systemDefault()): String =
        "${clock.format(at.atZone(zone))} ${if (asker == null) "test" else "for $asker"}" +
            "${if (locked) " (locked)" else ""}: ${outcome.words()}${if (note == null) "" else ". $note"}"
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
