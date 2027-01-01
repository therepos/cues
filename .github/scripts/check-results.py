#!/usr/bin/env python3
"""Checks the emulator walkthrough results. Exits 1 if any behaviour is wrong.

Each line of out/emulator/results.txt is "name: detail". A check passes when the
detail does (or does not) show the charging screen as the top activity.

  check-results.py results.txt                              every check is required: PASS or FAIL
  check-results.py results.txt --parts 1,4                  a run of only these parts: PARTIAL or FAIL
  check-results.py results.txt [--parts 1,4] --unfinished 4 these parts did not run to their end: FAIL

In a run of only some parts the checks of the other parts have no result line and are left
out; every line that is there is judged as usual. Such a run never reads PASS, so it can never
be taken for the two full walkthroughs a release needs. merge-parts.py gives the options.
"""
import re
import sys

OPEN = [
    "auto_open_landscape",
    "reopen_after_settings_change",
    "reopen_second_time",
    "reopen_after_locking_on_preview",
    "reopen_after_unlock",
    "charger_opens_when_uncovered",
    "auto_open_upright",
    "battery_open_when_still",
    "flat_open_on_charger",
    "flat_battery_open_when_still",
    "opens_with_screen_lock_pin",
    "battery_turn_keeps_open",
    "lock_option_off_shows_text",
    "reopen_after_unlock_prompt_screen_off",
    # Still on the charging screen after using what is on it.
    "line_opens_in_place",
    "music_strip_stays_while_used",
    "buttons_keep_cues_open",
    "locked_tap_does_nothing",
]
SHUT = [
    "after_home_screen_closed",
    "stays_off_after_power_button",
    "stays_off_after_charger_drop_out",
    "charger_stays_shut_when_covered",
    "auto_close_on_unplug",
    "auto_close_when_flat",
    "battery_close_when_picked_up",
    "battery_stays_shut_below_20",
    "battery_option_off_stays_shut",
    "flat_battery_needs_flat_option",
]


