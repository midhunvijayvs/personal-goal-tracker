package com.soulcast.personalassistant

import android.content.Intent
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.os.Build
import android.os.Bundle
import android.util.TypedValue
import android.view.Gravity
import android.view.WindowManager
import android.widget.Button
import android.widget.LinearLayout
import android.widget.TextView
import androidx.activity.ComponentActivity
import androidx.activity.OnBackPressedCallback
import java.text.DateFormat
import java.util.Date

/** The full-screen alarm shown over the lock screen, with Snooze and Dismiss. */
class AlarmActivity : ComponentActivity() {
    private lateinit var clock: TextView
    private lateinit var title: TextView
    private lateinit var subtitle: TextView

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O_MR1) {
            setShowWhenLocked(true)
            setTurnScreenOn(true)
        } else {
            @Suppress("DEPRECATION")
            window.addFlags(WindowManager.LayoutParams.FLAG_SHOW_WHEN_LOCKED or WindowManager.LayoutParams.FLAG_TURN_SCREEN_ON)
        }
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)

        val teal = Color.parseColor("#2DD4BF")
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER
            setBackgroundColor(Color.parseColor("#11161D"))
            setPadding(dp(28), dp(48), dp(28), dp(48))
        }
        clock = text(64f, Color.WHITE, Typeface.DEFAULT_BOLD)
        val label = text(15f, teal, Typeface.DEFAULT).apply { text = "⏰  Event alarm" }
        title = text(30f, Color.WHITE, Typeface.DEFAULT_BOLD)
        subtitle = text(17f, Color.parseColor("#8A97A6"), Typeface.DEFAULT)
        root.addView(clock)
        root.addView(space(dp(24)))
        root.addView(label)
        root.addView(space(dp(10)))
        root.addView(title)
        root.addView(space(dp(8)))
        root.addView(subtitle)
        root.addView(space(dp(56)))

        val row = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER }
        val snooze = button("Snooze", Color.TRANSPARENT, Color.WHITE, Color.parseColor("#5A6672")) { send(AlarmService.ACTION_SNOOZE) }
        val dismiss = button("Dismiss", teal, Color.parseColor("#0B1117"), teal) { send(AlarmService.ACTION_DISMISS) }
        row.addView(snooze, LinearLayout.LayoutParams(0, dp(64), 1f).apply { marginEnd = dp(10) })
        row.addView(dismiss, LinearLayout.LayoutParams(0, dp(64), 1f).apply { marginStart = dp(10) })
        root.addView(row, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT))
        setContentView(root)

        // Back doesn't silence the alarm: the user has to choose Snooze or Dismiss.
        onBackPressedDispatcher.addCallback(this, object : OnBackPressedCallback(true) { override fun handleOnBackPressed() {} })
    }

    override fun onResume() {
        super.onResume()
        AlarmService.listener = { runOnUiThread { bind() } }
        bind()
    }

    override fun onPause() {
        super.onPause()
        AlarmService.listener = null
    }

    private fun bind() {
        val b = AlarmService.current
        if (b == null) { finish(); return }
        clock.text = DateFormat.getTimeInstance(DateFormat.SHORT).format(Date())
        title.text = b.getString(AlarmScheduler.EXTRA_TITLE) ?: "Event"
        subtitle.text = AlarmService.whenText(this, b)
    }

    private fun send(action: String) {
        startService(Intent(this, AlarmService::class.java).setAction(action))
        finish()
    }

    private fun dp(v: Int) = TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, v.toFloat(), resources.displayMetrics).toInt()
    private fun space(h: Int) = android.view.View(this).apply { minimumHeight = h }
    private fun text(sizeSp: Float, color: Int, face: Typeface) = TextView(this).apply {
        setTextSize(TypedValue.COMPLEX_UNIT_SP, sizeSp); setTextColor(color); typeface = face; gravity = Gravity.CENTER
    }
    private fun button(label: String, bg: Int, fg: Int, stroke: Int, onClick: () -> Unit) = Button(this).apply {
        text = label; setTextColor(fg); isAllCaps = false
        setTextSize(TypedValue.COMPLEX_UNIT_SP, 18f)
        background = GradientDrawable().apply { cornerRadius = dp(32).toFloat(); setColor(bg); setStroke(dp(2), stroke) }
        setOnClickListener { onClick() }
    }
}
