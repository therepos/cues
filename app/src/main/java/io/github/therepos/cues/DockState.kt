package io.github.therepos.cues

import android.app.PendingIntent
import android.content.Context
import android.os.Handler
import android.os.Looper
import java.util.concurrent.CopyOnWriteArraySet

data class DockItem(
    val key: String,
    val pkg: String,
    val appLabel: String,
    val title: String,
    val text: String,
    val postTime: Long,
    val priority: Boolean,
    val kind: Int,
    val contentIntent: PendingIntent?,
    val clearable: Boolean,
    /** The whole message, shown when a line is opened. Empty when there is no more than [text]. */
    val fullText: String = ""
) {
    companion object {
        const val KIND_CHAT = 0
        const val KIND_MAIL = 1
        const val KIND_OTHER = 2
    }
}

/** Shared in-process state between the notification listener and the charging screen. */
object DockState {
    @Volatile var items: List<DockItem> = emptyList()
    @Volatile var listenerConnected = false
    @Volatile var charging = false

    /** One of the OrientationClassifier values. */
    @Volatile var orientation = OrientationClassifier.NONE

    /** The user left the charging screen (back, home, opened a notification). */
    @Volatile var dismissed = false

    /** The user turned the screen off while the charging screen was showing. */
    @Volatile var suppressed = false

    @Volatile var standbyAlive = false
    @Volatile var standbyVisible = false

    /** Set by the listener service; asks it to rebuild the list (for example after options change). */
    @Volatile var requestRefresh: Runnable? = null

    /** Set by the listener service; clears a notification from the phone by its key. */
    @Volatile var cancelNotification: ((String) -> Unit)? = null

    /** Set by the listener service; switches do not disturb on or off. False when the phone refused. */
    @Volatile var setDnd: ((Boolean) -> Boolean)? = null

    /** Set by the listener service; whether do not disturb is on, or null when it cannot tell. */
    @Volatile var readDnd: (() -> Boolean?)? = null

    /**
     * Set only by TestHook in debug builds: what "Open app" opens on a line whose notification opens
     * nothing, as the emulator's sample notifications do.
     */
    @Volatile var testContentIntent: PendingIntent? = null

    /**
     * How long a strip (music controls, "Stop timer?") stays without a touch before the button
     * row comes back. Changed only by TestHook in debug builds, to give a test time to look.
     */
    @Volatile var stripMs = 6000L

    /** The phone was picked up during a session that is running on battery. */
    @Volatile var pickedUp = false

    /** Uptime of the last pomodoro session change, so the screen can pulse. */
    @Volatile var pomodoroPulseAt = 0L

    private val main = Handler(Looper.getMainLooper())
    private val listeners = CopyOnWriteArraySet<Runnable>()

    fun addListener(r: Runnable) {
        listeners.add(r)
    }

    fun removeListener(r: Runnable) {
        listeners.remove(r)
    }

    fun notifyChanged() {
        main.post { for (l in listeners) l.run() }
    }

    /** True when the phone is resting in a way Cues should show for. */
    fun standing(c: Context): Boolean = when (orientation) {
        OrientationClassifier.LANDSCAPE -> true
        OrientationClassifier.UPRIGHT -> Prefs.openUpright(c)
        // Without a charger this also needs the open-without-a-charger option (see mayShow).
        OrientationClassifier.FLAT -> Prefs.openFlat(c)
        else -> false
    }

    /** True when the charging screen may be showing by itself right now. */
    fun mayShow(c: Context): Boolean = (charging || Prefs.openOnBattery(c)) && standing(c)
}

/** One place for diagnostic log lines, so a test run can show why the screen did or did not open. */
object DockLog {
    @Volatile private var last = ""

    fun say(message: String) {
        android.util.Log.i("Cues", message)
    }

    /** Logs only when the message differs from the previous one, for checks that repeat every second. */
    fun sayOnce(message: String) {
        if (message == last) return
        last = message
        android.util.Log.i("Cues", message)
    }
}

object Prefs {
    private const val FILE = "cues"
    const val CLOCK_DIGITAL = "digital"
    const val CLOCK_ANALOG = "analog"

    fun sp(c: Context) = c.getSharedPreferences(FILE, Context.MODE_PRIVATE)

    private fun bool(c: Context, key: String, def: Boolean) = sp(c).getBoolean(key, def)
    private fun setBool(c: Context, key: String, v: Boolean) = sp(c).edit().putBoolean(key, v).apply()
    private fun int(c: Context, key: String, def: Int) = sp(c).getInt(key, def)
    private fun setInt(c: Context, key: String, v: Int) = sp(c).edit().putInt(key, v).apply()

    fun showPreviews(c: Context) = bool(c, "show_previews", true)
    fun setShowPreviews(c: Context, v: Boolean) = setBool(c, "show_previews", v)

    fun autoLaunch(c: Context) = bool(c, "auto_launch", true)
    fun setAutoLaunch(c: Context, v: Boolean) = setBool(c, "auto_launch", v)

    fun openUpright(c: Context) = bool(c, "open_upright", true)
    fun setOpenUpright(c: Context, v: Boolean) = setBool(c, "open_upright", v)

