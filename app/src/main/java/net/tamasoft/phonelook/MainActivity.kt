package net.tamasoft.phonelook

import android.Manifest
import android.app.Activity
import android.app.NotificationManager
import android.content.Intent
import android.graphics.BitmapFactory
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import android.view.View
import android.view.ViewGroup.LayoutParams.MATCH_PARENT
import android.view.ViewGroup.LayoutParams.WRAP_CONTENT
import android.widget.Button
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView

/**
 * The trial screen: is everything switched on, a button that asks in ten
 * seconds, what came of each request, and the last picture. The picture never
 * leaves this screen: there is nowhere for it to go.
 */
class MainActivity : Activity() {
    private lateinit var status: TextView
    private lateinit var service: Button
    private lateinit var notices: Button
    private lateinit var ask: Button
    private lateinit var results: TextView
    private lateinit var picture: ImageView
    private lateinit var forget: Button

    override fun onCreate(saved: Bundle?) {
        super.onCreate(saved)
        val pad = (16 * resources.displayMetrics.density).toInt()
        fun text(size: Float) = TextView(this).apply { textSize = size; setPadding(0, pad / 2, 0, pad / 2) }
        fun button(label: String, tap: () -> Unit) = Button(this).apply { text = label; isAllCaps = false; setOnClickListener { tap() } }

        status = text(16f)
        service = button("Switch the service on (Accessibility settings)") {
            startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS))
        }
        notices = button("Allow notifications") {
            if (Build.VERSION.SDK_INT >= 33) requestPermissions(arrayOf(Manifest.permission.POST_NOTIFICATIONS), 1)
        }
        ask = button("Ask me in 10 seconds") {
            CaptureService.instance?.askIn(10_000)
            status.text = "Go to the screen you want looked at. The question comes in 10 seconds."
        }
        results = text(14f)
        picture = ImageView(this).apply { adjustViewBounds = true }
        forget = button("Delete the picture and the list") {
            CaptureService.picture(this).delete()
            CaptureService.results(this).clear()
            draw()
        }

        val column = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(pad, pad * 3, pad, pad * 3)
            addView(text(22f).apply { text = "Phone Look ${BuildConfig.VERSION_NAME}" })
            addView(text(14f).apply {
                text = "Takes one screenshot each time you tap Allow on its question, and never otherwise. " +
                    "This version keeps the picture on the phone: it has no network access."
            })
            for (v in listOf<View>(status, service, notices, ask, results, picture, forget)) addView(v, MATCH_PARENT, WRAP_CONTENT)
        }
        setContentView(ScrollView(this).apply { addView(column) })
    }

    override fun onResume() {
        super.onResume()
        CaptureService.onChange = { draw() }
        draw()
    }

    override fun onPause() {
        CaptureService.onChange = null
        super.onPause()
    }

    override fun onRequestPermissionsResult(code: Int, permissions: Array<out String>, grants: IntArray) = draw()

    private fun draw() {
        val on = CaptureService.instance != null
        val mayNotify = getSystemService(NotificationManager::class.java).areNotificationsEnabled()
        status.text = when {
            !on -> "The service is off. Switch on “Phone Look” in Accessibility settings. If the switch is greyed out: " +
                "open this app's App info, the three dots, “Allow restricted settings”, then try again."
            !mayNotify -> "The service is on. Notifications are not allowed yet, and the question is a notification."
            else -> "Ready: the service is on and notifications are allowed."
        }
        service.visibility = if (on) View.GONE else View.VISIBLE
        notices.visibility = if (mayNotify) View.GONE else View.VISIBLE
        ask.isEnabled = on && mayNotify

        val lines = CaptureService.results(this).read()
        results.text = if (lines.isEmpty()) "No requests yet." else "Requests, newest first:\n\n" + lines.joinToString("\n\n")
        val file = CaptureService.picture(this)
        val bitmap = if (file.exists()) BitmapFactory.decodeFile(file.path) else null
        picture.setImageBitmap(bitmap)
        picture.visibility = if (bitmap == null) View.GONE else View.VISIBLE
        forget.visibility = if (bitmap == null && lines.isEmpty()) View.GONE else View.VISIBLE
    }
}
