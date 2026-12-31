#!/usr/bin/env bash
# Runs the debug build in an emulator, walks through every screen mode and saves
# screenshots, UI text dumps and the crash log to out/emulator.
#
# The walkthrough is cut into three parts, so that three emulators can share it: PART=1, 2 or 3
# runs one part, and PART unset (or "all") runs everything in order on one emulator. Each part
# starts on a fresh emulator and sets the state it needs itself (see the end of this file).
# A part writes results-N.txt, steps-N.txt, cues_log-N.txt and so on; merge-parts.py joins them
# and gives the verdict. Screenshots and screen dumps keep their names: no two parts share one.
set -u
PKG=io.github.therepos.cues
OUT=${OUT_DIR:-out/emulator}
export OUT_DIR="$OUT"
mkdir -p "$OUT"
PART=${PART:-all}
case "$PART" in
  all) SFX="" ;;
  1|2|3) SFX="-$PART" ;;
  *) echo "PART must be 1, 2, 3 or all, not '$PART'"; exit 2 ;;
esac
STEPS="$OUT/steps$SFX.txt"
RESULTS="$OUT/results$SFX.txt"
LOGCAT="$OUT/logcat$SFX.txt"
CUESLOG="$OUT/cues_log$SFX.txt"

log() { echo "[$(date +%H:%M:%S)] $*" | tee -a "$STEPS"; }
# The emulator on a shared CI machine sometimes shows "<app> isn't responding" for system apps.
# Press "Wait" so the dialog does not cover what is being tested.
settle() {
  local i xy
  for i in 1 2 3 4; do
    if xy=$(python3 .github/scripts/ui.py center "isn't responding"); then
      log "dismissing a 'not responding' dialog"
      if xy=$(python3 .github/scripts/ui.py center "Wait"); then adb shell input tap $xy; fi
      sleep 3
    else
      return 0
    fi
  done
}
shot() { settle; adb exec-out screencap -p > "$OUT/$1.png" 2>/dev/null; python3 .github/scripts/ui.py dump "$1" >> "$STEPS" 2>&1; log "captured $1"; }
open() {
  log "open: $1"
  adb shell am start -W --activity-clear-task -n $PKG/.MainActivity --es cues_test "$1" >> "$STEPS" 2>&1
  if [ -n "${2:-}" ]; then sleep "$2"; return 0; fi
  # Wait until the screen that was asked for is in front, then give it time to draw.
  case ",$1," in *,standby,*) front StandbyActivity 6 ;; *) front MainActivity 6 ;; esac
  sleep 3
}
# Waits until the activity in front has these words in its name, up to so many seconds.
front() {
  local i=0
  while [ "$i" -lt $(( $2 * 2 )) ]; do
    if adb shell dumpsys activity activities | grep -E "topResumedActivity" | head -1 | grep -q -- "$1"; then return 0; fi
    sleep 0.5
    i=$(( i + 1 ))
  done
  log "waited $2 s in vain for $1 in front"
  return 0
}
focus() { adb shell dumpsys activity activities | grep -E "topResumedActivity" | head -1 | sed 's/^ *//' | tee -a "$STEPS"; }
tap_on() {
  local xy
  if xy=$(python3 .github/scripts/ui.py center "$1"); then log "tap '$1' at $xy"; adb shell input tap $xy; return 0; fi
  log "could not find '$1' on screen"; return 1
}
tap_exact() {
  local xy
  if xy=$(python3 .github/scripts/ui.py exact "$1"); then log "tap '$1' at $xy"; adb shell input tap $xy; return 0; fi
  log "could not find '$1' on screen"; return 1
}
hold_on() {
  local xy
  if xy=$(python3 .github/scripts/ui.py center "$1"); then log "hold '$1' at $xy"; adb shell input swipe $xy $xy 1300; return 0; fi
  log "could not find '$1' on screen"; return 1
}
# Scrolls the setup screen down until the text is on screen.
find_scroll() {
  local i
  for i in 1 2 3 4 5 6 7 8 9 10; do
    if python3 .github/scripts/ui.py center "$1" > /dev/null; then return 0; fi
    adb shell input swipe 540 1700 540 1000 300
    sleep 1
  done
  log "could not scroll to '$1'"
  return 1
}
# The same while the phone is held sideways, where the setup screen is wide and short.
find_scroll_sideways() {
  local i
  for i in 1 2 3 4 5 6 7 8 9 10 11 12 13 14; do
    if python3 .github/scripts/ui.py center "$1" > /dev/null; then return 0; fi
    adb shell input swipe 1200 900 1200 350 300
    sleep 1
  done
  log "could not scroll to '$1'"
  return 1
}
on_screen() { if python3 .github/scripts/ui.py center "$1" > /dev/null; then echo yes; else echo no; fi; }
count_notifs() { adb shell dumpsys notification --noredact 2>/dev/null | grep -c "NotificationRecord(" || true; }
result() { echo "$1" | tee -a "$RESULTS"; adb shell log -t Cues "TEST ${1%%:*}" 2>/dev/null; }
# How many lines of a saved screen dump contain the words.
has() { local n; n=$(grep -c -- "$2" "$OUT/$1.txt" 2>/dev/null); echo "${n:-0}"; }
# The same, counting what a view is called as well as its text (the timer shows "25:00" and is
# called "Pomodoro timer, ..."). Counts whole dumps, so the answer is 0 or 1.
hasx() { local n; n=$(grep -c -- "$2" "$OUT/$1.xml" 2>/dev/null); echo "${n:-0}"; }
# How many nodes of a saved screen dump carry exactly this text (capitals count: "NOW" is not "now").
label() { local n; n=$(grep -c -- "\] $2\$" "$OUT/$1.txt" 2>/dev/null); echo "${n:-0}"; }
# The whole text of the first node on screen that contains the words.
desc() { python3 .github/scripts/ui.py text "$1" 2>/dev/null | tr -d '\r'; }
ringer() { adb shell dumpsys audio 2>/dev/null | grep -i "ringer mode (" | tr -d '\r' | sed 's/^[ -]*//' | tr '\n' ' '; }
zen() { adb shell settings get global zen_mode 2>/dev/null | tr -d '\r'; }
quiet_off() {
  adb shell cmd notification set_dnd off >> "$STEPS" 2>&1
  adb shell cmd audio set-ringer-mode NORMAL >> "$STEPS" 2>&1
}