def main():
    args = sys.argv[1:]
    options = {}
    for flag in ("--parts", "--unfinished"):
        if flag in args:
            at = args.index(flag)
            if at + 1 >= len(args):
                print(f"FAIL {flag} needs a list of parts")
                return 1
            options[flag] = [p for p in args[at + 1].split(",") if p]
            del args[at:at + 2]
    partial = options.get("--parts")
    unfinished = options.get("--unfinished", [])
    path = args[0] if args else "out/emulator/results.txt"
    try:
        lines = open(path).read().splitlines()
    except OSError:
        print("FAIL no results file")
        return 1
    results = {}
    failures = []
    checked = []
    twice = set()
    for line in lines:
        name, _, detail = line.partition(":")
        if name.strip() in results:
            twice.add(name.strip())
        results[name.strip()] = detail.strip()

    def nums(detail):
        """The "key=123" pairs of a result line, as a dict of numbers."""
        return {k: int(v) for k, v in re.findall(r"(\w+)=(\d+)(?!\S)", detail)}

    def want(**expected):
        """A check that the named numbers are exactly these."""
        return lambda d: all(nums(d).get(k) == v for k, v in expected.items())

    def check(name, ok, why):
        if name not in results and partial:
            # A run of only some parts: this check belongs to a part that was not asked for.
            return
        checked.append(name)
        if name not in results:
            failures.append(f"{name}: missing")
        elif not ok(results[name]):
            failures.append(f"{name}: {why} (got: {results[name] or 'nothing'})")

    for name in OPEN:
        check(name, lambda d: "StandbyActivity" in d, "the charging screen should be showing")
    for name in SHUT:
        check(name, lambda d: "StandbyActivity" not in d, "the charging screen should not be showing")
    check("swipe_clear", lambda d: (m := re.search(r"before=(\d+) after=(\d+)", d)) is not None
          and int(m.group(2)) == int(m.group(1)) - 1, "one notification should have been cleared")
    check("pomodoro_background_notification", lambda d: (m := re.search(r"=(\d+)$", d)) is not None
          and int(m.group(1)) >= 1, "a time-up notification should have been posted")
    check("notice_shown", lambda d: d == "yes",
          "the notification notice should appear before the Android setting")
    check("notice_decline_stays_in_app", lambda d: "MainActivity" in d,
          "declining the notice should stay on the setup screen")
    check("notice_agree_opens_setting", lambda d: "com.android.settings" in d,
          "agreeing to the notice should open the notification access setting")
    check("battery_button_opens_settings", lambda d: "com.android.settings" in d,
          "the battery step should open Cues's page in the phone's settings")
    check("alarm_button_opens_settings", lambda d: "com.android.settings" in d,
          "the timer step should open the alarms and reminders setting")
    check("privacy_link_present", lambda d: d == "yes", "the privacy policy button should be on the setup screen")
    def clear_of_cutout(d):
        if d.startswith("skipped"):
            return True
        m = re.search(r"cutout=(\d+) sideways_left=(\d+) upright_top=(\d+)", d)
        return m is not None and int(m.group(2)) >= int(m.group(1)) and int(m.group(3)) >= int(m.group(1))

    check("cutout_kept_clear", clear_of_cutout, "nothing should be drawn under the camera cut-out")
    check("opened_while_screen_switching_off", lambda d: d == "0",
          "the screen should wait for the phone to finish switching off before it opens")
    check("unlock_prompt_not_power_button", lambda d: (m := re.fullmatch(r"asked=(\d+) power_button=(\d+)", d))
          is not None and int(m.group(1)) >= 1 and int(m.group(2)) == 0,
          "the screen going off at the unlock prompt should not count as the power button")
    check("app_not_responding", lambda d: d == "0", "Cues should never stop responding")
    check("fatal_exceptions_in_log", lambda d: d == "0", "there should be no crashes")
    check("screens_rendered", lambda d: d == "ok",
          "every screen should show NOW, MAIL, UP NEXT, a line and the battery circle")
    check("old_cards_and_charging_text_gone", lambda d: d == "0",
          "the NEEDS ATTENTION cards and the charging text line should be gone")

    # Lines: a tap opens one up in place, one at a time; a second tap closes it; a swipe clears it.
    check("line_opens_in_place", want(open_app=1, whole_text=1),
          "a tapped line should open up with the whole message and an Open app button")
    check("one_line_open_at_a_time", want(open_app=1, first_still_open=0),
          "opening another line should close the first")
    check("line_closes_on_second_tap", want(open_app=0), "a second tap should close the line")
    check("locked_tap_does_nothing", want(open_app=0), "with touches locked a tap should not open a line")
    check("swipe_clears_sample_line", want(jia_hui=0, marcus=1),
          "a swipe should clear that line and leave the others")
    check("no_message_text_tap_opens_app", lambda d: want(text_shown=0)(d) and "MainActivity" in d,
          "with message text off a tap should go to the app and show no text")

    # The button row and its strips.
    check("default_buttons", want(battery=1, music=1, sound=1, timer=1, dnd=0, padlock=1, eye=0),
          "the battery circle, Music, Sound mode, Timer and the padlock should be under the clock")

    def padlock_in_row(d, circles=5):
        n = nums(d)
        return (want(inside=1, last=1, sizes=1)(d) and n.get("circles", 0) == circles
                and n.get("lock_width", 0) == n.get("battery_width", -1) > 0
                and n.get("lock_height", 0) == n.get("battery_height", -1) > 0)

    for name in ("padlock_in_button_row_sideways", "padlock_in_button_row_upright"):
        check(name, padlock_in_row,
              "the padlock should be the last of five circles in the button row, the same size as the others")
    check("padlock_locks_upright", lambda d: want(locked=1, open_app=0, still_locked=1, unlocked=1)(d)
          and d.endswith("hint=Hold the padlock to unlock"),
          "the padlock in the row should lock touches, say how to unlock on a tap, and unlock when held")
    check("music_hold_shows_strip", want(previous=1, play=1, next=1, quieter=1, louder=1, close=1, battery=0),
          "holding Music should turn the button row into the music strip")
    check("music_strip_stays_while_used", want(louder=1), "the music strip should stay open while it is used")
    check("music_strip_close_restores_row", want(louder=0, battery=1), "Close should bring the button row back")
    check("music_strip_closes_on_tap_elsewhere", want(louder=0, battery=1),
          "a tap elsewhere should bring the button row back")
    check("music_strip_times_out", want(louder=0, battery=1),
          "a strip left alone should go back to the button row")
    def steps(d, *names):
        """The states a button went through, in order, each followed by what the phone reported."""
        states = [part.split(" [")[0].strip() for part in d.split(" hint=")[0].split(" -> ")]
        return states == list(names) and d.endswith("hint=no")

    check("sound_mode_steps", lambda d: steps(d, "Sound mode: sound", "Sound mode: vibrate", "Sound mode: mute",
                                              "Sound mode: sound"),
          "each tap on Sound mode should step on: sound, vibrate, mute, sound")
    check("do_not_disturb_toggles", lambda d: steps(d, "Do not disturb, off", "Do not disturb, on",
                                                    "Do not disturb, off")
          and re.search(r"on \[zen=[1-9]", d) is not None,
          "a tap should switch do not disturb on, on the phone itself, and the next one off")
    check("sound_mode_hints", lambda d: d == "Vibrate / Mute / Sound",
          "each tap on Sound mode should name the new state in a hint")
    check("do_not_disturb_hints", lambda d: d == "Do not disturb on / Do not disturb off",
          "each tap on Do not disturb should name the new state in a hint")
    check("buttons_not_refused", want(refused=0),
          "the emulator lets Sound mode and Do not disturb switch: nothing should be logged as refused")
    check("torch_toggles", lambda d: steps(d, "Torch, off", "Torch, on", "Torch, off"),
          "a tap should switch the torch on and the next one off")
    def chain(d, *starts):
        """The states a button went through, each beginning with the given words."""
        states = [part.strip() for part in d.split(" -> ")]
        return len(states) == len(starts) and all(s.startswith(w) for s, w in zip(states, starts))

    # The timer lives in its button; there is no timer block.
    check("timer_button_steps", lambda d: chain(d, "Timer, not running", "Timer, work, 25 minutes left",
                                                "Timer, paused, work, 25 minutes left", "Timer, work, 25 minutes left"),
          "a tap on the Timer button should start the session, the next pause it and the next resume it")
    check("timer_block_gone", lambda d: want(old_timer=0, pills=0)(d) and "StandbyActivity" in d,
          "the timer block and its three lengths should be gone from the charging screen")
    check("timer_hold_shows_strip", want(time=1, round=1, skip=1, reset=1, close=1, battery=0),
          "holding the Timer button should turn the row into a strip with the time left, the round, Skip and Reset")
    check("timer_skip_goes_to_the_break", want(time=1, round=1),
          "Skip should go on to the break, with its time in the strip")
    check("timer_button_shows_the_break", lambda d: d.startswith("Timer, break, 5 minutes left"),
          "on a break the button should say so, with the minutes left")
    check("timer_reset_returns_to_idle", lambda d: d.startswith("Timer, not running")
          and want(battery=1, strip_shown=1)(d),
          "Reset should stop the session and put the button back as it was")
    check("timer_stage_ends", lambda d: chain(d, "Timer, work, 1 minute left", "Timer, break, 5 minutes left"),
          "when the work time is up the button should go on to the break")

    # Pause: Cues closes and stays shut until the chosen time or Resume.
    check("pause_button_shows_strip", lambda d: want(one_hour=1, three_hours=1, tomorrow=1, until_resume=1, close=1,
                                                      battery=0)(d) and "StandbyActivity" in d,
          "the Pause button should turn the row into a strip with the four choices")
    check("pause_closes_cues", lambda d: "StandbyActivity" not in d and nums(d).get("logged", 0) >= 1,
          "choosing how long to pause should close the charging screen")
    check("pause_stays_shut_on_lock", lambda d: "StandbyActivity" not in d and nums(d).get("reason", 0) >= 1,
          "while paused the charging screen should stay shut at a lock, and say why in the phone's log")
    check("pause_shown_on_setup", lambda d: d == "banner=yes resume=yes",
          "while paused the setup screen should say until when, with a Resume button")
    check("resume_clears_pause", lambda d: d == "banner=no", "Resume should end the pause")
    check("resume_reopens_on_next_lock", lambda d: "StandbyActivity" in d,
          "after Resume the charging screen should open again at the next lock")
    check("pause_in_the_log", lambda d: want(resumed=1)(d) and nums(d).get("paused", 0) >= 1
          and nums(d).get("not_opened", 0) >= 1,
          "the log should say Paused until, that it did not open while paused, and Resumed")

    # Options: the buttons chooser, the apps chooser and the reason it last stayed shut.
    check("buttons_fourth_is_refused", lambda d: "music=true" in d and "torch=false" in d,
          "a fourth button should be refused")
    check("buttons_swap_one", lambda d: "timer=false" in d and "torch=true" in d and "dnd_offered=yes" in d
          and "pause_offered=yes" in d,
          "after unticking one button another can be ticked, and Do not disturb and Pause are offered")

    check("buttons_summary", lambda d: d == "Music, Sound mode, Torch",
          "the options screen should name the chosen buttons")
    check("apps_covered_app_ticked", lambda d: d == "shell=true",
          "an app covered automatically should be listed ticked")
    check("apps_summary_after_untick", lambda d: d.endswith("1 removed"),
          "the options screen should say that one app was removed")
    check("apps_untick_greys_its_lines",
          lambda d: want(now=1, other_apps_row=0)(d) and nums(d).get("marcus", 0) >= 1
          and nums(d).get("count_before", 0) >= 1
          and "count_after=none" in d and "line_in=now" in d,
          "an unticked app's lines should stay listed under NOW but no longer be counted beside the heading")
    # The log, on a screen of its own behind "Review log".
    check("review_log_button", lambda d: d == "present=yes old_line=no",
          "the setup screen should have a Review log button in place of the Last time it did not open line")
    check("review_log_opens_log_screen", lambda d: "LogActivity" in d and want(title=1, newest_first=1, copy=1)(d),
          "Review log should open the log screen, with its title, its sub-line and a Copy button")
    check("log_screen_shows_why", lambda d: "LogActivity" in d and want(today=1, not_opened=1, closed_by_you=0)(d)
          and nums(d).get("closed", 0) >= 1 and nums(d).get("opened", 0) >= 1,
          "the log should say it opened, was switched off with the power button, and then did not open")
    check("log_newest_first", want(in_order=1), "the log should list the newest entry first")
    check("log_copy_says_copied", lambda d: d == "yes", "Copy should say Copied")
    check("lock_screen_option", lambda d: d == "present=yes on=true note=yes",
          "the option that follows the phone's lock screen setting should be on the setup screen, switched on")
    check("reading_pin_option", lambda d: d.startswith("before=Not set dialog=yes mismatch_keeps_dialog=yes after=Set ")
          and d.endswith("removed=Not set") and want(change_offered=1)(d),
          "the options should let a reading PIN be set (typed twice), say Set, and let it be removed")

    # A turn on the stand, off the charger, is not a pick-up; being carried is.
    check("battery_turn_keeps_open", lambda d: want(picked_up=0)(d) and nums(d).get("turned", 0) >= 1,
          "turning the phone from sideways to upright off the charger should not count as picked up")
    check("battery_close_when_picked_up", lambda d: nums(d).get("picked_up", 0) >= 1,
          "carrying the phone off should close the screen as picked up")

    # A music player's notification is not listed.
    check("media_player_left_out", lambda d: want(listed=0, title_listed=0)(d) and nums(d).get("on_phone", 0) >= 1
          and nums(d).get("others", 0) >= 1,
          "a music player's notification should be left out of the lists, the others kept")

    # On a locked phone Cues shows what the phone's own lock screen would, until the reading PIN.
    def at_least(d, **least):
        return all(nums(d).get(k, 0) >= v for k, v in least.items())

    check("lock_option_off_shows_text", want(text=1, hidden=0, eye=0),
          "with the option off a locked phone should show message text whatever the phone's setting")
    check("lock_screen_hides_text", lambda d: want(text=0, sender=0, now=1, eye=1, unlock_words=0)(d)
          and at_least(d, hidden=1, dots=1, app_name=1),
          "with content hidden on the lock screen a line should show the app's name and dots, and the eye")
    check("eye_in_button_row", lambda d: padlock_in_row(d, 6) and want(eye_before_padlock=1)(d),
          "the eye should be in the button row just before the padlock, the same size as the others")
    check("no_reading_pin_shows_hint", lambda d: want(keypad=0, text=0)(d)
          and d.endswith("hint=Set a reading PIN in the Cues options"),
          "with no reading PIN set a tap on the eye should only say to set one")
    check("lock_screen_setting_shows_text", lambda d: want(hidden=0, text=1, eye=0)(d) and at_least(d, sender=1),
          "with content shown on the lock screen the lines should show sender and text, and no eye")
    check("lock_screen_without_notifications_lists_none", want(now=0, text=0, sender=0, hidden=0, eye=1),
          "with notifications off on the lock screen none should be listed on a locked phone, and the eye shows")
    check("eye_shows_keypad", lambda d: want(title=1, cancel=1, delete=1, digits=10, text=0)(d)
          and "StandbyActivity" in d,
          "a tap on the eye should show the keypad for the reading PIN, in Cues")
    check("hidden_line_tap_shows_keypad", want(title=1, text=0),
          "a tap on a hidden line should show the keypad too")
    check("keypad_cancel_closes", want(title=0, text=0), "Cancel should close the keypad and show nothing")
    check("wrong_pin_reveals_nothing", lambda d: want(text=0, wrong=1, title=1, reading=0)(d),
          "a wrong reading PIN should say Wrong PIN and show nothing")
    check("right_pin_reveals_text", lambda d: want(text=1, title=0, hidden=0, eye_on=1)(d)
          and at_least(d, sender=1, still_locked=1) and "StandbyActivity" in d,
          "the right reading PIN should show the text and turn the eye on, with the phone still locked")
    check("eye_again_hides_text", lambda d: want(text=0, eye=1, eye_on=0)(d) and at_least(d, hidden=1),
          "a tap on the amber eye should hide the text again")
    check("reading_off_after_screen_off", lambda d: want(text=0, eye=1, eye_on=0)(d) and at_least(d, hidden=1),
          "after the screen went off and Cues came back, reading should be off again")
    check("wrong_tries_make_keypad_wait", lambda d: want(wait=1, text=0, text_after=0, eye_on_after=0)(d)
          and at_least(d, wrong_logged=1),
          "after five wrong reading PINs the keypad should make you wait and take no PIN until then")
    check("keypad_upright", lambda d: want(title=1, cancel=1, delete=1, digits=10, overlap=0)(d),
          "upright the keypad should show every key and cover nothing of the lists")
    check("rotate_button_place", lambda d: d.count("[upright=0 corner=1 in_row=0]") == 1
          and d.count("[upright=1 corner=0 in_row=1]") == 1,
          "the rotate button should be in the corner sideways and in the button row upright")

    def bottom_clear(d):
        n = nums(d)
        if not all(k in n for k in ("gap", "nav", "density")):
            return False
        least = max(n["nav"], 24 * n["density"] // 160)
        # The shift against burn-in can push the content up to 3dp past the bottom of the screen,
        # where the dump cuts it off: the gap then reads that much smaller.
        return least - 3 * n["density"] // 160 - 3 <= n["gap"] <= least + 3

    check("bottom_gap_upright", bottom_clear,
          "upright the lists should end clear of the phone's own buttons, at least 24dp above the edge")
    check("more_clear_of_rotate_button", lambda d: "overlap=1" not in d
          and d.count("overlap=0") >= 2,
          "the N more beside the top heading should stay out of the rotate button")

    # Where things are on the screen, in pixels. The layout shifts by a few pixels against
    # burn-in, the same for everything on it, so only differences are compared.
    # TOL is the 3 dp the layout may shift by, on the emulated phone.
    TOL = 8

    def clock_side(d, sideways):
        """Top to bottom on the clock side: the clock block, the button row centred, then Up next
        with its day bar and its events; NOW above MAIL on the lists side."""
        n = nums(d)
        keys = ("now_top", "mail_top", "next_top", "next_left", "lists_left", "panel_left", "panel_right",
                "panel_top", "panel_bottom", "panel_centre", "row_centre", "row_top", "row_bottom", "bar_top",
                "bar_width", "events_top", "events_height", "block_height", "panel_width")
        if any(k not in n for k in keys):
            return False
        lists = n["now_top"] < n["mail_top"] and (
            n["lists_left"] > n["panel_right"] if sideways else n["now_top"] >= n["panel_bottom"])
        row = abs(n["row_centre"] - n["panel_centre"]) <= 12 and n["row_top"] >= n["panel_top"] + n["block_height"] - TOL
        up_next = (n["panel_left"] <= n["next_left"] < n["panel_right"]
                   and n["row_bottom"] <= n["next_top"] < n["bar_top"] < n["events_top"]
                   and n["events_top"] + n["events_height"] <= n["panel_bottom"] + TOL
                   and n["bar_width"] >= 0.9 * n["panel_width"] and n["events_height"] > 0)
        return lists and row and up_next

    def clock_centred(d):
        n = nums(d)
        return ("clock_centre" in n and abs(n["clock_centre"] - n["panel_centre"]) <= 12
                and 0.5 * n["panel_width"] <= n["clock_width"] <= n["panel_width"])

    def dial_fills(d):
        n = nums(d)
        return n.get("dial_size", 0) >= 0.75 * n.get("block_height", 10 ** 6)

    for name, sideways in (("layout_sideways", True), ("layout_upright", False)):
        check(name, lambda d, s=sideways: clock_side(d, s) and clock_centred(d),
              "the clock, the button row and Up next with its day bar should sit under one another on the clock "
              "side, the digital clock centred, with NOW above MAIL on the lists side")
    for name, sideways in (("layout_sideways_dial", True), ("layout_upright_dial", False)):
        check(name, lambda d, s=sideways: clock_side(d, s) and dial_fills(d),
              "with the dial the button row and Up next should sit under it, the dial filling its block")
    # Twice the tolerance: either screen may have shifted, in opposite directions.
    for name in ("fixed_positions_sideways", "fixed_positions_upright"):
        check(name, lambda d: 0 <= nums(d).get("most_moved", 999) <= 2 * TOL and nums(d).get("row_top", 0) > 0,
              "the button row and Up next should sit at the same place in every clock style, timer running or not")
    check("top_gap_upright", lambda d: 0 <= nums(d).get("gap_dp", 999) <= 16
          and 0 <= nums(d).get("date_below_block", 999) <= 4,
          "upright the screen should start just under the camera, the date at the top of the clock block")
    check("top_gap_upright_dial", lambda d: 0 <= nums(d).get("gap_dp", 999) <= 16,
          "upright the dial screen should start just under the camera")
    check("hidden_calendar_left_out", lambda d: nums(d).get("shown", 0) >= 1 and nums(d).get("hidden", 1) == 0
          and nums(d).get("calendars", 0) == 2,
          "Up next should list the event of a calendar set to show and leave out the one switched off")
    for name in ("event_under_way_first_sideways", "event_under_way_first_upright"):
        check(name, lambda d: nums(d).get("left", 0) >= 1
              and 0 < nums(d).get("under_way_top", 0) < nums(d).get("coming_top", 0),
              "the event under way should come first in Up next, with the time it has left")

    # The lists side: NOW and MAIL fill it from top to bottom, each scrolling inside itself.
    def fits(d, sideways):
        """Both headings once, NOW above MAIL, a whole row under each; the lists start level with the
        clock side and, where rows are out of sight, end at the very bottom with no room unused."""
        n = nums(d)
        keys = ("now_top", "mail_top", "now_rows", "mail_rows", "next_rows", "row", "mail_bottom", "lists_bottom",
                "lists_top", "panel_top", "unused")
        if any(k not in n for k in keys) or not want(now=1, mail=1, next=1)(d) or n["row"] <= 0:
            return False
        whole = all(n[k] >= n["row"] - TOL for k in ("now_rows", "mail_rows", "next_rows"))
        wanting = n.get("now_more", 0) > 0 or n.get("mail_more", 0) > 0
        filled = not wanting or (n["unused"] <= TOL and abs(n["lists_bottom"] - n["mail_bottom"]) <= TOL)
        level = not sideways or (abs(n["lists_top"] - n["panel_top"]) <= TOL
                                 and abs(n.get("side_bottom", -99) - n["mail_bottom"]) <= 2 * TOL)
        return n["now_top"] < n["mail_top"] and whole and filled and level and n["mail_bottom"] <= n["lists_bottom"]

    def one_row(n, key):
        return abs(n.get(key, -100) - n.get("row", 0)) <= TOL

    def rows(n, key, least):
        return n.get("row", 0) > 0 and n.get(key, 0) >= least * n["row"] - TOL

    check("lists_fill_sideways", lambda d: fits(d, True),
          "sideways NOW and MAIL should fill the lists side, level with the top and the bottom of the clock side")
    check("lists_fill_upright", lambda d: fits(d, False),
          "upright NOW and MAIL should fill the room under the clock side down to the bottom")
    check("lists_fill_upright_dial", lambda d: fits(d, False) and want(open_app=0)(d)
          and abs(nums(d).get("now_rows", 0) - nums(d).get("now_rows_digital", -999)) <= TOL,
          "with the dial and the timer running the lists should have the same room as with the digital clock")
    check("more_reaches_the_edge", lambda d: all(k in nums(d) for k in ("now_right", "mail_right", "lists_right",
                                                                         "next_right", "panel_right"))
          and nums(d)["now_right"] == nums(d)["mail_right"] == nums(d)["lists_right"]
          and nums(d)["next_right"] == nums(d)["panel_right"],
          "every N more should reach the right edge of its side")
    check("more_in_headings", lambda d: all(nums(d).get(k, 0) >= 1 for k in ("now_more", "mail_more", "next_more"))
          and want(more_rows=3, other_apps_row=0, show_less=0)(d),
          "each heading should say how many more there are, with no separate rows for more")
    check("section_scrolls_inside", lambda d: want(later_line_before=0, later_line_after=1, first_line_after=0,
                                                   mail_line=1)(d)
          and 0 <= nums(d).get("mail_moved", 99) <= TOL,
          "a drag inside NOW should scroll NOW alone and leave MAIL where it is")
    check("up_next_scrolls", want(later_event_before=0, later_event_after=1, first_event_after=0, mail_line=1),
          "a drag inside UP NEXT should bring a later event into sight and leave the lists alone")
    check("up_next_all_day_last", want(timed_first=1, all_day_at_rest=0, all_day_at_end=1, all_day_last=1,
                                       under_way_at_end=0),
          "Up next should list the event under way and the coming ones first, and today's all-day event last")
    check("bar_touch_area", lambda d: nums(d).get("density", 0) > 0
          and nums(d).get("height", 0) >= 32 * nums(d)["density"] / 160 - 2
          and 0 <= nums(d).get("next_top", -1) < nums(d).get("bar_top", -1) < nums(d).get("events_top", -1),
          "the day bar should take touches in an area at least 32dp high, between the heading and the events")
    check("bar_tap_now_goes_to_current", want(found_line=1, under_way_before=0, top=1, taps=1, row=0),
          "a tap on the line for now on the day bar should bring the event under way to the top of Up next")
    check("bar_tap_jumps_to_event", lambda d: (want(later_marks=0)(d) and "skipped" in d)
          or (nums(d).get("later_marks", 0) >= 1 and nums(d).get("row", 0) >= 1
              and want(hidden_before=0, top=1, taps=1)(d)),
          "a tap on a later event's mark on the day bar should bring that event to the top of Up next")
    check("bar_tap_locked_does_nothing", want(locked=1, taps=0, same_rows=1, unlocked=1, taps_after=1, top_after=1),
          "with touches locked a tap on the day bar should do nothing, and work again after the unlock")
    check("live_line_shows", lambda d: want(lines=1, first=1, name_ok=1, word_ok=1, clock_ok=1, described=1,
                                            now_count=2)(d) and nums(d).get("red", 0) >= 50,
          "the sample live line should be the first row of NOW, with its name, Live, a running time and a red "
          "dot, and should not be counted in the badge")
    check("live_line_clock_runs", lambda d: nums(d).get("after", 0) > nums(d).get("before", 0) >= 200,
          "the time on the live line should run on")
    check("live_line_takes_no_touches", lambda d: "StandbyActivity" in d
          and want(line=1, open_app=0, jia_hui=1)(d),
          "a tap or a swipe on the live line should change nothing")
    check("live_line_absent_when_nothing_is_live", lambda d: want(line=0, word=0)(d)
          and nums(d).get("now_count", -1) == nums(d).get("now_count_with_line", -2),
          "without something in progress there should be no live line, and the badge should count the same")
    check("live_line_upright", lambda d: want(lines=1, first=1)(d) and nums(d).get("red", 0) >= 50
          and nums(d).get("bar_red", 0) >= 20,
          "upright the live line should be the first row of NOW, and the line on the day bar red")
    check("event_under_way_red", lambda d: want(under_way=1, next_event_red=0)(d) and nums(d).get("red", 0) >= 5,
          "the event under way should have a red icon in Up next, and the next event none")
    check("tracker_red_with_event", lambda d: "line=red" in d and nums(d).get("red", 0) >= 20,
          "the line on the day bar should be red while an event is under way")
    check("tracker_white_without_event", lambda d: "line=white" in d
          and want(red=0, under_way=0, first_event_red=0)(d),
          "with no event under way the line on the day bar should be white and nothing in Up next red")
    check("live_chooser", lambda d: "summary_before=Off " in d and d.rstrip().endswith("summary_after=Voice_Memo")
          and want(intro=1, show_as=1, filled=1, typed=1, listed=1)(d),
          "the live line chooser should ask what to show a ticked app as, and keep the name typed")
    check("live_chooser_untick", lambda d: want(dialog=0, listed=1, renamed=0)(d) and d.rstrip().endswith("summary=Off"),
          "unticking an app in the live line chooser should take it out again")
    check("vertical_drag_does_not_clear", want(jia_hui=1, marcus=1, open_app=0, now_count=5),
          "dragging a section up and down should neither clear nor open a line")
    check("vertical_drag_on_line_does_nothing", want(marcus=1, open_app=0, now_count=2),
          "a drag down a line should neither clear nor open it")
    check("other_apps_inside_sections", lambda d: want(now_count=2, mail_count=3, other_apps_row=0)(d)
          and nums(d).get("now_listed", 0) >= 3 and "line_in=now" in d,
          "lines from other apps should be listed under NOW, and the numbers count only what needs attention")
    check("opened_line_squeezes_other_sideways",
          lambda d: want(open_app=1, mail=1, next=1)(d) and one_row(nums(d), "mail_rows")
          and rows(nums(d), "now_rows", 3)
          and nums(d).get("mail_bottom", 10 ** 6) <= nums(d).get("lists_bottom", 0),
          "sideways the section with the opened line should take the room, the other keeping one row")
    check("closing_line_restores_sections", lambda d: want(open_app=0)(d) and rows(nums(d), "mail_rows", 2),
          "closing the line should give MAIL its rows back")
    check("opened_line_upright_keeps_rows", lambda d: want(open_app=1)(d) and rows(nums(d), "mail_rows", 2)
          and rows(nums(d), "next_rows", 2) and rows(nums(d), "now_rows", 3) and nums(d).get("now_listed", 0) >= 2,
          "upright an opened line should leave MAIL more than one row, Up next as it was, and NOW the row after it")
    check("opened_mail_line_upright_dial", lambda d: want(open_app=1, next=1)(d) and "line_in=mail" in d
          and rows(nums(d), "now_rows", 1) and rows(nums(d), "next_rows", 1),
          "with the dial and the timer an opened line should still leave every section on the screen")

    # A check answered twice would let one answer hide the other.
    for name in sorted(twice & set(checked)):
        failures.append(f"{name}: reported twice")

    # A part that did not run to its end may have left some of its lines out.
    for part in unfinished:
        failures.append(f"part {part}: did not run to its end (no \"part {part} complete\" line)")
    if partial and not checked:
        failures.append("no check has a result line")

    if failures:
        print(f"FAIL parts {','.join(partial)} only" if partial else "FAIL")
        for f in failures:
            print("  " + f)
        return 1
    if partial:
        print(f"PARTIAL parts {','.join(partial)}: {len(set(checked))} checks passed, the other parts did not run")
        return 0
    print(f"PASS {len(set(checked))} checks")
    return 0


if __name__ == "__main__":
    sys.exit(main())
