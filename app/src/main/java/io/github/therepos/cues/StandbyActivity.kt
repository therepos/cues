package io.github.therepos.cues

import android.Manifest
import android.app.Activity
import android.app.ActivityOptions
import android.app.KeyguardManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.ContentUris
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.ActivityInfo
import android.content.pm.PackageManager
import android.content.res.ColorStateList
import android.content.res.Configuration
import android.database.ContentObserver
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.hardware.camera2.CameraManager
import android.media.AudioManager
import android.os.BatteryManager
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.PowerManager
import android.os.SystemClock
import android.provider.CalendarContract
import android.provider.Settings
import android.text.SpannableStringBuilder
import android.text.TextPaint
import android.text.Spanned
import android.text.format.DateFormat
import android.text.style.ForegroundColorSpan
import android.util.TypedValue
import android.view.Gravity
import android.view.LayoutInflater
import android.view.MotionEvent
import android.view.View
import android.view.WindowInsets
import android.view.WindowInsetsController
import android.view.ViewGroup
import android.view.ViewTreeObserver
import android.view.WindowManager
import android.window.OnBackInvokedDispatcher
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.TimeZone
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors

/**
 * The charging screen. Clock side, top to bottom: the clock (digital or a dial), the button row
 * (the battery circle, the chosen buttons, the eye that shows hidden messages after the reading
 * PIN, and the padlock that locks touches) and Up next (a thin bar for the day and the next
 * calendar events). The button row and Up next sit at the same place in every clock style;
 * only the clock is sized to fit. Lists side: the notifications that need attention, NOW and
 * MAIL, one line each, filling the height from top to bottom and scrolling inside themselves.
 * Lays out side by side in landscape and stacked in portrait.
 */
class StandbyActivity : Activity() {

    private lateinit var content: View
    private lateinit var panelTime: LinearLayout
    private lateinit var clockBlock: LinearLayout
    private lateinit var dateRow: View
    private lateinit var dateView: TextView
    private lateinit var secondCityView: TextView
    private lateinit var clockView: TextView
    private lateinit var dialRow: LinearLayout
    private lateinit var analogClock: AnalogClockView
    private lateinit var localCity: TextView
    private lateinit var dayBar: DayBarView
    private lateinit var buttonArea: View
    private lateinit var buttonRow: LinearLayout
    private lateinit var batteryRing: BatteryRingView
    private lateinit var strip: LinearLayout
    private lateinit var lists: LinearLayout
    private lateinit var secNow: View
    private lateinit var nowCount: TextView
    private lateinit var nowMore: TextView
    private lateinit var nowScroll: ScrollView
    private lateinit var nowRows: LinearLayout
    private lateinit var secMail: View
    private lateinit var mailCount: TextView
    private lateinit var mailMore: TextView
    private lateinit var mailScroll: ScrollView
    private lateinit var mailRows: LinearLayout
    private lateinit var secNext: View
    private lateinit var nextMore: TextView
    private lateinit var nextScroll: ScrollView
    private lateinit var eventsBox: LinearLayout
    private lateinit var emptyView: TextView
    private lateinit var touchShield: View
    private lateinit var lockHint: TextView
    private lateinit var lockButton: ImageView
    private lateinit var eyeButton: ImageView
    private lateinit var keypad: LinearLayout
    private lateinit var rotateButton: ImageView
    private var rowRotate: ImageView? = null

    private val handler = Handler(Looper.getMainLooper())
    private var io: ExecutorService = Executors.newSingleThreadExecutor()
    private val stateListener = Runnable { onStateChanged() }
    private val tick = object : Runnable {
        override fun run() {
            renderTimer()
            renderLiveClocks()
            if (keypadOpen) renderKeypad()
            handler.postDelayed(this, 1000L - (System.currentTimeMillis() % 1000L) + 20L)
        }
    }
    private val autoLockRunnable = Runnable { if (Prefs.autoLock(this) && !locked) setLocked(true) }
    private val hideHint = Runnable { lockHint.visibility = View.INVISIBLE }

    /** A strip left alone goes back to the button row. */
    private val stripTimeout = Runnable { hideStrip() }

    /** A moment after asking for do not disturb: name what the phone did, or say it did not follow. */
    private val dndCheck = Runnable {
        val on = DockState.readDnd?.invoke()
        DockLog.say("button: do not disturb wanted ${if (dndWanted) "on" else "off"}, the phone says $on")
        if (on != dndWanted) {
            refused(ButtonChoice.label(ButtonChoice.DND))
        } else {
            showHint(if (dndWanted) "Do not disturb on" else "Do not disturb off")
        }
        renderButtons()
    }

    /** The same for the sound mode: the phone is asked what it is in now, not taken at its word. */
    private val soundCheck = Runnable {
        val now = ringerMode()
        DockLog.say("button: sound mode was $soundBefore, wanted $soundWanted, the phone says $now")
        if (now == soundWanted || now != soundBefore) {
            showHint(soundName(now))
        } else {
            refused(ButtonChoice.label(ButtonChoice.SOUND))
        }
        renderButtons()
    }
    private val batteryTimeout = Runnable {
        // Off the charger the screen only stays open for the time chosen in the options.
        DockLog.say("screen: battery time limit reached, closing")
        DockState.suppressed = true
        close("the time limit when not charging was reached")
    }

    /**
     * A screen that left the display within moments of opening is kept, as the system often hides
     * and shows it again while waking the phone. If it has not come back by now, close it so it
     * does not linger behind the lock screen.
     */
    private val lingerCheck = Runnable {
        if (!started && !isFinishing && !isDestroyed && !waitingForUnlock) {
            DockLog.say("screen: did not come back after opening, closing")
            close("the phone did not bring it to the front")
        }
    }

    /** Opening wakes the phone. If the phone is still dark a while later, close and start over. */
    private val darkCheck = Runnable {
        val screenOn = getSystemService(PowerManager::class.java)?.isInteractive == true
        if (started && !screenOn && !isFinishing && !isDestroyed) {
            DockLog.say("screen: the phone stayed dark after opening, closing")
            close("the phone stayed dark")
        }
    }

    /** The clock and the countdown use the phone's own font, like the second clock and the date. */
    private val displayFace: Typeface by lazy { Typeface.create("sans-serif-medium", Typeface.NORMAL) }

    private var auto = false
    private var demo = false

    /** Key of the line that is opened up in place, or null. */
    private var openKey: String? = null

    /** Rows in NOW and MAIL (by their SEC_ numbers) as last drawn. */
    private val sectionCounts = intArrayOf(0, 0)

    /** The opened line's view and its section (SEC_NOW or SEC_MAIL), or null and -1. */
    private var openRow: View? = null
    private var openSection = -1

    /** A line was just opened: bring it into sight once the sections have their new heights. */
    private var revealOpen = false

    /** The size of the lists side that the sections were last sized for. */
    private var sizedBlock = -1
    private var sizedWidth = -1
    private var sizedHeight = -1

    /**
     * The room for the lists is only known once the screen is laid out, and changes with the
     * clock style and the timer. Sizes the sections before they are drawn.
     */
    private val sizeBeforeDraw = ViewTreeObserver.OnPreDrawListener {
        var draw = true
        if (clockBlock.height != sizedBlock) {
            // The block for the clock has its height: the digits are sized to it.
            sizedBlock = clockBlock.height
            clockDigits = 0
            sizeClock()
            draw = false
        }
        if (lists.width != sizedWidth || lists.height != sizedHeight) {
            // Heights changed: lay out again before drawing.
            if (sizeSections()) draw = false
        }
        if (draw && revealOpen && lists.height > 0) {
            revealOpen = false
            showOpenRow()
        }
        draw
    }
    private var stripMode = STRIP_NONE
    private var stripPlay: ImageView? = null
    private val buttonViews = LinkedHashMap<String, View>()
    private var stripTime: TextView? = null
    private var stripRound: TextView? = null
    private var builtButtons: List<String>? = null
    private var dndWanted = false
    private var soundBefore = AudioManager.RINGER_MODE_NORMAL
    private var soundWanted = AudioManager.RINGER_MODE_NORMAL
    private var clockDigits = 0
    private lateinit var music: MusicControl
    private var torchId: String? = null
    private var torchOn = false
    private var torchWatched = false
    private val torchCallback = object : CameraManager.TorchCallback() {
        override fun onTorchModeChanged(cameraId: String, enabled: Boolean) {
            if (cameraId != torchId) return
            torchOn = enabled
            if (!isFinishing && !isDestroyed) renderButtons()
        }
    }
    private var locked = false
    private var landscape = true
    private var shiftIndex = 0
    private var receiverRegistered = false
    /** Every calendar event from the start of today on, and the rows Up next lists from them. */
    private var planEvents: List<PlanEvent> = emptyList()
    private var planRows: List<DayPlan.Row> = emptyList()

    /** The clocks of the live lines on the screen, each with the time its activity began. */
    private val liveClocks = ArrayList<Pair<TextView, Long>>()

    /** The row of Up next lit after a tap on the day bar, and the end of its light. */
    private var jumpRow: View? = null
    private val endJumpLight = Runnable {
        jumpRow?.background = null
        jumpRow = null
    }

    /** False when the calendar may not be read: Up next is then left out altogether. */
    private var planShown = false
    private var nextCount = 0
    private var lastBattery: Intent? = null
    private var lastPulse = 0L
    private var forcedOrient: String? = null
    private var manualRotation = false
    private var onBatteryTimer = false
    private var shownAt = 0L
    private var started = false
    private var waitingForUnlock = false

    /** This showing has been written into the log as opened, and as closed. */
    private var openLogged = false
    private var closeLogged = false

    /** Keys of the lines whose sender and text are hidden while the phone is locked. */
    private var hiddenKeys: Set<String> = emptySet()

    /** How many notifications are hidden or left out just now, as on the phone's lock screen. */
    private var concealed = 0

    /**
     * Reading is on: the reading PIN was entered, and hidden messages show although the phone is
     * still locked. Never kept: it ends when the screen goes off, when this screen leaves the
     * display and when the phone is seen unlocked.
     */
    private var reading = false
    private var keypadOpen = false
    private var keypadForTest = false
    private val pinEntry = StringBuilder()
    private var pinChecking = false
    private var keypadDots: TextView? = null
    private var keypadNote: TextView? = null
    private val keypadTimeout = Runnable { closeKeypad() }
    private var lastLockNote = ""

    /** The phone's lock screen settings changed: what may be shown on a locked phone changed too. */
    private val lockSettingsObserver = object : ContentObserver(Handler(Looper.getMainLooper())) {
        override fun onChange(selfChange: Boolean) {
            if (!isFinishing && !isDestroyed) renderLists()
        }
    }
    private var observing = false

    /** When the unlock prompt for a tapped notification last went away without an unlock, or 0. */
    private var unlockEndedAt = 0L