wake() {
  adb shell input keyevent KEYCODE_WAKEUP
  adb shell wm dismiss-keyguard
  sleep 1
  adb shell input keyevent KEYCODE_HOME
  sleep 1
}
post() { adb shell "cmd notification post -S bigtext -t '$1' $2 '$3'" >> "$STEPS" 2>&1; }
# The sample notifications. The parcel one is the one a later step swipes away.
post_samples() {
  log "posting sample notifications"
  post "Jia Hui" n1 "Can you call me back before 5?"
  post "Client finance team" n2 "Re: Draft report. Comments attached."
  post "Building management" n3 "Lift maintenance notice for Monday"
  post "Marcus" n4 "Are we still on for badminton?"
  if [ "${1:-}" != "without_parcel" ]; then post "Parcel" n5 "Out for delivery today"; fi
  sleep 2
}
# Notification access without the walk through the notice, for the parts that do not test it.
give_access() {
  adb shell cmd notification allow_listener $PKG/$PKG.DockListenerService
  sleep 2
}

# What every part needs before its first step: a calm emulator, the app and its permissions.
prepare() {
# Let the freshly booted system calm down before testing.
sleep 45
adb logcat -c
adb install -r app/build/outputs/apk/debug/app-debug.apk 2>&1 | tee -a "$STEPS"
adb shell pm grant $PKG android.permission.READ_CALENDAR
adb shell pm grant $PKG android.permission.POST_NOTIFICATIONS
adb shell appops set $PKG SYSTEM_ALERT_WINDOW allow
adb shell settings put system screen_off_timeout 1800000
adb shell settings put secure immersive_mode_confirmations confirmed
# Do not let "<system app> isn't responding" dialogs from the slow CI emulator cover the screen.
adb shell settings put global hide_error_dialogs 1
adb shell settings put system time_12_24 24
adb shell input keyevent KEYCODE_WAKEUP
adb shell wm dismiss-keyguard
sleep 2
settle
log "android $(adb shell getprop ro.build.version.release) api $(adb shell getprop ro.build.version.sdk)"
}

# Setup: the notification notice, the setup screen and its buttons.
stretch_setup() {
# 0. Before notification access is given, the setup button must first explain what Cues
# reads and why; declining stays in Cues and agreeing opens the Android setting.
open "digital,nopomo,nocity,autoapps,focus25"
tap_on "Open notification access" && sleep 2
result "notice_shown: $(on_screen "Cues and your notifications")"
shot 00_notification_notice
tap_exact "No thanks" && sleep 2
result "notice_decline_stays_in_app: $(focus)"
tap_on "Open notification access" && sleep 2
tap_exact "Agree" && front com.android.settings 8 && sleep 1
result "notice_agree_opens_setting: $(focus)"
shot 00b_notification_access_setting
adb shell input keyevent KEYCODE_HOME
sleep 1
adb shell cmd notification allow_listener $PKG/$PKG.DockListenerService
sleep 2

post_samples

# 1. Setup screen
open "digital,nopomo,nocity,autoapps,focus25"
shot 01_setup

# 1b. The optional setup steps open the phone's own settings pages rather than a pop-up.
find_scroll "Open Cues in settings" && tap_on "Open Cues in settings" && front com.android.settings 8 && sleep 1
result "battery_button_opens_settings: $(focus)"
shot 01b_battery_app_settings
adb shell input keyevent KEYCODE_BACK
sleep 2
find_scroll "Allow alarms and reminders"
shot 01c_setup_timer_step
tap_on "Allow alarms and reminders" && front com.android.settings 8 && sleep 1
result "alarm_button_opens_settings: $(focus)"
shot 01d_alarms_and_reminders_setting
adb shell input keyevent KEYCODE_BACK
sleep 2
find_scroll "Read the privacy policy"
result "privacy_link_present: $(on_screen "Read the privacy policy")"
shot 01e_setup_privacy
}

