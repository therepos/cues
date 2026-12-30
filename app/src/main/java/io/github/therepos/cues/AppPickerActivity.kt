package io.github.therepos.cues

import android.app.Activity
import android.content.Intent
import android.os.Bundle
import android.widget.ArrayAdapter
import android.widget.ListView

/**
 * Lets the user choose which apps count as needing attention. Apps that Cues covers by itself
 * (chat and mail apps, and apps seen sending a message, email or call) start ticked; unticking
 * one leaves it out, and ticking any other app adds it.
 */
class AppPickerActivity : Activity() {

    private data class Entry(val pkg: String, val label: String, val covered: Boolean) {
        override fun toString() = label
    }

    private lateinit var list: ListView
    private var entries: List<Entry> = emptyList()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_picker)
        list = findViewById(R.id.list)

        val seen = Prefs.seenApps(this)
        val added = Prefs.addedApps(this)
        val removed = Prefs.removedApps(this)
        fun covered(pkg: String) = DockListenerService.coveredByDefault(pkg) || pkg in seen

        val labels = LinkedHashMap<String, String>()
        val launcher = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
        for (info in packageManager.queryIntentActivities(launcher, 0)) {
            val pkg = info.activityInfo?.packageName ?: continue
            if (pkg != packageName && pkg !in labels) labels[pkg] = info.loadLabel(packageManager).toString()
        }
        // Apps that count already are listed even when they have no icon on the home screen.
        for (pkg in seen + added) {
            if (pkg == packageName || pkg in labels) continue
            try {
                val info = packageManager.getApplicationInfo(pkg, 0)
                labels[pkg] = packageManager.getApplicationLabel(info).toString()
            } catch (_: Exception) {
                // No longer installed.
            }
        }

        fun ticked(e: Entry) = AttentionApps.counts(e.covered, e.pkg in added, e.pkg in removed)
        entries = labels.map { (pkg, label) -> Entry(pkg, label, covered(pkg)) }
            .sortedWith(compareByDescending<Entry> { ticked(it) }.thenBy { it.label.lowercase() })

        list.adapter = ArrayAdapter(this, android.R.layout.simple_list_item_multiple_choice, entries)
        for ((index, entry) in entries.withIndex()) {
            if (ticked(entry)) list.setItemChecked(index, true)
        }
    }

    override fun onPause() {
        super.onPause()
        val checked = list.checkedItemPositions
        val listed = entries.map { it.pkg }.toSet()
        // Choices about apps that are not in the list (no longer installed) are kept as they are.
        val added = HashSet(Prefs.addedApps(this).filter { it !in listed })
        val removed = HashSet(Prefs.removedApps(this).filter { it !in listed })
        for ((index, entry) in entries.withIndex()) {
            val on = checked.get(index)
            if (entry.covered && !on) removed.add(entry.pkg)
            if (!entry.covered && on) added.add(entry.pkg)
        }
        Prefs.setAddedApps(this, added)
        Prefs.setRemovedApps(this, removed)
        DockState.requestRefresh?.run()
    }
}