    fun openFlat(c: Context) = bool(c, "open_flat", false)
    fun setOpenFlat(c: Context, v: Boolean) = setBool(c, "open_flat", v)

    fun openOnBattery(c: Context) = bool(c, "open_on_battery", false)
    fun setOpenOnBattery(c: Context, v: Boolean) = setBool(c, "open_on_battery", v)

    /** How long the screen stays open when it is not charging. */
    fun batteryMinutes(c: Context) = int(c, "battery_minutes", 30)
    fun setBatteryMinutes(c: Context, v: Int) = setInt(c, "battery_minutes", v)

    fun analogClock(c: Context) = sp(c).getString("clock_style", CLOCK_DIGITAL) == CLOCK_ANALOG
    fun setAnalogClock(c: Context, v: Boolean) =
        sp(c).edit().putString("clock_style", if (v) CLOCK_ANALOG else CLOCK_DIGITAL).apply()

    /** Time zone id of the second clock, or null when it is off. */
    fun secondZone(c: Context): String? = sp(c).getString("second_zone", null)?.takeIf { it.isNotEmpty() }
    fun setSecondZone(c: Context, v: String?) = sp(c).edit().putString("second_zone", v ?: "").apply()

    fun pomodoroShown(c: Context) = bool(c, "pomo_shown", false)
    fun setPomodoroShown(c: Context, v: Boolean) = setBool(c, "pomo_shown", v)

    fun focusMin(c: Context) = int(c, "pomo_focus", 25)
    fun setFocusMin(c: Context, v: Int) = setInt(c, "pomo_focus", v)
    fun shortMin(c: Context) = int(c, "pomo_short", 5)
    fun setShortMin(c: Context, v: Int) = setInt(c, "pomo_short", v)
    fun longMin(c: Context) = int(c, "pomo_long", 15)
    fun setLongMin(c: Context, v: Int) = setInt(c, "pomo_long", v)
    fun rounds(c: Context) = int(c, "pomo_rounds", 4)
    fun setRounds(c: Context, v: Int) = setInt(c, "pomo_rounds", v)

    fun pomodoroAutoStart(c: Context) = bool(c, "pomo_auto", true)
    fun setPomodoroAutoStart(c: Context, v: Boolean) = setBool(c, "pomo_auto", v)
    fun pomodoroChime(c: Context) = bool(c, "pomo_chime", true)
    fun setPomodoroChime(c: Context, v: Boolean) = setBool(c, "pomo_chime", v)
    fun pomodoroVibrate(c: Context) = bool(c, "pomo_vibrate", true)
    fun setPomodoroVibrate(c: Context, v: Boolean) = setBool(c, "pomo_vibrate", v)

    fun autoLock(c: Context) = bool(c, "auto_lock", false)
    fun setAutoLock(c: Context, v: Boolean) = setBool(c, "auto_lock", v)

    private fun set(c: Context, key: String): Set<String> =
        HashSet(sp(c).getStringSet(key, emptySet()) ?: emptySet())

    private fun setSet(c: Context, key: String, v: Set<String>) =
        sp(c).edit().putStringSet(key, HashSet(v)).apply()

    /**
     * Apps the user ticked on top of the ones covered automatically. Up to v1.0.30 the ticked
     * apps were the whole list ("attention_apps"); they are carried over as added apps.
     */
    fun addedApps(c: Context): Set<String> {
        val prefs = sp(c)
        if (prefs.contains("attention_apps")) {
            val merged = set(c, "apps_added") + set(c, "attention_apps")
            prefs.edit().remove("attention_apps").putStringSet("apps_added", HashSet(merged)).apply()
        }
        return set(c, "apps_added")
    }

    fun setAddedApps(c: Context, v: Set<String>) {
        sp(c).edit().remove("attention_apps").putStringSet("apps_added", HashSet(v)).apply()
    }

    /** Apps covered automatically that the user unticked. */
    fun removedApps(c: Context): Set<String> = set(c, "apps_removed")
    fun setRemovedApps(c: Context, v: Set<String>) = setSet(c, "apps_removed", v)

    /** Apps seen sending a message, email or call notification: package names only. */
    fun seenApps(c: Context): Set<String> = set(c, "apps_seen")
    fun setSeenApps(c: Context, v: Set<String>) = setSet(c, "apps_seen", v)

    /** The chosen buttons under the clock, in screen order. */
    fun buttons(c: Context): List<String> = ButtonChoice.parse(sp(c).getString("buttons", null))
    fun setButtons(c: Context, v: List<String>) =
        sp(c).edit().putString("buttons", ButtonChoice.format(v)).apply()

    fun clearButtons(c: Context) = sp(c).edit().remove("buttons").apply()

    /** When and why the screen last stayed shut at a moment it could have opened; 0 when never. */
    fun lastBlockedAt(c: Context): Long = sp(c).getLong("last_blocked_at", 0L)
    fun lastBlockedText(c: Context): String = sp(c).getString("last_blocked_text", "") ?: ""
    fun setLastBlocked(c: Context, at: Long, text: String) =
        sp(c).edit().putLong("last_blocked_at", at).putString("last_blocked_text", text).apply()
}