# The charging screen with sample content, sideways: lines, the button row and its strips.
stretch_buttons() {
# 2-5. Landscape, sample content
open "digital,nopomo,nocity,previews,defaultbuttons,longstrips,landscape,demo,standby"
shot 02_land_digital

# 2b. A tap on a line opens it up where it is, with the whole message and an "Open app" button;
# it does not leave Cues. A second tap closes it, and only one line is open at a time.
tap_on "Jia Hui" && sleep 2
shot 02b_line_open
result "line_opens_in_place: open_app=$(label 02b_line_open "Open app") whole_text=$(has 02b_line_open "at my desk until then") $(focus)"
tap_on "Client finance team" && sleep 2
shot 02c_other_line_open
result "one_line_open_at_a_time: open_app=$(label 02c_other_line_open "Open app") first_still_open=$(has 02c_other_line_open "at my desk until then")"
tap_on "Client finance team" && sleep 2
shot 02d_line_closed
result "line_closes_on_second_tap: open_app=$(label 02d_line_closed "Open app")"

# 2c. The button row: the battery circle and the three default buttons. Holding Music turns the
# row into the music strip, in place; the row comes back on Close.
result "default_buttons: battery=$(has 02_land_digital "Battery ") music=$(has 02_land_digital "Music, ") sound=$(has 02_land_digital "Sound mode: ") dnd=$(has 02_land_digital "Do not disturb, ")"
hold_on "Music, " && sleep 1
shot 02e_music_strip
result "music_hold_shows_strip: previous=$(label 02e_music_strip Previous) play=$(grep -c "\] \(Play\|Pause\)$" "$OUT/02e_music_strip.txt") next=$(label 02e_music_strip Next) quieter=$(label 02e_music_strip Quieter) louder=$(label 02e_music_strip Louder) close=$(label 02e_music_strip Close) battery=$(has 02e_music_strip "Battery ")"
# Using the strip keeps it open.
tap_exact "Louder" && sleep 1
tap_exact "Quieter" && sleep 1
tap_exact "Next" && sleep 1
shot 02f_music_strip_after_use
result "music_strip_stays_while_used: louder=$(label 02f_music_strip_after_use Louder) $(focus)"
tap_exact "Close" && sleep 1
shot 02g_music_strip_closed
result "music_strip_close_restores_row: louder=$(label 02g_music_strip_closed Louder) battery=$(has 02g_music_strip_closed "Battery ")"
# A tap elsewhere puts the row back too.
hold_on "Music, " && sleep 1
tap_on "UP NEXT" && sleep 1
shot 02h_music_strip_tap_elsewhere
result "music_strip_closes_on_tap_elsewhere: louder=$(label 02h_music_strip_tap_elsewhere Louder) battery=$(has 02h_music_strip_tap_elsewhere "Battery ")"

# 2d. The buttons themselves. Music has nothing to play here: it must only do no harm. Sound
# mode steps on at each tap and comes back to sound; do not disturb goes on and off. The lines
# also say what the phone itself reports (its ringer mode and its do not disturb setting).
m0=$(desc "Music, ")
tap_on "Music, " && sleep 2
result "info_music_no_player: $m0 -> $(desc "Music, ")"
s0="$(desc "Sound mode") [$(ringer)zen=$(zen)]"
tap_on "Sound mode" && sleep 2
s1="$(desc "Sound mode") [$(ringer)zen=$(zen)]"
tap_on "Sound mode" && sleep 2
s2="$(desc "Sound mode") [$(ringer)zen=$(zen)]"
tap_on "Sound mode" && sleep 2
s3="$(desc "Sound mode") [$(ringer)zen=$(zen)]"
result "sound_mode_steps: $s0 -> $s1 -> $s2 -> $s3 hint=$(on_screen "did not allow")"
quiet_off
sleep 2
d0="$(desc "Do not disturb") [zen=$(zen)]"
tap_on "Do not disturb" && sleep 3
d1="$(desc "Do not disturb") [zen=$(zen)]"
shot 02i_do_not_disturb_tapped
tap_on "Do not disturb" && sleep 3
d2="$(desc "Do not disturb") [zen=$(zen)]"
result "do_not_disturb_toggles: $d0 -> $d1 -> $d2 hint=$(on_screen "did not allow")"
quiet_off
result "buttons_keep_cues_open: $(focus)"

# 2e. Left alone, a strip goes back to the button row after about 6 seconds.
open "shortstrips,digital,nopomo,nocity,landscape,demo,standby"
hold_on "Music, " && sleep 10
shot 02j_music_strip_timed_out
result "music_strip_times_out: louder=$(label 02j_music_strip_timed_out Louder) battery=$(has 02j_music_strip_timed_out "Battery ")"

