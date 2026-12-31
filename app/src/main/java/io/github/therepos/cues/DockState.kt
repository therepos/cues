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
    val fullText: String = "",
    /** What the notification asks to show on the lock screen (Notification.VISIBILITY_...). */
    val visibility: Int = LockScreen.VISIBILITY_PRIVATE,
    /** What the user chose for that app or channel on the lock screen, or LockScreen.NO_OVERRIDE. */
    val lockOverride: Int = LockScreen.NO_OVERRIDE,
    /**
     * A live line (LiveLine): [title] is the name the user gave the app and [postTime] when the
     * activity began. It carries nothing of the notification itself and cannot be tapped or cleared.
     */
    val live: Boolean = false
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

    /** How long a hint ("Vibrate", "Hold the padlock to unlock") stays. Changed only by TestHook. */
    @Volatile var hintMs = 2000L

    /**
     * Set only by TestHook in debug builds: the next charging screen shows the keypad for the
     * reading PIN as it comes up, although nothing is hidden, so that it can be looked at upright.
     */
    @Volatile var testShowKeypad = false

    /** The phone was picked up during a session that is running on battery. */
    @Volatile var pickedUp = false

    /** Uptime of the last change of stage of the timer, so its button can pulse. */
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
    fun standing(c: Context): Boolean = restsRight(c, orientation)

    /** True when [position] (an OrientationClassifier value) is one Cues shows for. */
    fun restsRight(c: Context, position: Int): Boolean = when (position) {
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

    /**
     * Until when Cues is paused with the Pause button: 0 for not paused, PauseRules.NO_END for
     * until Resume is tapped.
     */
    fun pausedUntil(c: Context): Long = sp(c).getLong("paused_until", 0L)
    fun setPausedUntil(c: Context, until: Long) = sp(c).edit().putLong("paused_until", until).apply()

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

    /** On a locked phone, show no more of a notification than the phone's own lock screen would. */
    fun followLockScreen(c: Context) = bool(c, "follow_lock_screen", true)
    fun setFollowLockScreen(c: Context, v: Boolean) = setBool(c, "follow_lock_screen", v)

    /** The reading PIN as a salted, stretched hash (ReadingPin.store), or null when none is set. */
    fun readPin(c: Context): String? = sp(c).getString("read_pin", null)?.takeIf { it.isNotEmpty() }

    /** Setting or removing the PIN starts the count of wrong tries afresh. */
    fun setReadPin(c: Context, stored: String?) =
        sp(c).edit().putString("read_pin", stored ?: "").remove("read_pin_wrong").remove("read_pin_wrong_at").apply()

    /** Wrong tries at the reading PIN in a row, and when the last one was (see PinTries). */
    fun pinWrong(c: Context) = int(c, "read_pin_wrong", 0)
    fun pinWrongAt(c: Context): Long = sp(c).getLong("read_pin_wrong_at", 0L)
    fun setPinWrong(c: Context, wrong: Int, at: Long) =
        sp(c).edit().putInt("read_pin_wrong", wrong).putLong("read_pin_wrong_at", at).apply()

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

    /** The apps whose activity in progress gets a live line, each with the name it is shown as. */
    fun liveApps(c: Context): Map<String, String> = LiveLine.parse(set(c, "live_apps"))
    fun setLiveApps(c: Context, v: Map<String, String>) = setSet(c, "live_apps", LiveLine.store(v))

    /** The chosen buttons under the clock, in screen order. */
    fun buttons(c: Context): List<String> = ButtonChoice.parse(sp(c).getString("buttons", null))
    fun setButtons(c: Context, v: List<String>) =
        sp(c).edit().putString("buttons", ButtonChoice.format(v)).apply()

    fun clearButtons(c: Context) = sp(c).edit().remove("buttons").apply()

}
