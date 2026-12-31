#!/usr/bin/env python3
"""Checks the emulator walkthrough results. Exits 1 if any behaviour is wrong.

Each line of out/emulator/results.txt is "name: detail". A check passes when the
detail does (or does not) show the charging screen as the top activity.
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
    path = sys.argv[1] if len(sys.argv) > 1 else "out/emulator/results.txt"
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
    check("default_buttons", want(battery=1, music=1, sound=1, dnd=1),
          "the battery circle, Music, Sound mode and Do not disturb should be under the clock")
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
    check("torch_toggles", lambda d: steps(d, "Torch, off", "Torch, on", "Torch, off"),
          "a tap should switch the torch on and the next one off")
    check("timer_button_shows_timer", want(pomodoro=1, button=1), "the Timer button should show the timer")
    check("timer_button_hides_timer", want(pomodoro=0, button=1),
          "the Timer button should hide a timer that is not running")
    check("timer_running_asks_first", want(question=1, cancel=1, stop=1, pomodoro=1, battery=0),
          "with a session running the Timer button should ask Stop timer? in place of the row")
    check("timer_cancel_keeps_timer", want(question=0, pomodoro=1, battery=1),
          "Cancel should keep the timer and bring the button row back")
    check("timer_stop_hides_timer", want(question=0, pomodoro=0, button=1), "Stop should hide the timer")

    # Options: the buttons chooser, the apps chooser and the reason it last stayed shut.
    check("buttons_fourth_is_refused", lambda d: "music=true" in d and "torch=false" in d,
          "a fourth button should be refused")
    check("buttons_swap_one", lambda d: "dnd=false" in d and "torch=true" in d,
          "after unticking one button another can be ticked")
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
    check("last_time_it_did_not_open", lambda d: d.startswith("Today ") and "power button" in d,
          "the options screen should say it was switched off with the power button")

    # Where things are on the screen, in pixels. The layout shifts by a few pixels against
    # burn-in, the same for everything on it, so only differences are compared.
    def sections(d, sideways):
        n = nums(d)
        if any(k not in n for k in ("now_top", "mail_top", "next_top", "lists_left", "panel_right", "panel_bottom")):
            return False
        ordered = n["now_top"] < n["mail_top"] < n["next_top"]
        return ordered and (n["lists_left"] > n["panel_right"] if sideways else n["now_top"] >= n["panel_bottom"])

    def row_centred(d):
        n = nums(d)
        return "row_centre" in n and "panel_centre" in n and abs(n["row_centre"] - n["panel_centre"]) <= 12

    def clock_fills(d):
        n = nums(d)
        return "clock_width" in n and "panel_width" in n and 0.85 * n["panel_width"] <= n["clock_width"] <= n["panel_width"]

    for name, sideways in (("layout_sideways", True), ("layout_upright", False)):
        check(name, lambda d, s=sideways: sections(d, s) and row_centred(d) and clock_fills(d),
              "NOW, MAIL and UP NEXT in that order on the lists side, the button row centred, "
              "the clock as wide as its side")
    check("layout_sideways_dial", lambda d: sections(d, True) and row_centred(d)
          and nums(d).get("dial_size", 0) >= 0.6 * nums(d).get("panel_height", 10 ** 6),
          "the dial alone should be large, with the button row centred under it")
    check("layout_upright_dial", lambda d: sections(d, False) and row_centred(d)
          and nums(d).get("dial_size", 0) >= 0.55 * nums(d).get("panel_width", 10 ** 6),
          "the dial alone should be large, with the button row centred under it")

    # The lists side: NOW, MAIL and UP NEXT are always on the screen together, each scrolling inside
    # itself. Heights are in pixels; TOL is the 3 dp the layout may shift by, on the emulated phone.
    TOL = 8

    def fits(d):
        """All three headings once and in order, at least one whole row under each, nothing cut off below."""
        n = nums(d)
        keys = ("now_top", "mail_top", "next_top", "now_rows", "mail_rows", "next_rows", "row", "next_bottom",
                "lists_bottom")
        if any(k not in n for k in keys) or not want(now=1, mail=1, next=1)(d) or n["row"] <= 0:
            return False
        whole = all(n[k] >= n["row"] - TOL for k in ("now_rows", "mail_rows", "next_rows"))
        return n["now_top"] < n["mail_top"] < n["next_top"] and whole and n["next_bottom"] <= n["lists_bottom"]

    def one_row(n, key):
        return abs(n.get(key, -100) - n.get("row", 0)) <= TOL

    def rows(n, key, least):
        return n.get("row", 0) > 0 and n.get(key, 0) >= least * n["row"] - TOL

    for name in ("three_sections_fit_sideways", "three_sections_fit_upright"):
        check(name, fits, "NOW, MAIL and UP NEXT should all be on the screen, each with at least one whole row")
    check("three_sections_fit_upright_dial_timer", lambda d: fits(d) and want(open_app=0)(d),
          "with the dial and the timer NOW, MAIL and UP NEXT should still all be on the screen")
    # The padlock's picture starts 12 dp (31 pixels) inside its button.
    check("more_clear_of_padlock", lambda d: "more_right" in nums(d) and "padlock_left" in nums(d)
          and nums(d)["more_right"] <= nums(d)["padlock_left"] + 31,
          "sideways the N more beside the top heading should stop short of the padlock")
    check("more_in_headings", lambda d: all(nums(d).get(k, 0) >= 1 for k in ("now_more", "mail_more", "next_more"))
          and want(more_rows=3, other_apps_row=0, show_less=0)(d),
          "each heading should say how many more there are, with no separate rows for more")
    check("section_scrolls_inside", lambda d: want(later_line_before=0, later_line_after=1, first_line_after=0,
                                                   mail_line=1)(d)
          and 0 <= nums(d).get("mail_moved", 99) <= TOL and 0 <= nums(d).get("next_moved", 99) <= TOL,
          "a drag inside NOW should scroll NOW alone and leave MAIL and UP NEXT where they are")
    check("up_next_scrolls", want(later_event_before=0, later_event_after=1, first_event_after=0),
          "a drag inside UP NEXT should bring a later event into sight")
    check("vertical_drag_does_not_clear", want(jia_hui=1, marcus=1, open_app=0, now_count=5),
          "dragging a section up and down should neither clear nor open a line")
    check("vertical_drag_on_line_does_nothing", want(marcus=1, open_app=0, now_count=2),
          "a drag down a line should neither clear nor open it")
    check("other_apps_inside_sections", lambda d: want(now_count=2, now_listed=5, mail_count=3, other_apps_row=0)(d)
          and "line_in=now" in d,
          "lines from other apps should be listed under NOW, and the numbers count only what needs attention")
    check("opened_line_squeezes_others_sideways",
          lambda d: want(open_app=1, mail=1, next=1)(d) and one_row(nums(d), "mail_rows")
          and one_row(nums(d), "next_rows") and rows(nums(d), "now_rows", 3)
          and nums(d).get("next_bottom", 10 ** 6) <= nums(d).get("lists_bottom", 0),
          "sideways the section with the opened line should take the room, the other two keeping one row each")
    check("closing_line_restores_sections", lambda d: want(open_app=0)(d) and rows(nums(d), "mail_rows", 2)
          and rows(nums(d), "next_rows", 2),
          "closing the line should give MAIL and UP NEXT their rows back")
    check("opened_line_upright_keeps_rows", lambda d: want(open_app=1)(d) and rows(nums(d), "mail_rows", 2)
          and rows(nums(d), "next_rows", 2) and rows(nums(d), "now_rows", 3) and nums(d).get("now_listed", 0) >= 2,
          "upright an opened line should leave MAIL and UP NEXT more than one row, and NOW the row after it")
    check("opened_mail_line_upright_dial_timer", lambda d: want(open_app=1, next=1)(d) and "line_in=mail" in d
          and rows(nums(d), "now_rows", 1) and rows(nums(d), "next_rows", 1),
          "with the dial and the timer an opened line should still leave every section on the screen")

    # A check answered twice would let one answer hide the other.
    for name in sorted(twice & set(checked)):
        failures.append(f"{name}: reported twice")

    if failures:
        print("FAIL")
        for f in failures:
            print("  " + f)
        return 1
    print(f"PASS {len(set(checked))} checks")
    return 0


if __name__ == "__main__":
    sys.exit(main())