# 2f. Torch and Timer buttons. The Timer button shows or hides the pomodoro; while a session
# runs it asks first, in the same place: "Stop timer?" with Cancel and Stop.
open "longstrips,digital,nopomo,nocity,pomoreset,buttons=music+torch+timer,landscape,demo,standby"
t0=$(desc "Torch, ")
tap_on "Torch, " && sleep 2
t1=$(desc "Torch, ")
shot 02k_torch_tapped
tap_on "Torch, " && sleep 2
result "torch_toggles: $t0 -> $t1 -> $(desc "Torch, ") hint=$(on_screen "did not allow")"
tap_on "Timer, hidden" && sleep 2
shot 02l_timer_shown
result "timer_button_shows_timer: pomodoro=$(hasx 02l_timer_shown "Pomodoro timer") button=$(has 02l_timer_shown "Timer, shown")"
tap_on "Timer, shown" && sleep 2
shot 02m_timer_hidden
result "timer_button_hides_timer: pomodoro=$(hasx 02m_timer_hidden "Pomodoro timer") button=$(has 02m_timer_hidden "Timer, hidden")"
tap_on "Timer, hidden" && sleep 2
tap_on "Pomodoro timer" && sleep 2
tap_on "Timer, shown" && sleep 1
shot 02n_stop_timer_strip
result "timer_running_asks_first: question=$(label 02n_stop_timer_strip "Stop timer?") cancel=$(label 02n_stop_timer_strip Cancel) stop=$(label 02n_stop_timer_strip Stop) pomodoro=$(hasx 02n_stop_timer_strip "Pomodoro timer") battery=$(has 02n_stop_timer_strip "Battery ")"
tap_exact "Cancel" && sleep 2
shot 02o_stop_timer_cancelled
result "timer_cancel_keeps_timer: question=$(label 02o_stop_timer_cancelled "Stop timer?") pomodoro=$(hasx 02o_stop_timer_cancelled "Pomodoro timer") battery=$(has 02o_stop_timer_cancelled "Battery ")"
tap_on "Timer, shown" && sleep 1
tap_exact "Stop" && sleep 2
shot 02p_stop_timer_stopped
result "timer_stop_hides_timer: question=$(label 02p_stop_timer_stopped "Stop timer?") pomodoro=$(hasx 02p_stop_timer_stopped "Pomodoro timer") button=$(has 02p_stop_timer_stopped "Timer, hidden")"

# 2g. With message text switched off nothing is opened up in place: a tap goes to the app.
# The sample lines open nothing by themselves, so "tapopens" lends them something to open.
open "shortstrips,defaultbuttons,digital,nopomo,nocity,nopreviews,tapopens,landscape,demo,standby"
shot 02q_no_message_text
tap_on "Jia Hui" && sleep 3
result "no_message_text_tap_opens_app: text_shown=$(has 02q_no_message_text "call me back") $(focus)"
}

# The other sample screens, the pomodoro ring, the touch lock, a swipe, and upright.
stretch_screens() {
open "digital,pomo,city,previews,pomoreset,landscape,demo,standby"
shot 03_land_digital_pomodoro
open "analog,nopomo,city,landscape,demo,standby"
shot 04_land_analog
open "analog,pomo,city,pomostart,landscape,demo,standby"
shot 05_land_analog_pomodoro_running

# 6. Pomodoro gestures on the ring: tap pauses, pill switches session
tap_on "Pomodoro timer" && sleep 2
shot 06_pomodoro_after_tap
tap_on "Short break" && sleep 2
shot 07_pomodoro_short_break_selected

# 8. Touch lock: lock, then a tap on a card must do nothing; hold unlocks
tap_on "Lock touches" && sleep 1
shot 08_locked
tap_on "Jia Hui" ; sleep 2
focus
shot 09_locked_after_tap
result "locked_tap_does_nothing: open_app=$(label 09_locked_after_tap "Open app") $(focus)"
hold_on "Touches locked" && sleep 1
shot 10_unlocked

# 11. Swipe a sample line away
if xy=$(python3 .github/scripts/ui.py center "Jia Hui"); then
  set -- $xy
  log "swipe line from $1,$2"
  adb shell input swipe "$1" "$2" "$(( $1 + 900 ))" "$2" 200
  sleep 2
fi
shot 11_after_swipe_demo
result "swipe_clears_sample_line: jia_hui=$(has 11_after_swipe_demo "Jia Hui") marcus=$(has 11_after_swipe_demo "Marcus, Phone")"

# 12-14. Portrait
open "digital,nopomo,city,portrait,demo,standby"
shot 12_port_digital
open "digital,pomo,city,pomoreset,portrait,demo,standby"
shot 13_port_digital_pomodoro
open "analog,pomo,city,portrait,demo,standby"
shot 14_port_analog_pomodoro
open "analog,nopomo,nocity,portrait,demo,standby"
shot 15_port_analog
}

