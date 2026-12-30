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
  ui.py layout <name>          where the sections, the clock side and the button row are in the
                               saved dump <name>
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
    out = []

    def put(key, value):
        out.append(f"{key}={'none' if value is None else value}")

    put("now_top", now and now[1])
    put("mail_top", mail and mail[1])
    put("next_top", nxt and nxt[1])
    put("lists_left", now and now[0])
    put("panel_right", panel and panel[2])
    put("panel_bottom", panel and panel[3])
    put("panel_width", panel and panel[2] - panel[0])
    put("panel_height", panel and panel[3] - panel[1])
    put("panel_centre", panel and (panel[0] + panel[2]) // 2)
    put("row_centre", row and (row[0] + row[2]) // 2)
    put("clock_width", clock and clock[2] - clock[0])
    put("dial_size", dial and min(dial[2] - dial[0], dial[3] - dial[1]))
    return " ".join(out)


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
