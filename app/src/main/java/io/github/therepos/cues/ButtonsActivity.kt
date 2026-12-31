package io.github.therepos.cues

import android.Manifest
import android.app.Activity
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import android.text.SpannableString
import android.text.Spanned
import android.text.style.ForegroundColorSpan
import android.text.style.RelativeSizeSpan
import android.widget.ArrayAdapter
import android.widget.ListView
import android.widget.TextView
import android.widget.Toast

/** Lets the user tick up to three buttons to show under the clock. The timer and Pause exist only as their buttons. */
class ButtonsActivity : Activity() {

    private lateinit var list: ListView
    private var ids: List<String> = emptyList()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_picker)
        title = "Buttons"
        findViewById<TextView>(R.id.picker_intro).text =
            "Choose up to ${ButtonChoice.MAX} buttons to show under the clock."
        list = findViewById(R.id.list)

        // A phone without a camera light is not offered the torch.
        val hasLight = Torch.cameraId(this) != null
        ids = ButtonChoice.ALL.filter { it != ButtonChoice.TORCH || hasLight }
        val rows = ids.map { id ->
            val label = ButtonChoice.label(id)
            val text = SpannableString("$label\n${ButtonChoice.hint(id)}")
            text.setSpan(RelativeSizeSpan(0.8f), label.length, text.length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
            text.setSpan(
                ForegroundColorSpan(getColor(R.color.text_3)), label.length, text.length,
                Spanned.SPAN_EXCLUSIVE_EXCLUSIVE
            )
            text as CharSequence
        }
        list.adapter = ArrayAdapter(this, android.R.layout.simple_list_item_multiple_choice, rows)
        val chosen = Prefs.buttons(this)
        for ((index, id) in ids.withIndex()) {
            list.setItemChecked(index, id in chosen)
        }
        list.setOnItemClickListener { _, _, position, _ ->
            // The list has already ticked or unticked the row; take that back when it is one too many.
            val id = ids[position]
            val next = ButtonChoice.toggle(Prefs.buttons(this), id)
            if (next == null) {
                list.setItemChecked(position, false)
                Toast.makeText(this, "Choose up to ${ButtonChoice.MAX}", Toast.LENGTH_SHORT).show()
            } else {
                val had = ButtonChoice.TIMER in Prefs.buttons(this)
                val has = ButtonChoice.TIMER in next
                Prefs.setButtons(this, next)
                // Without its button the timer cannot be seen or stopped: a session ends with it.
                if (had && !has) Pomodoro.resetAll(this)
                // The timer says when time is up while Cues is closed: that needs notifications.
                if (!had && has && Build.VERSION.SDK_INT >= 33 &&
                    checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
                ) {
                    requestPermissions(arrayOf(Manifest.permission.POST_NOTIFICATIONS), 2)
                }
                DockState.notifyChanged()
            }
        }
    }
}