# Real notifications, and the apps and buttons choosers.
stretch_choosers() {
# 16. Real notifications through the listener, then swipe one to clear it from the phone
before=$(count_notifs)
open "digital,nopomo,nocity,shellapps,landscape,standby"
shot 16_real_notifications
if xy=$(python3 .github/scripts/ui.py center "Out for delivery today"); then
  set -- $xy
  adb shell input swipe "$1" "$2" "$(( $1 + 900 ))" "$2" 200
  sleep 3
  after=$(count_notifs)
  result "swipe_clear: notifications before=$before after=$after"
else
  result "swipe_clear: line not found (listener did not deliver?)"
fi
shot 17_real_after_swipe

# 17b. The apps chooser. An app that Cues covers by itself (here the shell, as if it had been
# seen sending a message) is listed ticked; unticking it takes its lines out of NOW.
open "seenshell,autoapps" 3
find_scroll "Choose apps that need attention" && tap_on "Choose apps that need attention" && sleep 4
shot 17b_apps_chooser
result "apps_covered_app_ticked: shell=$(python3 .github/scripts/ui.py checked "Shell")"
tap_exact "Shell" && sleep 1
adb shell input keyevent KEYCODE_BACK
sleep 2
# The summary is the line under the button: bring it up from the bottom edge.
adb shell input swipe 540 1500 540 1100 300
sleep 2
result "apps_summary_after_untick: $(desc "Automatic:")"
open "digital,nopomo,nocity,landscape,standby"
shot 17c_after_app_unticked
result "apps_untick_removes_its_lines: now=$(label 17c_after_app_unticked NOW) marcus=$(has 17c_after_app_unticked "Marcus") other_apps=$(has 17c_after_app_unticked "more from other apps")"
# Back to the shell as a ticked app, for the steps below.
open "shellapps,noseen" 2

# 17c. The buttons chooser: three are ticked to begin with and a fourth is refused; after
# unticking one, another can be ticked, and the options screen names the chosen ones.
find_scroll "Choose buttons under the clock" && tap_on "Choose buttons under the clock" && sleep 3
tap_on "Light on or off" && sleep 2
shot 17d_buttons_chooser
result "buttons_fourth_is_refused: music=$(python3 .github/scripts/ui.py checked "Play or pause") torch=$(python3 .github/scripts/ui.py checked "Light on or off")"
tap_on "On or off" && sleep 1
tap_on "Light on or off" && sleep 1
result "buttons_swap_one: dnd=$(python3 .github/scripts/ui.py checked "On or off") torch=$(python3 .github/scripts/ui.py checked "Light on or off")"
adb shell input keyevent KEYCODE_BACK
sleep 2
adb shell input swipe 540 1500 540 1100 300
sleep 2
shot 17e_buttons_summary
result "buttons_summary: $(desc "Music, Sound mode")"
open "defaultbuttons" 2
}

# The pomodoro running out, with Cues showing and with Cues closed.
stretch_pomodoro() {
# 18. Pomodoro time-up while the screen is showing (1 minute focus)
open "digital,pomo,nocity,short1,pomostart,landscape,demo,standby" 4
shot 18_pomodoro_one_minute_running
sleep 62
shot 19_pomodoro_after_time_up

# 20. Pomodoro time-up while Cues is closed: expect a notification
open "short1,pomostart" 2
adb shell input keyevent KEYCODE_HOME
sleep 66
n=$(adb shell dumpsys notification --noredact 2>/dev/null | grep -c "pkg=$PKG" || true)
result "pomodoro_background_notification: records mentioning the app=$n"
open "focus25,nopomo" 2
adb shell input keyevent KEYCODE_HOME
}

# Opening and closing by itself on a charger.
stretch_charger() {
# 21. Opens by itself: plugged in, sideways, screen off
# Nothing in front of the proximity sensor: covered, as in a pocket, keeps Cues shut.
adb emu sensor set proximity 10 >> "$STEPS" 2>&1
adb shell dumpsys battery unplug
sleep 2
adb emu sensor set acceleration 9.8:0:0 >> "$STEPS" 2>&1
sleep 2
adb shell dumpsys battery set ac 1
adb shell dumpsys battery set status 2
sleep 4
adb shell input keyevent KEYCODE_SLEEP
sleep 8
result "auto_open_landscape: $(focus)"
adb shell dumpsys power | grep -E "mWakefulness=" | head -1 | tee -a "$STEPS"
shot 21_auto_open_landscape

# 21b. Reported on a real phone: after unlocking, changing options and locking again,
# the screen must open again without unplugging or moving the phone.
adb shell wm dismiss-keyguard
sleep 1
adb shell input keyevent KEYCODE_HOME
sleep 2
result "after_home_screen_closed: $(focus)"
open "analog,pomo" 3
adb shell input keyevent KEYCODE_SLEEP
sleep 8
result "reopen_after_settings_change: $(focus)"
shot 21b_reopen_after_settings_change
adb shell wm dismiss-keyguard
sleep 1
adb shell input keyevent KEYCODE_HOME
sleep 2
open "digital,nopomo" 3
adb shell input keyevent KEYCODE_BACK
sleep 1
adb shell input keyevent KEYCODE_SLEEP
sleep 8
result "reopen_second_time: $(focus)"

# 21b2. Leaving Cues, then locking the phone while the preview from the setup screen shows:
# "closed by the user" must end at that lock, so Cues opens.
adb shell wm dismiss-keyguard
sleep 1
adb shell input keyevent KEYCODE_HOME
sleep 2
open "digital,nopomo,standby" 4
adb shell input keyevent KEYCODE_SLEEP
sleep 8
result "reopen_after_locking_on_preview: $(focus)"

# 21c. Pressing the power button while it shows keeps the screen off, and unlocking re-arms it
adb shell input keyevent KEYCODE_SLEEP
sleep 6
result "stays_off_after_power_button: $(focus) $(adb shell dumpsys power | grep -o 'mWakefulness=[A-Za-z]*' | head -1)"
# A charger that drops out and resumes within moments, as wireless pads do, is not the user
# plugging in again: Cues stays off.
adb shell dumpsys battery unplug
sleep 3
adb shell dumpsys battery set ac 1
sleep 8
result "stays_off_after_charger_drop_out: $(focus)"
adb shell input keyevent KEYCODE_WAKEUP
adb shell wm dismiss-keyguard
sleep 2
adb shell input keyevent KEYCODE_HOME
sleep 1
# The options screen says why it stayed shut: "Last time it did not open".
open "digital" 3
find_scroll_sideways "Today "
shot 21c_last_time_it_did_not_open
result "last_time_it_did_not_open: $(desc "Today ")"
adb shell input keyevent KEYCODE_HOME
sleep 1
adb shell input keyevent KEYCODE_SLEEP
sleep 8
result "reopen_after_unlock: $(focus)"

# 21d. Covered, as on a power bank in a pocket or bag: stays shut, and opens once uncovered
adb shell wm dismiss-keyguard
sleep 1
adb shell input keyevent KEYCODE_HOME
sleep 2
adb emu sensor set proximity 0 >> "$STEPS" 2>&1
sleep 2
adb shell input keyevent KEYCODE_SLEEP
sleep 8
result "charger_stays_shut_when_covered: $(focus)"
adb emu sensor set proximity 10 >> "$STEPS" 2>&1
sleep 7
result "charger_opens_when_uncovered: $(focus)"

# 22. Unplugging closes it
adb shell dumpsys battery unplug
sleep 4
result "auto_close_on_unplug: $(focus)"

# 23. Opens upright too
adb shell input keyevent KEYCODE_WAKEUP
adb shell wm dismiss-keyguard
adb shell input keyevent KEYCODE_HOME
adb emu sensor set acceleration 0:9.8:0 >> "$STEPS" 2>&1
sleep 4
adb shell dumpsys battery set ac 1
sleep 4
adb shell input keyevent KEYCODE_SLEEP
sleep 8
result "auto_open_upright: $(focus)"
shot 23_auto_open_upright

# 24. Lying flat closes it
adb emu sensor set acceleration 0:0:9.8 >> "$STEPS" 2>&1
sleep 6
result "auto_close_when_flat: $(focus)"
}

