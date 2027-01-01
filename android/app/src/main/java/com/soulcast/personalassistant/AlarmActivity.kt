package com.soulcast.personalassistant

import android.content.Intent
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.text.format.DateUtils
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.WindowManager
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import androidx.activity.ComponentActivity
import androidx.activity.OnBackPressedCallback
import java.text.DateFormat
import java.util.Date

/**
 * The full-screen alarm shown over the lock screen: the event's details in the middle and
 * two big Snooze / Dismiss buttons at the bottom of the screen.
 */
class AlarmActivity : ComponentActivity() {
    private val bg = Color.parseColor("#11161D")
    private val panel = Color.parseColor("#1F2A38")
    private val teal = Color.parseColor("#2DD4BF")
    private val dim = Color.parseColor("#8A97A6")
    private val faint = Color.parseColor("#5A6672")

    private lateinit var clock: TextView
    private lateinit var date: TextView
    private lateinit var countdown: TextView
    private lateinit var title: TextView
    private lateinit var time: TextView
    private lateinit var account: TextView
    private lateinit var accountBar: View
    private lateinit var calendar: TextView
    private lateinit var location: TextView
    private lateinit var snoozeBtn: TextView
    private val ticker = Handler(Looper.getMainLooper())
    private val tick = object : Runnable { override fun run() { bind(); ticker.postDelayed(this, 15_000L) } }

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
        window.decorView.setBackgroundColor(bg)