    private val receiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            when (intent.action) {
                Intent.ACTION_TIME_TICK,
                Intent.ACTION_TIME_CHANGED,
                Intent.ACTION_TIMEZONE_CHANGED -> {
                    updateClock()
                    loadEvents()
                    shiftPixels()
                    renderLists()
                }
                AudioManager.RINGER_MODE_CHANGED_ACTION -> renderButtons()
                // Unlocked: lines that were hidden as on the lock screen may be shown again.
                Intent.ACTION_USER_PRESENT -> renderLists()
                Intent.ACTION_BATTERY_CHANGED -> {
                    lastBattery = intent
                    updateBattery(intent)
                }
                Intent.ACTION_SCREEN_OFF -> {
                    stopReading()
                    // This screen wakes the phone as it opens, and the system can deliver the
                    // "screen went off" notice from just before that only afterwards. If the
                    // screen is on right now, the notice is stale: ignore it.
                    val screenOn = getSystemService(PowerManager::class.java)?.isInteractive == true
                    if (screenOn) {
                        DockLog.say("screen: ignored a late screen-off notice")
                    } else if (!settled()) {
                        // The notice is about the screen going off before this opened, or within
                        // moments of it: not the user switching this screen off. lingerCheck and
                        // darkCheck close a screen that then stays hidden or dark.
                        DockLog.say("screen: ignored a screen-off notice from before this had settled")
                    } else {
                        // The user switched the screen off on purpose while this was showing:
                        // stay off until they unlock, replug or move the phone.
                        // Not when it went off at the unlock prompt for a tapped notification.
                        val atPrompt = unlockPromptRecent()
                        if (auto && started && !atPrompt) DockState.suppressed = true
                        if (atPrompt) DockState.dismissed = false
                        DockLog.say("screen: phone screen went off, wasShowing=$started, atUnlockPrompt=$atPrompt, closing")
                        DockState.standbyAlive = false
                        close(if (atPrompt) CLOSED_AT_PROMPT else CLOSED_POWER_BUTTON)
                    }
                }
            }
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        readIntent(intent)
        // Up next has its place from the start when the calendar may be read.
        planShown = demo || checkSelfPermission(Manifest.permission.READ_CALENDAR) == PackageManager.PERMISSION_GRANTED
        DockState.standbyAlive = true
        music = MusicControl(this) { if (!isFinishing && !isDestroyed) renderButtons() }
        torchId = Torch.cameraId(this)

        setShowWhenLocked(true)
        setTurnScreenOn(true)
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        bindLayout()
        window.decorView.viewTreeObserver.addOnPreDrawListener(sizeBeforeDraw)

        val filter = IntentFilter().apply {
            addAction(Intent.ACTION_TIME_TICK)
            addAction(Intent.ACTION_TIME_CHANGED)
            addAction(Intent.ACTION_TIMEZONE_CHANGED)
            addAction(Intent.ACTION_BATTERY_CHANGED)
            addAction(Intent.ACTION_SCREEN_OFF)
            addAction(Intent.ACTION_USER_PRESENT)
            addAction(AudioManager.RINGER_MODE_CHANGED_ACTION)
        }
        if (Build.VERSION.SDK_INT >= 33) {
            registerReceiver(receiver, filter, Context.RECEIVER_NOT_EXPORTED)
        } else {
            registerReceiver(receiver, filter)
        }
        receiverRegistered = true
        DockState.addListener(stateListener)
        try {
            for (key in arrayOf(LOCK_SHOW_NOTIFICATIONS, LOCK_SHOW_CONTENT)) {
                contentResolver.registerContentObserver(Settings.Secure.getUriFor(key), false, lockSettingsObserver)
            }
            observing = true
        } catch (_: Exception) {
        }

