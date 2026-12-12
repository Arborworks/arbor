#!/usr/bin/env python3
"""Reads the `screen-hooks:` lines of a client log for scripts/client-steps-screen-hooks.sh.

  check <log> <KIND>          the latest build of the screen: the example mod's "UI demo" button is there, and no added
                              button overlaps another widget (computed here from the logged rectangles, not taken from
                              the agent's own overlaps= count); prints a PASS line, exits 1 otherwise
  rect <log> <KIND> <label>   the desktop pixel at the middle of the latest widget whose label starts with <label>
                              (harness: game window at 85,80, GUI scale 2)
"""
import re
import sys

WIDGET = re.compile(r'screen-hooks: (\w+) widget "(.*)" x=(-?\d+) y=(-?\d+) w=(\d+) h=(\d+)( arbor)?$')
BUILT = re.compile(r'screen-hooks: (\w+) built: (\d+) widget\(s\), (\d+) added, overlaps=(\d+), screen (\d+)x(\d+)')


def latest_build(log, kind):
    """Widgets (label, x, y, w, h, arbor) logged just before the last `kind built:` line, and that line's groups."""
    lines = open(log, encoding="utf-8", errors="replace").read().splitlines()
    end = max((i for i, l in enumerate(lines) if (m := BUILT.search(l)) and m.group(1) == kind), default=None)
    if end is None:
        sys.exit(f"no {kind} build in {log}")
    widgets = []
    for l in reversed(lines[:end]):
        if BUILT.search(l):
            break
        m = WIDGET.search(l)
        if m and m.group(1) == kind:
            widgets.append((m.group(2), *map(int, m.group(3, 4, 5, 6)), bool(m.group(7))))
    return widgets[::-1], BUILT.search(lines[end])


def overlap(a, b):
    return a[1] < b[1] + b[3] and b[1] < a[1] + a[3] and a[2] < b[2] + b[4] and b[2] < a[2] + a[4]


def main():
    mode, log, kind = sys.argv[1:4]
    widgets, built = latest_build(log, kind)
    if mode == "rect":
        label = sys.argv[4]
        hit = [w for w in widgets if w[0].startswith(label)]
        if not hit:
            sys.exit(f"no {kind} widget starting with {label!r}; have {[w[0] for w in widgets]}")
        _, x, y, w, h, _ = hit[-1]
        print(85 + (x + w // 2) * 2, 80 + (y + h // 2) * 2)
        return
    added = [w for w in widgets if w[5]]
    vanilla = [w for w in widgets if not w[5]]
    screen_w, screen_h = int(built.group(5)), int(built.group(6))
    problems = []
    if not any(w[0] == "UI demo" for w in added):
        problems.append(f"no added UI demo button; added: {[w[0] for w in added]}")
    for a in added:
        problems += [f"{a[0]!r} overlaps vanilla {v[0]!r}" for v in vanilla if overlap(a, v)]
        problems += [f"{a[0]!r} overlaps added {b[0]!r}" for b in added if b is not a and overlap(a, b)]
        if a[1] < 0 or a[2] < 0 or a[1] + a[3] > screen_w or a[2] + a[4] > screen_h:
            problems.append(f"{a[0]!r} is off the {screen_w}x{screen_h} screen")
    if int(built.group(4)) != 0:
        problems.append(f"the agent counted {built.group(4)} overlap(s)")
    if problems:
        sys.exit(f"screen-hooks {kind}: FAIL " + "; ".join(problems))
    print(f"screen-hooks {kind}: PASS {len(added)} added button(s) ({', '.join(w[0] for w in added)}), "
          f"{len(vanilla)} vanilla widget(s), no overlap, screen {screen_w}x{screen_h}")


main()
