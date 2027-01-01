#!/usr/bin/env bash
# Runs the debug build in an emulator, walks through every screen mode and saves
# screenshots, UI text dumps and the crash log to out/emulator.
#
# The walkthrough is cut into four parts, so that four emulators can share it: PART=1, 2, 3 or 4
# runs one part, and PART unset (or "all") runs everything in order on one emulator. Each part
# starts on a fresh emulator and sets the state it needs itself (part_1 and so on, at the end of
# this file). A part writes results-N.txt, steps-N.txt, cues_log-N.txt and so on; merge-parts.py
# joins them and gives the verdict. Screenshots and screen dumps keep their names: no two parts
# share one. The last line of results-N.txt is "part N complete": merge-parts.py asks for it, so
# a part that stopped early fails the verdict even in a run of only some of the parts.
set -u
PKG=io.github.therepos.cues
OUT=${OUT_DIR:-out/emulator}
export OUT_DIR="$OUT"
mkdir -p "$OUT"
PART=${PART:-all}
if [ "$PART" = all ]; then SFX=""; else SFX="-$PART"; fi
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
# Drags a finger up by so many pixels inside the view with this id (down with a negative number),
# starting on whatever is there, slowly so that little is flung.
drag_inside() {
  local xy x y from
  if ! xy=$(python3 .github/scripts/ui.py idcenter "$1"); then log "could not find the view '$1'"; return 1; fi
  x=${xy% *}; y=${xy#* }
  if [ "$2" -ge 0 ]; then from=$(( y + 70 )); else from=$(( y - 70 )); fi
  log "drag inside '$1' from $x,$from by $2"
  adb shell input swipe "$x" "$from" "$x" "$(( from - $2 ))" 900
}
# One number out of a "key=123 key=45" line: num "<line>" <key>. Nothing found gives -1.
num() { local v; v=$(echo "$1" | tr ' ' '\n' | grep -m1 "^$2=[0-9][0-9]*$" | cut -d= -f2); echo "${v:--1}"; }
# How far apart two numbers are.
apart() { local d=$(( $1 - $2 )); echo "${d#-}"; }
sections() { python3 .github/scripts/ui.py sections "$@"; }
on_screen() { if python3 .github/scripts/ui.py center "$1" > /dev/null; then echo yes; else echo no; fi; }
# The text of the view with this id in a saved dump ("none" when it is not on the screen).
idtext() { python3 .github/scripts/ui.py idtext "$1" "$2" 2>/dev/null | tr -d '\r'; }
# How many lines of the phone's log so far contain the words.
logged() { adb logcat -d -s Cues:I 2>/dev/null | grep -c -- "$1" || true; }
count_notifs() { adb shell dumpsys notification --noredact 2>/dev/null | grep -c "NotificationRecord(" || true; }
result() { echo "$1" | tee -a "$RESULTS"; adb shell log -t Cues "TEST ${1%%:*}" 2>/dev/null; }
# How many lines of a saved screen dump contain the words.
has() { local n; n=$(grep -c -- "$2" "$OUT/$1.txt" 2>/dev/null); echo "${n:-0}"; }
# The same without regard to capitals: the phone writes the words on buttons in capitals.
labeli() { local n; n=$(grep -ci -- "\] $2\$" "$OUT/$1.txt" 2>/dev/null); echo "${n:-0}"; }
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
open "digital,nocity,autoapps,focus25"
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
open "digital,nocity,autoapps,focus25"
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
# 1c. "Review log" under the first switch opens the log on a screen of its own, and the option
# that follows the phone's lock screen setting is there, on to begin with.
find_scroll "Review log"
shot 01f_setup_review_log
result "review_log_button: present=$(on_screen "Review log") old_line=$(on_screen "Last time it did not open")"
tap_exact "Review log" && front LogActivity 6 && sleep 1
shot 01g_log_screen_empty
result "review_log_opens_log_screen: $(focus) title=$(label 01g_log_screen_empty Log) newest_first=$(has 01g_log_screen_empty "Newest first") copy=$(labeli 01g_log_screen_empty Copy)"
adb shell input keyevent KEYCODE_BACK
sleep 2
find_scroll "hide what the lock screen hides"
# The option can come to rest at the very bottom edge, with its note still below the screen.
find_scroll "Follows your phone's lock screen notification setting"
shot 01h_setup_lock_screen_option
result "lock_screen_option: present=$(on_screen "hide what the lock screen hides") on=$(python3 .github/scripts/ui.py checked "hide what the lock screen hides") note=$(on_screen "Follows your phone's lock screen notification setting")"
# 1d. The reading PIN: set by typing it twice (two that differ keep the dialog open), then "Set";
# removed again from the same button.
find_scroll "Not set"
shot 01i_setup_reading_pin
pin_before=$(idtext 01i_setup_reading_pin read_pin_summary)
tap_exact "Reading PIN" && sleep 2
shot 01j_reading_pin_dialog
pin_dialog=$(on_screen "not your phone's PIN")
field() { local xy; if xy=$(python3 .github/scripts/ui.py classcenter EditText "$1"); then adb shell input tap $xy; sleep 1; fi; }
field 1
adb shell input text 2580
field 2
adb shell input text 2581
sleep 1
tap_exact "Save" && sleep 2
pin_mismatch=$(on_screen "not your phone's PIN")
field 2
adb shell input keyevent KEYCODE_MOVE_END
adb shell input keyevent KEYCODE_DEL
adb shell input text 0
sleep 1
tap_exact "Save" && sleep 3
find_scroll "Reading PIN"
shot 01k_setup_reading_pin_set
pin_after=$(idtext 01k_setup_reading_pin_set read_pin_summary)
tap_exact "Reading PIN" && sleep 2
shot 01l_reading_pin_change_or_remove
tap_exact "Remove" && sleep 2
shot 01m_setup_reading_pin_removed
result "reading_pin_option: before=$pin_before dialog=$pin_dialog mismatch_keeps_dialog=$pin_mismatch after=$pin_after change_offered=$(labeli 01l_reading_pin_change_or_remove Change) removed=$(idtext 01m_setup_reading_pin_removed read_pin_summary)"
find_scroll "Read the privacy policy"
result "privacy_link_present: $(on_screen "Read the privacy policy")"
shot 01e_setup_privacy
}

