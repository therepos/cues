#!/usr/bin/env python3
"""Tiny helper around `uiautomator dump` for the emulator test.

  ui.py dump <name>            save the current UI tree to out/emulator/<name>.xml and list its texts
  ui.py center <needle>        print "x y" for the first node whose text or description contains <needle>
  ui.py exact <needle>         the same, but the whole text or description must equal <needle>
  ui.py edges <name>           print the smallest left and top coordinate in the saved dump <name>
  ui.py text <needle>          print the whole text of the first node whose text contains <needle>
  ui.py checked <needle>       print "true" or "false": whether that node is ticked
  ui.py box <name> <label>     print "x1 y1 x2 y2" of the node in the saved dump <name> whose text or
                               description is exactly <label> (capitals count), or "none"
  ui.py idbox <name> <id>      the same for the node with that resource id, for example "panel_time"
  ui.py layout <name>          where the clock side (clock, button row, Up next with its day bar)
                               and the headings of the lists side are in the saved dump <name>
  ui.py sections <name> [text] how tall the rows of NOW, MAIL and UP NEXT are in the saved dump <name>,
                               what their headings say, and which section lists the line with <text>
  ui.py idtext <name> <id>     the text of the node with that resource id in the saved dump, or "none"
  ui.py idcenter <id>          print "x y" for the node on screen with that resource id
  ui.py events <name>          the events of Up next that show in the saved dump <name>, from the top:
                               "whole=1 rows=2 titles=First|Second" (whole: the first row is not cut)
  ui.py bartap <name> <0..1>   print "x y" on the day bar in the saved dump <name>, that far along it
  ui.py barheight <name>       the height of the day bar's touch area in the saved dump <name>
  ui.py liveline <name>        the live line in the saved dump <name>: "lines=1 first=1 name=Voice Memo
                               word=Live clock=02:14" (first: it is the top row of NOW)
  ui.py red <raw> <name> <what>
                               how many clearly red pixels the raw screen capture <raw> (from
                               "adb exec-out screencap", taken with the dump <name>) has inside a view:
                               "id:day_bar", "event:0" (a row of Up next) or "desc:<description>"
  ui.py classcenter <class> [n] print "x y" for the nth node on screen of that class, for example EditText
  ui.py padlock <name>         where the padlock is in the saved dump <name>: inside the button row,
                               last in it, and as large as the battery circle and the other buttons
  ui.py clear <name> <a> <b> <inset>
                               whether the node with id <a> stays clear of the picture of the node
                               with id <b>, which starts <inset> pixels inside it
"""
import os
import re
import subprocess
import sys
import xml.etree.ElementTree as ET

OUT = os.environ.get("OUT_DIR", "out/emulator")


def dump():
    for _ in range(3):
        subprocess.run(["adb", "shell", "uiautomator", "dump", "/sdcard/ui.xml"], capture_output=True, text=True)
        got = subprocess.run(["adb", "exec-out", "cat", "/sdcard/ui.xml"], capture_output=True)
        data = got.stdout
        if data.strip().startswith(b"<?xml"):
            return data
    return b""


def nodes(data):
    try:
        root = ET.fromstring(data)
    except ET.ParseError:
        return []
    return list(root.iter("node"))