# Without a charger, and lying flat.
stretch_battery_flat() {
# 25. Option on: opens without a charger once the phone has stood still, screen off
wake
open "onbattery,noflat,digital,nopomo" 2
adb shell input keyevent KEYCODE_HOME
adb shell dumpsys battery unplug
adb shell dumpsys battery set level 80
adb emu sensor set proximity 10 >> "$STEPS" 2>&1
adb emu sensor set acceleration 9.8:0:0 >> "$STEPS" 2>&1
sleep 3
adb shell input keyevent KEYCODE_SLEEP
sleep 10
result "battery_open_when_still: $(focus)"
shot 25_on_battery

# 26. Picking the phone up closes it
adb emu sensor set acceleration 2:6:6 >> "$STEPS" 2>&1
sleep 4
result "battery_close_when_picked_up: $(focus)"

# 27. Below 20% battery it stays shut
wake
adb shell dumpsys battery set level 15
adb emu sensor set acceleration 9.8:0:0 >> "$STEPS" 2>&1
sleep 3
adb shell input keyevent KEYCODE_SLEEP
sleep 10
result "battery_stays_shut_below_20: $(focus)"

# 28. Option off: stays shut without a charger
wake
open "nobattery" 2
adb shell input keyevent KEYCODE_HOME
adb shell dumpsys battery set level 80
sleep 2
adb shell input keyevent KEYCODE_SLEEP
sleep 10
result "battery_option_off_stays_shut: $(focus)"

# 29. Flat option on: opens lying flat on a charger, and the rotate button turns the layout
wake
open "flat" 2
adb shell input keyevent KEYCODE_HOME
adb emu sensor set acceleration 0:0:9.8 >> "$STEPS" 2>&1
adb shell dumpsys battery set ac 1
adb shell dumpsys battery set status 2
sleep 4
adb shell input keyevent KEYCODE_SLEEP
sleep 8
result "flat_open_on_charger: $(focus)"
shot 29_flat_on_charger
tap_on "Rotate layout" && sleep 4
shot 30_flat_after_rotate

# 30b. Both options on: opens lying flat without a charger; with the flat option off it stays shut
wake
open "flat,onbattery" 2
adb shell input keyevent KEYCODE_HOME
adb shell dumpsys battery unplug
adb shell dumpsys battery set level 80
adb emu sensor set proximity 10 >> "$STEPS" 2>&1
adb emu sensor set acceleration 0:0:9.8 >> "$STEPS" 2>&1
sleep 3
adb shell input keyevent KEYCODE_SLEEP
sleep 10
result "flat_battery_open_when_still: $(focus)"
shot 30b_flat_on_battery
wake
open "noflat,onbattery" 2
adb shell input keyevent KEYCODE_HOME
sleep 2
adb shell input keyevent KEYCODE_SLEEP
sleep 10
result "flat_battery_needs_flat_option: $(focus)"
wake
}