# The charging screen with sample content, sideways: lines, the button row and its strips.
stretch_buttons() {
# 2-5. Landscape, sample content
open "digital,nocity,previews,defaultbuttons,longstrips,landscape,demo,standby"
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

# 2c. The button row: the battery circle, the three default buttons (Music, Sound mode, Timer) and
# the padlock. Holding Music turns the row into the music strip, in place; the row comes back on Close.
result "default_buttons: battery=$(has 02_land_digital "Battery ") music=$(has 02_land_digital "Music, ") sound=$(has 02_land_digital "Sound mode: ") timer=$(has 02_land_digital "Timer, ") dnd=$(has 02_land_digital "Do not disturb, ") padlock=$(has 02_land_digital "Lock touches") eye=$(has 02_land_digital "hidden messages")"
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
# mode steps on at each tap and comes back to sound; do not disturb goes on and off. Every tap
# shows a hint that names the new state, and the icon changes with it. The lines also say what
# the phone itself reports (its ringer mode and its do not disturb setting). Do not disturb is
# no longer one of the default buttons, so it is chosen here; "longhints" keeps a hint up long
# enough to be captured.
open "longhints,longstrips,buttons=music+sound+dnd,digital,nocity,previews,landscape,demo,standby"
refused0=$(logged "the phone did not allow that")
m0=$(desc "Music, ")
tap_on "Music, " && sleep 2
result "info_music_no_player: $m0 -> $(desc "Music, ")"
s0="$(desc "Sound mode") [$(ringer)zen=$(zen)]"
tap_on "Sound mode" && sleep 1
shot 02i_sound_mode_vibrate
s1="$(desc "Sound mode") [$(ringer)zen=$(zen)]"
tap_on "Sound mode" && sleep 1
shot 02i2_sound_mode_mute
s2="$(desc "Sound mode") [$(ringer)zen=$(zen)]"
tap_on "Sound mode" && sleep 1
shot 02i3_sound_mode_sound
s3="$(desc "Sound mode") [$(ringer)zen=$(zen)]"
result "sound_mode_steps: $s0 -> $s1 -> $s2 -> $s3 hint=$(on_screen "did not allow")"
result "sound_mode_hints: $(idtext 02i_sound_mode_vibrate lock_hint) / $(idtext 02i2_sound_mode_mute lock_hint) / $(idtext 02i3_sound_mode_sound lock_hint)"
quiet_off
sleep 2
d0="$(desc "Do not disturb") [zen=$(zen)]"
tap_on "Do not disturb" && sleep 2
shot 02i4_do_not_disturb_on
d1="$(desc "Do not disturb") [zen=$(zen)]"
tap_on "Do not disturb" && sleep 2
shot 02i5_do_not_disturb_off
d2="$(desc "Do not disturb") [zen=$(zen)]"
result "do_not_disturb_toggles: $d0 -> $d1 -> $d2 hint=$(on_screen "did not allow")"
result "do_not_disturb_hints: $(idtext 02i4_do_not_disturb_on lock_hint) / $(idtext 02i5_do_not_disturb_off lock_hint)"
result "buttons_not_refused: refused=$(( $(logged "the phone did not allow that") - refused0 ))"
quiet_off
result "buttons_keep_cues_open: $(focus)"

# 2e. Left alone, a strip goes back to the button row after about 6 seconds.
open "shortstrips,shorthints,defaultbuttons,digital,nocity,landscape,demo,standby"
hold_on "Music, " && sleep 10
shot 02j_music_strip_timed_out
result "music_strip_times_out: louder=$(label 02j_music_strip_timed_out Louder) battery=$(has 02j_music_strip_timed_out "Battery ")"

# 2f. Torch and Timer buttons. The timer lives in its button: a tap starts the session, the next
# one pauses it; the button shows the minutes left. Holding it turns the row into a strip with
# the exact time, the round, Skip and Reset. There is no timer block on the screen any more.
open "longstrips,digital,nocity,pomoreset,focus25,buttons=music+torch+timer,landscape,demo,standby"
t0=$(desc "Torch, ")
tap_on "Torch, " && sleep 2
t1=$(desc "Torch, ")
shot 02k_torch_tapped
tap_on "Torch, " && sleep 2
result "torch_toggles: $t0 -> $t1 -> $(desc "Torch, ") hint=$(on_screen "did not allow")"
b0=$(desc "Timer, ")
tap_on "Timer, " && sleep 2
shot 02l_timer_running
b1=$(desc "Timer, ")
tap_on "Timer, " && sleep 2
shot 02m_timer_paused
b2=$(desc "Timer, ")
tap_on "Timer, " && sleep 2
result "timer_button_steps: $b0 -> $b1 -> $b2 -> $(desc "Timer, ")"
result "timer_block_gone: old_timer=$(hasx 02l_timer_running "Pomodoro timer") pills=$(( $(hasx 02l_timer_running "Short break") + $(hasx 02l_timer_running "Focus, ") )) $(focus)"
hold_on "Timer, " && sleep 1
shot 02n_timer_strip
# The time left is 24:59 or a little less. Not "2[0-9]:": from 20:00 on a sample event's own time reads like that.
result "timer_hold_shows_strip: time=$(grep -c "\] 2[45]:[0-9][0-9]$" "$OUT/02n_timer_strip.txt") round=$(label 02n_timer_strip "Round 1 of 4") skip=$(label 02n_timer_strip Skip) reset=$(label 02n_timer_strip Reset) close=$(label 02n_timer_strip Close) battery=$(has 02n_timer_strip "Battery ")"
tap_exact "Skip" && sleep 2
shot 02o_timer_strip_after_skip
result "timer_skip_goes_to_the_break: time=$(grep -c "\] [0-4]:[0-9][0-9]$" "$OUT/02o_timer_strip_after_skip.txt") round=$(label 02o_timer_strip_after_skip "Round 1 of 4")"
tap_exact "Close" && sleep 1
shot 02p_timer_on_a_break
result "timer_button_shows_the_break: $(desc "Timer, ")"
hold_on "Timer, " && sleep 1
shot 02p1_timer_strip_on_a_break
tap_exact "Reset" && sleep 2
tap_exact "Close" && sleep 1
shot 02p2_timer_reset
result "timer_reset_returns_to_idle: $(desc "Timer, ") battery=$(has 02p2_timer_reset "Battery ") strip_shown=$(label 02p1_timer_strip_on_a_break Reset)"

# 2g. With message text switched off nothing is opened up in place: a tap goes to the app.
# The sample lines open nothing by themselves, so "tapopens" lends them something to open.
open "shortstrips,defaultbuttons,digital,nocity,nopreviews,tapopens,landscape,demo,standby"
shot 02q_no_message_text
tap_on "Jia Hui" && sleep 3
result "no_message_text_tap_opens_app: text_shown=$(has 02q_no_message_text "call me back") $(focus)"
}

# The other sample screens, the pomodoro ring, the touch lock, a swipe, and upright.
stretch_screens() {
open "digital,city,previews,pomostart,landscape,demo,standby"
shot 03_land_digital_timer_running
open "analog,city,pomoreset,landscape,demo,standby"
shot 04_land_analog
open "analog,city,pomostart,landscape,demo,standby"
shot 05_land_analog_timer_running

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
open "digital,city,portrait,demo,standby"
shot 12_port_digital
# How high the phone's own buttons would reach at the bottom, as Cues read it (pixels).
nav_px=$(adb logcat -d -s Cues:I 2>/dev/null | grep -o "layout: nav=[0-9]*" | tail -1 | cut -d= -f2)
# 12b. Upright the padlock is in the button row too: a tap locks, a tap anywhere else then only
# says how to unlock, and holding the padlock unlocks.
open "longhints" 2
adb shell input keyevent KEYCODE_BACK
sleep 1
open "digital,city,portrait,demo,standby"
tap_on "Lock touches" && sleep 1
shot 12b_port_locked
tap_on "Client finance team" ; sleep 1
shot 12c_port_locked_after_tap
hold_on "Touches locked" && sleep 1
shot 12d_port_unlocked
result "padlock_locks_upright: locked=$(has 12b_port_locked "Touches locked") open_app=$(label 12c_port_locked_after_tap "Open app") still_locked=$(has 12c_port_locked_after_tap "Touches locked") unlocked=$(has 12d_port_unlocked "Lock touches") hint=$(idtext 12c_port_locked_after_tap lock_hint)"
# 12e. The keypad for the reading PIN upright, where the clock side is at its smallest: every
# key is there and nothing of the lists is covered. ("showkeypad" shows it with nothing hidden.)
open "shorthints,readpin=2580,showkeypad,digital,city,portrait,demo,standby"
shot 12e_port_keypad
result "keypad_upright: title=$(label 12e_port_keypad "Reading PIN") cancel=$(label 12e_port_keypad Cancel) delete=$(label 12e_port_keypad Delete) digits=$(grep -o 'content-desc="Digit [0-9]"' "$OUT/12e_port_keypad.xml" | sort -u | wc -l | tr -d ' ') $(python3 .github/scripts/ui.py clear 12e_port_keypad keypad lists 0) up_next=$(label 12e_port_keypad "UP NEXT")"
tap_exact "Cancel" && sleep 1
open "noreadpin" 2
open "digital,city,pomostart,portrait,demo,standby"
shot 13_port_digital_timer_running
open "analog,city,portrait,demo,standby"
shot 14_port_analog_timer_running
open "analog,nocity,pomoreset,portrait,demo,standby"
shot 15_port_analog
}

# The lists side with more than fits, sideways: NOW and MAIL fill it from top to bottom, each
# scrolling inside itself, and the opened line taking the room of the other. Up next, on the
# clock side, scrolls inside itself too.
stretch_lists_sideways() {
# 40. "busy" adds sample lines and events: 10 under NOW (5 of them from other apps), 6 under MAIL
# and 10 events, the last of them an all-day event of today. NOW and MAIL fill the lists side from the top of the clock side to its bottom,
# with rows under each and "N more" beside each heading, Up next's as well.
# ("longhints" also keeps the row a tap on the day bar jumps to lit for long enough to capture.)
open "longhints" 2
adb shell input keyevent KEYCODE_BACK
sleep 1
open "busy,digital,nocity,previews,defaultbuttons,landscape,demo,standby"
shot 40_land_busy
at_rest=$(sections 40_land_busy)
result "lists_fill_sideways: now=$(label 40_land_busy NOW) mail=$(label 40_land_busy MAIL) next=$(label 40_land_busy "UP NEXT") $at_rest"
result "more_in_headings: $(echo "$at_rest" | grep -o "[a-z]*_more=[0-9]*" | tr '\n' ' ')more_rows=$(grep -c "\] [0-9]* more$" "$OUT/40_land_busy.txt") other_apps_row=$(has 40_land_busy "more from other apps") show_less=$(has 40_land_busy "Show less")"
# Nothing sits over a heading any more: each "N more" reaches the right edge of its side.
result "more_reaches_the_edge: now_right=$(python3 .github/scripts/ui.py idbox 40_land_busy now_more | cut -d' ' -f3) mail_right=$(python3 .github/scripts/ui.py idbox 40_land_busy mail_more | cut -d' ' -f3) lists_right=$(python3 .github/scripts/ui.py idbox 40_land_busy lists | cut -d' ' -f3) next_right=$(python3 .github/scripts/ui.py idbox 40_land_busy next_more | cut -d' ' -f3) panel_right=$(python3 .github/scripts/ui.py idbox 40_land_busy panel_time | cut -d' ' -f3)"

