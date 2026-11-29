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
import android.graphics.Bitmap
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.view.Display
import android.view.accessibility.AccessibilityEvent
import net.tamasoft.phonelook.core.Look
import net.tamasoft.phonelook.core.Outcome
import net.tamasoft.phonelook.core.ResultLog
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
 * An accessibility service is the one way Android lets an app take a single
 * screenshot without its own "start recording?" dialog. This one is set up to
 * be nothing else: it is sent no events from other apps, may not read what is
 * on screen and performs no actions (res/xml/capture_service.xml).
 *
 * The picture is kept as one file in the app's private storage, replaced by
 * the next, and shown in the app. This version has no network permission.
 */
class CaptureService : AccessibilityService() {
    private val main = Handler(Looper.getMainLooper())
    private val work = Executors.newSingleThreadExecutor()
    /** The question on screen now, if any: only an answer carrying this number counts. */
    private var asked = 0
    private var counter = 0

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {}   // nothing is read
    override fun onInterrupt() {}

    override fun onServiceConnected() {
        instance = this
        changed()
    }

    override fun onUnbind(intent: Intent?): Boolean {
        instance = null
        changed()
        return super.onUnbind(intent)
    }

    /** Put the question on screen after [delayMs]: time to go to the screen worth looking at. */
    fun askIn(delayMs: Long) {
        main.postDelayed({ ask() }, delayMs)
    }

    private fun ask() {
        val nm = getSystemService(NotificationManager::class.java)
        if (asked != 0) return                                  // one question at a time
        if (!nm.areNotificationsEnabled()) {
            record(Outcome.Refused("Phone Look may not show notifications, so it cannot ask"))
            return
        }
        val id = ++counter
        asked = id
        nm.createNotificationChannel(NotificationChannel(CHANNEL, "May I look?", NotificationManager.IMPORTANCE_HIGH).apply {
            description = "Asks before every screenshot. Nothing is captured without a tap on Allow."
            setShowBadge(false)
        })
        fun answer(action: String, code: Int) = PendingIntent.getBroadcast(this, code,
            Intent(this, AnswerReceiver::class.java).setAction(action).putExtra(AnswerReceiver.ID, id),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
        val allow = Notification.Action.Builder(null, "Allow", answer(AnswerReceiver.ALLOW, 1)).apply {
            // From the lock screen, Allow asks for the unlock first.
            if (Build.VERSION.SDK_INT >= 31) setAuthenticationRequired(true)
        }.build()
        val no = Notification.Action.Builder(null, "Not now", answer(AnswerReceiver.DENY, 2)).build()
        nm.notify(NOTICE, Notification.Builder(this, CHANNEL)
            .setSmallIcon(R.drawable.ic_notice)
            .setContentTitle("Take one screenshot?")
            .setContentText("Of whatever is on screen a second after you tap Allow.")
            .setCategory(Notification.CATEGORY_STATUS)
            .setDeleteIntent(answer(AnswerReceiver.DENY, 3))
            .addAction(allow).addAction(no)
            .setAutoCancel(false)
            .build())
        main.postDelayed({ if (asked == id) { close(); record(Outcome.Unanswered) } }, Look.ANSWER_MS)
    }

    private fun close() {
        asked = 0
        getSystemService(NotificationManager::class.java).cancel(NOTICE)
    }

    /** The owner answered question [id]. An answer to an older question is ignored. */
    fun answered(id: Int, allow: Boolean) {
        if (id == 0 || id != asked) return
        close()
        if (!allow) { record(Outcome.Denied); return }
        main.postDelayed({ capture() }, Look.SETTLE_MS)
    }

    private fun capture() {
        val locked = getSystemService(KeyguardManager::class.java).isKeyguardLocked
        val at = Instant.now()
        takeScreenshot(Display.DEFAULT_DISPLAY, work, object : TakeScreenshotCallback {
            override fun onSuccess(shot: ScreenshotResult) {
                val outcome = try {
                    val buffer = shot.hardwareBuffer
                    val hard = Bitmap.wrapHardwareBuffer(buffer, shot.colorSpace)
                    val soft = hard?.copy(Bitmap.Config.ARGB_8888, false)
                    buffer.close()
                    if (soft == null) Outcome.Refused("the picture could not be read") else {
                        val (w, h) = Look.fit(soft.width, soft.height)
                        val small = if (w == soft.width) soft else Bitmap.createScaledBitmap(soft, w, h, true)
                        val out = ByteArrayOutputStream()
                        small.compress(Bitmap.CompressFormat.JPEG, 85, out)
                        picture(this@CaptureService).writeBytes(out.toByteArray())
                        Outcome.Taken(w, h, out.size(), soft.width, soft.height)
                    }
                } catch (e: Exception) {
                    Outcome.Refused("the picture could not be saved (${e.javaClass.simpleName})")
                }
                record(outcome, at, locked)
            }

            override fun onFailure(code: Int) {
                record(Outcome.Refused(why(code)), at, locked)
            }
        })
    }

    private fun record(outcome: Outcome, at: Instant = Instant.now(),
                       locked: Boolean = getSystemService(KeyguardManager::class.java).isKeyguardLocked) {
        results(this).add(Look.line(at, locked, outcome))
        changed()
    }

    companion object {
        const val CHANNEL = "ask"
        const val NOTICE = 1

        /** Set while Android has the service switched on and connected. */
        @Volatile var instance: CaptureService? = null
        /** The open screen, if any, redraws when a result or the switch changes. */
        @Volatile var onChange: (() -> Unit)? = null

        private fun changed() { Handler(Looper.getMainLooper()).post { onChange?.invoke() } }

        fun results(c: Context) = ResultLog(File(c.filesDir, "results.txt"))
        fun picture(c: Context) = File(c.filesDir, "last.jpg")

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
        val id = intent.getIntExtra(ID, 0)
        CaptureService.instance?.answered(id, allow = intent.action == ALLOW)
    }

    companion object {
        const val ALLOW = "net.tamasoft.phonelook.ALLOW"
        const val DENY = "net.tamasoft.phonelook.DENY"
        const val ID = "id"
    }
}