# The unlock prompt on a phone with a PIN, and a call.
stretch_pin_call() {
PIN_RAN=yes
# 30b2. Reported on a real phone: Cues showing on a locked phone, "Open app" on a line brings up the
# phone's unlock prompt, nobody unlocks and the screen goes off by itself. That is not the user
# switching Cues off with the power button: Cues must open again, as after any lock.
# Needs a screen lock PIN, or there is no unlock prompt; the PIN is removed again afterwards.
# The sample notifications open nothing when tapped (the shell may not give them anything to
# open), so "tapopens" lends them something for this test.
open "noflat,nobattery,tapopens" 2
adb shell input keyevent KEYCODE_HOME
adb shell locksettings set-pin 1234 >> "$STEPS" 2>&1
adb emu sensor set proximity 10 >> "$STEPS" 2>&1
adb emu sensor set acceleration 9.8:0:0 >> "$STEPS" 2>&1
adb shell dumpsys battery set ac 1
adb shell dumpsys battery set status 2
sleep 4
adb shell input keyevent KEYCODE_SLEEP
sleep 12
result "opens_with_screen_lock_pin: $(focus)"
screen_offs() { adb logcat -d -s Cues:I 2>/dev/null | grep -c "event: SCREEN_OFF" || true; }
offs_before=$(screen_offs)
# With the unlock prompt up, let the phone's own screen timeout switch the screen off.
adb shell settings put system screen_off_timeout 10000
tap_on "Marcus"
sleep 2
tap_exact "Open app"
sleep 3
shot 30b2_unlock_prompt
off_by=timeout
i=0
while [ "$i" -lt 25 ] && [ "$(screen_offs)" -le "$offs_before" ]; do sleep 2; i=$(( i + 1 )); done
if [ "$(screen_offs)" -le "$offs_before" ]; then
  # The emulator kept its screen on: switch it off as the sleep key does.
  off_by=sleep_key
  adb shell input keyevent KEYCODE_SLEEP
fi
adb shell settings put system screen_off_timeout 1800000
sleep 12
result "reopen_after_unlock_prompt_screen_off: $(focus) screen_off_by=$off_by"
shot 30b3_after_unlock_prompt_screen_off
adb shell locksettings clear --old 1234 >> "$STEPS" 2>&1
wake

# 30c. During a call the call screen shows over the lock screen, so Cues must not cover it.
# For information only, not part of the verdict: how a call plays out is up to the emulator's
# phone app. The rule itself is unit-tested.
open "noflat,nobattery" 2
adb shell input keyevent KEYCODE_HOME
adb emu sensor set acceleration 9.8:0:0 >> "$STEPS" 2>&1
adb shell dumpsys battery set ac 1
sleep 3
adb emu gsm call 5551234 >> "$STEPS" 2>&1
sleep 4
adb shell input keyevent KEYCODE_SLEEP
sleep 8
result "info_during_call: $(focus) $(adb shell dumpsys audio 2>/dev/null | grep -m1 -i 'mode (internal)' | tr -d '\r')"
shot 30c_during_call
adb emu gsm cancel 5551234 >> "$STEPS" 2>&1
sleep 3
wake
open "noflat,nobattery" 2
adb shell dumpsys battery reset
}

# Checks on the saved dumps of the sample screens (stretch_buttons and stretch_screens).
checks_screens() {
# 31. Nothing may sit under the camera cut-out. Up to Android 14 the system keeps the window
# clear of it; from Android 15 the app has to. The emulated phone has a cut-out at the top,
# which is on the left when the phone lies sideways.
inset=$(adb shell dumpsys display 2>/dev/null | grep -o -m1 'DisplayCutout{insets=Rect([0-9]*, [0-9]* - [0-9]*, [0-9]*)' | grep -o '[0-9]*' | sort -n | tail -1)
log "camera cut-out depth: ${inset:-unknown} px"
if [ -n "${inset:-}" ] && [ "$inset" -gt 0 ]; then
  set -- $(python3 .github/scripts/ui.py edges 02_land_digital); land_left=$1
  set -- $(python3 .github/scripts/ui.py edges 12_port_digital); port_top=$2
  result "cutout_kept_clear: cutout=$inset sideways_left=$land_left upright_top=$port_top"
else
  result "cutout_kept_clear: skipped, this emulator has no camera cut-out"
fi

# Every sample-content screen must have rendered its three sections, a line and the battery circle.
missing=""
old=0
SCREENS="02_land_digital 03_land_digital_pomodoro 04_land_analog 05_land_analog_pomodoro_running 12_port_digital 13_port_digital_pomodoro 14_port_analog_pomodoro 15_port_analog"
for f in $SCREENS; do
  for want in "NOW" "MAIL" "UP NEXT"; do
    if [ "$(label "$f" "$want")" -lt 1 ]; then missing="$missing $f:$want"; fi
  done
  if [ "$(has "$f" "Client finance team")" -lt 1 ]; then missing="$missing $f:line"; fi
  if [ "$(has "$f" "Battery [0-9]* percent")" -lt 1 ]; then missing="$missing $f:battery"; fi
  # The old cards with their heading and the charging text line are gone.
  old=$(( old + $(has "$f" "NEEDS ATTENTION") + $(has "$f" "Fully charged") + $(has "$f" "Charging [0-9]") + $(has "$f" "On battery [0-9]") ))
done
if [ -z "$missing" ]; then result "screens_rendered: ok"; else result "screens_rendered: missing$missing"; fi
result "old_cards_and_charging_text_gone: $old"
# Where things are: NOW above MAIL above UP NEXT, all on the lists side; the button row centred
# under the clock; the clock as wide as its side; the dial large when it is the only clock.
result "layout_sideways: $(python3 .github/scripts/ui.py layout 02_land_digital)"
result "layout_upright: $(python3 .github/scripts/ui.py layout 12_port_digital)"
result "layout_sideways_dial: $(python3 .github/scripts/ui.py layout 04_land_analog)"
result "layout_upright_dial: $(python3 .github/scripts/ui.py layout 15_port_analog)"
}

