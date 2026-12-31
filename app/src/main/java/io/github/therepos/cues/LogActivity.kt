package io.github.therepos.cues

import android.app.Activity
import android.content.ClipData
import android.content.ClipboardManager
import android.graphics.drawable.GradientDrawable
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.text.format.DateFormat
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.Button
import android.widget.LinearLayout
import android.widget.TextView
import java.util.Date
import java.util.Locale
import java.util.TimeZone

/** The log: when Cues opened, closed or did not open, and why. Newest first, with a Copy button. */
class LogActivity : Activity() {

    private val handler = Handler(Looper.getMainLooper())
    private lateinit var box: LinearLayout
    private lateinit var copy: Button

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_log)
        title = "Log"
        box = findViewById(R.id.log_entries)
        copy = findViewById(R.id.button_copy)
        copy.setOnClickListener { copyAll() }
    }

    override fun onResume() {
        super.onResume()
        render()
    }

    override fun onDestroy() {
        handler.removeCallbacksAndMessages(null)
        super.onDestroy()
    }

    private fun dp(v: Float): Int = (v * resources.displayMetrics.density + 0.5f).toInt()

    /** The time the way the phone is set to show it, 12 or 24 hours. */
    private fun timeOf(at: Long): String = DateFormat.getTimeFormat(this).format(Date(at))

    private fun render() {
        box.removeAllViews()
        val entries = CueLog.entries(this)
        if (entries.isEmpty()) {
            val none = TextView(this)
            none.text = "Nothing yet"
            none.setTextColor(getColor(R.color.text_2))
            none.setTextSize(TypedValue.COMPLEX_UNIT_SP, 15f)
            none.setPadding(0, dp(14f), 0, dp(14f))
            box.addView(none)
            return
        }
        val now = System.currentTimeMillis()
        for ((day, list) in LogBook.groups(entries, now, TimeZone.getDefault(), Locale.getDefault())) {
            val heading = TextView(this)
            heading.text = day
            heading.letterSpacing = 0.1f
            heading.setTextColor(getColor(R.color.text_3))
            heading.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f)
            heading.setPadding(0, dp(16f), 0, dp(2f))
            box.addView(heading)
            for (entry in list) box.addView(rowFor(entry))
        }
    }

    private fun rowFor(entry: LogEntry): View {
        val row = LinearLayout(this)
        row.orientation = LinearLayout.HORIZONTAL
        row.setPadding(0, dp(10f), 0, dp(10f))
        row.setBackgroundResource(R.drawable.log_row)

        val time = TextView(this)
        time.text = timeOf(entry.at)
        time.setTextColor(getColor(R.color.text_3))
        time.setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f)
        time.fontFeatureSettings = "tnum"
        time.minWidth = dp(58f)
        row.addView(time, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT))

        val dot = View(this)
        val shape = GradientDrawable()
        shape.shape = GradientDrawable.OVAL
        shape.setColor(
            getColor(
                when (entry.kind) {
                    LogBook.OPENED -> R.color.log_opened
                    LogBook.NOT_OPENED -> R.color.log_not_opened
                    LogBook.BUTTON -> R.color.accent
                    else -> R.color.log_closed
                }
            )
        )
        dot.background = shape
        val dotParams = LinearLayout.LayoutParams(dp(8f), dp(8f))
        dotParams.marginStart = dp(8f)
        dotParams.marginEnd = dp(12f)
        dotParams.topMargin = dp(6f)
        row.addView(dot, dotParams)

        val text = TextView(this)
        text.text = LogBook.sentence(entry)
        text.setTextColor(getColor(R.color.text))
        text.setTextSize(TypedValue.COMPLEX_UNIT_SP, 15f)
        text.gravity = Gravity.START
        row.addView(text, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        return row
    }

    /** Puts the whole log on the clipboard as text. Nothing leaves the phone unless the user pastes it. */
    private fun copyAll() {
        val text = LogBook.asText(
            CueLog.entries(this), System.currentTimeMillis(), TimeZone.getDefault(), Locale.getDefault()
        ) { timeOf(it) }
        try {
            getSystemService(ClipboardManager::class.java)?.setPrimaryClip(ClipData.newPlainText("Cues log", text))
            copy.text = "Copied"
        } catch (_: Exception) {
            copy.text = "Could not copy"
        }
        handler.removeCallbacksAndMessages(null)
        handler.postDelayed({ copy.text = "Copy" }, 4000)
    }
}
