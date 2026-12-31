package io.github.therepos.cues

import android.Manifest
import android.app.Activity
import android.app.AlertDialog
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.ComponentName
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.PowerManager
import android.provider.Settings
import android.text.format.DateFormat
import android.widget.Button
import android.widget.NumberPicker
import android.widget.Switch
import android.widget.TextView
import android.widget.Toast
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.TimeZone

/** Setup and options. */
class MainActivity : Activity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_main)

        findViewById<Button>(R.id.notif_button).setOnClickListener {
            if (listenerAllowed()) {
                open(Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS))
            } else {
                explainNotificationAccess()
            }
        }
        findViewById<Button>(R.id.overlay_button).setOnClickListener {
            open(Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:$packageName")))
        }
        findViewById<Button>(R.id.cal_button).setOnClickListener {
            if (checkSelfPermission(Manifest.permission.READ_CALENDAR) == PackageManager.PERMISSION_GRANTED) {
                Toast.makeText(this, "Calendar is already allowed", Toast.LENGTH_SHORT).show()
            } else {
                requestPermissions(arrayOf(Manifest.permission.READ_CALENDAR), 1)
            }
        }
        findViewById<Button>(R.id.batt_button).setOnClickListener {
            // Cues's own page in the phone's settings; the user picks Battery, Unrestricted there.
            open(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:$packageName")))
        }
        findViewById<Button>(R.id.alarm_button).setOnClickListener {
            if (Pomodoro.exactAlarmsAllowed(this)) {
                Toast.makeText(this, "Alarms and reminders are already allowed", Toast.LENGTH_SHORT).show()
            } else {
                open(Intent(Settings.ACTION_REQUEST_SCHEDULE_EXACT_ALARM, Uri.parse("package:$packageName")))
            }
        }
        findViewById<Button>(R.id.button_privacy).setOnClickListener {
            try {
                startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(PRIVACY_URL)))
            } catch (_: Exception) {
                Toast.makeText(this, PRIVACY_URL, Toast.LENGTH_LONG).show()
            }
        }

        bindSwitch(R.id.switch_auto, Prefs.autoLaunch(this)) { Prefs.setAutoLaunch(this, it) }
        bindSwitch(R.id.switch_upright, Prefs.openUpright(this)) { Prefs.setOpenUpright(this, it) }
        bindSwitch(R.id.switch_flat, Prefs.openFlat(this)) { Prefs.setOpenFlat(this, it) }
        bindSwitch(R.id.switch_battery, Prefs.openOnBattery(this)) {
            Prefs.setOpenOnBattery(this, it)
            DockState.notifyChanged()
        }
        findViewById<Button>(R.id.button_battery_minutes).setOnClickListener {
            pickNumber("Close after (minutes) when not charging", 1, 240, Prefs.batteryMinutes(this), false) {
                Prefs.setBatteryMinutes(this, it)
            }
        }
        bindSwitch(R.id.switch_analog, Prefs.analogClock(this)) { Prefs.setAnalogClock(this, it) }
        bindSwitch(R.id.switch_previews, Prefs.showPreviews(this)) { Prefs.setShowPreviews(this, it) }
        bindSwitch(R.id.switch_pomo, Prefs.pomodoroShown(this)) { on ->
            Prefs.setPomodoroShown(this, on)
            if (on) {
                askForNotifications()
            } else {
                Pomodoro.resetAll(this)
            }
        }
        bindSwitch(R.id.switch_pomo_auto, Prefs.pomodoroAutoStart(this)) { Prefs.setPomodoroAutoStart(this, it) }
        bindSwitch(R.id.switch_chime, Prefs.pomodoroChime(this)) { Prefs.setPomodoroChime(this, it) }
        bindSwitch(R.id.switch_vibrate, Prefs.pomodoroVibrate(this)) { Prefs.setPomodoroVibrate(this, it) }
        bindSwitch(R.id.switch_lock, Prefs.autoLock(this)) { Prefs.setAutoLock(this, it) }

        findViewById<Button>(R.id.button_city).setOnClickListener {
            startActivity(Intent(this, CityPickerActivity::class.java))
        }
        findViewById<Button>(R.id.button_apps).setOnClickListener {
            startActivity(Intent(this, AppPickerActivity::class.java))
        }
        findViewById<Button>(R.id.button_buttons).setOnClickListener {
            startActivity(Intent(this, ButtonsActivity::class.java))
        }
        findViewById<Button>(R.id.button_focus).setOnClickListener {
            pickNumber("Focus length (minutes)", 1, 120, Prefs.focusMin(this)) { Prefs.setFocusMin(this, it) }
        }
        findViewById<Button>(R.id.button_short).setOnClickListener {
            pickNumber("Short break (minutes)", 1, 60, Prefs.shortMin(this)) { Prefs.setShortMin(this, it) }
        }
        findViewById<Button>(R.id.button_long).setOnClickListener {
            pickNumber("Long break (minutes)", 1, 90, Prefs.longMin(this)) { Prefs.setLongMin(this, it) }
        }
        findViewById<Button>(R.id.button_rounds).setOnClickListener {
            pickNumber("Rounds before a long break", 1, 8, Prefs.rounds(this)) { Prefs.setRounds(this, it) }
        }

        findViewById<Button>(R.id.button_preview).setOnClickListener { preview(false) }
        findViewById<Button>(R.id.button_demo).setOnClickListener {
            DemoData.reset()
            preview(true)
        }

        val versionName = try {
            packageManager.getPackageInfo(packageName, 0).versionName
        } catch (_: Exception) {
            null
        }
        findViewById<TextView>(R.id.version).text = "Cues ${versionName ?: ""}"

        if (BuildConfig.DEBUG) {
            intent.getStringExtra("cues_test")?.let { TestHook.apply(this, it) }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        if (BuildConfig.DEBUG) {
            intent.getStringExtra("cues_test")?.let { TestHook.apply(this, it) }
        }
    }

    override fun onResume() {
        super.onResume()
        refreshStatus()
    }

    override fun onRequestPermissionsResult(requestCode: Int, permissions: Array<out String>, grantResults: IntArray) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        refreshStatus()
    }

    /** True while a switch is only being brought in line with a setting changed elsewhere. */
    private var syncing = false

    private fun bindSwitch(id: Int, value: Boolean, onChange: (Boolean) -> Unit) {
        val view = findViewById<Switch>(id)
        view.isChecked = value
        view.setOnCheckedChangeListener { _, checked -> if (!syncing) onChange(checked) }
    }

    /** "Today 9:42 pm", "Yesterday 21:42" or "Mon 28 Dec 21:42", in the phone's own time style. */
    private fun whenText(at: Long): String {
        val now = System.currentTimeMillis()
        val zone = TimeZone.getDefault()
        val offsetNow = zone.getOffset(now)
        val offsetAt = zone.getOffset(at)
        val days = Math.floorDiv(now + offsetNow, 86_400_000L) - Math.floorDiv(at + offsetAt, 86_400_000L)
        val day = when (days) {
            0L -> "Today"
            1L -> "Yesterday"
            else -> SimpleDateFormat("EEE d MMM", Locale.getDefault()).format(Date(at))
        }
        return "$day ${DateFormat.getTimeFormat(this).format(Date(at))}"
    }

    private fun preview(demo: Boolean) {
        startActivity(
            Intent(this, StandbyActivity::class.java)
                .putExtra(StandbyActivity.EXTRA_AUTO, false)
                .putExtra(StandbyActivity.EXTRA_DEMO, demo)
        )
    }

    private fun listenerAllowed(): Boolean {
        val nm = getSystemService(NotificationManager::class.java)
        return nm?.isNotificationListenerAccessGranted(ComponentName(this, DockListenerService::class.java)) == true
    }

    /**
     * Says plainly what notification access is used for, before sending the user to the
     * Android setting that grants it.
     */
    private fun explainNotificationAccess() {
        AlertDialog.Builder(this)
            .setTitle("Cues and your notifications")
            .setMessage(
                "Cues reads the notifications on this phone: which app sent each one, the sender " +
                    "or title, and the message text. It uses them only to show the ones that need " +
                    "you on the charging screen, and to open or clear one when you tap or swipe it. " +
                    "The same access lets the buttons under the clock play or pause your music " +
                    "and switch do not disturb on or off." +
                    "\n\nThis stays on your phone. Cues has no internet access, and it does not " +
                    "store, share or send your notifications anywhere." +
                    "\n\nTap Agree to open the Android setting where you switch notification " +
                    "access on for Cues."
            )
            .setPositiveButton("Agree") { _, _ ->
                open(Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS))
            }
            .setNegativeButton("No thanks", null)
            .show()
    }

    private fun askForNotifications() {
        if (Build.VERSION.SDK_INT >= 33 &&
            checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        ) {
            requestPermissions(arrayOf(Manifest.permission.POST_NOTIFICATIONS), 2)
        }
    }

    private fun pickNumber(
        title: String,
        min: Int,
        max: Int,
        current: Int,
        resetsTimer: Boolean = true,
        onPicked: (Int) -> Unit
    ) {
        val picker = NumberPicker(this)
        picker.minValue = min
        picker.maxValue = max
        picker.value = current.coerceIn(min, max)
        picker.wrapSelectorWheel = false
        AlertDialog.Builder(this)
            .setTitle(title)
            .setView(picker)
            .setPositiveButton("OK") { _, _ ->
                picker.clearFocus()
                onPicked(picker.value)
                // New timer lengths start from a fresh, paused focus session.
                if (resetsTimer) Pomodoro.resetAll(this)
                refreshStatus()
            }
            .setNegativeButton("Cancel", null)
            .show()
    }

    private fun open(intent: Intent) {
        try {
            startActivity(intent)
        } catch (_: Exception) {
            try {
                startActivity(
                    Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:$packageName"))
                )
            } catch (_: Exception) {
                Toast.makeText(this, "Could not open settings", Toast.LENGTH_SHORT).show()
            }
        }
    }

    private fun refreshStatus() {
        setStatus(R.id.notif_status, listenerAllowed())
        setStatus(R.id.overlay_status, Settings.canDrawOverlays(this))
        setStatus(
            R.id.cal_status,
            checkSelfPermission(Manifest.permission.READ_CALENDAR) == PackageManager.PERMISSION_GRANTED
        )
        val pm = getSystemService(PowerManager::class.java)
        setStatus(R.id.batt_status, pm?.isIgnoringBatteryOptimizations(packageName) == true)
        setStatus(R.id.alarm_status, Pomodoro.exactAlarmsAllowed(this))

        findViewById<TextView>(R.id.apps_summary).text =
            AttentionApps.summary(Prefs.addedApps(this).size, Prefs.removedApps(this).size)
        findViewById<TextView>(R.id.buttons_summary).text = ButtonChoice.summary(Prefs.buttons(this))

        val blockedAt = Prefs.lastBlockedAt(this)
        val blockedText = Prefs.lastBlockedText(this)
        findViewById<TextView>(R.id.last_blocked).text = if (blockedAt == 0L || blockedText.isEmpty()) {
            "Nothing yet"
        } else {
            "${whenText(blockedAt)}: $blockedText"
        }

        // The timer can also be shown or hidden with its button on the charging screen.
        syncing = true
        findViewById<Switch>(R.id.switch_pomo).isChecked = Prefs.pomodoroShown(this)
        syncing = false

        val zone = Prefs.secondZone(this)
        findViewById<Button>(R.id.button_city).text =
            "Second clock: ${if (zone == null) "Off" else TimeUtil.cityLabel(zone)}"
        findViewById<Button>(R.id.button_battery_minutes).text =
            "Close after ${Prefs.batteryMinutes(this)} min when not charging"
        findViewById<Button>(R.id.button_focus).text = "Focus: ${Prefs.focusMin(this)} min"
        findViewById<Button>(R.id.button_short).text = "Short break: ${Prefs.shortMin(this)} min"
        findViewById<Button>(R.id.button_long).text = "Long break: ${Prefs.longMin(this)} min"
        findViewById<Button>(R.id.button_rounds).text = "Rounds before a long break: ${Prefs.rounds(this)}"
    }

    private fun setStatus(id: Int, on: Boolean) {
        val view = findViewById<TextView>(id)
        view.text = if (on) "Done" else "Not done yet"
        view.setTextColor(getColor(if (on) R.color.text_3 else R.color.accent))
    }

    companion object {
        const val PRIVACY_URL = "https://github.com/therepos/cues/blob/main/PRIVACY.md"
    }
}