# 40b. A drag up that starts on a line scrolls NOW by itself: a later line comes into sight, and
# MAIL stays where it is.
drag_inside now_scroll 300 && sleep 2
shot 40b_land_busy_now_scrolled
scrolled=$(sections 40b_land_busy_now_scrolled)
result "section_scrolls_inside: later_line_before=$(has 40_land_busy "Daniel, Messages") later_line_after=$(has 40b_land_busy_now_scrolled "Daniel, Messages") first_line_after=$(has 40b_land_busy_now_scrolled "Jia Hui, Messages") mail_moved=$(apart "$(num "$scrolled" mail_top)" "$(num "$at_rest" mail_top)") mail_line=$(has 40b_land_busy_now_scrolled "Client finance team, Work mail")"

# 40c. UP NEXT scrolls the same way.
drag_inside next_scroll 300 && sleep 2
shot 40c_land_busy_next_scrolled
result "up_next_scrolls: later_event_before=$(has 40_land_busy "Call with the accountant") later_event_after=$(has 40c_land_busy_next_scrolled "Call with the accountant") first_event_after=$(has 40c_land_busy_next_scrolled "Budget review with finance") mail_line=$(has 40c_land_busy_next_scrolled "Client finance team, Work mail")"

# 40d. Dragging back down brings the first lines back. Neither drag, both begun on a line, may
# clear a line or open one.
drag_inside now_scroll -600 && sleep 2
shot 40d_land_busy_scrolled_back
result "vertical_drag_does_not_clear: jia_hui=$(has 40d_land_busy_scrolled_back "Jia Hui, Messages") marcus=$(has 40d_land_busy_scrolled_back "Marcus, Phone") open_app=$(label 40d_land_busy_scrolled_back "Open app") now_count=$(num "$(sections 40d_land_busy_scrolled_back)" now_count)"

# 40e. Up next lists what needs watching first: the event under way, then the coming ones, and
# today's all-day event last. At rest the two rows in sight are timed events; dragged to its end,
# the list ends with the all-day event, under the last timed one.
drag_inside next_scroll 900 && sleep 2
shot 40e_land_busy_all_day_last
rest_events=$(python3 .github/scripts/ui.py events 40_land_busy)
end_events=$(python3 .github/scripts/ui.py events 40e_land_busy_all_day_last)
log "up next at rest: $rest_events"
log "up next at its end: $end_events"
result "up_next_all_day_last: timed_first=$(echo "$rest_events" | grep -c "titles=Budget review with finance|Dinner with family") all_day_at_rest=$(label 40_land_busy "All day") all_day_at_end=$(label 40e_land_busy_all_day_last "All day") all_day_last=$(echo "$end_events" | grep -c "Parents visiting[^|]*|School holiday\$") under_way_at_end=$(has 40e_land_busy_all_day_last "Budget review with finance")"
# The touch area of the day bar is taller than the bar, without moving the events under it.
result "bar_touch_area: height=$(python3 .github/scripts/ui.py barheight 40_land_busy) density=$(adb shell wm density | grep -o "[0-9]*" | tail -1) $(python3 .github/scripts/ui.py layout 40_land_busy | tr ' ' '\n' | grep -E "^(bar_top|events_top|next_top)=" | tr '\n' ' ')"

# 40f. A tap on the white line of the day bar (the exact time) brings the event under way back
# to the top of Up next, from the end of the list, and lights its row.
bar_now=$(adb logcat -d -s Cues:I 2>/dev/null | grep -o "bar: now=[0-9.]*" | tail -1 | cut -d= -f2)
bar_later=$(adb logcat -d -s Cues:I 2>/dev/null | grep -o "bar: now=[0-9.]* later=\[[0-9.,]*\]" | tail -1 | sed -e 's/.*\[//' -e 's/\]//')
log "day bar: now at ${bar_now:-none}, later marks at ${bar_later:-none}"
bar_taps() { logged "bar: tap at"; }
bar_row() { adb logcat -d -s Cues:I 2>/dev/null | grep -o "bar: tap at [0-9.]*, row -*[0-9]*" | tail -1 | sed 's/.*row //'; }
bar_tap() {
  local xy
  if xy=$(python3 .github/scripts/ui.py bartap 40_land_busy "$1"); then log "tap the day bar at $1: $xy"; adb shell input tap $xy; return 0; fi
  log "could not find the day bar"; return 1
}
taps=$(bar_taps)
bar_tap "${bar_now:-0.5}" && sleep 2
adb exec-out screencap -p > "$OUT/40f_land_busy_bar_tap_now_lit.png" 2>/dev/null
shot 40f_land_busy_bar_tap_now
now_events=$(python3 .github/scripts/ui.py events 40f_land_busy_bar_tap_now)
log "up next after a tap on the line: $now_events"
result "bar_tap_now_goes_to_current: found_line=$([ -n "$bar_now" ] && echo 1 || echo 0) under_way_before=$(has 40e_land_busy_all_day_last "Budget review with finance") top=$(echo "$now_events" | grep -c "^whole=1 .*titles=Budget review with finance") taps=$(( $(bar_taps) - taps )) row=$(bar_row)"

# 40g. A tap on the mark of a later event today brings that event to the top, from the end of
# the list again. (The marks are where the app's log says: the sample events follow the clock,
# so late in the emulator's evening there is no later event today, and the step is left out.)
TITLES=("Budget review with finance" "Dinner with family" "Badminton with Marcus" "Team stand-up" "Call with the accountant" "Dentist" "Lunch with Wei Ling" "Car servicing" "Parents visiting" "School holiday")
drag_inside next_scroll 900 && sleep 2
shot 40g_land_busy_scrolled_away
if [ -n "$bar_later" ]; then
  taps=$(bar_taps)
  bar_tap "${bar_later##*,}" && sleep 2
  adb exec-out screencap -p > "$OUT/40h_land_busy_bar_tap_event_lit.png" 2>/dev/null
  shot 40h_land_busy_bar_tap_event
  row=$(bar_row)
  jumped="${TITLES[${row:-0}]:-none}"
  event_events=$(python3 .github/scripts/ui.py events 40h_land_busy_bar_tap_event)
  log "up next after a tap on the mark at ${bar_later##*,}: row $row ($jumped): $event_events"
  result "bar_tap_jumps_to_event: later_marks=$(echo "$bar_later" | tr ',' '\n' | grep -c .) row=${row:-none} hidden_before=$(has 40g_land_busy_scrolled_away "$jumped") top=$(echo "$event_events" | grep -c "^whole=1 .*titles=$jumped") taps=$(( $(bar_taps) - taps ))"
else
  shot 40h_land_busy_bar_tap_event
  result "bar_tap_jumps_to_event: later_marks=0 skipped, no later event today at $(adb shell date +%H:%M | tr -d '\r')"
fi

# 40i. With touches locked a tap on the day bar does nothing: the list stays where it is. After
# the unlock the same tap works again and brings the event under way back to the top.
before_lock=$(python3 .github/scripts/ui.py events 40h_land_busy_bar_tap_event)
tap_on "Lock touches" && sleep 1
taps=$(bar_taps)
bar_tap "${bar_now:-0.5}" && sleep 2
shot 40i_land_busy_bar_tap_locked
locked_taps=$(( $(bar_taps) - taps ))
locked_events=$(python3 .github/scripts/ui.py events 40i_land_busy_bar_tap_locked)
hold_on "Touches locked" && sleep 1
if [ "$(on_screen "Lock touches")" != yes ]; then hold_on "Touches locked" && sleep 1; fi
taps=$(bar_taps)
bar_tap "${bar_now:-0.5}" && sleep 2
shot 40j_land_busy_bar_tap_unlocked
result "bar_tap_locked_does_nothing: locked=$(has 40i_land_busy_bar_tap_locked "Touches locked") taps=$locked_taps same_rows=$([ -n "$locked_events" ] && [ "$locked_events" = "$before_lock" ] && echo 1 || echo 0) unlocked=$(has 40j_land_busy_bar_tap_unlocked "Lock touches") taps_after=$(( $(bar_taps) - taps )) top_after=$(python3 .github/scripts/ui.py events 40j_land_busy_bar_tap_unlocked | grep -c "^whole=1 .*titles=Budget review with finance")"

