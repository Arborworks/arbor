#!/usr/bin/env python3
"""Keeps docs/getting-started.md honest: every fenced block whose info string has `file=<path>` must be
a contiguous run of lines (compared with leading and trailing blanks ignored) of that file, which the
Gradle build compiles (examples/getting-started). Run: python3 -I scripts/check-doc-snippets.py [doc ...]
Self test: python3 -I scripts/check-doc-snippets.py --self-test
"""
import os
import re
import sys

ROOT = os.path.join(os.path.dirname(os.path.abspath(__file__)), "..")
FENCE = re.compile(r"^```(\S*)\s*(.*)$")


def blocks(text):
    """Yields (line number, language, attributes, body lines) for each fenced block."""
    lines = text.splitlines()
    i = 0
    while i < len(lines):
        m = FENCE.match(lines[i])
        if m and (m.group(1) or m.group(2)):
            start, body = i + 1, []
            i += 1
            while i < len(lines) and not lines[i].startswith("```"):
                body.append(lines[i])
                i += 1
            yield start, m.group(1), dict(re.findall(r"(\w+)=(\S+)", m.group(2))), body
        elif m:
            i += 1
            while i < len(lines) and not lines[i].startswith("```"):
                i += 1
        i += 1


def contains(file_lines, body):
    want = [l.strip() for l in body if l.strip()]
    have = [l.strip() for l in file_lines if l.strip()]
    return any(have[i:i + len(want)] == want for i in range(len(have) - len(want) + 1)) if want else False


def check(doc, root=ROOT):
    errors, seen = [], 0
    with open(doc, encoding="utf-8") as f:
        text = f.read()
    for line, lang, attrs, body in blocks(text):
        if "file" not in attrs:
            continue
        seen += 1
        path = os.path.join(root, attrs["file"])
        if not os.path.isfile(path):
            errors.append("%s:%d: no file %s" % (doc, line, attrs["file"]))
            continue
        with open(path, encoding="utf-8") as f:
            if not contains(f.read().splitlines(), body):
                errors.append("%s:%d: the %s block is not in %s" % (doc, line, lang, attrs["file"]))
    return seen, errors


def self_test():
    import tempfile
    with tempfile.TemporaryDirectory() as d:
        with open(os.path.join(d, "A.java"), "w") as f:
            f.write("class A {\n    int x;\n\n    int y;\n}\n")
        doc = os.path.join(d, "doc.md")
        with open(doc, "w") as f:
            f.write("```java file=A.java\n    int x;\n    int y;\n```\n```java\nnot checked\n```\n")
        assert check(doc, d) == (1, []), check(doc, d)
        with open(doc, "w") as f:
            f.write("```java file=A.java\nint z;\n```\n```java file=B.java\nx\n```\n")
        seen, errors = check(doc, d)
        assert seen == 2 and len(errors) == 2, (seen, errors)
    print("check-doc-snippets self test: OK")


def main(argv):
    if argv == ["--self-test"]:
        self_test()
        return 0
    docs = argv or [os.path.join(ROOT, "docs", "getting-started.md")]
    total = 0
    bad = []
    for doc in docs:
        seen, errors = check(doc)
        total += seen
        bad += errors
    for e in bad:
        print(e, file=sys.stderr)
    if bad:
        return 1
    print("doc snippets: %d block(s) match their source files" % total)
    return 0


if __name__ == "__main__":
    sys.exit(main(sys.argv[1:]))
