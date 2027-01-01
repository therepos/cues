# Agent rules

Cues is an Android app (`io.github.therepos.cues`) that shows a clock, the next calendar events and the
notifications that need attention while the phone rests on a charger or stand, like iPhone StandBy.
The owner is non-technical and uses a Samsung S25 Ultra on Android 16. Releases are APKs on GitHub;
Google Play is planned (see Status).

<!-- BEGIN shared: only edit in therepos/.github -->
## Shared rules

Only edit in therepos/.github.
These apply in every therepos repo. This repo's own rules, outside this section, win where they differ.

### Owner

- The owner is non-technical. Discuss first and show a plan or mock; change nothing until the owner says "build".
- Answer with the conclusion in plain words, one to three sentences. Explain only when asked.
- Say what was verified and what was not, and name what the owner should try: most things cannot be tested from here.
- When the owner corrects a name, wording or format, apply it everywhere in the same change and record the rule
  in AGENTS.md, so it is not corrected twice.
- Before adding a rule to a repo, read the shared rules: if it is already there, add nothing; if it holds for
  every repo, add it in therepos/.github.
- When a new technical term comes up, propose a one-line entry for GLOSSARY.md in therepos/.github: it is the owner's
  recall aid for technical words, not for everyday ones.
- On a voice call, do not read results aloud: say they are in the chat, and keep the talk for discussing the approach.

### Documents

- Recall notes are written for the owner: README.md, docs/ and guides. Rules are written for assistants: AGENTS.md.
- History, reasons and plans go in AGENTS.md or log.md, never in recall notes.
- Recall notes start at `## Usage` with no title, use `##` headings only, and end with References, then Resources.
- Usage is one line: what it does and where.
- A tree shows names only, with nothing beside the lines. Notes go under the tree, in its order, as
  `- **label** - text`.
- A note is one line, about 100 characters and 180 at most. It opens with a plain word, never code.
- A note says what the item is for, or the one thing easily forgotten. Leave out what the name already says.
- `ci-readme.yml` checks recall notes with `.github/scripts/lint-readme.py` from therepos/.github.

### Files

- AGENTS.md sits at the repo root. CLAUDE.md holds only `@AGENTS.md`, so every assistant reads the same rules.
- Workflows are named `ci-<name>.yml`. Helpers used only by workflows live in `.github/scripts/`.
- Interface text is for non-technical users: short labels, no jargon, errors that say what to do.

### Safety

- Never commit tokens, passwords, LAN IPs, serial numbers, MAC addresses or personal data: most repos are public.
  Write `<host-ip>` in examples.
- No AI model names in commits, comments or docs.
- Push to `main` only as this repo's own rules say; with no rule, ask first. In some repos a push to `main`
  publishes a release.
- Run negative tests on a temp copy, never via `git checkout`, which drops uncommitted edits.
- Check each edit landed before reporting it.
- In cloud sessions use `gh api repos/...`: `gh pr` and other GraphQL commands are blocked there.
<!-- END shared -->

## Working with the owner

- Nothing here can be tested on his phone: name what he should try there.
- Do not log that he saw or liked something (1 Jan 2027): this file is for rules and for what is still
  unchecked. When he confirms a thing on his phone, take it off the unchecked list in Status and add nothing.

## Layout