# 41. Sideways a tapped line opens in amber and its section takes the room: MAIL keeps one row
# and stays on the screen. Closing it gives the room back.
tap_on "Jia Hui" && sleep 2
shot 41_land_busy_line_open
result "opened_line_squeezes_other_sideways: open_app=$(label 41_land_busy_line_open "Open app") mail=$(label 41_land_busy_line_open MAIL) next=$(label 41_land_busy_line_open "UP NEXT") $(sections 41_land_busy_line_open)"
tap_on "Jia Hui" && sleep 2
shot 41b_land_busy_line_closed
result "closing_line_restores_sections: open_app=$(label 41b_land_busy_line_closed "Open app") $(sections 41b_land_busy_line_closed)"
open "notbusy,shorthints" 2
}

# Red marks what is happening now: the live line at the top of NOW, the event under way in Up
# next and the line on the day bar. Then the chooser for the live line, and a try with a real
# ongoing notification.
stretch_live() {
local raw="${TMPDIR:-/tmp}/cues_raw_$$"
# A dump says nothing about colours: a raw capture taken with it is searched for the red.
rawshot() { adb exec-out screencap > "$raw" 2>/dev/null; }
red_in() { python3 .github/scripts/ui.py red "$raw" "$1" "$2"; }
# The stretches before this one leave the phone held sideways: the setup screen is used upright.
adb emu sensor set acceleration 0:9.8:0 >> "$STEPS" 2>&1
wake
bar_line() { adb logcat -d -s Cues:I 2>/dev/null | grep -o "bar: now=[0-9.]* later=\[[0-9.,]*\] line=[a-z]*" | tail -1 | sed 's/.*line=//'; }
# 50. The sample live line ("live") with no event under way ("quiet"): the line is the first
# row of NOW, with the name it was given, "Live" and a running time; the badge counts as
# before; the line on the day bar is white and nothing in Up next is red.
open "live,quiet,notbusy,digital,nocity,previews,defaultbuttons,landscape,demo,standby"
shot 50_land_live_quiet
live_at_rest=$(python3 .github/scripts/ui.py liveline 50_land_live_quiet)
# Lines reach the screen a moment after it opens: look again if the line is not there yet.
for again in 1 2 3; do
  case "$live_at_rest" in lines=0*) sleep 2; shot 50_land_live_quiet; live_at_rest=$(python3 .github/scripts/ui.py liveline 50_land_live_quiet) ;; *) break ;; esac
done
rawshot
log "live line: $live_at_rest"
result "live_line_shows: $(echo "$live_at_rest" | sed -e 's/name=Voice Memo /name_ok=1 /' -e 's/word=Live /word_ok=1 /' -e 's/clock=[0-9][0-9]:[0-9][0-9]$/clock_ok=1/') described=$(has 50_land_live_quiet "Voice Memo, live") red=$(red_in 50_land_live_quiet "desc:Voice Memo, live") now_count=$(num "$(sections 50_land_live_quiet)" now_count) now_more=$(num "$(sections 50_land_live_quiet)" now_more)"
result "tracker_white_without_event: line=$(bar_line) red=$(red_in 50_land_live_quiet id:day_bar) under_way=$(has 50_land_live_quiet "min left") first_event_red=$(red_in 50_land_live_quiet event:0)"
# 50b. The time on the line runs on.
sleep 3
shot 50b_land_live_later
live_later=$(python3 .github/scripts/ui.py liveline 50b_land_live_later)
result "live_line_clock_runs: before=$(echo "$live_at_rest" | sed 's/.*clock=//' | tr -d ':' | sed 's/^0*//') after=$(echo "$live_later" | sed 's/.*clock=//' | tr -d ':' | sed 's/^0*//')"
# 50c. A tap on the live line does nothing, and a swipe does not clear it.
tap_on "Voice Memo, live" ; sleep 2
if xy=$(python3 .github/scripts/ui.py center "Voice Memo, live"); then
  set -- $xy
  adb shell input swipe "$1" "$2" "$(( $1 + 900 ))" "$2" 200
  sleep 2
fi
shot 50c_land_live_touched
result "live_line_takes_no_touches: $(focus) line=$(has 50c_land_live_touched "Voice Memo, live") open_app=$(label 50c_land_live_touched "Open app") jia_hui=$(has 50c_land_live_touched "Jia Hui, Messages")"
# 50d. No live line without something in progress, and the badge is the same. With the event
# under way back, its row and the line on the day bar are red.
open "nolive,notquiet,digital,nocity,previews,defaultbuttons,landscape,demo,standby"
shot 50d_land_event_under_way
rawshot
result "live_line_absent_when_nothing_is_live: line=$(has 50d_land_event_under_way ", live") word=$(label 50d_land_event_under_way "Live") now_count=$(num "$(sections 50d_land_event_under_way)" now_count) now_count_with_line=$(num "$(sections 50_land_live_quiet)" now_count)"
result "event_under_way_red: under_way=$(has 50d_land_event_under_way "Budget review with finance, under way") red=$(red_in 50d_land_event_under_way event:0) next_event_red=$(red_in 50d_land_event_under_way event:1)"
result "tracker_red_with_event: line=$(bar_line) red=$(red_in 50d_land_event_under_way id:day_bar)"
# 50e. Upright, both together.
open "live,digital,nocity,previews,defaultbuttons,portrait,demo,standby"
shot 50e_port_live_event
rawshot
result "live_line_upright: $(python3 .github/scripts/ui.py liveline 50e_port_live_event | grep -o "lines=[0-9]* first=[0-9]*") red=$(red_in 50e_port_live_event "desc:Voice Memo, live") bar_red=$(red_in 50e_port_live_event id:day_bar)"
rm -f "$raw"

# 51. The chooser: "Live line" on the setup screen says "Off"; ticking an app asks what to show
# it as, with the app's own name filled in; the name typed instead is the one kept.
open "nolive,noliveapps" 3
find_scroll "Live line"
adb shell input swipe 540 1500 540 1200 300
sleep 1
shot 51_setup_live_line
off_summary=$(idtext 51_setup_live_line live_summary)
tap_exact "Live line" && front LivePickerActivity 6 && sleep 1
shot 51b_live_picker
live_app="Clock"
if [ "$(on_screen "$live_app")" != yes ]; then live_app="Settings"; find_scroll "$live_app"; fi
log "the app chosen for the live line: $live_app"
tap_exact "$live_app" && sleep 2
shot 51c_live_show_as
filled=$(python3 .github/scripts/ui.py text "$live_app" 2>/dev/null | tr -d '\r')
# A tap in the field first: keys sent before it has the cursor would type in front of the name.
if xy=$(python3 .github/scripts/ui.py classcenter EditText 1); then adb shell input tap $xy; sleep 1; fi
adb shell input keyevent KEYCODE_MOVE_END
adb shell input keyevent 67 67 67 67 67 67 67 67 67 67 67 67 67 67 67 67 67 67 67 67 67 67 67 67 67 67
adb shell input text "Voice%sMemo"
sleep 1
shot 51d_live_show_as_typed
tap_exact "OK" && sleep 2
shot 51e_live_picker_chosen
adb shell input keyevent KEYCODE_BACK
sleep 2
find_scroll "Live line"
adb shell input swipe 540 1500 540 1200 300
sleep 1
shot 51f_setup_live_line_chosen
result "live_chooser: summary_before=$(echo "$off_summary" | tr ' ' '_') intro=$(has 51b_live_picker "The line shows only the name you give it") show_as=$(label 51c_live_show_as "Show as") filled=$([ -n "$filled" ] && echo 1 || echo 0) typed=$(label 51d_live_show_as_typed "Voice Memo") listed=$(label 51e_live_picker_chosen "$live_app (shown as Voice Memo)") summary_after=$(idtext 51f_setup_live_line_chosen live_summary | tr ' ' '_')"
# 51g. Unticking takes the app out again.
tap_exact "Live line" && front LivePickerActivity 6 && sleep 1
tap_exact "$live_app (shown as Voice Memo)" && sleep 2
shot 51g_live_picker_unticked
adb shell input keyevent KEYCODE_BACK
sleep 2
find_scroll "Live line"
adb shell input swipe 540 1500 540 1200 300
sleep 1
shot 51h_setup_live_line_off
result "live_chooser_untick: dialog=$(label 51g_live_picker_unticked "Show as") listed=$(label 51g_live_picker_unticked "$live_app") renamed=$(has 51g_live_picker_unticked "shown as") summary=$(idtext 51h_setup_live_line_off live_summary | tr ' ' '_')"