# Checks on the phone's log. Every part counts in its own log; merge-parts.py adds the counts up.
checks_log() {
adb logcat -d > "$LOGCAT" 2>/dev/null
# Only crashes of Cues itself count; the emulator's own system apps sometimes crash too
# (for example its low-battery warning), which says nothing about Cues.
crashes=$(grep -A 1 "FATAL EXCEPTION" "$LOGCAT" | grep -c "Process: $PKG" || true)
others=$(grep -A 1 "FATAL EXCEPTION" "$LOGCAT" | grep "Process: " | grep -v "Process: $PKG" | sed -E 's/.*Process: ([^,]+),.*/\1/' | sort | uniq -c | tr '\n' ' ')
log "crashes in other apps: ${others:-none}"
result "fatal_exceptions_in_log: $crashes"
result "app_not_responding: $(grep -c "ANR in $PKG" "$LOGCAT" || true)"
grep -n -A 25 "FATAL EXCEPTION" "$LOGCAT" > "$OUT/crashes$SFX.txt" || true
grep -E "ActivityTaskManager: (START|Displayed)|Background activity|ANR in" "$LOGCAT" | grep -E "cues|ANR in" > "$OUT/activity_starts$SFX.txt" || true
grep -n "$PKG" "$LOGCAT" | grep -E " E | W " | tail -120 > "$OUT/app_warnings$SFX.txt" || true
grep -E " Cues  *: " "$LOGCAT" | cut -c1-18,32- > "$CUESLOG" || true
# The screen must not open while the phone is still switching its screen off: the "screen went
# off" notice that follows would then look like the user switching Cues off, and it would stay
# shut until the next unlock. Counts such notices within 3 seconds after an opening, leaving out
# openings made after waiting in vain for the notice.
early=$(awk '
  function secs(s,  a) { sub(/[A-Z]$/, "", s); split(s, a, ":"); return a[1] * 3600 + a[2] * 60 + a[3] }
  BEGIN { last = -1 }
  /open: no screen-off notice came/ { excused = 1 }
  /open: launching/ { last = excused ? -1 : secs($2); excused = 0 }
  /event: SCREEN_OFF/ { t = secs($2); if (last >= 0 && t >= last && t - last < 3) n++ }
  END { print n + 0 }
' "$CUESLOG")
result "opened_while_screen_switching_off: $early"
if [ "$PIN_RAN" != yes ]; then return 0; fi
# A screen that went off at the unlock prompt for a tapped notification must not be taken for
# the power button. Looks at the log between the two results of that part of the walkthrough.
prompt=$(awk '
  /TEST opens_with_screen_lock_pin/ { on = 1 }
  /TEST reopen_after_unlock_prompt_screen_off/ { on = 0 }
  on && /screen: asking the phone to unlock/ { asked++ }
  on && /switched off with the power button/ { marked++ }
  END { print "asked=" asked + 0 " power_button=" marked + 0 }
' "$CUESLOG")
result "unlock_prompt_not_power_button: $prompt"
}

PIN_RAN=no
prepare
case "$PART" in
  all)
    stretch_setup
    stretch_buttons
    stretch_screens
    stretch_choosers
    stretch_pomodoro
    stretch_charger
    stretch_battery_flat
    stretch_pin_call
    checks_screens
    ;;
  1)
    # Starts from: notification access given, the sample notifications posted, and the options
    # as the setup stretch leaves them.
    give_access
    post_samples
    open "digital,nopomo,nocity,autoapps,focus25" 3
    stretch_buttons
    stretch_screens
    checks_screens
    ;;
  2)
    # The setup stretch gives notification access and posts the sample notifications itself.
    # After it, the options the choosers expect: three default buttons, message text on,
    # nothing ticked or seen, the timer at rest.
    stretch_setup
    open "digital,nopomo,nocity,previews,defaultbuttons,autoapps,noseen,focus25,shortstrips" 3
    stretch_choosers
    stretch_pomodoro
    ;;
  3)
    # Starts from what the first two parts leave behind: notification access, the sample
    # notifications less the parcel one (swiped away in part 2), the shell as a ticked app,
    # message text on, the default buttons, opening without a charger and lying flat both off,
    # the timer at rest and hidden; Cues closed, the home screen showing.
    give_access
    post_samples without_parcel
    open "digital,nopomo,nocity,previews,defaultbuttons,shellapps,noseen,nobattery,noflat,focus25,shortstrips" 3
    adb shell input keyevent KEYCODE_HOME
    sleep 1
    stretch_charger
    stretch_battery_flat
    stretch_pin_call
    ;;
esac
checks_log
gzip -9 "$LOGCAT"
if [ "$PART" = all ]; then python3 .github/scripts/check-results.py "$RESULTS" | tee "$OUT/verdict.txt"; fi
log "done"
exit 0