def layout(name):
    """Where the main pieces of the charging screen are in the saved dump <name>, in pixels."""
    try:
        saved = nodes(open(f"{OUT}/{name}.xml", "rb").read())
    except OSError:
        saved = []

    def box(pred):
        for n in saved:
            m = re.match(r"\[(\d+),(\d+)\]\[(\d+),(\d+)\]", n.get("bounds", ""))
            if m and pred(n):
                return list(map(int, m.groups()))
        return None

    def by_text(label):
        return box(lambda n: n.get("text") == label)

    def by_id(rid):
        return box(lambda n: (n.get("resource-id") or "").endswith(":id/" + rid))

    now, mail, nxt = by_text("NOW"), by_text("MAIL"), by_text("UP NEXT")
    panel, clock, row, dial = by_id("panel_time"), by_id("clock"), by_id("button_row"), by_id("analog_clock")
    block, bar, events, sec_next = by_id("clock_block"), by_id("day_bar"), by_id("next_scroll"), by_id("sec_next")
    out = []

    def put(key, value):
        out.append(f"{key}={'none' if value is None else value}")

    put("now_top", now and now[1])
    put("mail_top", mail and mail[1])
    put("next_top", nxt and nxt[1])
    put("next_left", nxt and nxt[0])
    put("lists_left", now and now[0])
    put("panel_left", panel and panel[0])
    put("panel_right", panel and panel[2])
    put("panel_top", panel and panel[1])
    put("panel_bottom", panel and panel[3])
    put("panel_width", panel and panel[2] - panel[0])
    put("panel_centre", panel and (panel[0] + panel[2]) // 2)
    put("row_centre", row and (row[0] + row[2]) // 2)
    put("row_top", row and row[1])
    put("row_bottom", row and row[3])
    put("block_height", block and block[3] - block[1])
    put("block_top", block and block[1])
    date = by_id("date_row")
    put("date_top", date and date[1])
    put("clock_width", clock and clock[2] - clock[0])
    put("clock_centre", clock and (clock[0] + clock[2]) // 2)
    put("dial_size", dial and min(dial[2] - dial[0], dial[3] - dial[1]))
    put("bar_top", bar and bar[1])
    put("bar_width", bar and bar[2] - bar[0])
    put("events_top", events and events[1])
    put("events_height", events and events[3] - events[1])
    put("side_bottom", sec_next and sec_next[3])
    return " ".join(out)


def sections(name, needle=None):
    """The lists side in the saved dump <name>: where the headings are, how tall each section's
    scrolling rows are (as far as they show), one row's height, the counts beside the headings,
    and the section that lists the line with <needle>."""
    try:
        root = ET.fromstring(open(f"{OUT}/{name}.xml", "rb").read())
    except (OSError, ET.ParseError):
        return "none"
    parent = {child: node for node in root.iter() for child in node}

    def rid(n):
        return (n.get("resource-id") or "").rpartition(":id/")[2]

    def bounds(n):
        m = re.match(r"\[(\d+),(\d+)\]\[(\d+),(\d+)\]", n.get("bounds", "")) if n is not None else None
        return list(map(int, m.groups())) if m else None

    def by_id(want):
        for n in root.iter("node"):
            if rid(n) == want:
                return n
        return None

    def by_text(label):
        for n in root.iter("node"):
            if n.get("text") == label:
                return n
        return None

    def number(n):
        m = re.match(r"\d+", (n.get("text") or "") if n is not None else "")
        return int(m.group()) if m else 0

    out = []
    for key, label in (("now", "NOW"), ("mail", "MAIL"), ("next", "UP NEXT")):
        b = bounds(by_text(label))
        out.append(f"{key}_top={b[1] if b else 'none'}")
    row = 0
    for key, scroll, rows in (("now", "now_scroll", "now_rows"), ("mail", "mail_scroll", "mail_rows"),
                              ("next", "next_scroll", "events")):
        b = bounds(by_id(scroll))
        out.append(f"{key}_rows={b[3] - b[1] if b else 0}")
        box = by_id(rows)
        lines = list(box) if box is not None else []
        out.append(f"{key}_listed={len(lines)}")
        # MAIL is the last section on the screen: nothing may be cut off below it.
        if key == "mail":
            out.append(f"mail_bottom={b[3] if b else 'none'}")
        # One whole plain row: the tallest that is not the opened line (which has an Open app button).
        for line in lines:
            lb = bounds(line)
            plain = all(n.get("text") != "Open app" for n in line.iter("node"))
            if lb and plain:
                row = max(row, lb[3] - lb[1])
    out.append(f"row={row}")
    lists = bounds(by_id("lists"))
    out.append(f"lists_bottom={lists[3] if lists else 'none'}")
    # The room of the lists side left unused above NOW and below MAIL.
    shown = [b for b in (bounds(by_id(sec)) for sec in ("sec_now", "sec_mail")) if b]
    if lists and shown:
        out.append(f"unused={(min(b[1] for b in shown) - lists[1]) + (lists[3] - max(b[3] for b in shown))}")
    else:
        out.append("unused=none")
    out.append(f"lists_top={lists[1] if lists else 'none'}")
    panel, side = bounds(by_id("panel_time")), bounds(by_id("sec_next"))
    out.append(f"panel_top={panel[1] if panel else 'none'}")
    out.append(f"side_bottom={side[3] if side else 'none'}")
    for key in ("now_more", "mail_more", "next_more", "now_count", "mail_count"):
        out.append(f"{key}={number(by_id(key))}")
    if needle:
        where = "none"
        for n in root.iter("node"):
            if needle.lower() in "|".join([n.get("text") or "", n.get("content-desc") or ""]).lower():
                up = n
                while up is not None and rid(up) not in ("now_rows", "mail_rows", "events"):
                    up = parent.get(up)
                if up is not None:
                    where = {"now_rows": "now", "mail_rows": "mail", "events": "next"}[rid(up)]
                    break
        out.append(f"line_in={where}")
    return " ".join(out)


def events(name):
    """The rows of Up next that show in the saved dump <name>, from the top down."""
    try:
        root = ET.fromstring(open(f"{OUT}/{name}.xml", "rb").read())
    except (OSError, ET.ParseError):
        return "whole=0 rows=0 titles="
    box = None
    for n in root.iter("node"):
        if (n.get("resource-id") or "").endswith(":id/events"):
            box = n
            break
    rows = []
    for row in (list(box) if box is not None else []):
        m = re.match(r"\[(\d+),(\d+)\]\[(\d+),(\d+)\]", row.get("bounds", ""))
        title = ""
        for n in row.iter("node"):
            if (n.get("resource-id") or "").endswith(":id/event_title"):
                title = " ".join((n.get("text") or "").split())
        if m and title:
            x1, y1, x2, y2 = map(int, m.groups())
            rows.append((y1, y2 - y1, title))
    rows.sort()
    tallest = max((r[1] for r in rows), default=0)
    whole = 1 if rows and rows[0][1] >= tallest - 2 else 0
    return f"whole={whole} rows={len(rows)} titles={'|'.join(r[2] for r in rows)}"


def liveline(name):
    """The live line of NOW in the saved dump <name>."""
    try:
        root = ET.fromstring(open(f"{OUT}/{name}.xml", "rb").read())
    except (OSError, ET.ParseError):
        return "lines=0 first=0 name= word= clock="
    rows = []
    for n in root.iter("node"):
        if (n.get("resource-id") or "").endswith(":id/now_rows"):
            rows = list(n)
            break
    live = [r for r in rows if (r.get("content-desc") or "").endswith(", live")]
    if not live:
        return "lines=0 first=0 name= word= clock="

    def text(row, rid):
        for n in row.iter("node"):
            if (n.get("resource-id") or "").endswith(":id/" + rid):
                return " ".join((n.get("text") or "").split())
        return ""

    row = live[0]
    first = 1 if rows and rows[0] is row else 0
    return (f"lines={len(live)} first={first} name={text(row, 'sender')} word={text(row, 'preview')} "
            f"clock={text(row, 'time')}")


def red(raw, name, what):
    """Clearly red pixels (the red of what is happening now, not amber, not the soft red of its
    text) of a raw screen capture inside one view of the dump taken with it."""
    try:
        root = ET.fromstring(open(f"{OUT}/{name}.xml", "rb").read())
        data = open(raw, "rb").read()
    except (OSError, ET.ParseError):
        return "none"
    kind, _, want = what.partition(":")
    target = None
    for n in root.iter("node"):
        rid = (n.get("resource-id") or "").rpartition(":id/")[2]
        if kind == "id" and rid == want:
            target = n
        elif kind == "desc" and (n.get("content-desc") or "") == want:
            target = n
        elif kind == "event" and rid == "events":
            rows = list(n)
            target = rows[int(want)] if int(want) < len(rows) else None
        if target is not None:
            break
    m = re.match(r"\[(\d+),(\d+)\]\[(\d+),(\d+)\]", target.get("bounds", "")) if target is not None else None
    if not m or len(data) < 12:
        return "none"
    x1, y1, x2, y2 = map(int, m.groups())
    width, height = int.from_bytes(data[0:4], "little"), int.from_bytes(data[4:8], "little")
    start = len(data) - width * height * 4
    if width <= 0 or height <= 0 or start < 12:
        return "none"
    count = 0
    for y in range(max(y1, 0), min(y2, height)):
        row = start + (y * width + max(x1, 0)) * 4
        line = data[row:row + (min(x2, width) - max(x1, 0)) * 4]
        for i in range(0, len(line) - 3, 4):
            if line[i] >= 215 and line[i + 1] <= 130 and line[i + 2] <= 125:
                count += 1
    return str(count)


def bar_box(name):
    try:
        saved = nodes(open(f"{OUT}/{name}.xml", "rb").read())
    except OSError:
        saved = []
    for n in saved:
        m = re.match(r"\[(\d+),(\d+)\]\[(\d+),(\d+)\]", n.get("bounds", ""))
        if m and (n.get("resource-id") or "").endswith(":id/day_bar"):
            return list(map(int, m.groups()))
    return None


def saved_boxes(name):
    """The boxes of the nodes in the saved dump <name>, by resource id (the first of each)."""
    try:
        saved = nodes(open(f"{OUT}/{name}.xml", "rb").read())
    except OSError:
        saved = []
    out = {}
    order = []
    for n in saved:
        m = re.match(r"\[(\d+),(\d+)\]\[(\d+),(\d+)\]", n.get("bounds", ""))
        rid = (n.get("resource-id") or "").rpartition(":id/")[2]
        if m:
            box = list(map(int, m.groups()))
            order.append((rid, box, n))
            if rid and rid not in out:
                out[rid] = box
    return out, order


def padlock(name):
    """The padlock against the button row it belongs in."""
    boxes, order = saved_boxes(name)
    lock, row, battery = boxes.get("lock_button"), boxes.get("button_row"), boxes.get("battery_ring")
    if not lock or not row or not battery:
        return "padlock=none"
    inside = int(row[0] <= lock[0] and lock[2] <= row[2] and row[1] <= lock[1] and lock[3] <= row[3])
    # The circles of the row: every node drawn directly inside it.
    circles = [b for rid, b, n in order
               if b != row and row[0] <= b[0] and b[2] <= row[2] and row[1] <= b[1] and b[3] <= row[3]]
    last = int(all(b[2] <= lock[2] for b in circles) and lock[2] == row[2])
    sizes = sorted({(b[2] - b[0], b[3] - b[1]) for b in circles})
    eye = boxes.get("eye_button")
    before = int(eye is not None and eye[2] <= lock[0] and all(b[2] <= eye[2] or b == lock for b in circles))
    return (f"inside={inside} last={last} circles={len(circles)} eye_before_padlock={before} "
            f"lock_width={lock[2] - lock[0]} "
            f"lock_height={lock[3] - lock[1]} battery_width={battery[2] - battery[0]} "
            f"battery_height={battery[3] - battery[1]} sizes={len(sizes)}")


def rotate(name):
    """Where the rotate button is in the saved dump <name>: in the corner, or in the button row."""
    boxes, order = saved_boxes(name)
    corner, inrow, row, lock = (boxes.get(k) for k in ("rotate_button", "rotate_row", "button_row", "lock_button"))
    whole = max((b for _, b, _ in order), key=lambda b: (b[2] - b[0]) * (b[3] - b[1]), default=None)
    upright = int(bool(whole) and whole[3] - whole[1] > whole[2] - whole[0])
    inside = int(bool(inrow and row and lock) and row[0] <= inrow[0] and inrow[2] <= lock[0]
                 and row[1] <= inrow[1] and inrow[3] <= row[3])
    return f"upright={upright} corner={int(bool(corner))} in_row={inside}"


def clear_of(name, a, b, inset):
    """Whether node <a> stays out of the picture of node <b>."""
    boxes, _ = saved_boxes(name)
    first, second = boxes.get(a), boxes.get(b)
    if not first:
        return "first=none"
    if not second:
        return "second=none"
    pic = [second[0] + inset, second[1] + inset, second[2] - inset, second[3] - inset]
    over = first[0] < pic[2] and first[2] > pic[0] and first[1] < pic[3] and first[3] > pic[1]
    beside = int(first[1] < second[3] and first[3] > second[1])
    return f"overlap={int(over)} beside={beside} first_right={first[2]} second_left={second[0]}"


def main():
    if len(sys.argv) < 3:
        print(__doc__)
        return 2
    cmd, arg = sys.argv[1], sys.argv[2]
    if cmd in ("box", "idbox"):
        want = sys.argv[3] if len(sys.argv) > 3 else ""
        try:
            saved = open(f"{OUT}/{arg}.xml", "rb").read()
        except OSError:
            saved = b""
        for n in nodes(saved):
            if cmd == "box":
                hit = want in (n.get("text") or "", n.get("content-desc") or "")
            else:
                hit = (n.get("resource-id") or "").endswith(":id/" + want)
            m = re.match(r"\[(\d+),(\d+)\]\[(\d+),(\d+)\]", n.get("bounds", ""))
            if hit and m:
                print(" ".join(m.groups()))
                return 0
        print("none")
        return 1
    if cmd == "layout":
        print(layout(arg))
        return 0
    if cmd == "liveline":
        print(liveline(arg))
        return 0
    if cmd == "red":
        print(red(arg, sys.argv[3], sys.argv[4]))
        return 0
    if cmd == "events":
        print(events(arg))
        return 0
    if cmd in ("bartap", "barheight"):
        b = bar_box(arg)
        if not b:
            print("none")
            return 1
        height = b[3] - b[1]
        if cmd == "barheight":
            print(height)
            return 0
        # The view is 32dp high: the bar's rounded ends are 4dp, and its middle is 20dp down.
        inset = height / 8.0
        along = min(max(float(sys.argv[3]), 0.0), 1.0)
        print(round(b[0] + inset + (b[2] - b[0] - 2 * inset) * along), round(b[1] + height * 20 / 32.0))
        return 0
    if cmd == "padlock":
        print(padlock(arg))
        return 0
    if cmd == "rotate":
        print(rotate(arg))
        return 0
    if cmd == "clear":
        print(clear_of(arg, sys.argv[3], sys.argv[4], int(sys.argv[5]) if len(sys.argv) > 5 else 0))
        return 0
    if cmd == "sections":
        print(sections(arg, sys.argv[3] if len(sys.argv) > 3 else None))
        return 0
    if cmd == "idtext":
        want = sys.argv[3] if len(sys.argv) > 3 else ""
        try:
            saved = open(f"{OUT}/{arg}.xml", "rb").read()
        except OSError:
            saved = b""
        for n in nodes(saved):
            if (n.get("resource-id") or "").endswith(":id/" + want):
                print(" ".join((n.get("text") or "").split()) or "empty")
                return 0
        print("none")
        return 1
    if cmd == "classcenter":
        # The centre of the nth node on screen (from 1) whose class ends with these words.
        want_n = int(sys.argv[3]) if len(sys.argv) > 3 else 1
        seen = 0
        for n in nodes(dump()):
            m = re.match(r"\[(\d+),(\d+)\]\[(\d+),(\d+)\]", n.get("bounds", ""))
            if m and (n.get("class") or "").endswith(arg):
                seen += 1
                if seen == want_n:
                    x1, y1, x2, y2 = map(int, m.groups())
                    print((x1 + x2) // 2, (y1 + y2) // 2)
                    return 0
        return 1
    if cmd == "idcenter":
        for n in nodes(dump()):
            m = re.match(r"\[(\d+),(\d+)\]\[(\d+),(\d+)\]", n.get("bounds", ""))
            if m and (n.get("resource-id") or "").endswith(":id/" + arg):
                x1, y1, x2, y2 = map(int, m.groups())
                print((x1 + x2) // 2, (y1 + y2) // 2)
                return 0
        return 1
    data = b"" if cmd == "edges" else dump()
    if cmd in ("text", "checked"):
        for n in nodes(data):
            texts = [(n.get("text") or ""), (n.get("content-desc") or "")]
            if arg.lower() in "|".join(texts).lower():
                if cmd == "checked":
                    print(n.get("checked", "false"))
                else:
                    print(" ".join((texts[0] or texts[1]).split()))
                return 0
        print("none")
        return 1
    if cmd == "dump":
        with open(f"{OUT}/{arg}.xml", "wb") as f:
            f.write(data)
        lines = []
        for n in nodes(data):
            label = n.get("text") or n.get("content-desc")
            if label:
                lines.append(f"{n.get('bounds')} {label}")
        with open(f"{OUT}/{arg}.txt", "w") as f:
            f.write("\n".join(lines) + "\n")
        print(f"{arg}: {len(lines)} labelled nodes")
        return 0
    if cmd == "edges":
        try:
            boxes = []
            for line in open(f"{OUT}/{arg}.txt"):
                m = re.match(r"\[(\d+),(\d+)\]\[(\d+),(\d+)\]", line)
                if m:
                    boxes.append(list(map(int, m.groups())))
            print(min(b[0] for b in boxes), min(b[1] for b in boxes))
        except (OSError, ValueError):
            print("none none")
        return 0
    if cmd in ("center", "exact"):
        for n in nodes(data):
            texts = [(n.get("text") or ""), (n.get("content-desc") or "")]
            label = "|".join(texts)
            if cmd == "exact":
                hit = arg.lower() in [t.strip().lower() for t in texts]
            else:
                hit = arg.lower() in label.lower()
            if hit:
                m = re.match(r"\[(\d+),(\d+)\]\[(\d+),(\d+)\]", n.get("bounds", ""))
                if m:
                    x1, y1, x2, y2 = map(int, m.groups())
                    print((x1 + x2) // 2, (y1 + y2) // 2)
                    return 0
        return 1
    return 2


if __name__ == "__main__":
    sys.exit(main())
