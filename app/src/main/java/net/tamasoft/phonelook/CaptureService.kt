package net.tamasoft.phonelook

import android.accessibilityservice.AccessibilityService
import android.app.KeyguardManager
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.graphics.Bitmap
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.PowerManager
import android.view.Display
import android.view.accessibility.AccessibilityEvent
import net.tamasoft.phonelook.core.Look
import net.tamasoft.phonelook.core.Outcome
import net.tamasoft.phonelook.core.ResultLog
import net.tamasoft.phonelook.core.Server
import java.io.ByteArrayOutputStream
import java.io.File
import java.time.Instant
import java.util.concurrent.Executors

/**
 * The whole of what this app does. A request to look puts ONE question on the
 * screen, a notification with Allow and Not now. Only a tap on Allow leads to
 * a capture, about a second later, once the notification has slid away; no
 * other path in this file reaches [takeScreenshot].
 *
 * A request comes from the paired server (a session there asked to see the
 * screen; [Listener] collects it) or from the app's own test button. The
 * server's picture is sent to that server and to nowhere else; a test's stays
 * on the phone. Either way the last picture is kept as one file in the app's
 * private storage, replaced by the next, so the owner can see what was taken.
 *
 * An accessibility service is the one way Android lets an app take a single
 * screenshot without its own "start recording?" dialog. This one is set up to
 * be nothing else: it is sent no events from other apps, may not read what is
 * on screen and performs no actions (res/xml/capture_service.xml).
 */
class CaptureService : AccessibilityService() {
    private val main = Handler(Looper.getMainLooper())
    private val work = Executors.newSingleThreadExecutor()

    /** The question on screen now, if any: only an answer carrying its number counts. */
    private class Question(val number: Int, val remote: String?, val server: Server?, val who: String?)
    private var asked: Question? = null
    private var counter = 0
    private var listener: Listener? = null

