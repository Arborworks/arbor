#!/usr/bin/env python3
"""Unit tests for arbor-launcher-args.py (quoting, Windows and POSIX paths). Run: python3 -I dist/test_launcher_args.py"""
import importlib.util
import os
import shlex
import subprocess
import sys
import unittest

HERE = os.path.dirname(os.path.abspath(__file__))
TOOL = os.path.join(HERE, "arbor-launcher-args.py")
spec = importlib.util.spec_from_file_location("ala", TOOL)
ala = importlib.util.module_from_spec(spec)
spec.loader.exec_module(ala)


class Args(unittest.TestCase):
    def roundtrip(self, install, game_dir, expect_jar, expect_mods, style=None):
        value, jar, mods = ala.agent_value(install, game_dir, style)
        self.assertEqual(jar, expect_jar)
        self.assertEqual(mods, expect_mods)
        self.assertEqual(value, f"-javaagent:{expect_jar}={expect_mods}")
        # what the launcher box receives splits back into exactly one argument equal to the bare value
        self.assertEqual(ala.split_launcher_args(ala.launcher_quote(value)), [value])
        return value

    def test_windows_plain(self):
        v = self.roundtrip(r"C:\Arbor", None, r"C:\Arbor\arbor-agent.jar", r"C:\Arbor\client-game\mods")
        self.assertNotIn('"', ala.launcher_quote(v))

    def test_windows_spaces_and_trailing_backslash(self):
        v = self.roundtrip("C:\\Users\\Jo Smith\\Arbor 0.2.0\\", "C:\\Users\\Jo Smith\\AppData\\Roaming\\.minecraft\\\\",
                           r"C:\Users\Jo Smith\Arbor 0.2.0\arbor-agent.jar",
                           r"C:\Users\Jo Smith\AppData\Roaming\.minecraft\mods")
        q = ala.launcher_quote(v)
        self.assertEqual((q[0], q[-1]), ('"', '"'))
        # no backslash right before the closing quote (that would escape it for some parsers)
        self.assertTrue(q.endswith('mods"'))

    def test_style_detection(self):
        self.assertEqual(ala.detect_style(r"\\nas\share\arbor"), "windows")
        self.assertEqual(ala.detect_style("C:/Arbor"), "windows")
        self.assertEqual(ala.detect_style("/home/me/arbor"), "posix")

    def test_posix_spaces(self):
        v = self.roundtrip("/home/me/my arbor", "/home/me/game dir", "/home/me/my arbor/arbor-agent.jar",
                           "/home/me/game dir/mods")
        self.assertEqual(shlex.split(ala.launcher_quote(v)), [v])   # a POSIX shell also sees one argument

    def test_rejects_quote_and_equals(self):
        with self.assertRaises(ValueError):
            ala.agent_value('C:\\bad"dir')
        with self.assertRaises(ValueError):
            ala.agent_value(r"C:\a=b")
        with self.assertRaises(ValueError):
            ala.agent_value("/x", '/g"x')

    def test_split_unbalanced(self):
        with self.assertRaises(ValueError):
            ala.split_launcher_args('-javaagent:"C:\\a b')

    def test_cli(self):
        r = subprocess.run([sys.executable, "-I", TOOL, r"C:\Program Files\Arbor"], capture_output=True, text=True)
        self.assertEqual(r.returncode, 0)
        self.assertEqual(r.stdout.strip(),
                         r'"-javaagent:C:\Program Files\Arbor\arbor-agent.jar=C:\Program Files\Arbor\client-game\mods"')
        self.assertIn("space", r.stderr)
        raw = subprocess.run([sys.executable, "-I", TOOL, "--raw", "/a b"], capture_output=True, text=True)
        self.assertEqual(raw.stdout.strip(), "-javaagent:/a b/arbor-agent.jar=/a b/client-game/mods")


if __name__ == "__main__":
    unittest.main()
