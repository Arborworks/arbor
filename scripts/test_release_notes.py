#!/usr/bin/env python3
"""Unit tests for release-notes.py. Run: python3 -I scripts/test_release_notes.py"""
import importlib.util
import os
import subprocess
import sys
import tempfile
import unittest

HERE = os.path.dirname(os.path.abspath(__file__))
TOOL = os.path.join(HERE, "release-notes.py")
spec = importlib.util.spec_from_file_location("rn", TOOL)
rn = importlib.util.module_from_spec(spec)
spec.loader.exec_module(rn)

LOG = """# Changelog

## Unreleased

- next thing

## 0.3.0 (2026-12-09)

- **First:** a thing.
  continued line.

### Sub heading

- second

## 0.2.0 (2026-12-07)

- old
"""


class Section(unittest.TestCase):
    def test_middle_section_stops_at_next_heading(self):
        out = rn.section(LOG, "0.3.0")
        self.assertTrue(out.startswith("- **First:**"))
        self.assertIn("### Sub heading", out)
        self.assertNotIn("old", out)
        self.assertNotIn("next thing", out)
        self.assertTrue(out.endswith("- second\n"))

    def test_v_prefix_and_unreleased_and_last_section(self):
        self.assertEqual(rn.section(LOG, "v0.3.0"), rn.section(LOG, "0.3.0"))
        self.assertEqual(rn.section(LOG, "Unreleased"), "- next thing\n")
        self.assertEqual(rn.section(LOG, "0.2.0"), "- old\n")

    def test_missing_and_empty(self):
        with self.assertRaises(ValueError):
            rn.section(LOG, "0.4.0")
        with self.assertRaises(ValueError):
            rn.section(LOG, "0.3")  # no prefix matching
        with self.assertRaises(ValueError):
            rn.section("## 1.0.0 (x)\n\n## 0.9.0\n- a\n", "1.0.0")

    def test_cli(self):
        with tempfile.TemporaryDirectory() as d:
            p = os.path.join(d, "CHANGELOG.md")
            with open(p, "w", encoding="utf-8") as f:
                f.write(LOG)
            ok = subprocess.run([sys.executable, "-I", TOOL, "0.2.0", "--changelog", p], capture_output=True, text=True)
            self.assertEqual((ok.returncode, ok.stdout), (0, "- old\n"))
            bad = subprocess.run([sys.executable, "-I", TOOL, "9.9.9", "--changelog", p], capture_output=True, text=True)
            self.assertEqual(bad.returncode, 1)
            self.assertIn("no '## 9.9.9' section", bad.stderr)


if __name__ == "__main__":
    unittest.main()