- `app/src/main/java/io/github/therepos/cues/`
  - `DockListenerService.kt`: notification listener; gathers the facts and opens the screen (`evaluate()`).
  - `OpenRules.kt`: the decision itself as a pure function (`OpenRules.blocked`, unit-tested), and
    `ScreenOffWatch`.
  - `StandbyActivity.kt`: the charging screen. Clock side, top to bottom: the clock block, the button row
    (battery circle, up to three chosen buttons, the eye when something is hidden, the padlock) and Up next
    (the day bar and the events). Lists side: NOW and MAIL, one line each, sized by `sizeSections()`. Also the
    touch lock, the hint above the button row, the strips, the keypad for the reading PIN and the rotate button
    (in the corner sideways, in the button row upright).
  - `Choices.kt`: pure and unit-tested. `ButtonChoice` (which buttons, their order, the limit of 3),
    `AttentionApps` (which apps count), `Sections` (the split into NOW and MAIL with the other apps last,
    live lines first, `share`: the height each section gets, `tidy`: no sliver of a row at its end, `fill`: spare whole rows
    handed back, `hidden`: the "N more" count), `MediaNotice` (which notifications are a player's),
    `LockScreen.decide` (what a locked phone may show: in full, hidden, or left out) and `LiveLine` (the
    apps chosen for a live line and their names, which notifications make one, its start and running time).
  - `DayPlan.kt`: pure and unit-tested. `DayPlan` (the rows of Up next, what the day bar covers and
    marks, where on the bar they are drawn, and which event a tap on it picks) and `PauseRules` (how long a
    pause lasts and how it is said). `DayBarView.kt` draws the bar and takes the taps on it.
  - `LogBook.kt`: the log, pure and unit-tested (`LogBook`: adding, the limit of 60, no repeats, day
    headings, the text for Copy), and `CueLog`, which keeps it in the app's own storage. `LogActivity.kt`
    shows it.
  - `ReadingPin.kt`: pure and unit-tested. `ReadingPin` (the salted, stretched hash and its check) and
    `PinTries` (the wait after wrong tries).
  - `SectionScrollView.kt`: the scrolling rows of one section; fades at its bottom edge only.
  - `Controls.kt`: `MusicControl` (the playing app's media session, through notification access) and `Torch`.
  - `BatteryRingView.kt`: the battery circle, amber while charging and grey otherwise. `TimerRingView.kt`:
    the Timer button, an outline at rest and a draining ring with the minutes left while a session runs.
  - `MainActivity.kt`: setup steps and options; `TestHook` (debug builds only) for the emulator tests.
  - `ButtonsActivity.kt`, `AppPickerActivity.kt`, `LivePickerActivity.kt`: the choosers for the buttons, for the
    apps that need attention and for the apps that get a live line.
  - `DockState.kt`: shared state, `DockLog` (logcat tag `Cues`), `Prefs`.
  - `PomodoroEngine.kt` (the timer's cycle of work and breaks, a pure state machine, unit-tested),
    `Pomodoro.kt` (storage, alarm, alert).
  - `TimeUtil.kt`: `OrientationClassifier`, `StillnessTracker`, `PickUpWatch` (picked up, or only turned), formatting.
  - `AnalogClockView.kt`, `SwipeDismissTouchListener.kt`, pickers, `DemoData.kt`.
- `app/src/main/res/layout/` and `layout-land/`: `activity_standby.xml` includes `panel_time` (the clock side)
  and `panel_attention` (the lists side);
  a notification is `item_line` or, tapped open, `item_line_open`; a calendar event is `item_event`.
  `panel_attention` is one file for both orientations.
- `.github/scripts/`: `emulator-test.sh` (walkthrough), `ui.py` (screen dump helper), `merge-parts.py` (joins
  the walkthrough's four parts), `check-results.py` (pass/fail gate). Used only by the workflows.
- `PRIVACY.md`: the privacy policy, linked from the setup screen.
- `store/`: Google Play. `GOOGLE-PLAY.md` (the owner's steps, listing text, form answers), `images/`
  (icon, feature graphic, screenshots) and `make-images.py`, which remakes them from the emulator screenshots.

## Build and release

- Kotlin, plain Views, no androidx or other libraries. minSdk 31, target and compile SDK 36.
- Cloud sessions cannot compile (Google's SDK hosts are unreachable): GitHub Actions builds and tests.
- Every push to `main` runs `ci-build.yml` in three jobs: `build` (build, unit tests, lint), `walkthrough`
  (the emulator walkthrough on Android 14 and Android 16, each cut into four parts on four emulators, eight
  side by side) and `publish` (joins the parts, gives the verdicts, publishes). A run takes about 14
  minutes: 1 to 2 for the build, 11 to 12 for the longest part (some 3 of them its emulator's start and
  8 to 9 its steps), under 1 to publish (it was 18 to 19 with three parts, 126 checks).
  It publishes release `v1.0.<build number>` only when both walkthroughs print `PASS`, with
  `Cues.apk` and `Google-Play-Cues.aab` (the bundle Google Play takes), both signed with the Cues key.
  So a push to `main` is a release: put `[skip ci]` in the commit message when the app itself does not change.
- Which changes get a trial run on a branch first (the owner, 1 Jan 2027): one that changes how the charging
  screen looks or when Cues opens or closes does, as a pass on `main` publishes at once, before anyone has
  looked at the screenshots, and checks can pass while a screen looks wrong. Push a branch and run
  `gh workflow run ci-build.yml --ref <branch>`; a branch never publishes. Look at the screenshots, then
  fast-forward `main` once both walkthroughs pass.
- A small, contained change (the launcher icon, a wording, a colour value) goes straight to `main`: a run that
  fails there publishes nothing, and it saves a run of a quarter of an hour.
- Spend runs with care, each is a quarter of an hour of waiting:
  - Put logic in pure functions and unit tests first; a walkthrough is for what only a phone can show.
  - Finish a group of related changes, re-read them for compile errors, then run once. Not one run per edit.
  - While iterating on a branch, run one Android version: `-f android=16` (or `14`). Android 16 is the
    owner's. Run both before `main`; a run with one version never publishes.
  - Do not pick parts (`-f parts=3`) to save time: every part takes about as long as the whole run, so it
    saves about a minute. The owner dropped it for that reason (31 Dec 2026). The input still exists; a run
    with some parts reads `PARTIAL`, never `PASS`, and never publishes.
  - A change that does not touch the app (docs, `store/`, workflows) goes to `main` with `[skip ci]`.
  - Wait for a run with one long `sleep` between checks, not a tight loop.
- Preview, for the owner to look at a change to the interface on his phone before the full run:
  `gh workflow run ci-build.yml --ref <branch> -f preview=true`. About 2 minutes: it builds and signs, runs no
  walkthrough, and publishes `Cues.apk` as pre-release `v1.0.<build number>-preview`, titled untested and never
  marked latest. It installs over the current Cues, and the next real release installs over it. Use it for how
  things look; never for when Cues opens or closes, where only the walkthroughs find the faults. Tell him it is
  untested. It leaves `ci-build-output` alone. From a branch whose workflow files differ from `main` it is refused
  with the 403 below.
- A release fails at the last step with `HTTP 403: Resource not accessible by integration` when `main` receives a
  change to a workflow file while the run is going: GitHub will not tag the older commit. Nothing is wrong with
  the app; start the run again on `main` (`gh workflow run ci-build.yml --ref main`) and keep `main` still until
  it ends. Seen once, with build 42.
- Results land on the `ci-build-output` branch: `emulator/` (Android 14) and `emulator36/` (Android 16), each with
  `verdict.txt`, `results.txt`, screenshots, screen dumps and `cues_log.txt` (why the screen opened or not).
  Those are the parts joined (in a run of some parts, only those); each part's own `results-N.txt`, `steps-N.txt` and `cues_log-N.txt` are there too.
  Look at the screenshots, not only the verdict. The top level has the APK, `Google-Play-Cues.aab`,
  `aab_signature.txt` and `aab_check.txt` (Google's bundletool check and the bundle's manifest).
- `ci-cleanup.yml` deletes branches already merged into `main`; `ci-build-output` is kept.
- The build number is the workflow's run number plus 33, set at the top of `ci-build.yml`. Renaming that file
  restarts GitHub's count, so raise the 33 to the last build number, or phones will refuse the update.
- Signing key: repo secrets `KEYSTORE_BASE64` and `KEYSTORE_PASSWORD` only. Never commit it, never print it.
  The workflow refuses to publish an APK signed with any other key.
- Cloud sessions cannot create releases, set secrets, change repo settings, delete branches or merge pull
  requests, and GraphQL `gh` commands are blocked: use `gh api repos/...` (REST) and leave the rest to CI or the owner.
- Release `v1.0.11` is broken; never point anyone to it.

## Rules

- No internet permission, no ads, no analytics, no third-party code: `PRIVACY.md` promises this. A change to
  permissions or to what the app reads updates `PRIVACY.md` in the same commit.
- Google Play rules already applied, keep them: exact alarms only through the user-granted
  `SCHEDULE_EXACT_ALARM` (setup step 5), never `USE_EXACT_ALARM`; no `REQUEST_IGNORE_BATTERY_OPTIMIZATIONS`
  (step 4 opens the app's settings page); the notification-access button explains what is read before opening
  the Android setting.
- Opening by itself relies on the appear-on-top permission. Every reason it does not open is logged once as
  `open: not now, <reason>`; add a reason for each new condition in `OpenRules.blocked`, with a unit test.
  Reasons that pass by themselves carry a retry time: `evaluate()` runs again by timer while the phone is held
  awake, as the tilt sensor alone may not report in time.
- Never open while the screen is still switching off. The phone counts as "screen off" the moment the power
  button is pressed, but the screen-off broadcast comes up to a second later; opening in between made that
  broadcast look like the user switching Cues off, and it stayed shut until the next unlock
  (`ScreenOffWatch`, emulator check `opened_while_screen_switching_off`).
- "Closed by the user" (`dismissed`) ends at every lock, whatever is on the display then; it once survived a
  lock made while the preview was showing. Only `suppressed` outlasts a lock.
- "Switched off with the power button" needs a screen that had been showing for 2 seconds (`settled()`), both
  in `onStop` and on the screen-off broadcast. A screen hidden or dark within moments of opening is closed
  without that mark (`lingerCheck`, `darkCheck`) and tried again.
- A screen that goes off while the phone's unlock prompt for a tapped notification is up, or within 3 seconds
  of it going away, is not the power button either (`unlockPromptRecent()`): Cues closes without `suppressed`
  or `dismissed` and opens again (emulator checks `reopen_after_unlock_prompt_screen_off`,
  `unlock_prompt_not_power_button`; they set a PIN, as there is no unlock prompt without one).
- Never open during a call (`AudioManager.getMode`): the call screen shows over the lock screen and would be
  covered. If Cues ever stays shut for no reason, check for an app that leaves a call mode set.
- Covered keeps it shut on a charger too: on a power bank in a pocket or bag the phone counts as charging.
  The owner's phone reads the proximity sensor correctly off the charger; a phone that reads it wrongly would
  not open at all, so look there first if another phone never opens.
- A charger back within 10 seconds of dropping out (wireless pads do this) is not a new plug-in: it does not
  clear `suppressed` or `dismissed`.
- Never open on a phone with a PIN, pattern or password before its lock screen is up: phones that lock a few
  seconds after the screen goes off would be woken unlocked, and this screen keeps them on.
- Never use `onUserLeaveHint`: it fires right after a launch from sleep and closes the screen.
- The screen-off broadcast can arrive after the screen has reopened. "Power button" versus "left for another
  app" is decided in `StandbyActivity.onStop` from `PowerManager.isInteractive`, not from the broadcast.
- Guard launches with `DockState.standbyVisible`, not `standbyAlive`: a screen left alive in the background
  once blocked every later launch.
- From Android 15 the system no longer keeps the window clear of the camera cut-out: the root view pads itself
  from the cut-out insets. Sizes come from `usableSizeDp()`, not `resources.displayMetrics`.
- Back gesture: `OnBackInvokedCallback` on Android 13 and later, `onBackPressed` on Android 12. Keep both.
- The pomodoro end is timed twice: the system alarm (late without step 5) and an in-app timer that is on time
  while the phone is awake. `Pomodoro.sync` alerts once however many of them fire.
- The layout shifts by up to 3 dp every minute against burn-in, so position checks need that tolerance.
- Every text uses the phone's own font (`sans-serif-medium`): the owner found a separate clock font looked odd
  next to the second clock. Space Grotesk in `store/fonts/` is only for the store banner's title.
- The whole plan of the screen, decided by the owner on 31 Dec 2026 (mock 24):
  - Clock side, top to bottom: the clock block, the button row, Up next. Lists side: NOW, then MAIL.
    Up next is back under the clock because the everyday use is watching the day while working, without
    opening the calendar, and there was no room for a bar for the current event on the lists side.
  - Positions are fixed so that nothing jumps between clock styles: Up next has a set height (`upNextDp`,
    its rows counted in `nextRows`), the button row too, and the clock block takes what they leave of the
    height sideways and a set share of it upright (`applyOptions`), whatever the clock style and whether the
    timer runs. Only the clock itself (the digits, or the dial) is sized to fit its block, once the block
    has been laid out (`sizeBeforeDraw`). The digital clock is centred in its block; the date row (date
    left, second city right) stays above the digits; the dial keeps its windows and its city caption.
    Emulator checks `fixed_positions_sideways` and `fixed_positions_upright`.
  - Upright the screen starts 10dp under the camera (`TOP_DP`; it was 56dp), and the digital clock sits at
    the top of its block with the spare room under the digits, not centred in it: the owner found the top
    of the screen wasted (1 Jan 2027, mock 34, his choice D). He chose this over moving the button row and
    Up next up with the digital clock, so they stay where the dial screen has them. Sideways nothing changed.
    Emulator checks `top_gap_upright` and `top_gap_upright_dial`.
  - Upright the rotate button, when it shows, is a circle of the button row, before the padlock
    (`rotate_row`; sideways it stays in the top corner, `rotate_button`). In the corner it kept the content
    56dp down, and it shows whenever Cues is not reading the tilt (the preview, and once the watch has ended),
    so the owner still saw the gap on `v1.0.68` (1 Jan 2027, mock 35, his choice E). With the eye and the
    rotate button both showing the row can hold seven circles: they then move closer (`fitButtonRow`).
  - Upright the content ends clear of where the phone's own buttons sit although they are hidden, and at
    least 24dp above the edge (`BOTTOM_DP`, set with the cut-out padding): on his phone, with three buttons
    at the bottom, MAIL ran close to the edge. Emulator checks `bottom_gap_upright` and `rotate_button_place`.
  - Up next: the heading with "N more", a thin day bar, then the events, scrolling inside themselves: 2 rows
    sideways, 2 or 3 upright. The event under way comes first, bold, with "24 min left" in soft amber and no
    time of its own; then the coming ones, nearest first, the first of them with its time in amber; today's
    all-day events ("All day") come last. They sat before the coming ones until the owner's two all-day
    events took both rows in sight and hid his event at 23:59: Up next "is not focusing on the next coming
    up" (31 Dec 2026). Up to 10; with more, the furthest coming ones are dropped, not the all-day ones. Without calendar access Up next is left out and the clock block takes its room;
    with no events it keeps its place and says "Nothing in the next 7 days".
  - The day bar (`DayBarView`, drawn 8dp high, rounded): a white line a little taller than the bar at the
    exact time; amber from that line to the right end, for the part of the day still left; the dark track
    to its left, for the part used. Time runs left to right, so the amber starts full and shrinks toward the
    right end. Marks for today's timed events: dark on the amber for those still to come, a quiet grey
    (#4A4A4A) on the track for those over, the one under way split at the line. Amber was the part used at
    first; the owner had it reversed (31 Dec 2026): amber should hold what is still ahead, the time and the
    events left, as on the Timer button, where amber is also what is left. It covers from the earlier of 07:00
    and the first event (down to the hour) to the later of 23:00 and the last one (up to the hour); all-day
    events are not marked (`DayPlan`, unit-tested). It moves each minute.
  - The day bar is tappable. It was an overview only at first; the owner then wanted to jump from the bar to
    the event (31 Dec 2026). A tap scrolls Up next so that the picked event is its first row and lights that
    row in soft amber for 1.5 seconds (`jumpFromBar`, colour `jump_row`). Most important to him: a tap on the
    white line, or within 16dp of it, goes to the event under way, or with none under way to the next one
    coming. Elsewhere the tap picks today's event nearest in time to that point among those still listed
    (`DayPlan.pick`, unit-tested); all-day events have no mark and are reached by scrolling. The touch lock
    stops it like every other touch.
  - The bar looks 8dp high but its view is 32dp high, so that a finger finds it: it reaches 13dp up over the
    heading and 3dp down over the first event through negative margins in `panel_time.xml`, and lies above
    both (`translationZ`) to get those touches. Nothing else moved: the bar is drawn 20dp below the top of
    its view (`CENTRE_DP`), where it was. Change the margins, the height and `CENTRE_DP` together.
  - The day runs between the bar's rounded ends, 4dp in from each side (`DayPlan.barX`): a mark at the very
    end of the day (the owner's event at 23:59) used to lie in the rounding and looked cut off. A timed event
    without a length is marked too, at the least width (3dp), which reaches back from the end of the bar.
  - Red marks what is happening now, in three places (the owner, 31 Dec 2026): a live line, the event under
    way in Up next and the line on the day bar. Red is `live` #FF5A4F, on the dark red circle `live_bg`
    #2A1513 for an icon; a name or title beside it is the soft red `live_text` #FFB3AD. Amber stays for what
    is ahead (the time left, the next event's time) and for attention (the badges).
  - The event under way in Up next: its calendar icon red on the dark red circle, its title soft red and
    bold, "24 min left" in grey (`text_3`; it was soft amber).
  - The line on the day bar is red with a soft glow while an event is under way, and white when none is
    (`DayBarView.set(..., underWay)`). A dark edge beside the red line keeps it clear of the amber.
  - NOW and MAIL fill the lists side from top to bottom, level with the top and the bottom of the clock
    side. Each has a fixed heading and scrolls inside itself, with a soft fade at its bottom edge where that
    edge cuts through a row (`SectionScrollView`; none where it ends on a whole row). A section never ends on
    a sliver of a row (under half of it), which showed the edge of an icon and no text (`Sections.tidy`). An
    empty section is hidden and the other takes its room; a short one gives its spare room away; every shown
    section keeps at least one row (`Sections.share`, unit-tested; `sizeSections()` applies it before each
    draw, as the room is only known after layout). Room for whole rows that tidying leaves over goes to NOW
    first, then MAIL (`Sections.fill`); what is then left, less than a row, goes between the two, so that
    MAIL ends at the very bottom.
  - "N more" sits in each heading, right-aligned and grey: the rows out of sight before any scrolling
    (`Sections.hidden`). There are no "N more" rows, no "more from other apps" row and nothing to expand.
    Sideways the rotate button, when it shows, sits over the right end of the top heading of the lists side,
    so that heading's "N more" stops short of it (emulator check `more_clear_of_rotate_button`). Otherwise
    every "N more" reaches the edge of its side (`more_reaches_the_edge`).
  - Other apps are folded in, in grey: NOW lists the attention items that are not mail, then the other apps'
    notifications that are not mail; MAIL lists attention mail, then other mail. Newest first inside each
    group. The amber badge counts only the attention items and is hidden at 0. UP NEXT loads up to 10 events.
    Grey lines are dim on purpose (the owner asked for dimmer, 31 Dec 2026): name `grey_name` #7C7C7C in
    regular weight, text `grey_text` #5C5C5C, age `grey_age` #4A4A4A, icon at 45%.
  - A music or video player's notification is left out of the lists (`MediaNotice.isPlayback`: category
    transport, a media session, or a media style): a paused song showed as a grey line under NOW, and no song
    or artist name may be shown.
  - A tap opens a line in place (whole text, "Open app") and never asks for the unlock; only "Open app" does
    (`open(item)`). With message text switched off a tap goes straight to `open(item)`, so no text is revealed
    on a locked phone. The opened line is amber at 40% over black with light text, as solid colours
    (`open_panel` and the other `open_` colours), 12dp corners.
  - Sideways the section with the opened line takes the room it needs and the other shrinks to one row;
    upright it grows only as far as the opened line and the row after it need. Everything returns when
    the line closes. An opened line stays open when the screen is opened again (it is the same screen).
  - The heights of a heading (24dp) and a line (35dp plus a 1dp divider) are fixed in the layouts and repeated
    in `StandbyActivity` (`HEADING_DP`, `LINE_DP`): change both together.
  - A mostly sideways drag on a line clears it, a mostly vertical one scrolls its section
    (`SwipeDismissTouchListener` gives way past the touch slop).
- The live line: a line pinned at the top of NOW while an app the user chose has an activity in progress
  (the owner's case: a voice recording that he wants to see is still running).
  - Source: ongoing notifications, which are otherwise left out as before, from the apps ticked under "Live
    line" on the setup screen (`LivePickerActivity`, `Prefs.liveApps`: package to name). Ticking an app asks
    "Show as", with the app's own name filled in; unticking takes it out. Nothing is chosen by default.
  - The line shows a red dot, the "Show as" name in soft red, the word "Live" and the time it has run
    ("02:14", "1:02:14" from an hour on), ticking each second. Never the notification's title or text, nor
    the app's real name: the owner shows Samsung's Voice Recorder as "Voice Memo", because the real name
    draws questions from someone who happens to see the phone. An onlooker must learn nothing from it.
  - It is not counted in the amber badge, cannot be swiped away, and a tap does nothing: it must not open
    the app or reveal anything on a locked phone. It shows on a locked phone too, whatever the lock screen
    rule and "Show message text" say, as it names only what the user chose to call it. One line for each
    chosen app that is live, the longest running first (`Sections.split` puts them first).
  - The time counts from the notification's own stopwatch when it has one (`when` with
    `EXTRA_SHOW_CHRONOMETER`, not counting down), else from when it was posted; the listener keeps the
    earliest start it has seen for an app (`liveSince`), as an app without a stopwatch may post its
    notification afresh every second (`LiveLine.started`, `LiveLine.since`, unit-tested).
  - `PRIVACY.md` says what is noted for it. Keep the two in step.
- An app needs attention when (covered and not unticked) or ticked. Covered: the built-in chat and mail lists in
  `DockListenerService`, or seen sending a notification with category message, email, call or missed call
  (`Prefs.seenApps`, package names only). The old `attention_apps` set is carried over as ticked apps.
- Buttons: Music, Sound mode, Do not disturb, Torch, Timer, Pause, at most 3, in that order (`ButtonChoice`).
  The row is the battery circle, the chosen buttons, the eye (only when needed), the padlock. None needs
  a permission: music and do not disturb ride on notification access (hooks in `DockState`, like
  `cancelNotification`), the torch uses `CameraManager.setTorchMode`. A button whose permission would have to be
  added is left out instead. Every call is wrapped: a refusal shows "The phone did not allow that" and goes
  into the log.
- The default buttons are Music, Sound mode, Timer: the owner does not use do not disturb, which stays in the
  chooser. A choice the user saved is kept.
- Sound mode and Do not disturb answer every tap, as the owner found they "do not really do anything": the icon
  changes with the state (speaker with waves, phone with vibration marks, speaker with a cross; a circle with a
  bar for do not disturb, amber when on, not a moon, which suggests sleep), and a hint above the button row
  names the new state ("Sound", "Vibrate", "Mute", "Do not disturb on", "Do not disturb off"). The state is
  read back a moment after the call (`soundCheck`, `dndCheck`), never assumed.
- The padlock (touch lock) is the last circle of the button row, the same size as the others: easier to find
  and larger than in the corner (the owner, 31 Dec 2026). Outline when touches work, amber with a closed
  padlock when locked; a tap locks, a hold unlocks. The shield over the screen lets only touches on the padlock
  through (`touchShield`'s touch listener). The rotate button took the padlock's old corner.
- The hint (`lock_hint`) is placed in code just above the button row (`placeHint`); it is invisible, not gone,
  between hints, so that it can be placed before it shows.
- No song, artist or player name is read or shown: `PRIVACY.md` says so.
- A strip (music controls, the timer's details, the pause choices) replaces the button row in place; nothing
  floats over other content. It goes back on a choice, on Close, on a touch elsewhere, or after
  `DockState.stripMs` without a touch.
- The timer lives in its button; there is no timer block on the screen (the ring beside the dial, the card
  under the digital clock and the 25/5/15 pills were removed: they crowded the clock side, and the button can
  show it). Idle: an outline with the stopwatch. Running: a ring that drains with the stage, the minutes left
  inside (rounded up), amber during work and white during a break. Paused: the same, still, in grey
  (`TimerRingView`). A tap starts, pauses or resumes; a hold opens the strip: the exact time left, "Round 2
  of 4", Skip (next stage), Reset (back to idle), close. No "Focus", "Short" or "Long" on the charging
  screen; the options call the lengths Work, Break and Long break. The cycle itself is `PomodoroEngine` as
  before. The timer exists when its button is chosen: there is no "show timer" switch, and unticking the
  button resets a session. The pulse at the end of a stage is on the button.
- Pause (a button to choose) keeps Cues from opening by itself for 1 h, 3 h, until tomorrow (06:00 the next
  morning) or until Resume: for times such as a social event when the reminders are not wanted, with an end
  so that it is not forgotten. Choosing closes Cues. `OpenRules.blocked` says "paused until <time>" (or
  "paused"); the log gets "Paused until ..." and "Resumed"; while paused the setup screen says so at its top,
  with a Resume button. The preview from the setup screen still works. The end is kept in `Prefs.pausedUntil`.
- The log ("Review log" on the setup screen, under the first switch) replaced the single line "Last time it did
  not open": the owner wanted to look back over more than the last reason. It keeps the last 60 entries, on the
  phone only: "Opened: <how it rested>, <charging or not>", "Closed: <why>", "Did not open: <why>", and a
  button the phone refused. Only showings that opened by themselves are logged, each once (`noteOpened`,
  `close(why)`): every new way of closing goes through `close` with a plain sentence. Copy puts the log on
  the clipboard.
- "Did not open" comes from `Blocked.note`: give every new reason in `OpenRules.blocked` either a note in
  plain words that says what to do, or none when it is only a short wait or a phone in use. It is recorded
  only when the phone was locked or its screen off (`OpenRules.noteFor`). "Closed by the user" has no note:
  the log's "Closed: you left it" covers it. The same sentence is not written again within a minute, nor
  within 10 minutes while it is still the newest entry (`LogBook.add`).
- Off the charger, turning the phone to another position Cues shows for (upright, sideways, flat with that
  option) is not picking it up: Cues stays open and the pick-up watch goes on from the new position
  (`PickUpWatch`, unit-tested). The owner's Cues closed, and stayed shut until the next lock, whenever he
  turned the phone on its stand. A turn must come to rest within 4 seconds and hold still for 1.5 seconds,
  more closely than a hand does; anything else is picked up, 4 seconds after it began (it was 0.4 seconds).
- On a locked phone Cues shows no more of a notification than the phone's own lock screen would
  (`LockScreen.decide`; option "On a locked phone, hide what the lock screen hides", on by default): Cues must
  not be a way round the phone's own setting. "Locked" needs a PIN, pattern or password. In full, hidden (the
  app's name for the sender and six dots for the text) or left out, from the notification's visibility, the
  app's or channel's override, and the phone's settings `lock_screen_show_notifications` and
  `lock_screen_allow_private_notifications` (read in a try/catch; unreadable means only the first two decide).
  "Show message text" off still shows no text for anything.
- Hidden messages are shown after the reading PIN, a PIN of Cues's own typed on Cues's own keypad (the eye in
  the button row, or a tap on a hidden line). The owner's reasons: a docked phone is awkward for a fingerprint;
  the reading PIN keeps the phone itself locked; Cues cannot lock the phone again, so the phone's real unlock
  (`requestDismissKeyguard`) was rejected for this; and the phone's own PIN is never asked for or seen by Cues.
  - The eye shows only while something is hidden or left out, or while reading is on: crossed and outlined
    ("Show hidden messages"), amber and open ("Hide messages"). No line of text on the screen says so.
  - Reading is never kept: it ends on a tap on the amber eye, when the screen goes off, when Cues leaves the
    display, and when the phone is seen unlocked. On an unlocked phone everything shows and there is no eye.
  - The keypad takes the place of the clock side and covers nothing of the lists. It closes on Cancel, on the
    right PIN, after 20 seconds without a touch, when the screen goes off and when touches are locked.
    "Wrong PIN" stays until the next key.
  - After 5 wrong tries in a row the keypad refuses for 30 seconds, doubling with each further 5 up to 10
    minutes (`PinTries`); the count is kept, so closing Cues does not reset it.
  - Only a salted, stretched hash is kept (`ReadingPin`: PBKDF2WithHmacSHA256, 100,000 rounds, compared in
    constant time), with the number of digits, so the keypad knows when the PIN is complete. It is checked off
    the main thread. Set, changed or removed under the option, without the old PIN: the options screen is only
    reached on an unlocked phone. With none set, the eye says "Set a reading PIN in the Cues options".
  - "Open app" still asks for the phone's own unlock, as before (`afterUnlock`).
- The launcher icon (`ic_launcher_fg.xml`) is a clock ring cut into four parts with a red dot at the centre (the red
  of what is happening now), on a dark tile (`ic_launcher_bg.xml`, #2A2A2D fading down to #121214 in the part that shows). The tile was
  pure black; the owner missed the subtly raised edge that Stacks's tile has, which the phone adds and pure black
  hides (1 Jan 2027). The artwork itself stays flat: he rejected an edge drawn on the ring. On the ring: the top part is full amber, the others fade round the clock. The owner chose it to sit beside
  Stacks and Places: flat colours, one bold shape, no glow or gradients, every part on the circle. It is drawn at
  the scale of the Stacks icon and a touch larger, as a circle looks smaller than an angular mark.
  `store/make-images.py` draws the same mark (`draw_mark`): change both together.
- The sample content (`DemoData.kt`) uses generic app names (Messages, Mail): it becomes the Google Play
  screenshots, where other companies' app names are not allowed.

## Tests

- Every behaviour change gets a line in `.github/scripts/emulator-test.sh` (`result "<name>: ..."`) and a
  check in `.github/scripts/check-results.py`; pure logic gets a unit test.
- The walkthrough runs in four parts, each on a fresh emulator (`PART=1|2|3|4`; unset runs all in order on one).
  The steps are functions (`stretch_...`) and the end of `emulator-test.sh` says which part runs which
  (`part_1` to `part_4`):
  part 1 the sample screens sideways and upright, lines, the button row and its strips (`stretch_buttons`,
  `stretch_screens`, and `checks_screens` on their dumps) and the lists sideways (`stretch_lists_sideways`);
  part 2 setup, real notifications, the choosers and the pomodoro;
  part 3 opening and closing by itself on a charger and without one, lying flat, Pause (`stretch_pause`)
  and what is red, with the live line's chooser (`stretch_live`);
  part 4 the lists upright (`stretch_lists_upright`), the locked phone, the reading PIN and the call.
- A part starts from nothing: it sets the options, notification access and notifications it needs in its own
  function at the end of the script (`start_closed` is the state parts 3 and 4 open by themselves from). A new
  step goes into the stretch it belongs with; if it relies on state from another part, set that state in the
  part's function. A new stretch goes into the shortest part (8 to 9 minutes of steps each; the times are in
  each `steps-N.txt`). `stretch_buttons` and `stretch_screens` stay in one part: `checks_screens` reads the
  dumps of both.
- The number of parts is `PARTS` in `merge-parts.py` and the `part_N` functions; the workflow asks
  `merge-parts.py --list`, so a fifth part needs no change to `ci-build.yml`.
- A part ends `results-N.txt` with the line `part N complete`, which is not a result. `merge-parts.py` asks for
  it from every part that ran: without it the verdict fails, in a run of some parts too (where missing result
  lines alone cannot fail it, as nobody says which part owes which check).
- A part writes `results-N.txt`, `steps-N.txt`, `cues_log-N.txt`; screenshots and dumps keep their names, so no
  two parts may use the same name. Checks on saved dumps (`checks_screens`) run in the part that saved them.
- `merge-parts.py` joins the parts and runs `check-results.py`. A check with no result line fails, so a part that
  crashed or left nothing fails the verdict. Counts taken from the log (crashes, not responding, opened while
  switching off) are made per part and added up: a new one goes in `SUMMED` in `merge-parts.py`.
- Drive the app with `am start ... --es cues_test "<tokens>"` (tokens are listed in `TestHook`).
- `open` waits for the screen it asked for to be in front, then 3 seconds; give a number to wait just that long.
- Count only Cues's own crashes: the Android 16 emulator's system UI crashes on its low-battery warning.
- The emulated phone has a 128 px camera cut-out at the top; the emulator's cut-out overlays do not change it.
- Tap dialog buttons with `tap_exact`: `tap_on` matches the first text that contains the words.
- Capitals do not count for `tap_on` and `tap_exact`, so the heading "NOW" and the age "now" are the same to
  them: count headings in a saved dump with `label`. `ui.py layout` gives positions; compare differences only.
- A strip closes itself after 6 seconds, sooner than a screenshot and dump take: open with `longstrips` to look
  at one, and `shortstrips` to test the timeout.
- The sample content has too few lines to make every section scroll: the `busy` token adds more lines and
  events (`notbusy` takes them away again). Lines scrolled out of a section are not in a screen dump.
- A screen dump cuts every view down to what shows inside its parents, so a section pushed off the screen reads
  as short or missing, never as overflowing: `ui.py sections` gives each section's shown height and one row's
  height, and the checks ask for at least one whole row under each heading. `drag_inside <id> <pixels>` scrolls
  a section; `ui.py idtext` reads the number beside a heading (`none` when it is hidden).
- The sample content has an event under way ("Budget review with finance", 24 minutes left) ahead of the
  coming ones, and always the Timer button among the default buttons. `pomostart` starts a session, `pomoreset`
  puts the timer back to idle, `short1` makes the work one minute long.
- `ui.py layout` gives the clock side (the block, the button row, Up next's heading, bar and events) and the
  headings of the lists side; `ui.py sections` the lists side (`unused`: its room above NOW and below MAIL).
- `busy` also adds an all-day event of today ("School holiday"), the last row of Up next. `ui.py events` gives
  the rows of Up next that show, from the top (`whole`: the first is not cut), so a jump is checked by the
  first title.
- A screen dump cannot see what the day bar draws. Debug builds log `bar: now=0.412 later=[0.630,0.810]` (the
  white line and the middles of the later marks, as fractions of the bar) each time Up next is drawn, and every
  build logs `bar: tap at 0.630, row 2`. `ui.py bartap <dump> <fraction>` turns a fraction into a place to tap.
- The sample events follow the clock, so late in the emulator's evening there is no later event today:
  `bar_tap_jumps_to_event` then reads `later_marks=0 skipped`, which the check accepts.
- `live` puts a sample live line ("Voice Memo", 2:14 running when the screen opens) at the top of NOW and
  `nolive` takes it away; `quiet` takes the event under way out of the sample events and `notquiet` puts it
  back; `liveapp=<package>` chooses an app for a live line, shown as "Focus", and `noliveapps` unticks all.
- Colours are not in a screen dump. `ui.py red <raw capture> <dump> <view>` counts the clearly red pixels
  inside one view (`id:day_bar`, `event:0`, `desc:<description>`) of a raw capture (`adb exec-out screencap`
  without `-p`, kept out of the results: it is 10 MB) taken with the dump. Debug builds also log
  `line=red` or `line=white` at the end of the `bar: now=...` line. `ui.py liveline` reads the live line.
- `cmd notification post` cannot post an ongoing notification, so the live line's checks use the sample
  line (`live`). `info_live_line_real_notification` tries a real one, the Clock app's stopwatch started by
  hand, where the emulator has it; it is not part of the verdict. It got no line (build 64): that
  notification is not flagged as ongoing (`flags=LOCAL_ONLY`), so not every app's activity in progress is
  an ongoing notification. The path from a real ongoing notification to a line has only unit tests.
- `ui.py rotate <dump>` says where the rotate button is (`corner`, `in_row`) and whether the screen is upright.
  Cues logs `layout: nav=<pixels> bottom=<pixels>` each time the upright screen is laid out: the height of the
  phone's own buttons as it read it, and the room it keeps at the bottom. `bottom_gap_upright` measures that
  room in the dump, where it reads up to 3dp smaller when the shift against burn-in has moved the content
  down past the screen's edge (build 70 published nothing for that, with the app itself right).
- `longhints` also keeps the row lit after a tap on the day bar, long enough for a screenshot.
- `stretch_pause` (in part 3) pauses for an hour with the real button; `nopause` ends a pause.
- Hints go after 2 seconds: `longhints` keeps them 12 seconds, to capture one (`shorthints` ends it); read one
  from a saved dump with `idtext <name> lock_hint`.
- The keypad's digits are called "Digit 1" and so on (`tap_exact "Digit 1"`): a bare "1" is also what a count
  beside a heading says. A hidden line is called "<app>, message hidden".
- The part with the PIN (part 4) locks the phone three times (no reading PIN; a reading PIN; the option off), as
  options can only be set on an unlocked phone: `locksettings clear`, `wake`, the tokens, `set-pin`, sleep.
  `readpin=2580` and `noreadpin` set and remove the reading PIN; `followlock` and `nofollowlock` the option.
- `showkeypad` shows the keypad on the next charging screen although nothing is hidden (`keypad_upright`).
- `clearlog` empties the log; parts 3 and 4 start their opening by itself with it (`start_closed`), and part 3
  uses it again before Pause, so each log screen shows only what its own stretch did.
- A hold (`hold_on`) once failed to register on a slow emulator (the second hold on the Timer button, one run
  in three): `strip: shown` and `strip: hidden` in the Cues log say whether a strip opened.
- Being carried is acted out with tilt readings that keep changing; one reading held still in a position Cues
  shows for is a turn, not a pick-up.
- Lines reach the charging screen a moment after it opens: before reading a dump for a real notification,
  wait until one of its lines is on the screen (build 56 published nothing because a dump was taken too soon).
- `info_...` results are not part of the verdict: what the emulator lets the Music, Sound mode, Do not disturb
  and Torch buttons do.

## Installing outside Google Play (Singapore)

- The phone must be authorised in the owner's Android Developer Console account (free tier, 20 devices).
- Play Protect blocks the install because the app reads notifications: pause "Scan apps with Play Protect",
  install, switch it back on. Samsung Auto Blocker must be off while installing.
- That switch cannot be changed during a call, a voice chat in an app included: end the call first.
- `v1.0.49` installed on the owner's phone with scanning left on (31 Dec 2026); `v1.0.43`, hours earlier, was
  blocked. Nothing in the app's permissions changed between them, so the cause is on Google's side and unknown:
  perhaps the package registered in his Android Developer Console taking effect. Keep the steps above for when
  it is blocked again.

## Status

- The app was called Dockby (`com.ry4nyeo.dockby`, repo `therepos/dockby`) up to `v1.0.30`; older releases carry
  `Dockby.apk`. Renamed to Cues in December 2026: a different app to the phone, so the owner uninstalls Dockby
  and sets Cues up again. `io.github.therepos.cues` is registered in his Android Developer Console with the same key.
- Latest release: `v1.0.71` (upright the rotate button in the button row and room kept at the bottom). Before it, `v1.0.68` (upright the screen starts close under the camera and the digital clock sits at the
  top of its block; the owner still saw the gap, as the rotate button was showing). Before it, `v1.0.66` (the launcher icon on a dark tile that fades, with a red dot; not yet seen on the owner's
  phone, above all whether the tile's edge shows). Before it, `v1.0.65` (Up next with the coming events before the all-day ones; the day bar tappable, with amber as
  the time left; red for what is happening now: the live line, the event under way and the line on the day bar),
  the first published by the four-part walkthrough. Before it, `v1.0.57` (the whole plan of 31 Dec 2026: Up next under the clock with its day bar, NOW and
  MAIL filling the lists side, fixed places, the timer in its button, Pause, the padlock and the eye in the
  button row, the reading PIN, the log, the lock screen rule). Before it, `v1.0.49` (NOW, MAIL and UP NEXT
  always on the screen together, each scrolling inside itself; "N more" in the headings; other apps in grey;
  the amber opened line), the first through the walkthrough in parts (three then, four now). Before that, `v1.0.43` (the new launcher icon) and `v1.0.40` (one-line lists NOW, MAIL and UP NEXT; the button row with the battery circle; the buttons and apps
  choosers; "Last time it did not open"; reopening after the screen goes off at the unlock prompt). The owner
  has yet to try either.
- Latest release before the rename: `v1.0.30` (stays shut during a call, while covered on a charger and after a charger drop-out; 'closed by the user' ends at every lock). The owner has yet to confirm on his phone that it now opens after every lock, and that it still opens on his charger with the proximity rule. Earlier: `v1.0.27` stopped opening while the screen switches off; `v1.0.25` put the clock in the phone's own font; `v1.0.23` added lying flat without a charger; `v1.0.20` was the first with `Google-Play-Cues.aab`; `v1.0.18` was the first targeting Android 16).
- In `store/images/` only `icon-512.png` shows the new launcher icon: the feature graphic and the screenshots are older and wait until Google Play is taken up.
- Lying flat opens without a charger too when both options are on (the owner asked for it).
- By design, not faults: after the power button switches Cues off it stays shut until the next unlock; off
  the charger it closes after the chosen minutes and then also waits for an unlock; off the charger it only
  watches for 20 seconds after a lock; a stand flatter than about 30 degrees does not count as standing.
- Known limit: on a charger the phone is kept awake to watch the tilt sensor for 10 minutes after the screen
  goes off. After that, standing it up without touching the screen may not open Cues until the next lock;
  the same goes for a phone set to lock itself 10 minutes or more after its screen goes off.
- Checked only in the emulator, not yet on the owner's phone: the lists (NOW, MAIL, UP NEXT), lines opening in
  place; the three sections always on the screen together and scrolling inside themselves, "N more" in the
  headings, other apps' lines in grey, the amber opened line and how the other sections make room for it
  sideways; the button row and its strips, the buttons and apps choosers; and what the
  Music, Sound mode, Do not disturb and Torch buttons do on a Samsung phone (in the emulator "Mute" also
  switches do not disturb on, and from Android 15 a request for do not disturb from an app becomes a mode of
  that app's own rather than the phone's main switch: on Samsung neither is known). Also everything built on
  31 Dec 2026: Up next under the clock with its day bar, read from his real calendar (events under way,
  all-day events, the bar's range); the fixed places of the button row and Up next on his screen; NOW and
  MAIL filling the lists side; the timer in its button and its strip; Pause and Resume; the padlock and the
  eye in the button row; the new icons and the
  hints; the taps on the day bar (the jump to the event under way from the white line and to a later event
  from its mark, the lit row, whether a finger finds the bar), all-day events last in Up next and the mark of
  an event at the end of the day inside the bar; amber as the time left on the day bar; red for what is
  happening now (the event under way, the line on the day bar: whether the red line reads well against the
  amber on his screen); the live line, above all whether Samsung's Voice Recorder posts an ongoing
  notification while recording and whether it carries a stopwatch (without one the time counts from when
  Cues first saw it; if it is not flagged ongoing there is no line at all, and it shows as an ordinary
  line with the app's own name, as before), whether the line goes when the recording ends or is paused, and the "Show as"
  dialog with Samsung's keyboard; the live line on a locked phone was not walked through at all; the log; the turn off the charger (the emulator's readings are perfectly still, a hand's are not);
  music players left out; and above all whether Samsung keeps its lock screen notification choices in the two
  settings Cues reads, and so whether lines are hidden when his lock screen hides them; the reading PIN and
  its keypad. Also lying flat with the
  rotate button, the pomodoro chime and vibration, work-profile notifications, and Samsung's pages for setup
  steps 4 and 5.
- Decided by the owner: the analog hands stay drawn over the date and second-city windows. With the windows on
  top the hands nearly vanish at times like 9:15.
- Google Play: publishing free as threeminuteslab (registered with ACRA) through a US$25 organisation account,
  which needs a D-U-N-S number and avoids the 12-tester rule. The app side is ready (`store/`). Waiting on the
  owner: D&B correcting the address on the existing D-U-N-S number (asked 29 Dec 2026), then the Play Console
  account, then transferring the package name to it from his free Android Developer Console account. The package is already
  `io.github.therepos.cues` (the owner chose the brand therepos, not threeminuteslab or ry4nyeo, and the
  `io.github.therepos` prefix because he does not own therepos.com); it stays that for Play. Still to do when he reaches them: Play App Signing with the existing Cues key
  (a one-off workflow runs Google's PEPK tool on the keystore with the encryption key file Play Console gives, so
  the Play copy and the GitHub APK update each other; never let Google generate the key), and a contact email in
  `PRIVACY.md` before review. Tips or donations inside the app must go through Play billing; a link outside the
  app is allowed.
