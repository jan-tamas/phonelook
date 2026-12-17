package net.tamasoft.phonelook

import net.tamasoft.phonelook.core.Look
import net.tamasoft.phonelook.core.Server
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL

/**
 * A phone cannot be called, so it calls: one request to the paired server,
 * held open there until a session asks to see the screen, then made again.
 * It runs only while the phone is unlocked with its screen on ([CaptureService]
 * starts and stops it), which is the only time a look means anything.
 *
 * One Listener is one run: stopped, it is thrown away and a new one made, so
 * a stop followed at once by a start can never leave two loops behind.
 */
class Listener(private val server: Server,
               private val onQuestion: (String, String?) -> Unit,
               private val onState: (String) -> Unit) {
    @Volatile private var running = true
    @Volatile private var open: HttpURLConnection? = null
    private val thread = Thread({ loop() }, "phonelook-wait").apply { isDaemon = true }

    fun start() = thread.start()

    fun stop() {
        running = false
        val c = open
        // Closing a held request must not happen on the main thread.
        Thread { runCatching { c?.disconnect() } }.start()
        thread.interrupt()
    }

    private fun loop() {
        var pause = FIRST_PAUSE_MS
        while (running) {
            var wait = 0L
            try {
                val c = URL(server.waitUrl).openConnection() as HttpURLConnection
                open = c
                c.connectTimeout = 15_000
                c.readTimeout = 70_000            // the server holds a request for 50 s
                when (val code = c.responseCode) {
                    200 -> {
                        val q = JSONObject(c.inputStream.bufferedReader().use { it.readText() })
                        val id = q.getString("id")
                        val who = Look.asker(if (q.isNull("who")) null else q.optString("who"))
                        pause = FIRST_PAUSE_MS
                        if (running) { onState("Listening to ${server.host}."); onQuestion(id, who) }
                    }
                    204 -> { pause = FIRST_PAUSE_MS; if (running) onState("Listening to ${server.host}.") }
                    401, 403, 404 -> {
                        if (running) onState("${server.host} does not know this phone (answer $code). Pair again.")
                        wait = LONG_PAUSE_MS
                    }
                    else -> { if (running) onState("${server.host} answered $code."); wait = pause }
                }
                c.disconnect()
            } catch (e: Exception) {
                if (!running) return
                onState("${server.host} cannot be reached (${e.javaClass.simpleName}). Is Tailscale connected?")
                wait = pause
            } finally {
                open = null
            }
            if (wait > 0) {
                pause = minOf(pause * 2, LONG_PAUSE_MS)
                try { Thread.sleep(wait) } catch (e: InterruptedException) { return }
            }
        }
    }

    companion object {
        const val FIRST_PAUSE_MS = 2_000L
        const val LONG_PAUSE_MS = 60_000L

        /** What came of a question, to the server; the JPEG as the body when there is one. Null when it went. */
        fun send(server: Server, question: String, outcome: String, why: String?, screen: String?, black: Boolean,
                 picture: ByteArray?): String? = try {
            val c = URL(server.resultUrl(question)).openConnection() as HttpURLConnection
            c.requestMethod = "POST"
            c.doOutput = true
            c.connectTimeout = 15_000
            c.readTimeout = 30_000
            c.setRequestProperty("Content-Type", if (picture == null) "text/plain" else "image/jpeg")
            c.setRequestProperty("X-Outcome", outcome)
            // Header values are ASCII; the reasons this app gives are.
            why?.let { c.setRequestProperty("X-Why", it.filter { ch -> ch in ' '..'~' }.take(200)) }
            screen?.let { c.setRequestProperty("X-Screen", it) }
            if (black) c.setRequestProperty("X-Black", "1")
            val body = picture ?: ByteArray(0)
            c.setFixedLengthStreamingMode(body.size)
            c.outputStream.use { it.write(body) }
            val code = c.responseCode
            c.disconnect()
            when (code) {
                in 200..299 -> null
                410 -> "The server had stopped waiting for it"
                else -> "The server answered $code"
            }
        } catch (e: Exception) {
            "It could not be sent (${e.javaClass.simpleName})"
        }
    }
}
