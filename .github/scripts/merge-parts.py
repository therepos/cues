#!/usr/bin/env python3
"""Joins the three parts of an emulator walkthrough and gives the verdict.

  merge-parts.py out/emulator36

Each part ran on its own emulator and left results-N.txt, steps-N.txt, cues_log-N.txt and so on
in the folder. This writes results.txt, steps.txt, cues_log.txt, crashes.txt, activity_starts.txt,
app_warnings.txt and logcat.txt.gz from them, in part order, keeps the per-part files, and runs
check-results.py on results.txt to write verdict.txt.

A part that left nothing, or stopped early, must fail the verdict: its result lines are missing
from results.txt, and the counts taken from each part's log say which part did not report.
"""
import os
import subprocess
import sys

PARTS = (1, 2, 3)
# Counted in each part's own log and added up here.
SUMMED = ("fatal_exceptions_in_log", "app_not_responding", "opened_while_screen_switching_off")
JOINED = ("steps", "cues_log", "crashes", "activity_starts", "app_warnings")


def read(path):
    try:
        with open(path, errors="replace") as f:
            return f.read()
    except OSError:
        return None


def main():
    if len(sys.argv) < 2:
        print(__doc__)
        return 2
    out = sys.argv[1]
    os.makedirs(out, exist_ok=True)

    lines = []
    counts = {name: {} for name in SUMMED}
    for part in PARTS:
        text = read(f"{out}/results-{part}.txt")
        if text is None:
            print(f"part {part}: no results")
            continue
        for line in text.splitlines():
            name, _, detail = line.partition(":")
            if name.strip() in counts:
                counts[name.strip()][part] = detail.strip()
            else:
                lines.append(line)
    for name in SUMMED:
        got = counts[name]
        absent = [str(p) for p in PARTS if not got.get(p, "").isdigit()]
        if absent:
            lines.append(f"{name}: not reported by part {', '.join(absent)}")
        else:
            lines.append(f"{name}: {sum(int(got[p]) for p in PARTS)}")
    with open(f"{out}/results.txt", "w") as f:
        f.write("\n".join(lines) + "\n")

    for stem in JOINED:
        with open(f"{out}/{stem}.txt", "w") as f:
            for part in PARTS:
                text = read(f"{out}/{stem}-{part}.txt")
                f.write(f"== part {part}\n" + (text if text is not None else "(nothing from this part)\n"))
    # Compressed files can be joined as they are.
    with open(f"{out}/logcat.txt.gz", "wb") as f:
        for part in PARTS:
            try:
                with open(f"{out}/logcat-{part}.txt.gz", "rb") as g:
                    f.write(g.read())
            except OSError:
                pass

    check = os.path.join(os.path.dirname(os.path.abspath(__file__)), "check-results.py")
    done = subprocess.run([sys.executable, check, f"{out}/results.txt"], capture_output=True, text=True)
    verdict = done.stdout if done.stdout.strip() else "FAIL the results could not be checked\n" + done.stderr
    with open(f"{out}/verdict.txt", "w") as f:
        f.write(verdict)
    print(verdict, end="")
    return 0


if __name__ == "__main__":
    sys.exit(main())