    /** The screen went on or off, or the phone was unlocked: listen, or stop listening. */
    private val screen = object : BroadcastReceiver() {
        override fun onReceive(c: Context, intent: Intent) = listen()
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {}   // nothing is read
    override fun onInterrupt() {}

    override fun onServiceConnected() {
        instance = this
        registerReceiver(screen, IntentFilter().apply {
            addAction(Intent.ACTION_SCREEN_ON); addAction(Intent.ACTION_SCREEN_OFF); addAction(Intent.ACTION_USER_PRESENT)
        })
        listen()
        changed()
    }

    override fun onUnbind(intent: Intent?): Boolean {
        instance = null
        runCatching { unregisterReceiver(screen) }
        listener?.stop(); listener = null
        state = "The service is off."
        changed()
        return super.onUnbind(intent)
    }

    private fun locked() = getSystemService(KeyguardManager::class.java).isKeyguardLocked

    /** Listen to the paired server while the phone is unlocked with its screen on; otherwise not at all. */
    fun listen() {
        val server = paired(this)
        val awake = getSystemService(PowerManager::class.java).isInteractive && !locked()
        val want = server != null && awake
        if (want && listener == null) {
            state = "Connecting to ${server!!.host}…"
            listener = Listener(server, { id, who -> main.post { ask(id, server, who) } }, { s -> state = s; changed() }).also { it.start() }
        } else if (!want) {
            listener?.stop(); listener = null
            state = if (server == null) "Not paired with a server." else "Not listening while the phone is locked."
        }
        changed()
    }

    /** Paired again, or unpaired: drop the old connection and start over. */
    fun repair() {
        listener?.stop(); listener = null
        listen()
    }

    /** The test button: put the question on screen after [delayMs], time to go to another screen. */
    fun askIn(delayMs: Long) {
        main.postDelayed({ ask(null, null) }, delayMs)
    }

    private fun ask(remote: String?, server: Server?, who: String? = null) {
        val nm = getSystemService(NotificationManager::class.java)
        val q = Question(++counter, remote, server, who)
        when {
            asked != null -> { finish(q, Outcome.Refused("another question is already on the phone's screen")); return }
            locked() -> { finish(q, Outcome.Locked); return }
            !nm.areNotificationsEnabled() -> { finish(q, Outcome.Refused("Phone Look may not show notifications, so it cannot ask")); return }
        }
        asked = q
        nm.createNotificationChannel(NotificationChannel(CHANNEL, "May I look?", NotificationManager.IMPORTANCE_HIGH).apply {
            description = "Asks before every screenshot. Nothing is captured without a tap on Allow."
            setShowBadge(false)
        })
        fun answer(action: String, code: Int) = PendingIntent.getBroadcast(this, code,
            Intent(this, AnswerReceiver::class.java).setAction(action).putExtra(AnswerReceiver.ID, q.number),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
        val allow = Notification.Action.Builder(null, "Allow", answer(AnswerReceiver.ALLOW, 1)).apply {
            // From the lock screen, Allow asks for the unlock first.
            if (Build.VERSION.SDK_INT >= 31) setAuthenticationRequired(true)
        }.build()
        val no = Notification.Action.Builder(null, "Not now", answer(AnswerReceiver.DENY, 2)).build()
        nm.notify(NOTICE, Notification.Builder(this, CHANNEL)
            .setSmallIcon(R.drawable.ic_notice)
            .setContentTitle(if (server == null) "Take one screenshot? (test)" else Look.question(who, server.host))
            .setContentText(if (server == null) "Of whatever is on screen a second after you tap Allow. It stays on the phone."
                            else "Asked from ${server.host}. One screenshot, of whatever is on screen a second after you tap Allow.")
            .setCategory(Notification.CATEGORY_STATUS)
            .setDeleteIntent(answer(AnswerReceiver.DENY, 3))
            .addAction(allow).addAction(no)
            .setAutoCancel(false)
            .build())
        main.postDelayed({ if (asked === q) { close(); finish(q, Outcome.Unanswered) } }, Look.ANSWER_MS)
    }

    private fun close() {
        asked = null
        getSystemService(NotificationManager::class.java).cancel(NOTICE)
    }

    /** The owner answered question [number]. An answer to an older question is ignored. */
    fun answered(number: Int, allow: Boolean) {
        val q = asked ?: return
        if (number != q.number) return
        close()
        if (!allow) { finish(q, Outcome.Denied); return }
        main.postDelayed({ capture(q) }, Look.SETTLE_MS)
    }

    private fun capture(q: Question) {
        val wasLocked = locked()
        val at = Instant.now()
        takeScreenshot(Display.DEFAULT_DISPLAY, work, object : TakeScreenshotCallback {
            override fun onSuccess(shot: ScreenshotResult) {
                var jpeg: ByteArray? = null
                val outcome = try {
                    val buffer = shot.hardwareBuffer
                    val hard = Bitmap.wrapHardwareBuffer(buffer, shot.colorSpace)
                    val soft = hard?.copy(Bitmap.Config.ARGB_8888, false)
                    buffer.close()
                    if (soft == null) Outcome.Refused("the picture could not be read") else {
                        val (w, h) = Look.fit(soft.width, soft.height)
                        val small = if (w == soft.width) soft else Bitmap.createScaledBitmap(soft, w, h, true)
                        // A coarse copy is enough to tell a blacked-out window.
                        val (tw, th) = Look.fit(w, h, 64)
                        val tiny = Bitmap.createScaledBitmap(small, tw, th, true)
                        val pixels = IntArray(tw * th).also { tiny.getPixels(it, 0, tw, 0, 0, tw, th) }
                        val out = ByteArrayOutputStream()
                        small.compress(Bitmap.CompressFormat.JPEG, 85, out)
                        jpeg = out.toByteArray()
                        picture(this@CaptureService).writeBytes(jpeg!!)
                        Outcome.Taken(w, h, out.size(), soft.width, soft.height, Look.mostlyBlack(pixels))
                    }
                } catch (e: Exception) {
                    jpeg = null
                    Outcome.Refused("the picture could not be saved (${e.javaClass.simpleName})")
                }
                finish(q, outcome, at, wasLocked, jpeg)
            }

            override fun onFailure(code: Int) {
                finish(q, Outcome.Refused(why(code)), at, wasLocked)
            }
        })
    }

    /** Tell the server what came of its question, if it was the server's, and write the line the app shows. */
    private fun finish(q: Question, outcome: Outcome, at: Instant = Instant.now(), wasLocked: Boolean = locked(),
                       jpeg: ByteArray? = null) {
        work.execute {
            val note = if (q.remote == null || q.server == null) null else {
                val taken = outcome as? Outcome.Taken
                Listener.send(q.server, q.remote, outcome.wire(), (outcome as? Outcome.Refused)?.why,
                    taken?.let { "${it.screenWidth}x${it.screenHeight}" }, taken?.black == true, jpeg)
            }
            results(this).add(Look.line(at, wasLocked, outcome, q.server?.let { Look.forWhom(q.who, it.host) }, note))
            changed()
        }
    }

    companion object {
        const val CHANNEL = "ask"
        const val NOTICE = 1

        /** Set while Android has the service switched on and connected. */
        @Volatile var instance: CaptureService? = null
        /** The open screen, if any, redraws when a result, the switch or the connection changes. */
        @Volatile var onChange: (() -> Unit)? = null
        /** One sentence on the connection to the server, for the app's screen. */
        @Volatile var state: String = "The service is off."

        private fun changed() { Handler(Looper.getMainLooper()).post { onChange?.invoke() } }

        fun results(c: Context) = ResultLog(File(c.filesDir, "results.txt"))
        fun picture(c: Context) = File(c.filesDir, "last.jpg")

        private fun prefs(c: Context) = c.getSharedPreferences("phonelook", Context.MODE_PRIVATE)
        fun paired(c: Context): Server? =
            prefs(c).getString("server", null)?.let { runCatching { Server.parse(it) }.getOrNull() }
        fun pair(c: Context, server: Server?) {
            prefs(c).edit().apply { if (server == null) remove("server") else putString("server", server.toJson()) }.apply()
            instance?.repair()
        }

        fun why(code: Int): String = when (code) {
            ERROR_TAKE_SCREENSHOT_SECURE_WINDOW -> "the app on screen does not allow screenshots"
            ERROR_TAKE_SCREENSHOT_INTERVAL_TIME_SHORT -> "too soon after the last screenshot"
            ERROR_TAKE_SCREENSHOT_NO_ACCESSIBILITY_ACCESS -> "the service has lost its accessibility access"
            ERROR_TAKE_SCREENSHOT_INVALID_DISPLAY -> "there is no such display"
            ERROR_TAKE_SCREENSHOT_INVALID_WINDOW -> "there is no such window"
            ERROR_TAKE_SCREENSHOT_INTERNAL_ERROR -> "an internal error"
            else -> "error $code"
        }
    }
}

/** A tap on the question's Allow or Not now, or the question swiped away. */
class AnswerReceiver : BroadcastReceiver() {
    override fun onReceive(c: Context, intent: Intent) {
        val number = intent.getIntExtra(ID, 0)
        CaptureService.instance?.answered(number, allow = intent.action == ALLOW)
    }

    companion object {
        const val ALLOW = "net.tamasoft.phonelook.ALLOW"
        const val DENY = "net.tamasoft.phonelook.DENY"
        const val ID = "id"
    }
}