        // Android 13 and later deliver the back gesture here; older versions use onBackPressed.
        if (Build.VERSION.SDK_INT >= 33) {
            onBackInvokedDispatcher.registerOnBackInvokedCallback(OnBackInvokedDispatcher.PRIORITY_DEFAULT) {
                closeByUser()
            }
        }
    }

    private fun closeByUser() {
        DockState.dismissed = true
        close(CLOSED_LEFT)
    }

    /** Closes this screen. A showing that opened by itself gets one line in the log saying why. */
    private fun close(why: String) {
        if (auto && !closeLogged) {
            closeLogged = true
            CueLog.add(this, LogBook.CLOSED, why)
        }
        finish()
    }

    /** Writes "Opened: ..." into the log, once for a showing that opened by itself. */
    private fun noteOpened() {
        if (!auto || openLogged || !started) return
        openLogged = true
        CueLog.add(this, LogBook.OPENED, LogBook.opened(DockState.orientation, DockState.charging))
    }

    private fun readIntent(intent: Intent) {
        auto = intent.getBooleanExtra(EXTRA_AUTO, false)
        demo = intent.getBooleanExtra(EXTRA_DEMO, false)
        forcedOrient = intent.getStringExtra(EXTRA_ORIENT)
        manualRotation = false
        requestedOrientation = when (forcedOrient) {
            "landscape" -> ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE
            "portrait" -> ActivityInfo.SCREEN_ORIENTATION_PORTRAIT
            else -> ActivityInfo.SCREEN_ORIENTATION_FULL_SENSOR
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        readIntent(intent)
        shownAt = SystemClock.uptimeMillis()
        // darkCheck is not started again here: a screen that stayed dark is closed on time, so
        // that the listener's next try opens a fresh one.
        applyOptions()
        renderAll()
        noteOpened()
    }

    override fun onConfigurationChanged(newConfig: Configuration) {
        super.onConfigurationChanged(newConfig)
        bindLayout()
    }

    /**
     * The phone's unlock prompt, asked for by a tap on a notification ("Open app", or a line whose
     * text is hidden while the phone is locked), is up or went away only
     * moments ago. The screen going off then is the prompt timing out, not the user switching
     * this screen off. The phone withdraws the prompt as its screen goes off, which can be
     * noticed here just before the screen is seen to be off.
     */
    private fun unlockPromptRecent(): Boolean = waitingForUnlock ||
        (unlockEndedAt != 0L && SystemClock.uptimeMillis() - unlockEndedAt < UNLOCK_GRACE_MS)

    /** The unlock prompt went away and the phone is still locked. */
    private fun unlockNotDone(how: String) {
        if (!waitingForUnlock) return
        waitingForUnlock = false
        unlockEndedAt = SystemClock.uptimeMillis()
        DockState.dismissed = false
        DockLog.say("screen: the unlock prompt went away without an unlock ($how)")
    }

    /** On the display long enough that leaving it is the user's doing, not part of opening. */
    private fun settled(): Boolean = shownAt != 0L && SystemClock.uptimeMillis() - shownAt > SETTLE_MS

    override fun onStart() {
        super.onStart()
        started = true
        DockState.standbyVisible = true
        if (shownAt == 0L) shownAt = SystemClock.uptimeMillis()
        handler.removeCallbacks(lingerCheck)
        handler.removeCallbacks(darkCheck)
        handler.postDelayed(darkCheck, LINGER_MS)
        handler.removeCallbacks(tick)
        handler.post(tick)
        music.start()
        watchTorch(true)
        noteOpened()
    }

    override fun onResume() {
        super.onResume()
        hideSystemBars()
        applyOptions()
        renderAll()
        armAutoLock()
        if (DockState.testShowKeypad) {
            // Debug builds only (TestHook): the keypad on a screen with nothing hidden.
            DockState.testShowKeypad = false
            keypadForTest = true
            handler.postDelayed({ if (started && ReadingPin.isSet(Prefs.readPin(this))) openKeypad() }, 600)
        }
    }

    override fun onStop() {
        started = false
        stopReading()
        DockState.standbyVisible = false
        val screenOn = getSystemService(PowerManager::class.java)?.isInteractive == true
        val settled = settled()
        if (!settled && !isFinishing && !isChangingConfigurations) {
            handler.removeCallbacks(lingerCheck)
            handler.postDelayed(lingerCheck, LINGER_MS)
        }
        if (settled && !isFinishing && !isChangingConfigurations) {
            if (!screenOn && unlockPromptRecent()) {
                // The display went off at the phone's unlock prompt for a tapped notification:
                // nobody switched this screen off. Close without that mark and without "closed
                // by the user", so it opens again as after any lock.
                DockState.dismissed = false
                DockLog.say("screen: phone screen went off at the unlock prompt, closing")
                close(CLOSED_AT_PROMPT)
            } else if (!screenOn) {
                // This screen keeps the display on, so the display going off means the user
                // pressed the power button: stay off until they unlock, replug or move the phone.
                // Decided here rather than on the screen-off broadcast, which can arrive late.
                if (auto) DockState.suppressed = true
                DockLog.say("screen: switched off with the power button, closing")
                close(CLOSED_POWER_BUTTON)
            } else if (!waitingForUnlock) {
                // Left for another app or the home screen while the phone is in use: close rather
                // than linger in the background, so the next lock starts cleanly. Not while the
                // unlock prompt for a tapped notification is up.
                DockLog.say("screen: left while the phone is in use, closing")
                DockState.dismissed = true
                close(CLOSED_LEFT)
            }
        }
        handler.removeCallbacks(tick)
        handler.removeCallbacks(autoLockRunnable)
        handler.removeCallbacks(darkCheck)
        // The battery time limit only runs while this is on the display.
        handler.removeCallbacks(batteryTimeout)
        onBatteryTimer = false
        music.stop()
        watchTorch(false)
        super.onStop()
    }

    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        if (hasFocus) hideSystemBars()
        // Back on this screen with the phone still locked: the unlock prompt was closed, even if
        // the phone did not say so.
        if (hasFocus && waitingForUnlock &&
            getSystemService(KeyguardManager::class.java)?.isKeyguardLocked == true
        ) {
            unlockNotDone("back on this screen")
        }
    }

    @Deprecated("Deprecated in Java")
    override fun onBackPressed() {
        closeByUser()
    }

    override fun dispatchTouchEvent(ev: MotionEvent): Boolean {
        if (ev.actionMasked == MotionEvent.ACTION_DOWN) {
            armAutoLock()
            if (keypadOpen) armKeypad()
            if (stripMode != STRIP_NONE) {
                // A touch on the strip keeps it open; a touch anywhere else puts the buttons back.
                if (inside(strip, ev)) armStrip() else hideStrip()
            }
        }
        return super.dispatchTouchEvent(ev)
    }

    override fun onDestroy() {
        DockState.standbyAlive = false
        DockState.standbyVisible = false
        DockState.removeListener(stateListener)
        handler.removeCallbacksAndMessages(null)
        window.decorView.viewTreeObserver.let { if (it.isAlive) it.removeOnPreDrawListener(sizeBeforeDraw) }
        music.stop()
        watchTorch(false)
        // Lets the listener service stop the tilt sensor if it was only running for this screen.
        DockState.notifyChanged()
        if (receiverRegistered) {
            try {
                unregisterReceiver(receiver)
            } catch (_: Exception) {
            }
            receiverRegistered = false
        }
        if (observing) {
            try {
                contentResolver.unregisterContentObserver(lockSettingsObserver)
            } catch (_: Exception) {
            }
            observing = false
        }
        io.shutdown()
        super.onDestroy()
    }

    private fun hideSystemBars() {
        window.setDecorFitsSystemWindows(false)
        window.insetsController?.let {
            it.hide(WindowInsets.Type.systemBars())
            it.systemBarsBehavior = WindowInsetsController.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
        }
    }

    /**
     * From Android 15 the screen is drawn right across the camera cut-out, where older versions
     * kept the window clear of it. Pads the whole layout by the cut-out so nothing sits under it.
     */
    private fun keepClearOfCameraCutout(root: View) {
        root.setOnApplyWindowInsetsListener { view, insets ->
            val cut = insets.getInsets(WindowInsets.Type.displayCutout())
            view.setPadding(cut.left, cut.top, cut.right, cut.bottom)
            if (!landscape) {
                // Upright the content ends clear of where the phone's own buttons sit, although
                // they are hidden: with them at the bottom it ran close to the edge.
                val nav = insets.getInsetsIgnoringVisibility(WindowInsets.Type.navigationBars()).bottom
                val bottom = maxOf(dp(BOTTOM_DP), nav - cut.bottom)
                val inner = view.findViewById<View>(R.id.content)
                if (inner != null && inner.paddingBottom != bottom) {
                    inner.setPadding(inner.paddingLeft, inner.paddingTop, inner.paddingRight, bottom)
                }
                DockLog.say("layout: nav=$nav bottom=$bottom")
            }
            insets
        }
        root.requestApplyInsets()
    }

    /**
     * Width and height of the screen in dp without the navigation bar and the camera cut-out,
     * the same area on every Android version, so the clock and dial keep their size.
     */
    private fun usableSizeDp(): Pair<Float, Float> {
        val metrics = windowManager.currentWindowMetrics
        val insets = metrics.windowInsets.getInsetsIgnoringVisibility(
            WindowInsets.Type.navigationBars() or WindowInsets.Type.displayCutout()
        )
        val density = resources.displayMetrics.density
        val width = (metrics.bounds.width() - insets.left - insets.right) / density
        val height = (metrics.bounds.height() - insets.top - insets.bottom) / density
        return width to height
    }

    private fun dp(v: Float): Int = (v * resources.displayMetrics.density + 0.5f).toInt()

    // ---- Layout ----

    /** Inflates the layout for the current orientation and reconnects every view. */
    private fun bindLayout() {
        landscape = resources.configuration.orientation == Configuration.ORIENTATION_LANDSCAPE
        setContentView(R.layout.activity_standby)
        hideSystemBars()
        keepClearOfCameraCutout(findViewById(R.id.root))

        content = findViewById(R.id.content)
        panelTime = findViewById(R.id.panel_time)
        clockBlock = findViewById(R.id.clock_block)
        dateRow = findViewById(R.id.date_row)
        dateView = findViewById(R.id.date)
        secondCityView = findViewById(R.id.second_city)
        clockView = findViewById(R.id.clock)
        dialRow = findViewById(R.id.dial_row)
        analogClock = findViewById(R.id.analog_clock)
        localCity = findViewById(R.id.local_city)
        dayBar = findViewById(R.id.day_bar)
        dayBar.onTap = { x, near -> jumpFromBar(x, near) }
        jumpRow = null
        buttonArea = findViewById(R.id.button_area)
        buttonRow = findViewById(R.id.button_row)
        batteryRing = findViewById(R.id.battery_ring)
        strip = findViewById(R.id.strip)
        lists = findViewById(R.id.lists)
        secNow = findViewById(R.id.sec_now)
        nowCount = findViewById(R.id.now_count)
        nowMore = findViewById(R.id.now_more)
        nowScroll = findViewById(R.id.now_scroll)
        nowRows = findViewById(R.id.now_rows)
        secMail = findViewById(R.id.sec_mail)
        mailCount = findViewById(R.id.mail_count)
        mailMore = findViewById(R.id.mail_more)
        mailScroll = findViewById(R.id.mail_scroll)
        mailRows = findViewById(R.id.mail_rows)
        secNext = findViewById(R.id.sec_next)
        nextMore = findViewById(R.id.next_more)
        nextScroll = findViewById(R.id.next_scroll)
        eventsBox = findViewById(R.id.events)
        emptyView = findViewById(R.id.empty)
        // New views: nothing is sized or opened in them yet.
        sizedBlock = -1
        sizedWidth = -1
        sizedHeight = -1
        openRow = null
        openSection = -1
        revealOpen = openKey != null
        // A new layout has new views: the buttons are built again and any strip is gone.
        builtButtons = null
        buttonViews.clear()
        stripMode = STRIP_NONE
        stripPlay = null
        stripTime = null
        stripRound = null
        handler.removeCallbacks(stripTimeout)
        // Both sides start at the top: the lists run level with the clock column.
        panelTime.gravity = Gravity.TOP
        lists.gravity = Gravity.TOP
        touchShield = findViewById(R.id.touch_shield)
        keypad = findViewById(R.id.keypad)
        // A new layout has no keypad open.
        keypadOpen = false
        keypadDots = null
        keypadNote = null
        pinEntry.setLength(0)
        handler.removeCallbacks(keypadTimeout)
        lockHint = findViewById(R.id.lock_hint)
        rotateButton = findViewById(R.id.rotate_button)
        clockView.typeface = displayFace

        rotateButton.setOnClickListener { turnByHand() }

        // The padlock is the last circle of the button row, which lies under the shield: a touch
        // on the padlock goes through to it, any other touch stops at the shield.
        touchShield.setOnTouchListener { _, event ->
            if (inside(lockButton, event)) {
                false
            } else {
                if (event.actionMasked == MotionEvent.ACTION_UP) showHint(HINT_LOCKED)
                true
            }
        }
        buildButtons(Prefs.buttons(this))
        setLocked(locked)

        shiftIndex = 0
        applyOptions()
        renderAll()
    }

    /** How many rows of events Up next shows: fewer sideways, where the clock needs the height. */
    private fun nextRows(): Int = if (landscape) 2 else if (usableSizeDp().second >= 760f) 3 else 2

    /** The height of Up next as a whole, in dp: nothing when the calendar may not be read. */
    private fun upNextDp(): Float = if (planShown) UP_NEXT_DP + nextRows() * (LINE_DP + 1f) else 0f

    /**
     * The height left for the clock, in dp. It does not depend on the clock style or on the
     * timer, so the button row and Up next under it never move.
     */
    private fun clockBlockDp(): Float {
        // Once laid out, the block says how tall it is.
        if (clockBlock.height > 0) return clockBlock.height / resources.displayMetrics.density
        val heightDp = usableSizeDp().second
        return if (landscape) {
            // About the whole height, less the padding of the screen, the button row and Up next.
            (heightDp - 48f - BUTTON_AREA_DP - upNextDp()).coerceAtLeast(90f)
        } else {
            uprightBlockDp()
        }
    }

    /** Upright the clock block has a set share of the height. */
    private fun uprightBlockDp(): Float = (usableSizeDp().second * 0.27f).coerceIn(150f, 260f)

    /** Shows the pieces that match the chosen clock style and gives each block its height. */
    private fun applyOptions() {
        val analog = Prefs.analogClock(this)
        val zone = Prefs.secondZone(this)
        dateRow.visibility = if (analog) View.GONE else View.VISIBLE
        clockView.visibility = if (analog) View.GONE else View.VISIBLE
        dialRow.visibility = if (analog) View.VISIBLE else View.GONE
        // The city under the dial.
        localCity.visibility = if (analog) View.VISIBLE else View.GONE
        analogClock.secondZoneId = zone

        // Sideways the block takes what the button row and Up next, at the bottom, leave of the
        // height; upright it has a set height. Either way it does not depend on the clock style.
        val blockParams = clockBlock.layoutParams as LinearLayout.LayoutParams
        val blockHeight = if (landscape) 0 else dp(uprightBlockDp())
        val blockWeight = if (landscape) 1f else 0f
        // Upright the digital clock sits at the top of its block, close under the camera, and
        // the room it does not need is left under the digits; the dial fills the block anyway.
        clockBlock.gravity = if (landscape || analog) Gravity.CENTER_VERTICAL else Gravity.TOP
        if (blockParams.height != blockHeight || blockParams.weight != blockWeight) {
            blockParams.height = blockHeight
            blockParams.weight = blockWeight
            clockBlock.layoutParams = blockParams
        }
        // The dial takes the block, less its caption.
        val dialParams = dialRow.layoutParams as LinearLayout.LayoutParams
        if (dialParams.height != 0 || dialParams.weight != 1f) {
            dialParams.height = 0
            dialParams.weight = 1f
            dialRow.layoutParams = dialParams
        }
        secNext.visibility = if (planShown) View.VISIBLE else View.GONE
        val nextParams = nextScroll.layoutParams
        val nextHeight = nextRows() * rowHeight()
        if (nextParams.height != nextHeight) {
            nextParams.height = nextHeight
            nextScroll.layoutParams = nextParams
        }

        clockDigits = 0
        sizeClock()
        localCity.text = TimeUtil.cityLabel(TimeZone.getDefault().id)

        val buttons = Prefs.buttons(this)
        if (buttons != builtButtons) buildButtons(buttons)
        renderButtons()
    }

    private fun clockText(): String =
        SimpleDateFormat(timePattern(false), Locale.getDefault()).format(Date())

    /**
     * The digital clock is as wide as its column (the whole width upright, the clock side
     * sideways) and no taller than its block allows under the date.
     */
    private fun sizeClock() {
        val digits = clockText().length
        if (digits == clockDigits) return
        clockDigits = digits
        val widthDp = usableSizeDp().first
        val columnDp = if (landscape) (widthDp - 64f - 28f) * 0.46f else widthDp - 56f
        // Sized for the widest digits, so the clock does not change size from minute to minute.
        val probe = TextPaint(clockView.paint)
        probe.textSize = 100f
        val per100 = probe.measureText(if (digits <= 4) "0:00" else "00:00")
        var clockDp = if (per100 > 0f) columnDp * 100f / per100 * 0.97f else 120f
        clockDp = minOf(clockDp, (clockBlockDp() - DATE_ROW_DP) / 1.14f)
        clockView.setTextSize(TypedValue.COMPLEX_UNIT_DIP, clockDp.coerceIn(40f, 220f))
    }

    /** Lying flat the phone cannot tell which way is up, so the layout is turned by hand. */
    private fun turnByHand() {
        manualRotation = true
        requestedOrientation = if (landscape) {
            ActivityInfo.SCREEN_ORIENTATION_PORTRAIT
        } else {
            ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE
        }
    }

    /**
     * The rotate button only shows when the tilt sensor cannot tell how the phone is turned.
     * Sideways it sits in the top corner; upright it is a circle of the button row, so that the
     * screen can start right under the camera.
     */
    private fun updateRotateButton() {
        val o = DockState.orientation
        val known = o == OrientationClassifier.LANDSCAPE || o == OrientationClassifier.UPRIGHT
        if (known && manualRotation && forcedOrient == null) {
            // Standing again: go back to following the phone.
            manualRotation = false
            requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_FULL_SENSOR
        }
        val needed = !(known || forcedOrient != null)
        rotateButton.visibility = if (needed && landscape) View.VISIBLE else View.GONE
        rowRotate?.visibility = if (needed && !landscape) View.VISIBLE else View.GONE
        fitButtonRow()
    }

    /**
     * The circles of the button row stand 6dp apart. With the eye and the rotate button both
     * showing there can be seven of them, more than a narrow screen holds: they then move closer.
     */
    private fun fitButtonRow() {
        val shown = (0 until buttonRow.childCount).map { buttonRow.getChildAt(it) }
            .filter { it.visibility != View.GONE }
        if (shown.size < 2) return
        val widthDp = usableSizeDp().first
        val roomDp = if (landscape) (widthDp - 64f - 28f) * 0.46f else widthDp - 56f
        val gapDp = ((roomDp - 48f * shown.size) / (shown.size - 1)).coerceIn(-4f, 6f)
        val gap = (gapDp * resources.displayMetrics.density).toInt()
        for ((i, view) in shown.withIndex()) {
            val params = view.layoutParams as LinearLayout.LayoutParams
            val want = if (i == 0) 0 else gap
            if (params.marginStart != want) {
                params.marginStart = want
                view.layoutParams = params
            }
        }
    }

    /** Off the charger, an automatic session ends after the time set in the options. */
    private fun updateBatteryTimer() {
        val wanted = started && auto && !DockState.charging
        if (wanted == onBatteryTimer) return
        onBatteryTimer = wanted
        handler.removeCallbacks(batteryTimeout)
        if (wanted) {
            handler.postDelayed(batteryTimeout, Prefs.batteryMinutes(this).coerceIn(1, 600) * 60_000L)
        }
    }

    private fun renderAll() {
        updateRotateButton()
        updateBatteryTimer()
        updateClock()
        lastBattery?.let { updateBattery(it) }
        loadEvents()
        renderLists()
        renderTimer()
        renderButtons()
    }

    private fun onStateChanged() {
        if (isFinishing || isDestroyed) return
        if (auto && DockState.pickedUp) {
            DockState.pickedUp = false
            DockLog.say("screen: phone picked up, closing")
            close("picked up")
            return
        }
        if (auto && !DockState.mayShow(this)) {
            DockLog.say("screen: no longer resting on a charger or stand (charging=${DockState.charging}, orientation=${DockState.orientation}), closing")
            close("no longer on a charger or stand")
            return
        }
        updateRotateButton()
        updateBatteryTimer()
        if (!music.allowed && DockState.listenerConnected && started) music.start()
        renderLists()
        renderTimer()
        renderButtons()
    }

    // ---- Time, date, second city ----

    private fun timePattern(withMarker: Boolean): String =
        if (DateFormat.is24HourFormat(this)) "HH:mm" else if (withMarker) "h:mm a" else "h:mm"

    private fun timeOf(millis: Long, zone: TimeZone? = null): String {
        val fmt = SimpleDateFormat(timePattern(true), Locale.getDefault())
        if (zone != null) fmt.timeZone = zone
        return fmt.format(Date(millis))
    }

    private fun updateClock() {
        val now = Date()
        clockView.text = clockText()
        sizeClock()
        dateView.text = SimpleDateFormat("EEEE d MMMM", Locale.getDefault()).format(now)
        val zoneId = Prefs.secondZone(this)
        if (zoneId == null) {
            secondCityView.visibility = View.GONE
        } else {
            val label = TimeUtil.cityLabel(zoneId)
            val text = SpannableStringBuilder("$label ${timeOf(now.time, TimeZone.getTimeZone(zoneId))}")
            text.setSpan(
                ForegroundColorSpan(getColor(R.color.text_3)), 0, label.length,
                Spanned.SPAN_EXCLUSIVE_EXCLUSIVE
            )
            secondCityView.text = text
            secondCityView.visibility = View.VISIBLE
        }
        analogClock.invalidate()
    }

    private fun updateBattery(intent: Intent) {
        val level = intent.getIntExtra(BatteryManager.EXTRA_LEVEL, -1)
        val scale = intent.getIntExtra(BatteryManager.EXTRA_SCALE, 100)
        val pct = if (level >= 0 && scale > 0) level * 100 / scale else -1
        val plugged = intent.getIntExtra(BatteryManager.EXTRA_PLUGGED, 0) != 0
        if (auto && !plugged && pct in 0 until DockListenerService.MIN_BATTERY_PERCENT) {
            // Too little battery left to keep the screen on.
            DockLog.say("screen: battery below the limit, closing")
            DockState.suppressed = true
            close("the battery was below ${DockListenerService.MIN_BATTERY_PERCENT}%")
            return
        }
        batteryRing.set(pct, plugged)
    }

    // ---- Up next ----

    private fun loadEvents() {
        val now = System.currentTimeMillis()
        val dayStart = DayPlan.dayStart(now, TimeZone.getDefault())
        if (demo) {
            // An event under way, and others through the day.
            val sample = arrayListOf<PlanEvent>()
            if (!DemoData.quiet) sample.add(PlanEvent(now - 36 * 60_000L, now + 24 * 60_000L, "Budget review with finance"))
            sample.addAll(listOf(
                PlanEvent(now + 94 * 60_000L, now + 154 * 60_000L, "Dinner with family"),
                PlanEvent(now + 244 * 60_000L, now + 304 * 60_000L, "Badminton with Marcus"),
                PlanEvent(now + 17 * 3_600_000L, now + 17 * 3_600_000L + 900_000L, "Team stand-up")
            ))
            if (DemoData.busy) {
                sample.add(PlanEvent(now + 19 * 3_600_000L, now + 20 * 3_600_000L, "Call with the accountant"))
                sample.add(PlanEvent(now + 22 * 3_600_000L, now + 23 * 3_600_000L, "Dentist"))
                sample.add(PlanEvent(now + 26 * 3_600_000L, now + 27 * 3_600_000L, "Lunch with Wei Ling"))
                sample.add(PlanEvent(now + 41 * 3_600_000L, now + 42 * 3_600_000L, "Car servicing"))
                sample.add(PlanEvent(now + 46 * 3_600_000L, now + 47 * 3_600_000L, "Parents visiting"))
                // An all-day event of today, kept from midnight to midnight in UTC as the calendar does.
                val utcDay = dayStart + TimeZone.getDefault().getOffset(dayStart)
                sample.add(PlanEvent(utcDay, utcDay + DayPlan.DAY_MS, "School holiday", true))
            }
            showPlan(sample, true)
            return
        }
        if (checkSelfPermission(Manifest.permission.READ_CALENDAR) != PackageManager.PERMISSION_GRANTED) {
            showPlan(emptyList(), false)
            return
        }
        if (io.isShutdown) return
        io.execute {
            val found = ArrayList<PlanEvent>()
            try {
                // From the start of today, for the day bar, to a week ahead. Only from calendars
                // set to show in the phone's calendar app: one switched off there is left out here
                // too, although the phone still keeps its events.
                val builder = CalendarContract.Instances.CONTENT_URI.buildUpon()
                ContentUris.appendId(builder, dayStart)
                ContentUris.appendId(builder, now + 7L * 24 * 60 * 60 * 1000)
                contentResolver.query(
                    builder.build(),
                    arrayOf(
                        CalendarContract.Instances.TITLE, CalendarContract.Instances.BEGIN,
                        CalendarContract.Instances.END, CalendarContract.Instances.ALL_DAY
                    ),
                    "${CalendarContract.Instances.VISIBLE} = 1", null,
                    "${CalendarContract.Instances.BEGIN} ASC"
                )?.use { c ->
                    while (c.moveToNext() && found.size < MAX_INSTANCES) {
                        val title = c.getString(0)?.trim().orEmpty().ifEmpty { "Untitled event" }
                        found.add(PlanEvent(c.getLong(1), c.getLong(2), title, c.getInt(3) != 0))
                    }
                }
            } catch (_: Exception) {
            }
            handler.post {
                if (isFinishing || isDestroyed) return@post
                showPlan(found, true)
            }
        }
    }

    private fun showPlan(found: List<PlanEvent>, shown: Boolean) {
        planEvents = found
        if (shown != planShown) {
            // Up next came or went: the clock block changes with it.
            planShown = shown
            applyOptions()
        }
        renderEvents()
    }

    /** The day bar and the rows of Up next: what is under way first, then what is coming. */
    private fun renderEvents() {
        eventsBox.removeAllViews()
        jumpRow = null
        if (!planShown) {
            nextCount = 0
            return
        }
        val zone = TimeZone.getDefault()
        val now = System.currentTimeMillis()
        val dayStart = DayPlan.dayStart(now, zone)
        val today = DayPlan.today(planEvents, dayStart)
        val (from, to) = DayPlan.range(dayStart, today)
        val marks = DayPlan.marks(today, from, to, now, dayBar.minMark())
        // The line for now is red while an event is under way, and white otherwise.
        val underWay = planEvents.any { !it.allDay && it.begin <= now && now < it.end }
        dayBar.set(DayPlan.fraction(now, from, to), marks, underWay)
        if (BuildConfig.DEBUG) {
            // For the emulator tests, which cannot see what is drawn: where now and the marks are.
            val later = marks.filter { it.state == DayPlan.LATER }
                .joinToString(",") { String.format(Locale.US, "%.3f", (it.from + it.to) / 2f) }
            DockLog.say(
                String.format(
                    Locale.US, "bar: now=%.3f later=[%s] line=%s",
                    DayPlan.fraction(now, from, to), later, if (underWay) "red" else "white"
                )
            )
        }

        planRows = DayPlan.rows(planEvents, now, dayStart, zone, MAX_EVENTS)
        nextCount = maxOf(planRows.size, 1)
        val inflater = LayoutInflater.from(this)
        if (planRows.isEmpty()) {
            // The place is kept, so that nothing moves when an event turns up.
            val row = inflater.inflate(R.layout.item_event, eventsBox, false)
            row.findViewById<View>(R.id.event_time).visibility = View.GONE
            val title = row.findViewById<TextView>(R.id.event_title)
            title.text = "Nothing in the next 7 days"
            title.setTextColor(getColor(R.color.text_3))
            row.findViewById<View>(R.id.divider).visibility = View.INVISIBLE
            eventsBox.addView(row)
        }
        val firstComing = planRows.indexOfFirst { it.kind == DayPlan.COMING }
        for ((index, entry) in planRows.withIndex()) {
            val event = entry.event
            val row = inflater.inflate(R.layout.item_event, eventsBox, false)
            val time = row.findViewById<TextView>(R.id.event_time)
            val title = row.findViewById<TextView>(R.id.event_title)
            when (entry.kind) {
                DayPlan.UNDER_WAY -> {
                    // No time for it: what matters is how long it still runs.
                    time.visibility = View.GONE
                    title.text = event.title
                    title.typeface = displayFace
                    // Red marks what is happening now: the icon and the title, as on a live line.
                    title.setTextColor(getColor(R.color.live_text))
                    row.findViewById<ImageView>(R.id.event_icon).setColorFilter(getColor(R.color.live))
                    row.findViewById<View>(R.id.event_badge).setBackgroundResource(R.drawable.icon_bg_live)
                    val left = row.findViewById<TextView>(R.id.event_left)
                    left.text = DayPlan.leftText(event.end, now)
                    left.visibility = View.VISIBLE
                    row.contentDescription = "${event.title}, under way, ${left.text}"
                }
                DayPlan.ALL_DAY -> {
                    time.text = "All day"
                    title.text = event.title
                }
                else -> {
                    time.text = timeOf(event.begin)
                    val tag = TimeUtil.dayTag(now, event.begin, zone, Locale.getDefault())
                    if (tag.isEmpty()) {
                        title.text = event.title
                    } else {
                        val text = SpannableStringBuilder("${event.title}  $tag")
                        text.setSpan(
                            ForegroundColorSpan(getColor(R.color.text_3)),
                            event.title.length, text.length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE
                        )
                        title.text = text
                    }
                    if (index == firstComing) {
                        time.setTextColor(getColor(R.color.accent))
                        title.setTextColor(getColor(R.color.text))
                    }
                }
            }
            if (index == planRows.size - 1) row.findViewById<View>(R.id.divider).visibility = View.INVISIBLE
            eventsBox.addView(row)
        }
        nextMore.text = Sections.moreLabel(Sections.hidden(nextCount, rowHeight(), nextRows() * rowHeight()))
        updateNextInset()
    }

    /**
     * A tap on the day bar: Up next scrolls to the event the tap picked (the one under way, or
     * the next, for a tap on the line for now), and that row is lit for a moment.
     */
    private fun jumpFromBar(x: Float, near: Float) {
        if (!planShown) return
        val zone = TimeZone.getDefault()
        val now = System.currentTimeMillis()
        val dayStart = DayPlan.dayStart(now, zone)
        val (from, to) = DayPlan.range(dayStart, DayPlan.today(planEvents, dayStart))
        val picked = DayPlan.pick(planEvents, dayStart, from, to, now, x, near)
        val index = if (picked == null) -1 else planRows.indexOfFirst { it.event == picked }
        DockLog.say(String.format(Locale.US, "bar: tap at %.3f, row %d", x, index))
        val row = if (index >= 0) eventsBox.getChildAt(index) else null
        if (row == null) return
        nextScroll.smoothScrollTo(0, row.top)
        handler.removeCallbacks(endJumpLight)
        jumpRow?.background = null
        val light = GradientDrawable()
        light.setColor(getColor(R.color.jump_row))
        light.cornerRadius = dp(8f).toFloat()
        row.background = light
        jumpRow = row
        handler.postDelayed(endJumpLight, maxOf(JUMP_LIGHT_MS, DockState.hintMs))
    }

    /**
     * Sideways the rotate button, when it shows, sits over the right end of the top heading of
     * the lists side: that heading's "N more" stops short of it.
     */
    private fun updateNextInset() {
        val inset = if (landscape && rotateButton.visibility == View.VISIBLE) dp(36f) else 0
        val top = sectionCounts.indexOfFirst { it > 0 }
        val mores = arrayOf(nowMore, mailMore)
        for (i in mores.indices) {
            val params = mores[i].layoutParams as ViewGroup.MarginLayoutParams
            val end = if (i == top) inset else 0
            if (params.marginEnd != end) {
                params.marginEnd = end
                mores[i].layoutParams = params
            }
        }
    }

    /** Nudges the layout a few pixels each minute so a static image does not rest on the same OLED pixels. */
    private fun shiftPixels() {
        val d = resources.displayMetrics.density
        shiftIndex = (shiftIndex + 1) % SHIFTS.size
        content.translationX = SHIFTS[shiftIndex][0] * d
        content.translationY = SHIFTS[shiftIndex][1] * d
    }

    // ---- The timer, which lives in its button ----

    private fun timerChosen(): Boolean = ButtonChoice.TIMER in Prefs.buttons(this)

    /** Brings the Timer button, and its strip when open, in line with the session. */
    private fun renderTimer() {
        val view = buttonViews[ButtonChoice.TIMER] as? TimerRingView ?: return
        val cfg = Pomodoro.config(this)
        val state = Pomodoro.sync(this)
        val now = System.currentTimeMillis()
        val mode = when {
            PomodoroEngine.idle(state, cfg) -> TimerRingView.IDLE
            state.running -> TimerRingView.RUNNING
            else -> TimerRingView.PAUSED
        }
        view.set(
            mode, PomodoroEngine.fraction(state, cfg, now), PomodoroEngine.minutesLeft(state, now),
            state.mode != PomodoroEngine.FOCUS
        )
        stripTime?.text = TimeUtil.mmss(PomodoroEngine.remaining(state, now))
        stripRound?.text = "Round ${PomodoroEngine.round(state, cfg)} of ${cfg.rounds.coerceAtLeast(1)}"

        // The button pulses once when a stage has just ended.
        val pulse = DockState.pomodoroPulseAt
        if (pulse != lastPulse && SystemClock.uptimeMillis() - pulse < 5000) {
            lastPulse = pulse
            view.animate().cancel()
            view.alpha = 1f
            view.animate().alpha(0.25f).setDuration(350).withEndAction {
                view.animate().alpha(1f).setDuration(350).withEndAction {
                    view.animate().alpha(0.25f).setDuration(350).withEndAction {
                        view.animate().alpha(1f).setDuration(350).start()
                    }.start()
                }.start()
            }.start()
        }
    }

    // ---- Touch lock ----

    private fun setLocked(value: Boolean) {
        locked = value
        // A strip has no padlock in it: the button row comes back first.
        if (value && stripMode != STRIP_NONE) hideStrip()
        if (value && keypadOpen) closeKeypad()
        touchShield.visibility = if (value) View.VISIBLE else View.GONE
        styleButton(
            lockButton, if (value) R.drawable.ic_lock else R.drawable.ic_lock_open, value, true,
            if (value) "Touches locked. Hold to unlock" else "Lock touches"
        )
        if (!value) {
            lockHint.visibility = View.INVISIBLE
            armAutoLock()
        }
    }

    /**
     * A short message just above the button row: how to unlock, what a button switched to, or
     * that the phone refused it.
     */
    private fun showHint(text: String) {
        lockHint.text = text
        lockHint.visibility = View.VISIBLE
        placeHint()
        handler.removeCallbacks(hideHint)
        handler.postDelayed(hideHint, DockState.hintMs)
    }

    /** Centres the hint on the button row, just above it, and keeps it on the screen. */
    private fun placeHint() {
        val root = lockHint.parent as? View ?: return
        if (root.width <= 0 || root.height <= 0) return
        lockHint.measure(
            View.MeasureSpec.makeMeasureSpec(root.width, View.MeasureSpec.AT_MOST),
            View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED)
        )
        val area = IntArray(2)
        val origin = IntArray(2)
        buttonArea.getLocationInWindow(area)
        root.getLocationInWindow(origin)
        val edge = dp(8f)
        val width = lockHint.measuredWidth
        val x = area[0] - origin[0] + (buttonArea.width - width) / 2
        val y = area[1] - origin[1] - lockHint.measuredHeight - dp(6f)
        lockHint.x = x.coerceIn(edge, maxOf(edge, root.width - width - edge)).toFloat()
        lockHint.y = y.coerceAtLeast(edge).toFloat()
    }

    /** The phone did not do what a button asked: say so, and keep it in the log. */
    private fun refused(button: String) {
        showHint(HINT_REFUSED)
        DockLog.say("button: $button, the phone did not allow that")
        CueLog.add(this, LogBook.BUTTON, "$button: the phone did not allow that")
    }

    private fun armAutoLock() {
        handler.removeCallbacks(autoLockRunnable)
        if (Prefs.autoLock(this) && !locked) handler.postDelayed(autoLockRunnable, AUTO_LOCK_MS)
    }

    // ---- Buttons under the clock ----

    private fun buildButtons(chosen: List<String>) {
        hideStrip()
        // The battery circle comes first and stays; the chosen buttons and the padlock follow it.
        while (buttonRow.childCount > 1) buttonRow.removeViewAt(buttonRow.childCount - 1)
        buttonViews.clear()
        for (id in chosen) {
            val button: View
            if (id == ButtonChoice.TIMER) {
                // The timer draws itself: an outline, or a ring with the minutes left.
                button = TimerRingView(this)
            } else {
                val image = ImageView(this)
                image.scaleType = ImageView.ScaleType.CENTER_INSIDE
                val pad = dp(14f)
                image.setPadding(pad, pad, pad, pad)
                button = image
            }
            button.isClickable = true
            button.setOnClickListener { onButton(id) }
            if (id == ButtonChoice.MUSIC || id == ButtonChoice.TIMER) {
                button.setOnLongClickListener {
                    showStrip(if (id == ButtonChoice.MUSIC) STRIP_MUSIC else STRIP_TIMER)
                    true
                }
            }
            val params = LinearLayout.LayoutParams(dp(48f), dp(48f))
            params.marginStart = dp(6f)
            buttonRow.addView(button, params)
            buttonViews[id] = button
        }
        // The eye comes before the padlock, and only shows while something is hidden (updateEye).
        val eye = ImageView(this)
        eye.id = R.id.eye_button
        eye.scaleType = ImageView.ScaleType.CENTER_INSIDE
        val eyePad = dp(14f)
        eye.setPadding(eyePad, eyePad, eyePad, eyePad)
        eye.isClickable = true
        eye.setOnClickListener { onEye() }
        val eyeParams = LinearLayout.LayoutParams(dp(48f), dp(48f))
        eyeParams.marginStart = dp(6f)
        buttonRow.addView(eye, eyeParams)
        eyeButton = eye
        // The rotate button, upright only and only while it is needed (updateRotateButton).
        val rotate = ImageView(this)
        rotate.id = R.id.rotate_row
        rotate.scaleType = ImageView.ScaleType.CENTER_INSIDE
        rotate.setPadding(eyePad, eyePad, eyePad, eyePad)
        rotate.isClickable = true
        rotate.setOnClickListener { turnByHand() }
        rotate.visibility = View.GONE
        styleButton(rotate, R.drawable.ic_rotate, false, true, "Rotate layout")
        val rotateParams = LinearLayout.LayoutParams(dp(48f), dp(48f))
        rotateParams.marginStart = dp(6f)
        buttonRow.addView(rotate, rotateParams)
        rowRotate = rotate
        updateEye()
        // The padlock is always the last circle: a tap locks touches, a hold unlocks them.
        val lock = ImageView(this)
        lock.id = R.id.lock_button
        lock.scaleType = ImageView.ScaleType.CENTER_INSIDE
        val lockPad = dp(14f)
        lock.setPadding(lockPad, lockPad, lockPad, lockPad)
        lock.isClickable = true
        lock.setOnClickListener {
            if (locked) showHint(HINT_LOCKED) else setLocked(true)
        }
        lock.setOnLongClickListener {
            if (locked) setLocked(false)
            true
        }
        val lockParams = LinearLayout.LayoutParams(dp(48f), dp(48f))
        lockParams.marginStart = dp(6f)
        buttonRow.addView(lock, lockParams)
        lockButton = lock
        builtButtons = chosen
        setLocked(locked)
        updateRotateButton()
    }

    private fun styleButton(view: ImageView, icon: Int, on: Boolean, enabled: Boolean, description: String) {
        view.setImageResource(icon)
        view.setBackgroundResource(if (on) R.drawable.btn_on else R.drawable.btn_off)
        view.imageTintList = ColorStateList.valueOf(if (on) 0xFF000000.toInt() else getColor(R.color.text))
        view.alpha = if (enabled) 1f else 0.4f
        view.contentDescription = description
    }

    private fun ringerMode(): Int = try {
        getSystemService(AudioManager::class.java)?.ringerMode ?: AudioManager.RINGER_MODE_NORMAL
    } catch (_: Exception) {
        AudioManager.RINGER_MODE_NORMAL
    }

    /** Brings every button in line with what it controls. */
    private fun renderButtons() {
        renderTimer()
        for ((id, button) in buttonViews) {
            val view = button as? ImageView ?: continue
            when (id) {
                ButtonChoice.MUSIC -> {
                    val playing = music.playing
                    styleButton(
                        view, if (playing) R.drawable.ic_pause else R.drawable.ic_play, playing, music.allowed,
                        if (playing) "Music, playing. Hold for more" else "Music, paused. Hold for more"
                    )
                }
                ButtonChoice.SOUND -> when (ringerMode()) {
                    AudioManager.RINGER_MODE_VIBRATE ->
                        styleButton(view, R.drawable.ic_vibrate, false, true, "Sound mode: vibrate")
                    AudioManager.RINGER_MODE_SILENT ->
                        styleButton(view, R.drawable.ic_mute, false, true, "Sound mode: mute")
                    else -> styleButton(view, R.drawable.ic_sound, false, true, "Sound mode: sound")
                }
                ButtonChoice.DND -> {
                    val on = DockState.readDnd?.invoke() == true
                    styleButton(
                        view, R.drawable.ic_dnd, on, DockState.setDnd != null,
                        if (on) "Do not disturb, on" else "Do not disturb, off"
                    )
                }
                ButtonChoice.TORCH -> styleButton(
                    view, R.drawable.ic_torch, torchOn, torchId != null,
                    if (torchOn) "Torch, on" else "Torch, off"
                )
                ButtonChoice.PAUSE -> styleButton(view, R.drawable.ic_pause_cues, false, true, "Pause Cues")
            }
        }
        stripPlay?.let {
            val playing = music.playing
            it.setImageResource(if (playing) R.drawable.ic_pause else R.drawable.ic_play)
            it.contentDescription = if (playing) "Pause" else "Play"
        }
    }

    private fun onButton(id: String) {
        when (id) {
            ButtonChoice.MUSIC -> music.playPause()
            ButtonChoice.SOUND -> stepSoundMode()
            ButtonChoice.DND -> toggleDnd()
            ButtonChoice.TORCH -> {
                val camera = torchId
                if (camera == null || !Torch.set(this, camera, !torchOn)) refused(ButtonChoice.label(id))
            }
            // Starts the session, or pauses and resumes it. Holding the button gives the rest.
            ButtonChoice.TIMER -> Pomodoro.toggle(this)
            ButtonChoice.PAUSE -> showStrip(STRIP_PAUSE)
        }
        renderButtons()
    }

    private fun soundName(mode: Int): String = when (mode) {
        AudioManager.RINGER_MODE_VIBRATE -> "Vibrate"
        AudioManager.RINGER_MODE_SILENT -> "Mute"
        else -> "Sound"
    }

    /**
     * Sound, then vibrate, then mute, then sound again. What the phone made of it is read back a
     * moment later (soundCheck) and named in a hint, so that every tap is seen to do something.
     */
    private fun stepSoundMode() {
        handler.removeCallbacks(soundCheck)
        try {
            val audio = getSystemService(AudioManager::class.java)
            if (audio == null) {
                refused(ButtonChoice.label(ButtonChoice.SOUND))
                return
            }
            soundBefore = audio.ringerMode
            soundWanted = when (soundBefore) {
                AudioManager.RINGER_MODE_NORMAL -> AudioManager.RINGER_MODE_VIBRATE
                AudioManager.RINGER_MODE_VIBRATE -> AudioManager.RINGER_MODE_SILENT
                else -> AudioManager.RINGER_MODE_NORMAL
            }
            audio.ringerMode = soundWanted
        } catch (e: Exception) {
            // Some phones only let an app with do not disturb access switch to or from mute.
            DockLog.say("button: sound mode refused, $e")
            refused(ButtonChoice.label(ButtonChoice.SOUND))
            return
        }
        handler.postDelayed(soundCheck, CHECK_SOUND_MS)
    }

    private fun toggleDnd() {
        val set = DockState.setDnd
        if (set == null) {
            showHint("Switch on notification access first")
            return
        }
        handler.removeCallbacks(dndCheck)
        dndWanted = DockState.readDnd?.invoke() != true
        val accepted = set(dndWanted)
        DockLog.say("button: do not disturb asked ${if (dndWanted) "on" else "off"}, accepted=$accepted")
        if (!accepted) {
            refused(ButtonChoice.label(ButtonChoice.DND))
            return
        }
        handler.postDelayed(dndCheck, CHECK_DND_MS)
    }

    private fun watchTorch(on: Boolean) {
        if (on == torchWatched) return
        try {
            val manager = getSystemService(CameraManager::class.java) ?: return
            if (on) manager.registerTorchCallback(torchCallback, handler) else manager.unregisterTorchCallback(torchCallback)
            torchWatched = on
        } catch (_: Exception) {
        }
    }

    // ---- Strips: the button row turned into music controls, the timer's details or the pause choices ----

    private fun inside(view: View, ev: MotionEvent): Boolean {
        val at = IntArray(2)
        view.getLocationOnScreen(at)
        return ev.rawX >= at[0] && ev.rawX < at[0] + view.width &&
            ev.rawY >= at[1] && ev.rawY < at[1] + view.height
    }

    private fun armStrip() {
        handler.removeCallbacks(stripTimeout)
        handler.postDelayed(stripTimeout, DockState.stripMs)
    }

    private fun hideStrip() {
        if (stripMode != STRIP_NONE) DockLog.say("strip: hidden")
        handler.removeCallbacks(stripTimeout)
        stripMode = STRIP_NONE
        stripPlay = null
        stripTime = null
        stripRound = null
        strip.visibility = View.GONE
        strip.removeAllViews()
        buttonRow.visibility = View.VISIBLE
    }

    private fun showStrip(mode: Int) {
        strip.removeAllViews()
        stripPlay = null
        stripTime = null
        stripRound = null
        if (mode == STRIP_MUSIC) {
            stripIcon(R.drawable.ic_prev, "Previous") { music.previous() }
            val play = stripIcon(R.drawable.ic_play, "Play") { music.playPause() }
            play.setBackgroundResource(R.drawable.btn_on)
            play.imageTintList = ColorStateList.valueOf(0xFF000000.toInt())
            stripPlay = play
            stripIcon(R.drawable.ic_next, "Next") { music.next() }
            stripDivider()
            stripIcon(R.drawable.ic_vol_down, "Quieter") { music.volume(false) }
            stripIcon(R.drawable.ic_vol_up, "Louder") { music.volume(true) }
            stripDivider()
            stripIcon(R.drawable.ic_close, "Close") { hideStrip() }
        } else if (mode == STRIP_TIMER) {
            // The exact time left, the round, and what a tap on the button cannot do.
            val time = stripLabel("", 16f, getColor(R.color.text))
            time.fontFeatureSettings = "tnum"
            stripTime = time
            stripRound = stripLabel("", 12.5f, getColor(R.color.text_2))
            stripWord("Skip", false) { Pomodoro.skip(this) }
            stripWord("Reset", false) { Pomodoro.resetAll(this) }
            stripIcon(R.drawable.ic_close, "Close") { hideStrip() }
        } else {
            val label = stripLabel("Pause Cues", 13f, getColor(R.color.text_2))
            for (choice in PauseRules.CHOICES) stripWord(choice, false, compact = true) { pauseCues(choice) }
            stripIcon(R.drawable.ic_close, "Close") { hideStrip() }
            // On a narrow clock side the choices matter more than their label.
            strip.measure(
                View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED),
                View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED)
            )
            if (buttonArea.width in 1 until strip.measuredWidth) label.visibility = View.GONE
        }
        stripMode = mode
        DockLog.say("strip: shown, $mode")
        buttonRow.visibility = View.INVISIBLE
        strip.visibility = View.VISIBLE
        armStrip()
        renderButtons()
    }

    private fun stripIcon(icon: Int, description: String, onTap: () -> Unit): ImageView {
        val view = ImageView(this)
        view.setImageResource(icon)
        view.scaleType = ImageView.ScaleType.CENTER_INSIDE
        val pad = dp(11f)
        view.setPadding(pad, pad, pad, pad)
        view.imageTintList = ColorStateList.valueOf(getColor(R.color.text))
        view.contentDescription = description
        view.isClickable = true
        view.setOnClickListener {
            onTap()
            renderButtons()
        }
        strip.addView(view, LinearLayout.LayoutParams(dp(42f), dp(42f)))
        return view
    }

    private fun stripDivider() {
        val line = View(this)
        line.setBackgroundColor(0xFF55555A.toInt())
        val params = LinearLayout.LayoutParams(dp(1f), dp(20f))
        params.marginStart = dp(5f)
        params.marginEnd = dp(5f)
        strip.addView(line, params)
    }

    private fun stripLabel(words: String, sizeDp: Float, colour: Int): TextView {
        val view = TextView(this)
        view.text = words
        view.typeface = displayFace
        view.maxLines = 1
        view.setTextColor(colour)
        view.setTextSize(TypedValue.COMPLEX_UNIT_DIP, sizeDp)
        val params = LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT
        )
        params.marginStart = dp(8f)
        params.marginEnd = dp(4f)
        strip.addView(view, params)
        return view
    }

    /**
     * Pauses Cues: it closes now and does not open by itself until the chosen time, or until
     * Resume on the setup screen. The preview from the setup screen still works.
     */
    private fun pauseCues(choice: String) {
        val now = System.currentTimeMillis()
        val zone = TimeZone.getDefault()
        val until = PauseRules.until(choice, now, zone)
        Prefs.setPausedUntil(this, until)
        val text = if (until == PauseRules.NO_END) {
            "Paused until you resume"
        } else {
            PauseRules.text(until, now, zone) { timeOf(it) }
        }
        DockLog.say("pause: $text")
        CueLog.add(this, LogBook.BUTTON, text)
        // The log has "Paused until ...": no "Closed" line as well.
        closeLogged = true
        finish()
    }

    private fun stripWord(word: String, strong: Boolean, compact: Boolean = false, onTap: () -> Unit) {
        val view = TextView(this)
        view.text = word
        view.typeface = displayFace
        view.gravity = Gravity.CENTER
        view.setTextSize(TypedValue.COMPLEX_UNIT_DIP, 14f)
        view.setTextColor(if (strong) 0xFF000000.toInt() else getColor(R.color.text))
        view.setBackgroundResource(if (strong) R.drawable.strip_pill_on else R.drawable.strip_pill)
        if (compact) {
            // Four choices side by side: closer together, in smaller letters.
            view.setTextSize(TypedValue.COMPLEX_UNIT_DIP, 12.5f)
            view.setPadding(dp(9f), 0, dp(9f), 0)
        } else {
            view.setPadding(dp(14f), 0, dp(14f), 0)
            view.minWidth = dp(56f)
        }
        view.isClickable = true
        view.setOnClickListener { onTap() }
        val params = LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, dp(36f))
        params.marginStart = dp(4f)
        strip.addView(view, params)
    }

    // ---- Now, mail and other notifications ----

    private fun currentItems(): List<DockItem> = if (demo) DemoData.items() else DockState.items

    /** The phone's settings for the lock screen: 1 or 0, or null when it cannot be read. */
    private fun lockSetting(key: String, problems: StringBuilder): Boolean? = try {
        Settings.Secure.getInt(contentResolver, key) != 0
    } catch (e: Exception) {
        // Not set on this phone, or not readable by an app. Then the notification's own
        // visibility and the user's choice for its app decide (LockScreen.decide).
        problems.append(" ").append(key).append(":").append(e.javaClass.simpleName)
        null
    }

    private fun renderLists() {
        // On a locked phone a line shows no more than the phone's own lock screen would.
        // "Locked" needs a PIN, pattern or password: without one the lock screen hides nothing.
        val km = getSystemService(KeyguardManager::class.java)
        val phoneLocked = km != null && km.isKeyguardLocked && km.isDeviceSecure
        // Seen unlocked: reading is not kept for the next time the phone is locked.
        if (!phoneLocked && reading) stopReading(render = false)
        val follow = Prefs.followLockScreen(this)
        val problems = StringBuilder()
        val showNotifications = lockSetting(LOCK_SHOW_NOTIFICATIONS, problems)
        val showContent = lockSetting(LOCK_SHOW_CONTENT, problems)
        val lockNote = "lockscreen: locked=$phoneLocked follow=$follow reading=$reading " +
            "show_notifications=$showNotifications " +
            "show_content=$showContent$problems"
        if (lockNote != lastLockNote) {
            lastLockNote = lockNote
            DockLog.say(lockNote)
        }
        val hidden = HashSet<String>()
        var leftOut = 0
        val all = currentItems().filter { item ->
            // A live line names only what the user chose to call it: nothing to hide.
            if (item.live) return@filter true
            // With reading on (the reading PIN was entered) everything shows as on an unlocked phone.
            val level = LockScreen.decide(
                phoneLocked && !reading, follow, item.visibility, item.lockOverride, showNotifications,
                showContent
            )
            if (level == LockScreen.HIDDEN) hidden.add(item.key)
            if (level == LockScreen.LEFT_OUT) leftOut++
            level != LockScreen.LEFT_OUT
        }
        hiddenKeys = hidden
        concealed = hidden.size + leftOut
        if (concealed == 0 && keypadOpen && !keypadForTest) closeKeypad()
        updateEye()
        val split = Sections.split(all)
        val showPreviews = Prefs.showPreviews(this)
        val now = System.currentTimeMillis()
        if (openKey != null && (all.none { it.key == openKey } || openKey in hidden)) openKey = null
        liveClocks.clear()
        openRow = null
        openSection = -1

        fillSection(SEC_NOW, secNow, nowCount, nowRows, split.now, split.nowBadge, showPreviews, now)
        fillSection(SEC_MAIL, secMail, mailCount, mailRows, split.mail, split.mailBadge, showPreviews, now)

        if (split.now.isEmpty() && split.mail.isEmpty()) {
            emptyView.text = if (demo || DockState.listenerConnected) {
                "Nothing needs your attention"
            } else {
                "Notification access is off. Open Cues to turn it on."
            }
            emptyView.visibility = View.VISIBLE
        } else {
            emptyView.visibility = View.GONE
        }
        sizeSections()
    }

    /** Every row of a section; the section's scrolling area decides how many are in sight. */
    private fun fillSection(
        index: Int,
        section: View,
        badge: TextView,
        rows: LinearLayout,
        items: List<DockItem>,
        attention: Int,
        showPreviews: Boolean,
        now: Long
    ) {
        rows.removeAllViews()
        sectionCounts[index] = items.size
        if (items.isEmpty()) {
            section.visibility = View.GONE
            return
        }
        section.visibility = View.VISIBLE
        // The badge counts what needs attention, not the grey lines from other apps.
        badge.text = attention.toString()
        badge.visibility = if (attention > 0) View.VISIBLE else View.GONE
        for ((position, item) in items.withIndex()) {
            val row = lineFor(item, rows, showPreviews, now, position == items.size - 1)
            if (showPreviews && item.key == openKey) {
                openRow = row
                openSection = index
            }
            rows.addView(row)
        }
    }

    /**
     * Gives NOW and MAIL their share of the lists side (Sections.share) and writes "N more"
     * beside each heading. Together they fill the height: what is left over after whole rows
     * goes between the two, so that MAIL ends level with the bottom of the clock side.
     * True when a height changed. Does nothing before the first layout.
     */
    private fun sizeSections(): Boolean {
        val width = lists.width - lists.paddingLeft - lists.paddingRight
        val height = lists.height - lists.paddingTop - lists.paddingBottom
        if (width <= 0 || height <= 0) return false
        sizedWidth = lists.width
        sizedHeight = lists.height

        // In screen order, as the SEC_ numbers are.
        val scrolls = arrayOf(nowScroll, mailScroll)
        val mores = arrayOf(nowMore, mailMore)
        val row = rowHeight()
        val widthSpec = View.MeasureSpec.makeMeasureSpec(width, View.MeasureSpec.EXACTLY)
        val anyHeight = View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED)
        val gap = dp(SECTION_GAP_DP)

        // What is left for rows once the headings, the gap above MAIL and the note are taken off.
        var room = height
        for (i in sectionCounts.indices) if (sectionCounts[i] > 0) room -= dp(HEADING_DP)
        if (sectionCounts[SEC_MAIL] > 0) room -= gap
        if (emptyView.visibility == View.VISIBLE) {
            emptyView.measure(widthSpec, anyHeight)
            room -= emptyView.measuredHeight
        }

        // How much taller than a plain row the opened line is.
        var openExtra = 0
        val opened = openRow
        if (opened != null && openSection >= 0) {
            opened.measure(widthSpec, anyHeight)
            val params = opened.layoutParams as ViewGroup.MarginLayoutParams
            openExtra = (opened.measuredHeight + params.topMargin + params.bottomMargin - row).coerceAtLeast(0)
        }

        val counts = sectionCounts.toList()
        val shares = Sections.share(room, row, counts, openSection, openExtra, landscape)
        val tidied = shares.indices.map { i ->
            Sections.tidy(shares[i], row, counts[i], if (i == openSection) openExtra else 0)
        }
        // Room that tidying left over goes back as whole rows, to NOW first, then MAIL.
        val heights = Sections.fill(room, row, counts, tidied, openSection, openExtra)
        var changed = false
        var wanting = false
        for (i in scrolls.indices) {
            val extra = if (i == openSection) openExtra else 0
            val params = scrolls[i].layoutParams
            if (params.height != heights[i]) {
                params.height = heights[i]
                scrolls[i].layoutParams = params
                changed = true
            }
            val hidden = Sections.hidden(sectionCounts[i], row, heights[i], extra)
            if (hidden > 0) wanting = true
            mores[i].text = Sections.moreLabel(hidden)
        }
        // Less than a row is left: it goes above MAIL, which then ends at the very bottom.
        val spare = room - heights.sum()
        val both = sectionCounts[SEC_NOW] > 0 && sectionCounts[SEC_MAIL] > 0
        val mailParams = secMail.layoutParams as ViewGroup.MarginLayoutParams
        val mailTop = gap + (if (both && wanting && spare in 1 until row) spare else 0)
        if (mailParams.topMargin != mailTop) {
            mailParams.topMargin = mailTop
            secMail.layoutParams = mailParams
        }
        updateNextInset()
        return changed
    }

    /** One line with its divider, in pixels, rounded as the layouts round it. */
    private fun rowHeight(): Int = dp(LINE_DP) + dp(1f)

    /** Scrolls the section with the opened line so that the line is in sight, from its top. */
    private fun showOpenRow() {
        val row = openRow ?: return
        val scroll = when (openSection) {
            SEC_NOW -> nowScroll
            SEC_MAIL -> mailScroll
            else -> return
        }
        val top = (row.top - dp(3f)).coerceAtLeast(0)
        if (top < scroll.scrollY || row.bottom > scroll.scrollY + scroll.height) scroll.scrollTo(0, top)
    }

    /** One notification as a line, or opened up in place with its whole text. */
    private fun lineFor(item: DockItem, parent: ViewGroup, showPreviews: Boolean, now: Long, last: Boolean): View {
        if (item.live) return liveLineFor(item, parent, now, last)
        val opened = showPreviews && item.key == openKey
        // Hidden as on the phone's lock screen: the app's name, and no sender or text.
        val hidden = !opened && item.key in hiddenKeys
        val row = LayoutInflater.from(this).inflate(
            if (opened) R.layout.item_line_open else R.layout.item_line, parent, false
        )
        row.findViewById<ImageView>(R.id.icon).setImageResource(
            when (item.kind) {
                DockItem.KIND_MAIL -> R.drawable.ic_mail
                DockItem.KIND_CHAT -> R.drawable.ic_chat
                else -> R.drawable.ic_bell
            }
        )
        val age = row.findViewById<TextView>(R.id.time)
        age.text = TimeUtil.ago(now, item.postTime)
        val sender = row.findViewById<TextView>(R.id.sender)
        if (opened) {
            sender.text = if (item.title == item.appLabel) item.title else "${item.title} · ${item.appLabel}"
            val full = row.findViewById<TextView>(R.id.full)
            val text = item.fullText.ifEmpty { item.text }
            full.text = text
            full.visibility = if (text.isEmpty()) View.GONE else View.VISIBLE
            row.findViewById<View>(R.id.open_app).setOnClickListener { open(item) }
        } else {
            sender.text = if (hidden) item.appLabel else item.title
            val preview = row.findViewById<TextView>(R.id.preview)
            val text = if (hidden) LockScreen.HIDDEN_TEXT else item.text
            if (showPreviews && text.isNotEmpty()) {
                preview.text = text
                if (hidden) {
                    preview.setTextColor(getColor(R.color.text_4))
                    preview.letterSpacing = 0.3f
                }
                preview.visibility = View.VISIBLE
            } else {
                preview.visibility = View.GONE
            }
            if (last) row.findViewById<View>(R.id.divider).visibility = View.INVISIBLE
            if (!item.priority) {
                // From an app that does not need attention: the same line, in grey.
                sender.typeface = Typeface.create("sans-serif", Typeface.NORMAL)
                sender.setTextColor(getColor(R.color.grey_name))
                preview.setTextColor(getColor(R.color.grey_text))
                age.setTextColor(getColor(R.color.grey_age))
                val badge = row.findViewById<View>(R.id.icon).parent as View
                badge.alpha = 0.45f
            }
        }
        row.contentDescription = if (hidden) {
            "${item.appLabel}, message hidden"
        } else {
            "${item.title}, ${item.appLabel}"
        }
        row.setOnTouchListener(
            SwipeDismissTouchListener(
                row,
                canDismiss = item.clearable,
                onClick = {
                    if (hidden) {
                        // Nothing is shown before the reading PIN: the same as a tap on the eye.
                        onEye()
                    } else if (showPreviews) {
                        // Opens the line up where it is; a second tap closes it again.
                        openKey = if (opened) null else item.key
                        revealOpen = openKey != null
                        renderLists()
                    } else {
                        // With message text hidden nothing is revealed here: go to the app.
                        open(item)
                    }
                },
                onDismiss = { clear(item) }
            )
        )
        return row
    }

    /**
     * A live line: a red dot, the name the user gave the app, "Live" and how long it has run.
     * It takes no touches: it opens nothing and cannot be cleared.
     */
    private fun liveLineFor(item: DockItem, parent: ViewGroup, now: Long, last: Boolean): View {
        val row = LayoutInflater.from(this).inflate(R.layout.item_line, parent, false)
        val icon = row.findViewById<ImageView>(R.id.icon)
        icon.setImageResource(R.drawable.ic_live_dot)
        val pad = dp(1.5f)
        icon.setPadding(pad, pad, pad, pad)
        (icon.parent as View).setBackgroundResource(R.drawable.icon_bg_live)
        val sender = row.findViewById<TextView>(R.id.sender)
        sender.text = item.title
        sender.setTextColor(getColor(R.color.live_text))
        val word = row.findViewById<TextView>(R.id.preview)
        word.text = LiveLine.WORD
        word.visibility = View.VISIBLE
        val clock = row.findViewById<TextView>(R.id.time)
        clock.text = LiveLine.elapsed(item.postTime, now)
        clock.fontFeatureSettings = "tnum"
        liveClocks.add(Pair(clock, item.postTime))
        if (last) row.findViewById<View>(R.id.divider).visibility = View.INVISIBLE
        row.contentDescription = "${item.title}, live"
        row.isClickable = false
        row.isFocusable = false
        row.background = null
        return row
    }

    /** The running time of each live line, once a second. */
    private fun renderLiveClocks() {
        if (liveClocks.isEmpty()) return
        val now = System.currentTimeMillis()
        for ((clock, started) in liveClocks) clock.text = LiveLine.elapsed(started, now)
    }

    private fun clear(item: DockItem) {
        if (demo) {
            DemoData.remove(item.key)
        } else {
            // Drop it from the list straight away; the listener confirms a moment later.
            DockState.items = DockState.items.filter { it.key != item.key }
            DockState.cancelNotification?.invoke(item.key)
        }
        renderLists()
    }

    private fun open(item: DockItem) {
        val pending = item.contentIntent ?: DockState.testContentIntent ?: return
        DockState.dismissed = true
        afterUnlock("for a tapped notification") {
            DockState.dismissed = true
            send(pending)
        }
    }

    // ---- Hidden messages: the eye, the reading PIN and its keypad ----

    /** The eye shows only while something is hidden or left out, or while reading is on. */
    private fun updateEye() {
        eyeButton.visibility = if (reading || concealed > 0) View.VISIBLE else View.GONE
        val description = if (reading) "Hide messages" else "Show hidden messages"
        styleButton(eyeButton, if (reading) R.drawable.ic_eye else R.drawable.ic_eye_off, reading, true, description)
        eyeButton.tooltipText = description
        fitButtonRow()
    }

    /**
     * A tap on the eye, or on a hidden line. Reading on: off again at once. Else the keypad for
     * the reading PIN, which is Cues's own; the phone stays locked throughout.
     */
    private fun onEye() {
        if (reading) {
            stopReading()
            return
        }
        if (!ReadingPin.isSet(Prefs.readPin(this))) {
            showHint(HINT_SET_PIN)
            return
        }
        openKeypad()
    }

    private fun stopReading(render: Boolean = true) {
        val was = reading
        reading = false
        if (keypadOpen) closeKeypad()
        if (was) {
            DockLog.say("keypad: reading off")
            if (render && !isFinishing && !isDestroyed) renderLists()
        }
    }

    private fun armKeypad() {
        handler.removeCallbacks(keypadTimeout)
        handler.postDelayed(keypadTimeout, KEYPAD_MS)
    }

    private fun closeKeypad() {
        handler.removeCallbacks(keypadTimeout)
        keypadOpen = false
        pinEntry.setLength(0)
        keypadDots = null
        keypadNote = null
        keypad.visibility = View.GONE
        keypad.removeAllViews()
    }

    /** The keypad takes the place of the clock side; the lists stay as they are. */
    private fun openKeypad() {
        val root = keypad.parent as? View ?: return
        if (panelTime.width <= 0 || panelTime.height <= 0) return
        hideStrip()
        lockHint.visibility = View.INVISIBLE
        pinEntry.setLength(0)
        keypad.removeAllViews()

        val at = IntArray(2)
        val origin = IntArray(2)
        panelTime.getLocationInWindow(at)
        root.getLocationInWindow(origin)
        val place = keypad.layoutParams as FrameLayout.LayoutParams
        place.gravity = Gravity.TOP or Gravity.LEFT
        place.width = panelTime.width
        place.height = panelTime.height
        place.leftMargin = at[0] - origin[0] - root.paddingLeft
        place.topMargin = at[1] - origin[1] - root.paddingTop
        keypad.layoutParams = place

        val box = LinearLayout(this)
        box.orientation = LinearLayout.VERTICAL
        box.gravity = Gravity.CENTER_HORIZONTAL

        val title = TextView(this)
        title.text = "Reading PIN"
        title.typeface = displayFace
        title.gravity = Gravity.CENTER
        title.setTextColor(getColor(R.color.text_2))
        title.setTextSize(TypedValue.COMPLEX_UNIT_DIP, 15f)
        box.addView(title, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))

        val dots = TextView(this)
        dots.gravity = Gravity.CENTER
        dots.letterSpacing = 0.3f
        dots.setTextColor(getColor(R.color.accent))
        dots.setTextSize(TypedValue.COMPLEX_UNIT_DIP, 16f)
        box.addView(dots, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        keypadDots = dots

        val note = TextView(this)
        note.gravity = Gravity.CENTER
        note.typeface = displayFace
        note.maxLines = 1
        note.setTextColor(getColor(R.color.accent))
        note.setTextSize(TypedValue.COMPLEX_UNIT_DIP, 13f)
        box.addView(note, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        keypadNote = note

        val rows = arrayOf(arrayOf("1", "2", "3"), arrayOf("4", "5", "6"), arrayOf("7", "8", "9"), arrayOf("Cancel", "0", "Delete"))
        for (labels in rows) {
            val line = LinearLayout(this)
            line.orientation = LinearLayout.HORIZONTAL
            for (label in labels) {
                val key = TextView(this)
                key.gravity = Gravity.CENTER
                key.typeface = displayFace
                key.maxLines = 1
                key.setTextColor(getColor(R.color.text))
                key.isClickable = true
                when (label) {
                    "Cancel" -> {
                        key.text = label
                        key.setTextSize(TypedValue.COMPLEX_UNIT_DIP, 14f)
                        key.setOnClickListener { closeKeypad() }
                    }
                    "Delete" -> {
                        key.text = label
                        key.setTextSize(TypedValue.COMPLEX_UNIT_DIP, 14f)
                        key.setOnClickListener { onKeypadDelete() }
                    }
                    else -> {
                        key.text = label
                        key.contentDescription = "Digit $label"
                        key.setTextSize(TypedValue.COMPLEX_UNIT_DIP, 21f)
                        key.setBackgroundResource(R.drawable.key_bg)
                        key.setOnClickListener { onKeypadDigit(label) }
                    }
                }
                val keyParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, 1f)
                keyParams.setMargins(dp(3f), dp(3f), dp(3f), dp(3f))
                line.addView(key, keyParams)
            }
            box.addView(line, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f))
        }
        // As large as the clock side allows, up to a size that is easy to reach.
        keypad.addView(
            box,
            LinearLayout.LayoutParams(minOf(panelTime.width, dp(300f)), minOf(panelTime.height, dp(330f)))
        )
        keypadOpen = true
        keypad.visibility = View.VISIBLE
        renderKeypad()
        armKeypad()
        DockLog.say("keypad: shown for the reading PIN")
    }

    /** The dots for the digits entered so far, and the note under them. */
    private fun renderKeypad(message: String? = null) {
        val digits = ReadingPin.digits(Prefs.readPin(this)).coerceAtLeast(ReadingPin.MIN_DIGITS)
        val entered = pinEntry.length.coerceAtMost(digits)
        keypadDots?.let {
            it.text = "\u25CF".repeat(entered) + "\u25CB".repeat(digits - entered)
            it.contentDescription = "$entered of $digits digits entered"
        }
        val wait = PinTries.remainingMs(Prefs.pinWrong(this), Prefs.pinWrongAt(this), System.currentTimeMillis())
        keypadNote?.let {
            when {
                wait > 0 -> it.text = PinTries.waitText(wait)
                message != null -> it.text = message
                // The wait is over: its note goes, "Wrong PIN" stays until the next digit.
                it.text.startsWith("Try again") -> it.text = ""
            }
        }
    }

    private fun onKeypadDelete() {
        if (pinChecking) return
        if (pinEntry.isNotEmpty()) pinEntry.setLength(pinEntry.length - 1)
        renderKeypad("")
    }

    private fun onKeypadDigit(digit: String) {
        if (pinChecking) return
        val stored = Prefs.readPin(this)
        if (PinTries.remainingMs(Prefs.pinWrong(this), Prefs.pinWrongAt(this), System.currentTimeMillis()) > 0) {
            // Too many wrong tries: the keypad takes nothing until the wait is over.
            pinEntry.setLength(0)
            renderKeypad()
            return
        }
        pinEntry.append(digit)
        renderKeypad("")
        if (pinEntry.length < ReadingPin.digits(stored) || io.isShutdown) return
        val pin = pinEntry.toString()
        pinChecking = true
        // Checking the PIN takes a moment by design (it is stretched): not on the main thread.
        io.execute {
            val right = try {
                ReadingPin.verify(pin, stored)
            } catch (_: Exception) {
                false
            }
            handler.post {
                pinChecking = false
                if (isFinishing || isDestroyed || !keypadOpen) return@post
                pinEntry.setLength(0)
                if (right) {
                    Prefs.setPinWrong(this, 0, 0L)
                    closeKeypad()
                    reading = true
                    DockLog.say("keypad: right PIN, reading on")
                    renderLists()
                } else {
                    val wrong = Prefs.pinWrong(this) + 1
                    Prefs.setPinWrong(this, wrong, System.currentTimeMillis())
                    DockLog.say("keypad: wrong PIN, $wrong in a row")
                    renderKeypad("Wrong PIN")
                }
            }
        }
    }

    /** Runs [then] at once on an unlocked phone, else after the phone's own unlock prompt succeeds. */
    private fun afterUnlock(what: String, then: () -> Unit) {
        val km = getSystemService(KeyguardManager::class.java)
        if (km != null && km.isKeyguardLocked) {
            waitingForUnlock = true
            DockLog.say("screen: asking the phone to unlock $what")
            km.requestDismissKeyguard(this, object : KeyguardManager.KeyguardDismissCallback() {
                override fun onDismissSucceeded() {
                    waitingForUnlock = false
                    then()
                }

                override fun onDismissCancelled() {
                    unlockNotDone("cancelled")
                }

                override fun onDismissError() {
                    unlockNotDone("error")
                }
            })
        } else {
            then()
        }
    }

    private fun send(pending: PendingIntent) {
        try {
            if (Build.VERSION.SDK_INT >= 34) {
                val options = ActivityOptions.makeBasic()
                options.setPendingIntentBackgroundActivityStartMode(
                    ActivityOptions.MODE_BACKGROUND_ACTIVITY_START_ALLOWED
                )
                pending.send(this, 0, null, null, null, null, options.toBundle())
            } else {
                pending.send()
            }
        } catch (_: Exception) {
        }
        close("a line was opened in its app")
    }

    companion object {
        const val EXTRA_AUTO = "auto"
        const val EXTRA_DEMO = "demo"
        const val EXTRA_ORIENT = "orient"

        /** Enough calendar events for scrolling UP NEXT to be of use. */
        private const val MAX_EVENTS = 10

        /** Heights the layouts give a section heading and one line (item_line, item_event), in dp. */
        private const val HEADING_DP = 24f
        private const val LINE_DP = 35f

        /** The sections of the lists side in the order they are on the screen. */
        private const val SEC_NOW = 0
        private const val SEC_MAIL = 1

        /** The gap above MAIL, as panel_attention has it. */
        private const val SECTION_GAP_DP = 6f

        /** Up next without its rows (gap, heading, day bar), and the button row with its gap, as panel_time has them. */
        private const val UP_NEXT_DP = 46f

        /** How long a row stays lit after a tap on the day bar. */
        private const val JUMP_LIGHT_MS = 1500L
        private const val BUTTON_AREA_DP = 56f

        /** The date row over the digital clock, and the city under the dial. */
        private const val DATE_ROW_DP = 28f
        // Upright the content ends at least this far above the bottom edge.
        private const val BOTTOM_DP = 24f

        /** Calendar entries read for the day bar and Up next together. */
        private const val MAX_INSTANCES = 200
        private const val AUTO_LOCK_MS = 10_000L
        private const val STRIP_NONE = 0
        private const val STRIP_MUSIC = 1
        private const val STRIP_TIMER = 2
        private const val STRIP_PAUSE = 3
        private const val HINT_LOCKED = "Hold the padlock to unlock"
        private const val HINT_REFUSED = "The phone did not allow that"
        private const val HINT_SET_PIN = "Set a reading PIN in the Cues options"

        /** The keypad for the reading PIN closes after this long without a touch. */
        private const val KEYPAD_MS = 20_000L
        private const val CLOSED_LEFT = "you left it"
        private const val CLOSED_POWER_BUTTON = "switched off with the power button"
        private const val CLOSED_AT_PROMPT = "the screen went off at the unlock prompt"

        /** How long after a tap the sound mode and do not disturb are read back. */
        private const val CHECK_SOUND_MS = 400L
        private const val CHECK_DND_MS = 1000L

        /**
         * The phone's own settings for notifications on the lock screen, and for their content
         * (Settings.Secure; the names are not in the public API but apps may read them).
         */
        private const val LOCK_SHOW_NOTIFICATIONS = "lock_screen_show_notifications"
        private const val LOCK_SHOW_CONTENT = "lock_screen_allow_private_notifications"

        /** Leaving the display sooner than this after opening is part of the phone waking up. */
        private const val SETTLE_MS = 2000L

        /** A screen-off this soon after the unlock prompt went away still belongs to the prompt. */
        private const val UNLOCK_GRACE_MS = 3000L

        /** How long a screen hidden while opening may stay hidden before it is closed. */
        private const val LINGER_MS = 4000L
        private val SHIFTS = arrayOf(
            floatArrayOf(0f, 0f),
            floatArrayOf(3f, 2f),
            floatArrayOf(-2f, 3f),
            floatArrayOf(-3f, -2f),
            floatArrayOf(2f, -3f)
        )
    }
}