# 52. A try with a real ongoing notification, as far as this emulator has one: the Clock app's
# stopwatch, started by hand and left running, with Clock chosen for the live line as "Focus".
# Not part of the verdict.
open "liveapp=com.google.android.deskclock,digital,nocity,previews,landscape" 2
adb shell am start -n com.google.android.deskclock/com.android.deskclock.DeskClock >> "$STEPS" 2>&1
sleep 5
tap_exact "Stopwatch" ; sleep 2
tap_exact "Start" ; sleep 2
shot 52a_clock_stopwatch
adb shell input keyevent KEYCODE_HOME
sleep 4
adb shell dumpsys notification --noredact 2>/dev/null | grep -A 4 "NotificationRecord(.*pkg=com.google.android.deskclock" | head -20 >> "$STEPS"
ongoing=$(adb shell dumpsys notification --noredact 2>/dev/null | grep -c "NotificationRecord(.*pkg=com.google.android.deskclock" || true)
open "digital,nocity,previews,landscape,standby"
sleep 2
shot 52_land_real_live
result "info_live_line_real_notification: clock_notifications=$ongoing $(python3 .github/scripts/ui.py liveline 52_land_real_live) timer_text=$(has 52_land_real_live "Timer")"
adb shell am force-stop com.google.android.deskclock
adb shell pm clear com.google.android.deskclock >> "$STEPS" 2>&1
open "noliveapps" 2
adb shell input keyevent KEYCODE_HOME
sleep 1
}

