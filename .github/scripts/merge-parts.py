#!/usr/bin/env python3
"""Joins the parts of an emulator walkthrough and gives the verdict.

  merge-parts.py out/emulator36                 every part: the verdict reads PASS or FAIL
  merge-parts.py out/emulator36 --parts 1,4     only these parts ran: PARTIAL or FAIL
  merge-parts.py --list 1,4                     for the workflow: which parts a run is to make

Each part ran on its own emulator and left results-N.txt, steps-N.txt, cues_log-N.txt and so on
in the folder. This writes results.txt, steps.txt, cues_log.txt, crashes.txt, activity_starts.txt,
app_warnings.txt and logcat.txt.gz from them, in part order, keeps the per-part files, and runs
check-results.py on results.txt to write verdict.txt.

A part that left nothing, or stopped early, must fail the verdict. Each part ends its
results-N.txt with the line "part N complete"; a part without it is named to check-results.py,
which fails the verdict, and the counts taken from each part's log say which part did not
report. In a full run every check must also have its result line. A run of only some parts
(for trying a change on a branch) judges the lines that are there and never reads PASS.

PARTS is the one place that says how many parts there are, with the part_N functions at the
end of emulator-test.sh; the workflow asks this file (--list).
"""
import json
import os
import subprocess
import sys

PARTS = (1, 2, 3, 4)
# Counted in each part's own log and added up here.
SUMMED = ("fatal_exceptions_in_log", "app_not_responding", "opened_while_screen_switching_off")
JOINED = ("steps", "cues_log", "crashes", "activity_starts", "app_warnings")


def read(path):
    try:
        with open(path, errors="replace") as f:
            return f.read()
    except OSError:
        return None


def chosen(text):
    """The parts a run is to make, from "all" (or nothing) or a list such as "3" or "1,4"."""
    text = (text or "all").replace(" ", "")
    if text == "all":
        return PARTS
    try:
        parts = sorted({int(p) for p in text.split(",")})
    except ValueError:
        parts = []
    if not parts or any(p not in PARTS for p in parts):
        raise ValueError(f"parts must be all, or some of {','.join(map(str, PARTS))} with commas between, not '{text}'")
    return tuple(parts)


def listing(text):
    """What the workflow needs to know, as lines for GITHUB_OUTPUT."""
    try:
        parts = chosen(text)
    except ValueError as e:
        print(e, file=sys.stderr)
        return 1
    print("parts=" + json.dumps(list(parts), separators=(",", ":")))
    print("parts_list=" + ("all" if parts == PARTS else ",".join(map(str, parts))))
    print("partial=" + ("no" if parts == PARTS else "yes"))
    return 0


def main():
    args = sys.argv[1:]
    if len(args) == 2 and args[0] == "--list":
        return listing(args[1])
    asked = "all"
    if "--parts" in args:
        at = args.index("--parts")
        asked = args[at + 1] if at + 1 < len(args) else ""
        del args[at:at + 2]
    if len(args) != 1:
        print(__doc__)
        return 2
    out = args[0]
    os.makedirs(out, exist_ok=True)
    try:
        parts = chosen(asked)
    except ValueError as e:
        with open(f"{out}/verdict.txt", "w") as f:
            f.write(f"FAIL {e}\n")
        print(f"FAIL {e}")
        return 0
    partial = parts != PARTS

    lines = []
    unfinished = []
    counts = {name: {} for name in SUMMED}
    for part in parts:
        text = read(f"{out}/results-{part}.txt")
        if text is None:
            print(f"part {part}: no results")
            unfinished.append(part)
            continue
        marker = f"part {part} complete"
        got = text.splitlines()
        if marker not in got:
            print(f"part {part}: did not run to its end")
            unfinished.append(part)
        for line in got:
            if line == marker:
                continue
            name, _, detail = line.partition(":")
            if name.strip() in counts:
                counts[name.strip()][part] = detail.strip()
            else:
                lines.append(line)
    for name in SUMMED:
        got = counts[name]
        absent = [str(p) for p in parts if not got.get(p, "").isdigit()]
        if absent:
            lines.append(f"{name}: not reported by part {', '.join(absent)}")
        else:
            lines.append(f"{name}: {sum(int(got[p]) for p in parts)}")
    with open(f"{out}/results.txt", "w") as f:
        f.write("\n".join(lines) + "\n")

    for stem in JOINED:
        with open(f"{out}/{stem}.txt", "w") as f:
            for part in parts:
                text = read(f"{out}/{stem}-{part}.txt")
                f.write(f"== part {part}\n" + (text if text is not None else "(nothing from this part)\n"))
    # Compressed files can be joined as they are.
    with open(f"{out}/logcat.txt.gz", "wb") as f:
        for part in parts:
            try:
                with open(f"{out}/logcat-{part}.txt.gz", "rb") as g:
                    f.write(g.read())
            except OSError:
                pass

    check = os.path.join(os.path.dirname(os.path.abspath(__file__)), "check-results.py")
    command = [sys.executable, check, f"{out}/results.txt"]
    if partial:
        command += ["--parts", ",".join(map(str, parts))]
    if unfinished:
        command += ["--unfinished", ",".join(map(str, unfinished))]
    done = subprocess.run(command, capture_output=True, text=True)
    verdict = done.stdout if done.stdout.strip() else "FAIL the results could not be checked\n" + done.stderr
    with open(f"{out}/verdict.txt", "w") as f:
        f.write(verdict)
    print(verdict, end="")
    return 0


if __name__ == "__main__":
    sys.exit(main())
