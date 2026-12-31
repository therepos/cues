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
import android.graphics.Typeface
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
import android.text.SpannableStringBuilder
import android.text.TextPaint
import android.text.Spanned
import android.text.format.DateFormat
import android.text.style.ForegroundColorSpan
import android.util.TypedValue
import android.view.GestureDetector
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
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ProgressBar
import android.widget.ScrollView
import android.widget.TextView
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.TimeZone
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors

/**
 * The charging screen. Clock side: time (digital or analog, with an optional pomodoro) and a row
 * with the battery circle and the chosen buttons. Lists side: the notifications that need
 * attention (NOW, MAIL) and the next calendar events (UP NEXT), one line each. The three
 * sections are always on the screen together: each has a share of the height and scrolls
 * inside itself.
 * Lays out side by side in landscape and stacked in portrait.
 */
class StandbyActivity : Activity() {

    private class Event(val begin: Long, val title: String)

    private lateinit var content: View
    private lateinit var panelTime: LinearLayout
    private lateinit var dateRow: View
    private lateinit var dateView: TextView
    private lateinit var secondCityView: TextView
    private lateinit var clockView: TextView
    private lateinit var dialRow: LinearLayout
    private lateinit var analogClock: AnalogClockView
    private lateinit var pomoRing: PomodoroRingView
    private lateinit var dialCaptionRow: View
    private lateinit var localCity: TextView
    private lateinit var pillsRing: LinearLayout
    private lateinit var pomoCard: View
    private lateinit var pomoReadout: TextView
    private lateinit var pillsCard: LinearLayout
    private lateinit var pomoProgress: ProgressBar
    private lateinit var pomoDots: LinearLayout
    private lateinit var timeSpacer: View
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
    private lateinit var rotateButton: ImageView

    private val handler = Handler(Looper.getMainLooper())
    private var io: ExecutorService = Executors.newSingleThreadExecutor()
    private val stateListener = Runnable { onStateChanged() }
    private val tick = object : Runnable {
        override fun run() {
            renderPomodoro()
            handler.postDelayed(this, 1000L - (System.currentTimeMillis() % 1000L) + 20L)
        }
    }
    private val autoLockRunnable = Runnable { if (Prefs.autoLock(this) && !locked) setLocked(true) }
    private val hideHint = Runnable { lockHint.visibility = View.GONE }

    /** A strip left alone goes back to the button row. */
    private val stripTimeout = Runnable { hideStrip() }

    /** A moment after asking for do not disturb: say so if the phone did not follow. */
    private val dndCheck = Runnable {
        if (DockState.readDnd?.invoke() != dndWanted) showHint(HINT_REFUSED)
        renderButtons()
    }
    private val batteryTimeout = Runnable {
        // Off the charger the screen only stays open for the time chosen in the options.
        DockLog.say("screen: battery time limit reached, closing")
        DockState.suppressed = true
        finish()
    }

    /**
     * A screen that left the display within moments of opening is kept, as the system often hides
     * and shows it again while waking the phone. If it has not come back by now, close it so it
     * does not linger behind the lock screen.
     */
    private val lingerCheck = Runnable {
        if (!started && !isFinishing && !isDestroyed && !waitingForUnlock) {
            DockLog.say("screen: did not come back after opening, closing")
            finish()
        }
    }

    /** Opening wakes the phone. If the phone is still dark a while later, close and start over. */
    private val darkCheck = Runnable {
        val screenOn = getSystemService(PowerManager::class.java)?.isInteractive == true
        if (started && !screenOn && !isFinishing && !isDestroyed) {
            DockLog.say("screen: the phone stayed dark after opening, closing")
            finish()
        }
    }

    /** The clock and the countdown use the phone's own font, like the second clock and the date. */
    private val displayFace: Typeface by lazy { Typeface.create("sans-serif-medium", Typeface.NORMAL) }

    private var auto = false
    private var demo = false

    /** Key of the line that is opened up in place, or null. */
    private var openKey: String? = null

    /** Rows in NOW, MAIL and UP NEXT as last drawn. */
    private val sectionCounts = intArrayOf(0, 0, 0)

    /** The opened line's view and its section (SEC_NOW or SEC_MAIL), or null and -1. */
    private var openRow: View? = null
    private var openSection = -1

    /** A line was just opened: bring it into sight once the sections have their new heights. */
    private var revealOpen = false

    /** The size of the lists side that the sections were last sized for. */
    private var sizedWidth = -1
    private var sizedHeight = -1