# The same upright, where there is room: the sections keep their rows when a line opens.
stretch_lists_upright() {
# 42. The usual sample content: the lines from other apps (Reminder, the parcel, the briefing)
# are listed under NOW after the two that need attention, as far as there is room, and the
# number beside NOW counts only those two.
open "notbusy,digital,nocity,previews,portrait,demo,standby"
shot 42_port_other_apps_grey
result "other_apps_inside_sections: $(sections 42_port_other_apps_grey "Reminder, Calendar") other_apps_row=$(has 42_port_other_apps_grey "more from other apps")"
# A drag down a line, where nothing can scroll, is not a swipe and not a tap.
if xy=$(python3 .github/scripts/ui.py center "Marcus, Phone"); then
  x=${xy% *}; y=${xy#* }
  adb shell input swipe "$x" "$y" "$x" "$(( y + 260 ))" 500
  sleep 2
fi
shot 42b_port_after_vertical_drag
result "vertical_drag_on_line_does_nothing: marcus=$(has 42b_port_after_vertical_drag "Marcus, Phone") open_app=$(label 42b_port_after_vertical_drag "Open app") now_count=$(num "$(sections 42b_port_after_vertical_drag)" now_count)"

# 43. With more than fits, upright.
open "busy,digital,nocity,previews,portrait,demo,standby"
shot 43_port_busy
upright=$(sections 43_port_busy)
result "lists_fill_upright: now=$(label 43_port_busy NOW) mail=$(label 43_port_busy MAIL) next=$(label 43_port_busy "UP NEXT") $upright"
tap_on "Jia Hui" && sleep 2
shot 43b_port_busy_line_open
opened=$(sections 43b_port_busy_line_open)
result "opened_line_upright_keeps_rows: open_app=$(label 43b_port_busy_line_open "Open app") mail_rows_before=$(num "$upright" mail_rows) $opened"
# The charging screen is the same one when it is opened again: close the line before going on.
tap_on "Jia Hui" && sleep 2

# 44. The same with the dial and the timer running: the lists have the same room as with the
# digital clock, as the clock side keeps its height.
open "busy,analog,city,previews,pomostart,portrait,demo,standby"
shot 44_port_busy_dial_timer
result "lists_fill_upright_dial: open_app=$(label 44_port_busy_dial_timer "Open app") now=$(label 44_port_busy_dial_timer NOW) mail=$(label 44_port_busy_dial_timer MAIL) next=$(label 44_port_busy_dial_timer "UP NEXT") now_rows_digital=$(num "$upright" now_rows) $(sections 44_port_busy_dial_timer)"
tap_on "Client finance team" && sleep 2
shot 44b_port_busy_dial_timer_line_open
result "opened_mail_line_upright_dial: open_app=$(label 44b_port_busy_dial_timer_line_open "Open app") next=$(label 44b_port_busy_dial_timer_line_open "UP NEXT") $(sections 44b_port_busy_dial_timer_line_open "Open app")"
tap_on "Client finance team" && sleep 1
open "notbusy,digital,nocity,pomoreset" 2
}

# Real notifications, and the apps and buttons choosers.
stretch_choosers() {
# 16. Real notifications through the listener, then swipe one to clear it from the phone.
# A music player's notification is on the phone too and must not be listed.
adb shell "cmd notification post -S media -t 'The Dream of sample songs' n9 'Bear McSample'" >> "$STEPS" 2>&1
sleep 2
before=$(count_notifs)
open "digital,nocity,shellapps,landscape,standby"
# The lines arrive a moment after the screen: a dump taken too soon held the clock side only, and the
# check below then read "no other lines" off a screen that showed them (build 56, Android 14).
for i in 1 2 3 4 5 6 7 8 9 10; do
  if python3 .github/scripts/ui.py center "Marcus" > /dev/null; then break; fi
  sleep 1
done
shot 16_real_notifications
result "media_player_left_out: on_phone=$(adb shell dumpsys notification --noredact 2>/dev/null | grep -c "MediaStyle" || true) listed=$(has 16_real_notifications "Bear McSample") title_listed=$(has 16_real_notifications "The Dream of") others=$(has 16_real_notifications "Marcus")"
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
# seen sending a message) is listed ticked; unticking it turns its lines grey and stops counting them.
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
open "digital,nocity,landscape,standby"
shot 17c_after_app_unticked
# Its lines stay listed under NOW, in grey after what needs attention, and no longer count: the
# number beside NOW is gone. Before the untick that number counted them (17_real_after_swipe).
result "apps_untick_greys_its_lines: now=$(label 17c_after_app_unticked NOW) marcus=$(has 17c_after_app_unticked "Marcus") count_before=$(python3 .github/scripts/ui.py idtext 17_real_after_swipe now_count) count_after=$(python3 .github/scripts/ui.py idtext 17c_after_app_unticked now_count) other_apps_row=$(has 17c_after_app_unticked "more from other apps") $(sections 17c_after_app_unticked Marcus | grep -o "line_in=[a-z]*")"
# Back to the shell as a ticked app, for the steps below.
open "shellapps,noseen" 2

# 17c. The buttons chooser: three are ticked to begin with and a fourth is refused; after
# unticking one, another can be ticked, and the options screen names the chosen ones.
find_scroll "Choose buttons under the clock" && tap_on "Choose buttons under the clock" && sleep 3
tap_on "Light on or off" && sleep 2
shot 17d_buttons_chooser
result "buttons_fourth_is_refused: music=$(python3 .github/scripts/ui.py checked "Play or pause") torch=$(python3 .github/scripts/ui.py checked "Light on or off")"
tap_on "Start or pause. Hold" && sleep 1
tap_on "Light on or off" && sleep 1
result "buttons_swap_one: timer=$(python3 .github/scripts/ui.py checked "Start or pause. Hold") torch=$(python3 .github/scripts/ui.py checked "Light on or off") dnd_offered=$(on_screen "Do not disturb") pause_offered=$(on_screen "Keep Cues closed for a while")"
adb shell input keyevent KEYCODE_BACK
sleep 2
adb shell input swipe 540 1500 540 1100 300
sleep 2
shot 17e_buttons_summary
result "buttons_summary: $(desc "Music, Sound mode")"
open "defaultbuttons" 2
}

# A calendar switched off in the phone's calendar app is left out of Up next: two calendars are
# put on the phone, one set to show and one not, each with an event two hours from now.
stretch_calendar() {
local cal="content://com.android.calendar/calendars?caller_is_syncadapter=true\&account_name=cuestest\&account_type=LOCAL"
local name show id at
for name in CuesShown CuesHidden; do
  show=1; [ "$name" = CuesHidden ] && show=0
  adb shell "content insert --uri $cal --bind account_name:s:cuestest --bind account_type:s:LOCAL --bind name:s:$name --bind calendar_displayName:s:$name --bind ownerAccount:s:cuestest --bind calendar_access_level:i:700 --bind sync_events:i:1 --bind visible:i:$show" >> "$STEPS" 2>&1
  id=$(adb shell "content query --uri content://com.android.calendar/calendars --projection _id:name" 2>/dev/null | tr -d '\r' | grep "name=$name\$" | grep -o "_id=[0-9]*" | tail -1 | cut -d= -f2)
  at=$(( $(adb shell date +%s | tr -d '\r') * 1000 + 7200000 ))
  log "calendar $name: id ${id:-none}, shows $show"
  [ -n "$id" ] && adb shell "content insert --uri content://com.android.calendar/events --bind calendar_id:i:$id --bind title:s:${name}Event --bind dtstart:l:$at --bind dtend:l:$(( at + 3600000 )) --bind eventTimezone:s:UTC" >> "$STEPS" 2>&1
done
sleep 2
open "digital,nocity,portrait,standby" 4
shot 62_calendar_switched_off
result "hidden_calendar_left_out: shown=$(has 62_calendar_switched_off "CuesShownEvent") hidden=$(has 62_calendar_switched_off "CuesHiddenEvent") calendars=$(adb shell "content query --uri content://com.android.calendar/calendars --projection name" 2>/dev/null | grep -c "name=Cues")"
# Both calendars go again, so the steps after this find an empty calendar as before.
adb shell "content delete --uri $cal --where \"account_name='cuestest'\"" >> "$STEPS" 2>&1
open "digital,nocity" 2
}

# The pomodoro running out, with Cues showing and with Cues closed.
stretch_pomodoro() {
# 18. The stage ends while the screen is showing (1 minute of work): the button goes on to the break.
open "digital,nocity,short1,pomostart,defaultbuttons,landscape,demo,standby" 4
shot 18_timer_one_minute_running
stage0=$(desc "Timer, ")
sleep 62
shot 19_timer_after_time_up
result "timer_stage_ends: $stage0 -> $(desc "Timer, ")"

# 20. Pomodoro time-up while Cues is closed: expect a notification
open "short1,pomostart" 2
adb shell input keyevent KEYCODE_HOME
sleep 66
n=$(adb shell dumpsys notification --noredact 2>/dev/null | grep -c "pkg=$PKG" || true)
result "pomodoro_background_notification: records mentioning the app=$n"
open "focus25,pomoreset" 2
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
open "analog" 3
adb shell input keyevent KEYCODE_SLEEP
sleep 8
result "reopen_after_settings_change: $(focus)"
shot 21b_reopen_after_settings_change
adb shell wm dismiss-keyguard
sleep 1
adb shell input keyevent KEYCODE_HOME
sleep 2
open "digital" 3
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
open "digital,standby" 4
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
# The log says what happened and why, newest first: it did not open (still switched off), it was
# switched off with the power button, and before that it had opened.
open "digital" 3
find_scroll_sideways "Review log"
tap_exact "Review log" && front LogActivity 6 && sleep 1
shot 21c_log_screen
result "log_screen_shows_why: $(focus) today=$(label 21c_log_screen TODAY) not_opened=$(has 21c_log_screen "Did not open: switched off with the power button, waits for the next unlock") closed=$(label 21c_log_screen "Closed: switched off with the power button") opened=$(has 21c_log_screen "Opened: sideways, charging") closed_by_you=$(has 21c_log_screen "closed by you")"
result "log_newest_first: $(python3 - "$OUT/21c_log_screen.txt" <<'PY'
import re, sys
tops = {}
for line in open(sys.argv[1], errors="replace"):
    m = re.match(r"\[(\d+),(\d+)\]\[\d+,\d+\] (Did not open: switched off|Closed: switched off|Opened: sideways)", line)
    if m and m.group(3) not in tops:
        tops[m.group(3)] = int(m.group(2))
order = [tops.get(k, -1) for k in ("Did not open: switched off", "Closed: switched off", "Opened: sideways")]
print("in_order=%d" % int(-1 not in order and order == sorted(order) and len(set(order)) == 3))
PY
)"
find_scroll_sideways "Copy"
tap_exact "Copy" && sleep 1
result "log_copy_says_copied: $(on_screen "Copied")"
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
open "onbattery,noflat,digital" 2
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

# 25b. Turning the phone on its stand, from sideways to upright, is not picking it up: Cues stays
# open and the log does not say it was picked up.
picked0=$(logged "screen: phone picked up")
turned0=$(logged "sensor: turned to another resting position")
adb emu sensor set acceleration 0:9.8:0 >> "$STEPS" 2>&1
sleep 8
shot 25b_on_battery_turned_upright
result "battery_turn_keeps_open: $(focus) picked_up=$(( $(logged "screen: phone picked up") - picked0 )) turned=$(( $(logged "sensor: turned to another resting position") - turned0 ))"

# 26. Picking the phone up and carrying it closes it: the readings keep changing, as in a hand,
# and end in no position Cues shows for.
for reading in 2:6:6 5:4:6 1:7:5 4:3:7 2:6:6 5:4:6 1:7:5 4:3:7 3:3:8; do
  adb emu sensor set acceleration $reading >> "$STEPS" 2>&1
  sleep 0.5
done
sleep 5
result "battery_close_when_picked_up: $(focus) picked_up=$(( $(logged "screen: phone picked up") - picked0 ))"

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
# The rotate button sits where the padlock used to: the top heading's "N more" must stay out of it.
# The top heading of the lists side is NOW; Up next, on the clock side, must keep clear of it as well.
rotate_clear() { echo "$1[next:$(python3 .github/scripts/ui.py clear "$1" next_more rotate_button 31) now:$(python3 .github/scripts/ui.py clear "$1" now_more rotate_button 31)]"; }
result "more_clear_of_rotate_button: $(rotate_clear 29_flat_on_charger) $(rotate_clear 30_flat_after_rotate)"
# Sideways the rotate button is in the corner; upright it is a circle of the button row, before the padlock.
result "rotate_button_place: [$(python3 .github/scripts/ui.py rotate 29_flat_on_charger)] [$(python3 .github/scripts/ui.py rotate 30_flat_after_rotate)]"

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
#
# 30a. Before that, on the same locked phone: Cues shows no more of a notification than the phone's
# own lock screen would, until the reading PIN is entered on Cues's own keypad. The phone stays
# locked throughout. First with no reading PIN set: the phone hides content, so each line shows
# the app's name and dots, the crossed eye is in the button row, and a tap on it only says to
# set a PIN ("longhints" keeps that hint up long enough to be captured).
hidden_lines() { echo "hidden=$(has "$1" "message hidden") text=$(has "$1" "badminton") eye=$(has "$1" "Show hidden messages") eye_on=$(has "$1" "Hide messages")"; }
type_pin() { local d; for d in "$@"; do tap_exact "Digit $d"; sleep 0.5; done; sleep 3; }
open "noflat,nobattery,tapopens,followlock,noreadpin,longhints" 2
adb shell input keyevent KEYCODE_HOME
adb shell locksettings set-pin 1234 >> "$STEPS" 2>&1
adb shell settings put secure lock_screen_show_notifications 1
adb shell settings put secure lock_screen_allow_private_notifications 0
adb emu sensor set proximity 10 >> "$STEPS" 2>&1
adb emu sensor set acceleration 9.8:0:0 >> "$STEPS" 2>&1
adb shell dumpsys battery set ac 1
adb shell dumpsys battery set status 2
sleep 4
adb shell input keyevent KEYCODE_SLEEP
sleep 12
shot 30a_locked_text_hidden
result "lock_screen_hides_text: $(hidden_lines 30a_locked_text_hidden) dots=$(label 30a_locked_text_hidden "••••••") sender=$(has 30a_locked_text_hidden "Marcus") app_name=$(label 30a_locked_text_hidden "Shell") now=$(label 30a_locked_text_hidden NOW) unlock_words=$(has 30a_locked_text_hidden "Unlock to read")"
result "eye_in_button_row: $(python3 .github/scripts/ui.py padlock 30a_locked_text_hidden)"
tap_on "Show hidden messages" && sleep 1
shot 30a1_no_reading_pin
result "no_reading_pin_shows_hint: keypad=$(label 30a1_no_reading_pin "Reading PIN") text=$(has 30a1_no_reading_pin "badminton") hint=$(idtext 30a1_no_reading_pin lock_hint)"
# A reading PIN is set from the unlocked phone, and the phone locked again.
adb shell locksettings clear --old 1234 >> "$STEPS" 2>&1
wake
open "readpin=2580,shorthints" 2
adb shell input keyevent KEYCODE_HOME
adb shell locksettings set-pin 1234 >> "$STEPS" 2>&1
sleep 3
adb shell input keyevent KEYCODE_SLEEP
sleep 12
result "opens_with_screen_lock_pin: $(focus)"
# The phone shows content: so does Cues, as soon as the setting changes, and there is no eye.
adb shell settings put secure lock_screen_allow_private_notifications 1
sleep 4
shot 30a2_locked_text_shown
result "lock_screen_setting_shows_text: $(hidden_lines 30a2_locked_text_shown) sender=$(label 30a2_locked_text_shown "Marcus")"
# The phone shows no notifications on its lock screen: none are listed, and the eye says so.
adb shell settings put secure lock_screen_show_notifications 0
sleep 4
shot 30a3_locked_none_listed
result "lock_screen_without_notifications_lists_none: $(hidden_lines 30a3_locked_none_listed) now=$(label 30a3_locked_none_listed NOW) sender=$(has 30a3_locked_none_listed "Marcus")"
adb shell settings put secure lock_screen_show_notifications 1
adb shell settings put secure lock_screen_allow_private_notifications 0
sleep 4
# The eye shows the keypad, in Cues; Cancel closes it; a tap on a hidden line shows it as well.
tap_on "Show hidden messages" && sleep 2
shot 30a4_keypad
result "eye_shows_keypad: $(focus) title=$(label 30a4_keypad "Reading PIN") cancel=$(label 30a4_keypad Cancel) delete=$(label 30a4_keypad Delete) digits=$(grep -o 'content-desc="Digit [0-9]"' "$OUT/30a4_keypad.xml" | sort -u | wc -l | tr -d ' ') text=$(has 30a4_keypad "badminton")"
tap_exact "Cancel" && sleep 1
shot 30a5_keypad_cancelled
result "keypad_cancel_closes: title=$(label 30a5_keypad_cancelled "Reading PIN") text=$(has 30a5_keypad_cancelled "badminton")"
tap_on "message hidden" && sleep 2
shot 30a6_keypad_from_line
result "hidden_line_tap_shows_keypad: title=$(label 30a6_keypad_from_line "Reading PIN") text=$(has 30a6_keypad_from_line "badminton")"
# A wrong PIN shows nothing; the right one shows the text and turns the eye on, with the phone
# still locked; a tap on the eye hides it all again.
type_pin 1 1 1 1
shot 30a7_wrong_pin
result "wrong_pin_reveals_nothing: text=$(has 30a7_wrong_pin "badminton") wrong=$(label 30a7_wrong_pin "Wrong PIN") title=$(label 30a7_wrong_pin "Reading PIN") reading=$(logged "keypad: right PIN")"
type_pin 2 5 8 0
shot 30a8_reading_on
result "right_pin_reveals_text: $(focus) $(hidden_lines 30a8_reading_on) sender=$(label 30a8_reading_on "Marcus") title=$(label 30a8_reading_on "Reading PIN") still_locked=$(logged "lockscreen: locked=true follow=true reading=true")"
tap_on "Hide messages" && sleep 2
shot 30a9_reading_off
result "eye_again_hides_text: $(hidden_lines 30a9_reading_off)"
# Reading on again for what follows, which opens a line: after the screen has gone off at the
# unlock prompt and Cues is back, reading must be off.
tap_on "Show hidden messages" && sleep 2
type_pin 2 5 8 0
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
result "reading_off_after_screen_off: $(hidden_lines 30b3_after_unlock_prompt_screen_off)"
# 30b3b. Five wrong PINs in a row: the keypad says to try again later and takes nothing until
# then, not even the right PIN.
tap_on "Show hidden messages" && sleep 2
for try in 1 2 3 4 5; do type_pin 1 1 1 1; done
shot 30b3b_keypad_waits
type_pin 2 5 8 0
shot 30b3c_right_pin_while_waiting
result "wrong_tries_make_keypad_wait: wait=$(has 30b3b_keypad_waits "Try again in") text=$(has 30b3b_keypad_waits "badminton") text_after=$(has 30b3c_right_pin_while_waiting "badminton") eye_on_after=$(has 30b3c_right_pin_while_waiting "Hide messages") wrong_logged=$(logged "keypad: wrong PIN, 5 in a row")"
adb shell locksettings clear --old 1234 >> "$STEPS" 2>&1
wake
# 30b4. With the option switched off Cues shows the text on the locked phone whatever the phone's
# own lock screen hides, as it did before, and there is no eye.
open "nofollowlock,noreadpin" 2
adb shell input keyevent KEYCODE_HOME
adb shell locksettings set-pin 1234 >> "$STEPS" 2>&1
sleep 3
adb shell input keyevent KEYCODE_SLEEP
sleep 12
shot 30b4_locked_option_off
result "lock_option_off_shows_text: $(focus) $(hidden_lines 30b4_locked_option_off)"
# For information: what reading the phone's lock screen settings gave.
result "info_lock_screen_settings_read: $(adb logcat -d -s Cues:I 2>/dev/null | grep -o "lockscreen: .*" | tr -d '\r' | sort | uniq -c | tr -s ' ' | tr '\n' ';')"
adb shell settings put secure lock_screen_allow_private_notifications 1
adb shell locksettings clear --old 1234 >> "$STEPS" 2>&1
wake
open "followlock,noreadpin" 2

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

# Pausing Cues with the Pause button: it closes, stays shut at the next lock, the setup screen
# says until when with a Resume button, and after Resume it opens again at the next lock.
stretch_pause() {
wake
open "buttons=music+timer+pause,longstrips,nobattery,noflat,nopause,digital" 2
adb shell input keyevent KEYCODE_HOME
adb emu sensor set proximity 10 >> "$STEPS" 2>&1
adb emu sensor set acceleration 9.8:0:0 >> "$STEPS" 2>&1
adb shell dumpsys battery set ac 1
adb shell dumpsys battery set status 2
sleep 4
adb shell input keyevent KEYCODE_SLEEP
sleep 10
shot 32_before_pause
tap_on "Pause Cues" && sleep 1
shot 32b_pause_strip
result "pause_button_shows_strip: $(focus) one_hour=$(label 32b_pause_strip "1 h") three_hours=$(label 32b_pause_strip "3 h") tomorrow=$(label 32b_pause_strip "Tomorrow") until_resume=$(label 32b_pause_strip "Until I resume") close=$(label 32b_pause_strip Close) battery=$(has 32b_pause_strip "Battery ")"
tap_exact "1 h" && sleep 3
result "pause_closes_cues: $(focus) logged=$(logged "pause: Paused until")"
adb shell input keyevent KEYCODE_SLEEP
sleep 10
result "pause_stays_shut_on_lock: $(focus) $(adb shell dumpsys power | grep -o 'mWakefulness=[A-Za-z]*' | head -1) reason=$(logged "open: not now, paused until")"
wake
open "digital" 3
shot 32c_setup_paused
result "pause_shown_on_setup: banner=$(on_screen "Paused until") resume=$(on_screen "Resume")"
tap_exact "Resume" && sleep 2
shot 32d_setup_resumed
result "resume_clears_pause: banner=$(on_screen "Paused until")"
adb shell input keyevent KEYCODE_HOME
sleep 1
adb shell input keyevent KEYCODE_SLEEP
sleep 10
result "resume_reopens_on_next_lock: $(focus)"
wake
open "digital" 3
find_scroll_sideways "Review log"
tap_exact "Review log" && front LogActivity 6 && sleep 1
shot 32e_log_after_pause
result "pause_in_the_log: paused=$(has 32e_log_after_pause "Paused until") resumed=$(label 32e_log_after_pause "Resumed") not_opened=$(has 32e_log_after_pause "Did not open: paused until")"
open "defaultbuttons,shortstrips" 2
adb shell input keyevent KEYCODE_HOME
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
SCREENS="02_land_digital 03_land_digital_timer_running 04_land_analog 05_land_analog_timer_running 12_port_digital 13_port_digital_timer_running 14_port_analog_timer_running 15_port_analog"
for f in $SCREENS; do
  for want in "NOW" "MAIL" "UP NEXT"; do
    if [ "$(label "$f" "$want")" -lt 1 ]; then missing="$missing $f:$want"; fi
  done
  if [ "$(has "$f" "Client finance team")" -lt 1 ]; then missing="$missing $f:line"; fi
  if [ "$(has "$f" "Battery [0-9]* percent")" -lt 1 ]; then missing="$missing $f:battery"; fi
  # The day bar over Up next, and the event under way with the time it has left.
  if [ "$(has "$f" "Today's events. Tap to jump to one")" -lt 1 ]; then missing="$missing $f:day_bar"; fi
  if [ "$(has "$f" "min left")" -lt 1 ]; then missing="$missing $f:under_way"; fi
  # The timer block (ring, card and the three lengths) is gone from every screen.
  old=$(( old + $(hasx "$f" "Pomodoro timer") + $(hasx "$f" "Short break") ))
  # The old cards with their heading and the charging text line are gone.
  old=$(( old + $(has "$f" "NEEDS ATTENTION") + $(has "$f" "Fully charged") + $(has "$f" "Charging [0-9]") + $(has "$f" "On battery [0-9]") ))
done
if [ -z "$missing" ]; then result "screens_rendered: ok"; else result "screens_rendered: missing$missing"; fi
result "old_cards_and_charging_text_gone: $old"
# Where things are: NOW above MAIL above UP NEXT, all on the lists side; the button row centred
# under the clock; the clock as wide as its side; the dial large when it is the only clock.
# The padlock is the last circle of the button row, as large as the others.
result "padlock_in_button_row_sideways: $(python3 .github/scripts/ui.py padlock 02_land_digital)"
result "padlock_in_button_row_upright: $(python3 .github/scripts/ui.py padlock 12_port_digital)"
result "layout_sideways: $(python3 .github/scripts/ui.py layout 02_land_digital)"
result "layout_upright: $(python3 .github/scripts/ui.py layout 12_port_digital)"
result "layout_sideways_dial: $(python3 .github/scripts/ui.py layout 04_land_analog)"
result "layout_upright_dial: $(python3 .github/scripts/ui.py layout 15_port_analog)"
# The button row and Up next sit at the same place whatever the clock style, and whether the
# timer runs: how far they are from where the digital clock without a timer has them.
moved() {
  local a b k out=""
  a=$(python3 .github/scripts/ui.py layout "$1")
  for f in "${@:2}"; do
    b=$(python3 .github/scripts/ui.py layout "$f")
    for k in row_top next_top bar_top events_top; do out="$out $(apart "$(num "$a" $k)" "$(num "$b" $k)")"; done
  done
  echo "$out" | tr ' ' '\n' | sort -n | tail -1
}
result "fixed_positions_sideways: most_moved=$(moved 02_land_digital 03_land_digital_timer_running 04_land_analog 05_land_analog_timer_running) row_top=$(num "$(python3 .github/scripts/ui.py layout 02_land_digital)" row_top)"
result "fixed_positions_upright: most_moved=$(moved 12_port_digital 13_port_digital_timer_running 14_port_analog_timer_running 15_port_analog) row_top=$(num "$(python3 .github/scripts/ui.py layout 12_port_digital)" row_top)"
# Upright the screen starts close under the camera (128 px in the emulator), and the digital clock
# sits at the top of its block.
top_gap() {
  local l; l=$(python3 .github/scripts/ui.py layout "$1")
  echo "gap_dp=$(( ($(num "$l" panel_top) - 128) * 160 / $(adb shell wm density | grep -o "[0-9]*" | tail -1) )) date_below_block=$(( $(num "$l" date_top) - $(num "$l" block_top) ))"
}
result "top_gap_upright: $(top_gap 12_port_digital)"
result "top_gap_upright_dial: $(top_gap 15_port_analog | cut -d' ' -f1)"
# Upright the lists end clear of where the phone's own buttons sit, and at least 24dp above the edge.
bottom_gap() {
  local box; box=$(python3 .github/scripts/ui.py idbox "$1" content)
  echo "gap=$(( $(echo "$box" | cut -d' ' -f4) - $(num "$(sections "$1")" lists_bottom) )) nav=${nav_px:--1} density=$(adb shell wm density | grep -o "[0-9]*" | tail -1)"
}
result "bottom_gap_upright: $(bottom_gap 12_port_digital)"
# The event under way comes first in Up next, in bold with the time it has left and no time of its own.
under_way() { echo "left=$(has "$1" "min left") under_way_top=$(python3 .github/scripts/ui.py box "$1" "Budget review with finance" | cut -d' ' -f2) coming_top=$(python3 .github/scripts/ui.py box "$1" "Dinner with family" | cut -d' ' -f2)"; }
result "event_under_way_first_sideways: $(under_way 02_land_digital)"
result "event_under_way_first_upright: $(under_way 12_port_digital)"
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

# Which part runs which stretches. The parts are cut to take about as long as one another (8 to 9
# minutes of steps each); the number of parts is also PARTS in merge-parts.py.
part_all() {
  stretch_setup
  stretch_buttons
  stretch_screens
  stretch_lists_sideways
  stretch_lists_upright
  stretch_choosers
  stretch_pomodoro
  stretch_charger
  stretch_battery_flat
  stretch_pin_call
  stretch_pause
  stretch_live
  checks_screens
}

# Part 1: the sample screens sideways and upright, lines, the button row and its strips, and the
# lists sideways.
part_1() {
  # Starts from: notification access given, the sample notifications posted, and the options
  # as the setup stretch leaves them.
  give_access
  post_samples
  open "digital,nocity,autoapps,focus25" 3
  stretch_buttons
  stretch_screens
  stretch_lists_sideways
  checks_screens
}

# Part 2: setup, real notifications, the choosers and the pomodoro.
part_2() {
  # The setup stretch gives notification access and posts the sample notifications itself.
  # After it, the options the choosers expect: three default buttons, message text on,
  # nothing ticked or seen, the timer at rest.
  stretch_setup
  open "digital,nocity,previews,defaultbuttons,autoapps,noseen,focus25,shortstrips" 3
  stretch_choosers
  stretch_calendar
  stretch_pomodoro
}

# What the stretches that open Cues by themselves start from, as the setup, the choosers and the
# pomodoro leave things: the shell as a ticked app, message text on, the default buttons, opening
# without a charger and lying flat both off, the timer at rest, an empty log; Cues closed, the home screen showing. (Notification access and the sample
# notifications less the parcel one, which the choosers swipe away, come before it.)
start_closed() {
  open "digital,nocity,previews,defaultbuttons,shellapps,noseen,nobattery,noflat,focus25,shortstrips,followlock,clearlog" 3
  adb shell input keyevent KEYCODE_HOME
  sleep 1
}

# Part 3: opening and closing by itself, Pause, and what is red (the live line and its chooser).
part_3() {
  give_access
  post_samples without_parcel
  start_closed
  stretch_charger
  stretch_battery_flat
  # Pause reads the log: it starts from an empty one, with no app ticked.
  open "autoapps,clearlog" 2
  stretch_pause
  stretch_live
}

# Part 4: the lists upright, then the locked phone, the reading PIN and the call.
part_4() {
  give_access
  post_samples without_parcel
  open "digital,nocity,autoapps,focus25" 3
  stretch_lists_upright
  start_closed
  # Off the charger, so that the PIN stretch plugs it in afresh, as after the stretch without one.
  adb shell dumpsys battery unplug
  sleep 2
  stretch_pin_call
}

if ! declare -F "part_$PART" > /dev/null; then
  echo "PART must be a part's number or all, not '$PART'" | tee -a "$STEPS"
  exit 2
fi
prepare
"part_$PART"
checks_log
gzip -9 "$LOGCAT"
# Not a result: the sign that this part ran to its end (see merge-parts.py).
if [ "$PART" != all ]; then echo "part $PART complete" | tee -a "$RESULTS"; fi
if [ "$PART" = all ]; then python3 .github/scripts/check-results.py "$RESULTS" | tee "$OUT/verdict.txt"; fi
log "done"
exit 0
