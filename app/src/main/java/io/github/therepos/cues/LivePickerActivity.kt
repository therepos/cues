package io.github.therepos.cues

import android.app.Activity
import android.app.AlertDialog
import android.content.Intent
import android.os.Bundle
import android.text.InputFilter
import android.text.InputType
import android.widget.ArrayAdapter
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.ListView
import android.widget.TextView

/**
 * Lets the user choose the apps whose activity in progress (a voice recording, say) gets a live
 * line at the top of NOW, and the name each is shown as. Ticking an app asks for that name,
 * with the app's own name filled in; unticking takes the app out again. None is chosen to
 * begin with. LiveLine keeps the rules.
 */
class LivePickerActivity : Activity() {

    private class Entry(val pkg: String, val label: String, var shownAs: String?) {
        override fun toString() = if (shownAs == null || shownAs == label) label else "$label (shown as $shownAs)"
    }

    private lateinit var list: ListView
    private lateinit var adapter: ArrayAdapter<Entry>
    private var entries: List<Entry> = emptyList()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_picker)
        findViewById<TextView>(R.id.picker_intro).text =
            "Tick an app to get a line at the top of Now while it has something in progress, " +
            "such as a recording. The line shows only the name you give it."
        list = findViewById(R.id.list)

        val chosen = Prefs.liveApps(this)
        val labels = LinkedHashMap<String, String>()
        val launcher = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
        for (info in packageManager.queryIntentActivities(launcher, 0)) {
            val pkg = info.activityInfo?.packageName ?: continue
            if (pkg != packageName && pkg !in labels) labels[pkg] = info.loadLabel(packageManager).toString()
        }
        // A chosen app stays in the list even when it has no icon on the home screen.
        for (pkg in chosen.keys) {
            if (pkg == packageName || pkg in labels) continue
            labels[pkg] = try {
                packageManager.getApplicationLabel(packageManager.getApplicationInfo(pkg, 0)).toString()
            } catch (_: Exception) {
                // No longer installed: listed under the name it was given, so that it can be unticked.
                chosen[pkg] ?: pkg
            }
        }
        entries = labels.map { (pkg, label) -> Entry(pkg, label, chosen[pkg]) }
            .sortedWith(compareByDescending<Entry> { it.shownAs != null }.thenBy { it.label.lowercase() })

        adapter = ArrayAdapter(this, android.R.layout.simple_list_item_multiple_choice, entries)
        list.adapter = adapter
        for ((index, entry) in entries.withIndex()) {
            if (entry.shownAs != null) list.setItemChecked(index, true)
        }
        list.setOnItemClickListener { _, _, position, _ ->
            val entry = entries[position]
            if (list.isItemChecked(position)) {
                askName(entry, position)
            } else {
                entry.shownAs = null
                save(LiveLine.remove(Prefs.liveApps(this), entry.pkg))
            }
        }
    }

    /** "Show as": the name the line carries, the app's own unless the user types another. */
    private fun askName(entry: Entry, position: Int) {
        val field = EditText(this)
        field.setText(entry.label.take(LiveLine.MAX_NAME))
        field.setSelection(field.text.length)
        field.inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_CAP_WORDS
        field.filters = arrayOf(InputFilter.LengthFilter(LiveLine.MAX_NAME))
        field.isSingleLine = true
        field.contentDescription = "Show as"
        val side = (20 * resources.displayMetrics.density).toInt()
        val box = FrameLayout(this)
        box.setPadding(side, side / 2, side, 0)
        box.addView(field)
        var kept = false
        AlertDialog.Builder(this)
            .setTitle("Show as")
            .setMessage("The name on the line. Change it if the app's own name should not be seen.")
            .setView(box)
            .setPositiveButton("OK") { _, _ ->
                kept = true
                val chosen = LiveLine.choose(Prefs.liveApps(this), entry.pkg, field.text?.toString(), entry.label)
                entry.shownAs = chosen[entry.pkg]
                save(chosen)
            }
            .setNegativeButton("Cancel", null)
            .setOnDismissListener {
                // Left without a name: not chosen after all.
                if (!kept) list.setItemChecked(position, false)
            }
            .show()
        // The cursor at the end of the name, ready for typing.
        field.requestFocus()
        field.setSelection(field.text.length)
    }

    private fun save(chosen: Map<String, String>) {
        Prefs.setLiveApps(this, chosen)
        adapter.notifyDataSetChanged()
        DockState.requestRefresh?.run()
    }
}
