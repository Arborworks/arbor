#!/usr/bin/env python3
"""Prints the CHANGELOG.md section of one version, for the GitHub release notes.

    python3 -I scripts/release-notes.py 0.3.0            (also accepts v0.3.0)
    python3 -I scripts/release-notes.py Unreleased       (a dry run before the section is renamed)
    python3 -I scripts/release-notes.py 0.3.0 --changelog other/CHANGELOG.md

A section starts at `## <version>` (optionally followed by ` (date)`) and ends at the next `## ` line.
Exits 1 with a message on stderr when the section is missing or empty (a release must say something).
"""
import argparse
import os
import re
import sys

HERE = os.path.dirname(os.path.abspath(__file__))


def section(text, version):
    version = version[1:] if re.fullmatch(r"v\d.*", version) else version
    lines = text.splitlines()
    head = re.compile(r"^## " + re.escape(version) + r"(\s+\(.*\))?\s*$", re.IGNORECASE)
    start = next((i for i, line in enumerate(lines) if head.match(line)), None)
    if start is None:
        raise ValueError("no '## %s' section in the changelog" % version)
    end = next((i for i in range(start + 1, len(lines)) if lines[i].startswith("## ")), len(lines))
    body = "\n".join(lines[start + 1:end]).strip()
    if not body:
        raise ValueError("the '## %s' section is empty" % version)
    return body + "\n"


def main(argv):
    ap = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
    ap.add_argument("version")
    ap.add_argument("--changelog", default=os.path.join(HERE, "..", "CHANGELOG.md"))
    args = ap.parse_args(argv)
    with open(args.changelog, encoding="utf-8") as f:
        text = f.read()
    try:
        sys.stdout.write(section(text, args.version))
    except ValueError as e:
        print("release-notes: %s" % e, file=sys.stderr)
        return 1
    return 0


if __name__ == "__main__":
    sys.exit(main(sys.argv[1:]))