        // Root: details (scrollable, takes the free space) on top, buttons fixed at the bottom.
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(bg)
            fitsSystemWindows = true
        }
        root.setOnApplyWindowInsetsListener { v, insets ->
            @Suppress("DEPRECATION")
            v.setPadding(dp(22), insets.systemWindowInsetTop + dp(20), dp(22), insets.systemWindowInsetBottom + dp(22))
            insets
        }

        val details = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; gravity = Gravity.CENTER_HORIZONTAL }
        val header = text(14f, teal, Typeface.DEFAULT_BOLD).apply { text = "⏰  EVENT ALARM"; letterSpacing = 0.1f }
        clock = text(60f, Color.WHITE, Typeface.DEFAULT_BOLD)
        date = text(16f, dim, Typeface.DEFAULT)
        details.addView(header, wrap(bottom = 6))
        details.addView(clock, wrap())
        details.addView(date, wrap(bottom = 26))

        // Event card
        val card = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(20), dp(20), dp(20), dp(20))
            background = GradientDrawable().apply { cornerRadius = dp(18).toFloat(); setColor(panel) }
        }
        countdown = text(15f, teal, Typeface.DEFAULT_BOLD, Gravity.START)
        title = text(28f, Color.WHITE, Typeface.DEFAULT_BOLD, Gravity.START)
        time = text(17f, Color.WHITE, Typeface.DEFAULT, Gravity.START)
        card.addView(countdown, wrap(bottom = 8, fill = true))
        card.addView(title, wrap(bottom = 10, fill = true))
        card.addView(time, wrap(bottom = 14, fill = true))

        val accountRow = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
        accountBar = View(this)
        accountRow.addView(accountBar, LinearLayout.LayoutParams(dp(10), dp(10)).apply { marginEnd = dp(10) })
        account = text(15f, dim, Typeface.DEFAULT, Gravity.START)
        accountRow.addView(account, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        card.addView(accountRow, wrap(bottom = 6, fill = true))
        calendar = text(15f, dim, Typeface.DEFAULT, Gravity.START)
        location = text(15f, dim, Typeface.DEFAULT, Gravity.START)
        card.addView(calendar, wrap(bottom = 6, fill = true))
        card.addView(location, wrap(fill = true))
        details.addView(card, wrap(fill = true))

        val scroll = ScrollView(this).apply { isFillViewport = true; addView(details) }
        root.addView(scroll, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f))

        // Buttons
        snoozeBtn = bigButton("Snooze", Color.TRANSPARENT, Color.WHITE, faint) { send(AlarmService.ACTION_SNOOZE) }
        val dismiss = bigButton("Dismiss", teal, Color.parseColor("#0B1117"), teal) { send(AlarmService.ACTION_DISMISS) }
        val row = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        row.addView(snoozeBtn, LinearLayout.LayoutParams(0, dp(76), 1f).apply { marginEnd = dp(8) })
        row.addView(dismiss, LinearLayout.LayoutParams(0, dp(76), 1f).apply { marginStart = dp(8) })
        root.addView(row, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { topMargin = dp(16) })
        setContentView(root)

        // Back doesn't silence the alarm: the user has to choose Snooze or Dismiss.
        onBackPressedDispatcher.addCallback(this, object : OnBackPressedCallback(true) { override fun handleOnBackPressed() {} })
    }

    override fun onResume() {
        super.onResume()
        AlarmService.listener = { runOnUiThread { bind() } }
        ticker.post(tick)
    }

    override fun onPause() {
        super.onPause()
        AlarmService.listener = null
        ticker.removeCallbacks(tick)
    }

    private fun bind() {
        val b = AlarmService.current
        if (b == null) { finish(); return }
        val now = System.currentTimeMillis()
        clock.text = DateFormat.getTimeInstance(DateFormat.SHORT).format(Date(now))
        date.text = DateUtils.formatDateTime(this, now, DateUtils.FORMAT_SHOW_WEEKDAY or DateUtils.FORMAT_SHOW_DATE)

        val start = b.getLong(AlarmScheduler.EXTRA_START)
        val end = b.getLong(AlarmScheduler.EXTRA_END, start)
        val allDay = b.getBoolean(AlarmScheduler.EXTRA_ALL_DAY)
        title.text = b.getString(AlarmScheduler.EXTRA_TITLE)?.ifBlank { null } ?: "(No title)"
        countdown.text = AlarmService.whenText(this, b).uppercase()
        time.text = if (allDay) {
            DateUtils.formatDateTime(this, start, DateUtils.FORMAT_SHOW_WEEKDAY or DateUtils.FORMAT_SHOW_DATE) + " · All day"
        } else {
            val day = if (DateUtils.isToday(start)) "Today" else
                DateUtils.formatDateTime(this, start, DateUtils.FORMAT_SHOW_WEEKDAY or DateUtils.FORMAT_SHOW_DATE)
            val t = DateFormat.getTimeInstance(DateFormat.SHORT)
            "$day · ${t.format(Date(start))}" + (if (end > start) " – ${t.format(Date(end))}" else "")
        }

        val email = b.getString(AlarmScheduler.EXTRA_EMAIL).orEmpty()
        account.text = if (email.isNotBlank()) email else "Personal Assistant"
        accountBar.background = GradientDrawable().apply {
            shape = GradientDrawable.OVAL
            setColor(accountColor(email))
        }
        val cal = b.getString(AlarmScheduler.EXTRA_CALENDAR).orEmpty()
        calendar.text = "📅  $cal"
        calendar.visibility = if (cal.isNotBlank()) View.VISIBLE else View.GONE
        val loc = b.getString(AlarmScheduler.EXTRA_LOCATION).orEmpty()
        location.text = "📍  $loc"
        location.visibility = if (loc.isNotBlank()) View.VISIBLE else View.GONE

        val snoozeMin = Prefs.obj(this, Prefs.KEY_CONFIG).optInt("snoozeMinutes", 5).coerceAtLeast(1)
        snoozeBtn.text = "Snooze\n$snoozeMin min"
    }

    /** Same colour as the account has on the Calendar page (sent from the page in the config). */
    private fun accountColor(email: String): Int {
        val c = Prefs.obj(this, Prefs.KEY_CONFIG).optJSONObject("colors")?.optString(email).orEmpty()
        return try { if (c.isNotBlank()) Color.parseColor(c) else teal } catch (e: Exception) { teal }
    }

    private fun send(action: String) {
        startService(Intent(this, AlarmService::class.java).setAction(action))
        finish()
    }

    private fun dp(v: Int) = TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, v.toFloat(), resources.displayMetrics).toInt()

    private fun wrap(bottom: Int = 0, fill: Boolean = false) = LinearLayout.LayoutParams(
        if (fill) ViewGroup.LayoutParams.MATCH_PARENT else ViewGroup.LayoutParams.WRAP_CONTENT,
        ViewGroup.LayoutParams.WRAP_CONTENT
    ).apply { bottomMargin = dp(bottom) }

    private fun text(sizeSp: Float, color: Int, face: Typeface, grav: Int = Gravity.CENTER) = TextView(this).apply {
        setTextSize(TypedValue.COMPLEX_UNIT_SP, sizeSp); setTextColor(color); typeface = face; gravity = grav
    }

    /** A plain clickable TextView, so no theme can hide or restyle it. */
    private fun bigButton(label: String, fill: Int, fg: Int, stroke: Int, onClick: () -> Unit) = TextView(this).apply {
        text = label
        gravity = Gravity.CENTER
        setTextColor(fg)
        setTextSize(TypedValue.COMPLEX_UNIT_SP, 20f)
        typeface = Typeface.DEFAULT_BOLD
        isClickable = true
        isFocusable = true
        background = GradientDrawable().apply { cornerRadius = dp(38).toFloat(); setColor(fill); setStroke(dp(2), stroke) }
        setOnClickListener { onClick() }
    }
}