    /**
     * The room for the lists is only known once the screen is laid out, and changes with the
     * clock style and the timer. Sizes the sections before they are drawn.
     */
    private val sizeBeforeDraw = ViewTreeObserver.OnPreDrawListener {
        var draw = true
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
    private val buttonViews = LinkedHashMap<String, ImageView>()
    private var builtButtons: List<String>? = null
    private var dndWanted = false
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
    private var events: List<Event> = emptyList()
    private var lastBattery: Intent? = null
    private var lastPulse = 0L
    private var forcedOrient: String? = null
    private var manualRotation = false
    private var onBatteryTimer = false
    private var shownAt = 0L
    private var started = false
    private var waitingForUnlock = false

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
                Intent.ACTION_BATTERY_CHANGED -> {
                    lastBattery = intent
                    updateBattery(intent)
                }
                Intent.ACTION_SCREEN_OFF -> {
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
                        finish()
                    }
                }
            }
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        readIntent(intent)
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
            addAction(AudioManager.RINGER_MODE_CHANGED_ACTION)
        }
        if (Build.VERSION.SDK_INT >= 33) {
            registerReceiver(receiver, filter, Context.RECEIVER_NOT_EXPORTED)
        } else {
            registerReceiver(receiver, filter)
        }
        receiverRegistered = true
        DockState.addListener(stateListener)

        // Android 13 and later deliver the back gesture here; older versions use onBackPressed.
        if (Build.VERSION.SDK_INT >= 33) {
            onBackInvokedDispatcher.registerOnBackInvokedCallback(OnBackInvokedDispatcher.PRIORITY_DEFAULT) {
                closeByUser()
            }
        }
    }

    private fun closeByUser() {
        DockState.dismissed = true
        finish()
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
    }

    override fun onConfigurationChanged(newConfig: Configuration) {
        super.onConfigurationChanged(newConfig)
        bindLayout()
    }

    /**
     * The phone's unlock prompt, asked for by a tap on a notification, is up or went away only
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
    }

    override fun onResume() {
        super.onResume()
        hideSystemBars()
        applyOptions()
        renderAll()
        armAutoLock()
    }

    override fun onStop() {
        started = false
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
                finish()
            } else if (!screenOn) {
                // This screen keeps the display on, so the display going off means the user
                // pressed the power button: stay off until they unlock, replug or move the phone.
                // Decided here rather than on the screen-off broadcast, which can arrive late.
                if (auto) DockState.suppressed = true
                DockLog.say("screen: switched off with the power button, closing")
                finish()
            } else if (!waitingForUnlock) {
                // Left for another app or the home screen while the phone is in use: close rather
                // than linger in the background, so the next lock starts cleanly. Not while the
                // unlock prompt for a tapped notification is up.
                DockLog.say("screen: left while the phone is in use, closing")
                DockState.dismissed = true
                finish()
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
        dateRow = findViewById(R.id.date_row)
        dateView = findViewById(R.id.date)
        secondCityView = findViewById(R.id.second_city)
        clockView = findViewById(R.id.clock)
        dialRow = findViewById(R.id.dial_row)
        analogClock = findViewById(R.id.analog_clock)
        pomoRing = findViewById(R.id.pomo_ring)
        dialCaptionRow = findViewById(R.id.dial_caption_row)
        localCity = findViewById(R.id.local_city)
        pillsRing = findViewById(R.id.pills_ring)
        pomoCard = findViewById(R.id.pomo_card)
        pomoReadout = findViewById(R.id.pomo_readout)
        pillsCard = findViewById(R.id.pills_card)
        pomoProgress = findViewById(R.id.pomo_progress)
        pomoDots = findViewById(R.id.pomo_dots)
        timeSpacer = findViewById(R.id.time_spacer)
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
        handler.removeCallbacks(stripTimeout)
        // Sideways the clock side and the lists sit in the middle of the height.
        panelTime.gravity = if (landscape) Gravity.CENTER_VERTICAL else Gravity.TOP
        lists.gravity = if (landscape) Gravity.CENTER_VERTICAL else Gravity.TOP
        touchShield = findViewById(R.id.touch_shield)
        lockHint = findViewById(R.id.lock_hint)
        lockButton = findViewById(R.id.lock_button)
        rotateButton = findViewById(R.id.rotate_button)
        clockView.typeface = displayFace
        pomoReadout.typeface = displayFace
        pomoRing.timeTypeface = displayFace

        rotateButton.setOnClickListener {
            // Lying flat the phone cannot tell which way is up, so the layout is turned by hand.
            manualRotation = true
            requestedOrientation = if (landscape) {
                ActivityInfo.SCREEN_ORIENTATION_PORTRAIT
            } else {
                ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE
            }
        }

        attachPomodoroGestures(pomoRing)
        attachPomodoroGestures(pomoReadout)

        lockButton.setOnClickListener {
            if (locked) showHint(HINT_LOCKED) else setLocked(true)
        }
        lockButton.setOnLongClickListener {
            if (locked) setLocked(false)
            true
        }
        touchShield.setOnClickListener { showHint(HINT_LOCKED) }
        setLocked(locked)

        shiftIndex = 0
        applyOptions()
        renderAll()
    }

    /** Shows the pieces that match the chosen clock style and pomodoro setting. */
    private fun applyOptions() {
        val analog = Prefs.analogClock(this)
        val pomodoro = Prefs.pomodoroShown(this)
        val zone = Prefs.secondZone(this)
        val widthDp = usableSizeDp().first

        dateRow.visibility = if (analog) View.GONE else View.VISIBLE
        clockView.visibility = if (analog) View.GONE else View.VISIBLE
        dialRow.visibility = if (analog) View.VISIBLE else View.GONE
        pomoRing.visibility = if (analog && pomodoro) View.VISIBLE else View.GONE
        // The city under the dial; with the timer its session buttons sit next to it.
        dialCaptionRow.visibility = if (analog) View.VISIBLE else View.GONE
        pillsRing.visibility = if (pomodoro) View.VISIBLE else View.GONE
        pomoCard.visibility = if (!analog && pomodoro) View.VISIBLE else View.GONE
        analogClock.secondZoneId = zone

        clockDigits = 0
        sizeClock()

        // In landscape the dial takes whatever height is left; in portrait it has a set height.
        val dialParams = dialRow.layoutParams as LinearLayout.LayoutParams
        if (landscape && pomodoro) {
            // Dial and timer ring side by side: as tall as each is wide, so the row has no empty
            // band above and below them and the whole side sits in the middle of the height.
            val side = ((widthDp - 64f - 28f) * 0.46f - 16f) / 2f
            dialParams.height = dp(side.coerceIn(100f, 260f))
            dialParams.weight = 0f
        } else if (landscape) {
            dialParams.height = if (analog) 0 else dp(200f)
            dialParams.weight = if (analog) 1f else 0f
        } else {
            val side = if (pomodoro) (widthDp - 56f - 16f) / 2f else (widthDp * 0.64f)
            dialParams.height = dp(side.coerceIn(120f, 300f))
            dialParams.weight = 0f
        }
        dialRow.layoutParams = dialParams
        timeSpacer.visibility = if (analog && !pomodoro) View.GONE else View.VISIBLE

        localCity.text = TimeUtil.cityLabel(TimeZone.getDefault().id)
        buildPills(pillsRing, true)
        buildPills(pillsCard, false)

        val buttons = Prefs.buttons(this)
        if (buttons != builtButtons) buildButtons(buttons)
        renderButtons()
    }

    private fun clockText(): String =
        SimpleDateFormat(timePattern(false), Locale.getDefault()).format(Date())

    /**
     * The digital clock is as wide as its column: the whole width upright, the clock side
     * sideways, where the height of the screen also limits it.
     */
    private fun sizeClock() {
        val digits = clockText().length
        if (digits == clockDigits) return
        clockDigits = digits
        val (widthDp, heightDp) = usableSizeDp()
        val pomodoro = Prefs.pomodoroShown(this)
        val columnDp = if (landscape) (widthDp - 64f - 28f) * 0.46f else widthDp - 56f
        // Sized for the widest digits, so the clock does not change size from minute to minute.
        val probe = TextPaint(clockView.paint)
        probe.textSize = 100f
        val per100 = probe.measureText(if (digits <= 4) "0:00" else "00:00")
        var clockDp = if (per100 > 0f) columnDp * 100f / per100 * 0.97f else 120f
        if (landscape) {
            val others = 48f + 28f + 60f + (if (pomodoro) 86f else 0f)
            clockDp = minOf(clockDp, (heightDp - others) / 1.14f)
        } else {
            clockDp = minOf(clockDp, heightDp * 0.24f)
        }
        clockView.setTextSize(TypedValue.COMPLEX_UNIT_DIP, clockDp.coerceIn(56f, 220f))
    }

    /** The rotate button only shows when the tilt sensor cannot tell how the phone is turned. */
    private fun updateRotateButton() {
        val o = DockState.orientation
        val known = o == OrientationClassifier.LANDSCAPE || o == OrientationClassifier.UPRIGHT
        if (known && manualRotation && forcedOrient == null) {
            // Standing again: go back to following the phone.
            manualRotation = false
            requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_FULL_SENSOR
        }
        rotateButton.visibility = if (known || forcedOrient != null) View.GONE else View.VISIBLE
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
        renderPomodoro()
        renderButtons()
    }

    private fun onStateChanged() {
        if (isFinishing || isDestroyed) return
        if (auto && DockState.pickedUp) {
            DockState.pickedUp = false
            DockLog.say("screen: phone picked up, closing")
            finish()
            return
        }
        if (auto && !DockState.mayShow(this)) {
            DockLog.say("screen: no longer resting on a charger or stand (charging=${DockState.charging}, orientation=${DockState.orientation}), closing")
            finish()
            return
        }
        updateRotateButton()
        updateBatteryTimer()
        if (!music.allowed && DockState.listenerConnected && started) music.start()
        renderLists()
        renderPomodoro()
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
            finish()
            return
        }
        batteryRing.set(pct, plugged)
    }

    // ---- Up next ----

    private fun loadEvents() {
        if (demo) {
            val now = System.currentTimeMillis()
            val sample = arrayListOf(
                Event(now + 94 * 60_000L, "Dinner with family"),
                Event(now + 244 * 60_000L, "Badminton with Marcus"),
                Event(now + 17 * 3_600_000L, "Team stand-up")
            )
            if (DemoData.busy) {
                sample.add(Event(now + 19 * 3_600_000L, "Call with the accountant"))
                sample.add(Event(now + 22 * 3_600_000L, "Dentist"))
                sample.add(Event(now + 26 * 3_600_000L, "Lunch with Wei Ling"))
                sample.add(Event(now + 41 * 3_600_000L, "Car servicing"))
                sample.add(Event(now + 46 * 3_600_000L, "Parents visiting"))
            }
            events = sample
            renderEvents()
            return
        }
        if (checkSelfPermission(Manifest.permission.READ_CALENDAR) != PackageManager.PERMISSION_GRANTED) {
            events = emptyList()
            renderEvents()
            return
        }
        if (io.isShutdown) return
        io.execute {
            val found = ArrayList<Event>()
            try {
                val now = System.currentTimeMillis()
                val builder = CalendarContract.Instances.CONTENT_URI.buildUpon()
                ContentUris.appendId(builder, now)
                ContentUris.appendId(builder, now + 7L * 24 * 60 * 60 * 1000)
                contentResolver.query(
                    builder.build(),
                    arrayOf(CalendarContract.Instances.TITLE, CalendarContract.Instances.BEGIN),
                    "${CalendarContract.Instances.ALL_DAY} = 0 AND ${CalendarContract.Instances.BEGIN} >= ?",
                    arrayOf(now.toString()),
                    "${CalendarContract.Instances.BEGIN} ASC"
                )?.use { c ->
                    while (c.moveToNext() && found.size < MAX_EVENTS) {
                        val title = c.getString(0)?.trim().orEmpty().ifEmpty { "Untitled event" }
                        found.add(Event(c.getLong(1), title))
                    }
                }
            } catch (_: Exception) {
            }
            handler.post {
                if (isFinishing || isDestroyed) return@post
                events = found
                renderEvents()
            }
        }
    }

    private fun renderEvents() {
        eventsBox.removeAllViews()
        sectionCounts[SEC_NEXT] = events.size
        if (events.isEmpty()) {
            secNext.visibility = View.GONE
            sizeSections()
            return
        }
        secNext.visibility = View.VISIBLE
        val inflater = LayoutInflater.from(this)
        val now = System.currentTimeMillis()
        for ((index, event) in events.withIndex()) {
            val row = inflater.inflate(R.layout.item_event, eventsBox, false)
            val time = row.findViewById<TextView>(R.id.event_time)
            val title = row.findViewById<TextView>(R.id.event_title)
            time.text = timeOf(event.begin)
            val tag = TimeUtil.dayTag(now, event.begin, TimeZone.getDefault(), Locale.getDefault())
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
            if (index == 0) {
                time.setTextColor(getColor(R.color.accent))
                title.setTextColor(getColor(R.color.text))
            }
            if (index == events.size - 1) row.findViewById<View>(R.id.divider).visibility = View.INVISIBLE
            eventsBox.addView(row)
        }
        sizeSections()
    }

    /** Nudges the layout a few pixels each minute so a static image does not rest on the same OLED pixels. */
    private fun shiftPixels() {
        val d = resources.displayMetrics.density
        shiftIndex = (shiftIndex + 1) % SHIFTS.size
        content.translationX = SHIFTS[shiftIndex][0] * d
        content.translationY = SHIFTS[shiftIndex][1] * d
    }

    // ---- Pomodoro ----

    private fun attachPomodoroGestures(view: View) {
        val detector = GestureDetector(this, object : GestureDetector.SimpleOnGestureListener() {
            override fun onDown(e: MotionEvent): Boolean = true

            override fun onSingleTapConfirmed(e: MotionEvent): Boolean {
                Pomodoro.toggle(this@StandbyActivity)
                renderPomodoro()
                return true
            }

            override fun onDoubleTap(e: MotionEvent): Boolean {
                Pomodoro.skip(this@StandbyActivity)
                renderPomodoro()
                return true
            }

            override fun onLongPress(e: MotionEvent) {
                Pomodoro.reset(this@StandbyActivity)
                renderPomodoro()
            }
        })
        view.isClickable = true
        view.setOnTouchListener { v, event ->
            val handled = detector.onTouchEvent(event)
            if (event.actionMasked == MotionEvent.ACTION_UP) v.performClick()
            handled
        }
    }

    private fun pillMinutes(mode: Int): Int = when (mode) {
        PomodoroEngine.SHORT -> Prefs.shortMin(this)
        PomodoroEngine.LONG -> Prefs.longMin(this)
        else -> Prefs.focusMin(this)
    }

    private fun buildPills(container: LinearLayout, centered: Boolean) {
        container.removeAllViews()
        container.gravity = if (centered) Gravity.CENTER else Gravity.START or Gravity.CENTER_VERTICAL
        val modes = intArrayOf(PomodoroEngine.FOCUS, PomodoroEngine.SHORT, PomodoroEngine.LONG)
        val names = arrayOf("Focus", "Short break", "Long break")
        for ((index, mode) in modes.withIndex()) {
            val pill = TextView(this)
            pill.text = pillMinutes(mode).toString()
            pill.gravity = Gravity.CENTER
            pill.setTextSize(TypedValue.COMPLEX_UNIT_DIP, 13f)
            pill.typeface = android.graphics.Typeface.create("sans-serif-medium", android.graphics.Typeface.NORMAL)
            pill.tag = mode
            pill.contentDescription = "${names[index]}, ${pillMinutes(mode)} minutes"
            pill.isClickable = true
            pill.setOnClickListener {
                Pomodoro.select(this, mode)
                renderPomodoro()
            }
            val params = LinearLayout.LayoutParams(dp(46f), dp(30f))
            if (index > 0) params.marginStart = dp(8f)
            container.addView(pill, params)
        }
    }

    private fun stylePills(container: LinearLayout, mode: Int) {
        for (i in 0 until container.childCount) {
            val pill = container.getChildAt(i) as? TextView ?: continue
            val on = pill.tag == mode
            pill.setBackgroundResource(if (on) R.drawable.pill_on else R.drawable.pill_off)
            pill.setTextColor(if (on) 0xFF000000.toInt() else getColor(R.color.text_2))
        }
    }

    private fun renderPomodoro() {
        if (!Prefs.pomodoroShown(this)) return
        val cfg = Pomodoro.config(this)
        val state = Pomodoro.sync(this)
        val now = System.currentTimeMillis()
        val timeText = TimeUtil.mmss(PomodoroEngine.remaining(state, now))
        val fraction = PomodoroEngine.fraction(state, cfg, now)
        val label = when (state.mode) {
            PomodoroEngine.SHORT -> "BREAK"
            PomodoroEngine.LONG -> "LONG BREAK"
            else -> "FOCUS"
        }

        pomoRing.set(label, timeText, fraction, state.running, state.completed, cfg.rounds)
        stylePills(pillsRing, state.mode)

        pomoReadout.text = timeText
        pomoReadout.setTextColor(if (state.running) 0xFFFFFFFF.toInt() else getColor(R.color.text_2))
        pomoReadout.contentDescription = "Pomodoro timer, $label, $timeText left"
        pomoProgress.progress = (fraction * 1000).toInt()
        stylePills(pillsCard, state.mode)
        val rounds = cfg.rounds.coerceIn(1, 8)
        if (pomoDots.childCount != rounds) {
            pomoDots.removeAllViews()
            for (i in 0 until rounds) {
                val dot = View(this)
                val params = LinearLayout.LayoutParams(dp(8f), dp(8f))
                if (i > 0) params.marginStart = dp(5f)
                pomoDots.addView(dot, params)
            }
        }
        for (i in 0 until pomoDots.childCount) {
            val dot = pomoDots.getChildAt(i)
            dot.setBackgroundResource(R.drawable.dot)
            dot.alpha = if (i < state.completed) 1f else 0.22f
        }

        // Pulse once when a session has just ended.
        val pulse = DockState.pomodoroPulseAt
        if (pulse != lastPulse && SystemClock.uptimeMillis() - pulse < 5000) {
            lastPulse = pulse
            val target: View = if (Prefs.analogClock(this)) pomoRing else pomoCard
            target.animate().cancel()
            target.alpha = 1f
            target.animate().alpha(0.25f).setDuration(350).withEndAction {
                target.animate().alpha(1f).setDuration(350).withEndAction {
                    target.animate().alpha(0.25f).setDuration(350).withEndAction {
                        target.animate().alpha(1f).setDuration(350).start()
                    }.start()
                }.start()
            }.start()
        }
    }

    // ---- Touch lock ----

    private fun setLocked(value: Boolean) {
        locked = value
        touchShield.visibility = if (value) View.VISIBLE else View.GONE
        lockButton.setImageResource(if (value) R.drawable.ic_lock else R.drawable.ic_lock_open)
        lockButton.contentDescription = if (value) "Touches locked. Hold to unlock" else "Lock touches"
        if (!value) {
            lockHint.visibility = View.GONE
            armAutoLock()
        }
    }

    /** A short message next to the padlock: how to unlock, or that the phone refused a button. */
    private fun showHint(text: String) {
        lockHint.text = text
        lockHint.visibility = View.VISIBLE
        handler.removeCallbacks(hideHint)
        handler.postDelayed(hideHint, 2000)
    }

    private fun armAutoLock() {
        handler.removeCallbacks(autoLockRunnable)
        if (Prefs.autoLock(this) && !locked) handler.postDelayed(autoLockRunnable, AUTO_LOCK_MS)
    }

    // ---- Buttons under the clock ----

    private fun buildButtons(chosen: List<String>) {
        hideStrip()
        // The battery circle comes first and stays; the chosen buttons follow it.
        while (buttonRow.childCount > 1) buttonRow.removeViewAt(buttonRow.childCount - 1)
        buttonViews.clear()
        for (id in chosen) {
            val button = ImageView(this)
            button.scaleType = ImageView.ScaleType.CENTER_INSIDE
            val pad = dp(14f)
            button.setPadding(pad, pad, pad, pad)
            button.isClickable = true
            button.setOnClickListener { onButton(id) }
            if (id == ButtonChoice.MUSIC) {
                button.setOnLongClickListener {
                    showStrip(STRIP_MUSIC)
                    true
                }
            }
            val params = LinearLayout.LayoutParams(dp(48f), dp(48f))
            params.marginStart = dp(6f)
            buttonRow.addView(button, params)
            buttonViews[id] = button
        }
        builtButtons = chosen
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
        for ((id, view) in buttonViews) {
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
                ButtonChoice.TIMER -> {
                    val shown = Prefs.pomodoroShown(this)
                    styleButton(view, R.drawable.ic_timer, shown, true, if (shown) "Timer, shown" else "Timer, hidden")
                }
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
                if (camera == null || !Torch.set(this, camera, !torchOn)) showHint(HINT_REFUSED)
            }
            ButtonChoice.TIMER -> onTimerButton()
        }
        renderButtons()
    }

    /** Sound, then vibrate, then mute, then sound again. */
    private fun stepSoundMode() {
        try {
            val audio = getSystemService(AudioManager::class.java)
            if (audio == null) {
                showHint(HINT_REFUSED)
                return
            }
            val before = audio.ringerMode
            audio.ringerMode = when (before) {
                AudioManager.RINGER_MODE_NORMAL -> AudioManager.RINGER_MODE_VIBRATE
                AudioManager.RINGER_MODE_VIBRATE -> AudioManager.RINGER_MODE_SILENT
                else -> AudioManager.RINGER_MODE_NORMAL
            }
            val after = audio.ringerMode
            DockLog.say("button: sound mode $before -> $after")
            if (after == before) showHint(HINT_REFUSED)
        } catch (e: Exception) {
            DockLog.say("button: sound mode refused, $e")
            showHint(HINT_REFUSED)
        }
    }

    private fun toggleDnd() {
        val set = DockState.setDnd
        if (set == null) {
            showHint("Switch on notification access first")
            return
        }
        dndWanted = DockState.readDnd?.invoke() != true
        val accepted = set(dndWanted)
        DockLog.say("button: do not disturb asked ${if (dndWanted) "on" else "off"}, accepted=$accepted")
        if (!accepted) {
            showHint(HINT_REFUSED)
            return
        }
        handler.removeCallbacks(dndCheck)
        handler.postDelayed(dndCheck, 1500)
    }

    /** Shows the timer, or hides it. A running session is only stopped after asking. */
    private fun onTimerButton() {
        when {
            !Prefs.pomodoroShown(this) -> {
                Prefs.setPomodoroShown(this, true)
                applyOptions()
                renderAll()
            }
            Pomodoro.sync(this).running -> showStrip(STRIP_CONFIRM)
            else -> hideTimer()
        }
    }

    private fun hideTimer() {
        Prefs.setPomodoroShown(this, false)
        Pomodoro.resetAll(this)
        applyOptions()
        renderAll()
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

    // ---- Strips: the button row turned into music controls or a question ----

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
        handler.removeCallbacks(stripTimeout)
        stripMode = STRIP_NONE
        stripPlay = null
        strip.visibility = View.GONE
        strip.removeAllViews()
        buttonRow.visibility = View.VISIBLE
    }

    private fun showStrip(mode: Int) {
        strip.removeAllViews()
        stripPlay = null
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
        } else {
            val question = TextView(this)
            question.text = "Stop timer?"
            question.typeface = displayFace
            question.setTextColor(getColor(R.color.text))
            question.setTextSize(TypedValue.COMPLEX_UNIT_DIP, 14f)
            val params = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT
            )
            params.marginStart = dp(12f)
            params.marginEnd = dp(12f)
            strip.addView(question, params)
            stripWord("Cancel", false) { hideStrip() }
            stripWord("Stop", true) {
                hideStrip()
                hideTimer()
            }
        }
        stripMode = mode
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

    private fun stripWord(word: String, strong: Boolean, onTap: () -> Unit) {
        val view = TextView(this)
        view.text = word
        view.typeface = displayFace
        view.gravity = Gravity.CENTER
        view.setTextSize(TypedValue.COMPLEX_UNIT_DIP, 14f)
        view.setTextColor(if (strong) 0xFF000000.toInt() else getColor(R.color.text))
        view.setBackgroundResource(if (strong) R.drawable.strip_pill_on else R.drawable.strip_pill)
        view.setPadding(dp(16f), 0, dp(16f), 0)
        view.minWidth = dp(64f)
        view.isClickable = true
        view.setOnClickListener { onTap() }
        val params = LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, dp(36f))
        params.marginStart = dp(4f)
        strip.addView(view, params)
    }

    // ---- Now, mail and other notifications ----

    private fun currentItems(): List<DockItem> = if (demo) DemoData.items() else DockState.items

    private fun renderLists() {
        val all = currentItems()
        val split = Sections.split(all)
        val showPreviews = Prefs.showPreviews(this)
        val now = System.currentTimeMillis()
        if (openKey != null && all.none { it.key == openKey }) openKey = null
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
     * Gives NOW, MAIL and UP NEXT their share of the lists side (Sections.share) and writes
     * "N more" beside each heading. True when a height changed. Does nothing before the first layout.
     */
    private fun sizeSections(): Boolean {
        val width = lists.width - lists.paddingLeft - lists.paddingRight
        val height = lists.height - lists.paddingTop - lists.paddingBottom
        if (width <= 0 || height <= 0) return false
        sizedWidth = lists.width
        sizedHeight = lists.height

        val sections = arrayOf(secNow, secMail, secNext)
        val scrolls = arrayOf(nowScroll, mailScroll, nextScroll)
        val mores = arrayOf(nowMore, mailMore, nextMore)
        val row = rowHeight()
        val widthSpec = View.MeasureSpec.makeMeasureSpec(width, View.MeasureSpec.EXACTLY)
        val anyHeight = View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED)

        // What is left for rows once the headings, the gaps between sections and the note are taken off.
        var room = height
        for (i in sections.indices) {
            if (sectionCounts[i] <= 0) continue
            val params = sections[i].layoutParams as ViewGroup.MarginLayoutParams
            room -= dp(HEADING_DP) + params.topMargin + params.bottomMargin
        }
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

        val shares = Sections.share(room, row, sectionCounts.toList(), openSection, openExtra, landscape)
        // Sideways the padlock (and the rotate button, when it shows) sits over the right end of
        // the top heading: its "N more" stops short of them.
        val inset = when {
            !landscape -> 0
            rotateButton.visibility == View.VISIBLE -> dp(80f)
            else -> dp(36f)
        }
        val top = sectionCounts.indexOfFirst { it > 0 }
        var changed = false
        for (i in sections.indices) {
            val extra = if (i == openSection) openExtra else 0
            val height = Sections.tidy(shares[i], row, sectionCounts[i], extra)
            val params = scrolls[i].layoutParams
            if (params.height != height) {
                params.height = height
                scrolls[i].layoutParams = params
                changed = true
            }
            mores[i].text = Sections.moreLabel(Sections.hidden(sectionCounts[i], row, height, extra))
            val moreParams = mores[i].layoutParams as ViewGroup.MarginLayoutParams
            val end = if (i == top) inset else 0
            if (moreParams.marginEnd != end) {
                moreParams.marginEnd = end
                mores[i].layoutParams = moreParams
            }
        }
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
        val opened = showPreviews && item.key == openKey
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
        row.findViewById<TextView>(R.id.time).text = TimeUtil.ago(now, item.postTime)
        val sender = row.findViewById<TextView>(R.id.sender)
        if (opened) {
            sender.text = if (item.title == item.appLabel) item.title else "${item.title} · ${item.appLabel}"
            val full = row.findViewById<TextView>(R.id.full)
            val text = item.fullText.ifEmpty { item.text }
            full.text = text
            full.visibility = if (text.isEmpty()) View.GONE else View.VISIBLE
            row.findViewById<View>(R.id.open_app).setOnClickListener { open(item) }
        } else {
            sender.text = item.title
            val preview = row.findViewById<TextView>(R.id.preview)
            if (showPreviews && item.text.isNotEmpty()) {
                preview.text = item.text
                preview.visibility = View.VISIBLE
            } else {
                preview.visibility = View.GONE
            }
            if (last) row.findViewById<View>(R.id.divider).visibility = View.INVISIBLE
            if (!item.priority) {
                // From an app that does not need attention: the same line, in grey.
                sender.typeface = Typeface.create("sans-serif", Typeface.NORMAL)
                sender.setTextColor(getColor(R.color.text_3))
                preview.setTextColor(getColor(R.color.text_4))
                val badge = row.findViewById<View>(R.id.icon).parent as View
                badge.alpha = 0.6f
            }
        }
        row.contentDescription = "${item.title}, ${item.appLabel}"
        row.setOnTouchListener(
            SwipeDismissTouchListener(
                row,
                canDismiss = item.clearable,
                onClick = {
                    if (showPreviews) {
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
        val km = getSystemService(KeyguardManager::class.java)
        if (km != null && km.isKeyguardLocked) {
            waitingForUnlock = true
            DockLog.say("screen: asking the phone to unlock for a tapped notification")
            km.requestDismissKeyguard(this, object : KeyguardManager.KeyguardDismissCallback() {
                override fun onDismissSucceeded() {
                    waitingForUnlock = false
                    DockState.dismissed = true
                    send(pending)
                }

                override fun onDismissCancelled() {
                    unlockNotDone("cancelled")
                }

                override fun onDismissError() {
                    unlockNotDone("error")
                }
            })
        } else {
            send(pending)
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
        finish()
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
        private const val SEC_NOW = 0
        private const val SEC_MAIL = 1
        private const val SEC_NEXT = 2
        private const val AUTO_LOCK_MS = 10_000L
        private const val STRIP_NONE = 0
        private const val STRIP_MUSIC = 1
        private const val STRIP_CONFIRM = 2
        private const val HINT_LOCKED = "Hold the padlock to unlock"
        private const val HINT_REFUSED = "The phone did not allow that"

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