/**
 * Debug builds only: lets automated tests set options and open a screen with one command,
 * for example "analog,pomo,city,landscape,demo,standby".
 */
object TestHook {
    fun apply(activity: Activity, spec: String) {
        val tokens = spec.split(',').map { it.trim() }.filter { it.isNotEmpty() }
        var orient: String? = null
        var demo = false
        var standby = false
        for (t in tokens) {
            when (t) {
                "digital" -> Prefs.setAnalogClock(activity, false)
                "analog" -> Prefs.setAnalogClock(activity, true)
                "pomo" -> Prefs.setPomodoroShown(activity, true)
                "nopomo" -> Prefs.setPomodoroShown(activity, false)
                "city" -> Prefs.setSecondZone(activity, "Europe/London")
                "nocity" -> Prefs.setSecondZone(activity, null)
                "previews" -> Prefs.setShowPreviews(activity, true)
                "nopreviews" -> Prefs.setShowPreviews(activity, false)
                "shellapps" -> {
                    Prefs.setAddedApps(activity, setOf("com.android.shell"))
                    Prefs.setRemovedApps(activity, emptySet())
                }
                "autoapps" -> {
                    Prefs.setAddedApps(activity, emptySet())
                    Prefs.setRemovedApps(activity, emptySet())
                }
                // As if the shell had been seen sending a message notification.
                "seenshell" -> Prefs.setSeenApps(activity, Prefs.seenApps(activity) + "com.android.shell")
                "noseen" -> Prefs.setSeenApps(activity, emptySet())
                "defaultbuttons" -> Prefs.clearButtons(activity)
                // Sample content with more lines and events than fit, so the sections scroll.
                "busy" -> DemoData.busy = true
                "notbusy" -> DemoData.busy = false
                "longstrips" -> DockState.stripMs = 60_000L
                "shortstrips" -> DockState.stripMs = 6000L
                "onbattery" -> Prefs.setOpenOnBattery(activity, true)
                "nobattery" -> Prefs.setOpenOnBattery(activity, false)
                "flat" -> Prefs.setOpenFlat(activity, true)
                "noflat" -> Prefs.setOpenFlat(activity, false)
                "tapopens" -> DockState.testContentIntent = PendingIntent.getActivity(
                    activity, 0, Intent(activity, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE
                )
                "landscape", "portrait" -> orient = t
                "demo" -> demo = true
                "standby" -> standby = true
                "pomoreset" -> Pomodoro.resetAll(activity)
                "pomostart" -> {
                    Pomodoro.resetAll(activity)
                    Pomodoro.toggle(activity)
                }
                "short1" -> {
                    Prefs.setFocusMin(activity, 1)
                    Pomodoro.resetAll(activity)
                }
                "focus25" -> {
                    Prefs.setFocusMin(activity, 25)
                    Pomodoro.resetAll(activity)
                }
                // "buttons=music+torch+timer", or "buttons=" for none.
                else -> if (t.startsWith("buttons=")) {
                    Prefs.setButtons(activity, t.substringAfter('=').split('+'))
                }
            }
        }
        DockState.requestRefresh?.run()
        DockState.notifyChanged()
        if (standby) {
            if (demo) DemoData.reset()
            activity.startActivity(
                Intent(activity, StandbyActivity::class.java)
                    .putExtra(StandbyActivity.EXTRA_AUTO, false)
                    .putExtra(StandbyActivity.EXTRA_DEMO, demo)
                    .putExtra(StandbyActivity.EXTRA_ORIENT, orient)
            )
        }
    }
}
