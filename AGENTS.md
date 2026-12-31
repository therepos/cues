# Agent instructions

Cues is an Android app (`io.github.therepos.cues`) that shows a clock, the next calendar events and the
notifications that need attention while the phone rests on a charger or stand, like iPhone StandBy.
The owner is non-technical and uses a Samsung S25 Ultra on Android 16. Releases are APKs on GitHub;
Google Play is planned (see Status).

<!-- BEGIN shared: only edit in therepos/.github -->
## Shared rules

These apply in every therepos repo. This repo's own rules, outside this block, win where they differ.

### Owner

- The owner is non-technical. Discuss first and show a plan or mock; change nothing until the owner says "build".
- Answer with the conclusion in plain words, one to three sentences. Explain only when asked.
- Say what was verified and what was not, and name what the owner should try: most things cannot be tested from here.
- When the owner corrects a name, wording or format, apply it everywhere in the same change and record the rule
  in AGENTS.md, so it is not corrected twice.
- When a new term comes up, propose a one-line entry for GLOSSARY.md in therepos/.github: it is the owner's learning aid.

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

## Layout

- `app/src/main/java/io/github/therepos/cues/`
  - `DockListenerService.kt`: notification listener; gathers the facts and opens the screen (`evaluate()`).
  - `OpenRules.kt`: the decision itself as a pure function (`OpenRules.blocked`, unit-tested), and
    `ScreenOffWatch`.
  - `StandbyActivity.kt`: the charging screen. Clock side: clock, pomodoro, and the button row (battery
    circle plus up to three chosen buttons). Lists side: NOW, MAIL and UP NEXT, one line each, sized by
    `sizeSections()`. Also the touch lock and the rotate button.
  - `Choices.kt`: pure and unit-tested. `ButtonChoice` (which buttons, their order, the limit of 3),
    `AttentionApps` (which apps count), `Sections` (the split into NOW and MAIL with the other apps last,
    `share`: the height each section gets, `tidy`: no sliver of a row at its end, `hidden`: the "N more" count).
  - `SectionScrollView.kt`: the scrolling rows of one section; fades at its bottom edge only.
  - `Controls.kt`: `MusicControl` (the playing app's media session, through notification access) and `Torch`.
  - `BatteryRingView.kt`: the battery circle, amber while charging and grey otherwise.
  - `MainActivity.kt`: setup steps and options; `TestHook` (debug builds only) for the emulator tests.
  - `ButtonsActivity.kt`, `AppPickerActivity.kt`: the choosers for the buttons and for the apps that need attention.
  - `DockState.kt`: shared state, `DockLog` (logcat tag `Cues`), `Prefs`.
  - `PomodoroEngine.kt` (pure state machine, unit-tested), `Pomodoro.kt` (storage, alarm, alert).
  - `TimeUtil.kt`: `OrientationClassifier`, `StillnessTracker`, formatting.
  - `AnalogClockView.kt`, `PomodoroRingView.kt`, `SwipeDismissTouchListener.kt`, pickers, `DemoData.kt`.
- `app/src/main/res/layout/` and `layout-land/`: `activity_standby.xml` includes `panel_time` and `panel_attention`;
  a notification is `item_line` or, tapped open, `item_line_open`; a calendar event is `item_event`.
  `panel_attention` is one file for both orientations.
- `.github/scripts/`: `emulator-test.sh` (walkthrough), `ui.py` (screen dump helper), `merge-parts.py` (joins
  the walkthrough's three parts), `check-results.py` (pass/fail gate). Used only by the workflows.
- `PRIVACY.md`: the privacy policy, linked from the setup screen.
- `store/`: Google Play. `GOOGLE-PLAY.md` (the owner's steps, listing text, form answers), `images/`
  (icon, feature graphic, screenshots) and `make-images.py`, which remakes them from the emulator screenshots.

## Build and release

- Kotlin, plain Views, no androidx or other libraries. minSdk 31, target and compile SDK 36.
- Cloud sessions cannot compile (Google's SDK hosts are unreachable): GitHub Actions builds and tests.
- Every push to `main` runs `ci-build.yml` in three jobs: `build` (build, unit tests, lint), `walkthrough`
  (the emulator walkthrough on Android 14 and Android 16, each cut into three parts on three emulators, six
  side by side) and `publish` (joins the parts, gives the verdicts, publishes). A run takes about 12
  minutes. It publishes release `v1.0.<build number>` only when both walkthroughs print `PASS`, with
  `Cues.apk` and `Google-Play-Cues.aab` (the bundle Google Play takes), both signed with the Cues key.
  So a push to `main` is a release: put `[skip ci]` in the commit message when the app itself does not change.
- Risky changes: push a branch and run `gh workflow run ci-build.yml --ref <branch>`; a branch never publishes.
  Fast-forward `main` once both walkthroughs pass.
- Spend runs with care, each is a quarter of an hour of waiting:
  - Put logic in pure functions and unit tests first; a walkthrough is for what only a phone can show.
  - Finish a group of related changes, re-read them for compile errors, then run once. Not one run per edit.
  - While iterating on a branch, run one Android version (all three parts of it): `-f android=16` (or `14`).
    Android 16 is the owner's. Run both before `main`; a run with one version never publishes.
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
  Those are the three parts joined; each part's own `results-N.txt`, `steps-N.txt` and `cues_log-N.txt` are there too.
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
- Lists side, decided by the owner after UP NEXT was pushed off the bottom of his phone sideways:
  - NOW, MAIL and UP NEXT are always on the screen together. The lists side as a whole never scrolls: each
    section has a fixed heading and scrolls inside itself, with a soft fade at its bottom edge where that edge
    cuts through a row (`SectionScrollView`; none where it ends on a whole row). A section never ends on a
    sliver of a row (under half of it), which showed the edge of an icon and no text (`Sections.tidy`). An
    empty section is hidden and the others share its room; a short one gives its spare room away;
    every shown section keeps at least one row (`Sections.share`, unit-tested; `sizeSections()` applies it
    before each draw, as the room is only known after layout).
  - "N more" sits in each heading, right-aligned and grey: the rows out of sight before any scrolling
    (`Sections.hidden`). There are no "N more" rows, no "more from other apps" row and nothing to expand.
    Sideways the padlock sits over the right end of the top heading, so that heading's "N more" stops short of
    it, and of the rotate button when that shows (emulator check `more_clear_of_padlock`).
  - Other apps are folded in, in grey: NOW lists the attention items that are not mail, then the other apps'
    notifications that are not mail; MAIL lists attention mail, then other mail. Newest first inside each
    group. The amber badge counts only the attention items and is hidden at 0. UP NEXT loads up to 10 events.
  - A tap opens a line in place (whole text, "Open app") and never asks for the unlock; only "Open app" does
    (`open(item)`). With message text switched off a tap goes straight to `open(item)`, so no text is revealed
    on a locked phone. The opened line is amber at 40% over black with light text, as solid colours
    (`open_panel` and the other `open_` colours), 12dp corners.
  - Sideways the section with the opened line takes the room it needs and the other two shrink to one row
    each; upright it grows only as far as the opened line and the row after it need. Everything returns when
    the line closes. An opened line stays open when the screen is opened again (it is the same screen).
  - The heights of a heading (24dp) and a line (35dp plus a 1dp divider) are fixed in the layouts and repeated
    in `StandbyActivity` (`HEADING_DP`, `LINE_DP`): change both together.
  - A mostly sideways drag on a line clears it, a mostly vertical one scrolls its section
    (`SwipeDismissTouchListener` gives way past the touch slop).
- An app needs attention when (covered and not unticked) or ticked. Covered: the built-in chat and mail lists in
  `DockListenerService`, or seen sending a notification with category message, email, call or missed call
  (`Prefs.seenApps`, package names only). The old `attention_apps` set is carried over as ticked apps.
- Buttons: Music, Sound mode, Do not disturb, Torch, Timer, at most 3, in that order (`ButtonChoice`). None needs
  a permission: music and do not disturb ride on notification access (hooks in `DockState`, like
  `cancelNotification`), the torch uses `CameraManager.setTorchMode`. A button whose permission would have to be
  added is left out instead. Every call is wrapped: a refusal shows "The phone did not allow that".
- No song, artist or player name is read or shown: `PRIVACY.md` says so.
- A strip (music controls, "Stop timer?") replaces the button row in place; nothing floats over other content.
  It goes back on a choice, on Close, on a touch elsewhere, or after `DockState.stripMs` without a touch.
- The Timer button never stops a running session without asking ("Stop timer?", Cancel, Stop).
- "Last time it did not open" on the options screen comes from `Blocked.note`: give every new reason in
  `OpenRules.blocked` either a note in plain words that says what to do, or none when it is only a short wait
  or a phone in use. It is recorded only when the phone was locked or its screen off (`OpenRules.noteFor`).
- The launcher icon (`ic_launcher_fg.xml`) is a clock ring cut into four parts with a dot at the centre, on black
  like the screen: the top part is full amber, the others fade round the clock. The owner chose it to sit beside
  Stacks and Places: flat colours, one bold shape, no glow or gradients, every part on the circle. It is drawn at
  the scale of the Stacks icon and a touch larger, as a circle looks smaller than an angular mark.
  `store/make-images.py` draws the same mark (`draw_mark`): change both together.
- The sample content (`DemoData.kt`) uses generic app names (Messages, Mail): it becomes the Google Play
  screenshots, where other companies' app names are not allowed.

## Tests

- Every behaviour change gets a line in `.github/scripts/emulator-test.sh` (`result "<name>: ..."`) and a
  check in `.github/scripts/check-results.py`; pure logic gets a unit test.
- The walkthrough runs in three parts, each on a fresh emulator (`PART=1|2|3`; unset runs all in order on one).
  The steps are functions (`stretch_...`) and the end of `emulator-test.sh` says which part runs which:
  part 1 the sample screens, lines, button row and strips, and the lists sideways (`stretch_lists_sideways`);
  part 2 setup, the lists upright (`stretch_lists_upright`), real notifications, the choosers and the pomodoro;
  part 3 opening and closing by itself, the PIN and the call.
- A part starts from nothing: it sets the options, notification access and notifications it needs in its own
  block at the end of the script. A new step goes into the stretch it belongs with; if it relies on state from
  another part, set that state in the part's block. A new stretch goes into the shortest part (about 7 minutes each).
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
- Latest release: `v1.0.49` (NOW, MAIL and UP NEXT always on the screen together, each scrolling inside itself;
  "N more" in the headings; other apps in grey; the amber opened line), the first through the three-part
  walkthrough. Before it, `v1.0.43` (the new launcher icon) and `v1.0.40` (one-line lists NOW, MAIL and UP NEXT; the button row with the battery circle; the buttons and apps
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
  sideways; the button row and its strips, the buttons and apps choosers, "Last time it did not open"; and what the
  Music, Sound mode, Do not disturb and Torch buttons do on a Samsung phone. Also lying flat with the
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
