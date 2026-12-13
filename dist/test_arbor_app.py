#!/usr/bin/env python3
"""Checks for the Arbor desktop app (arbor-app.ps1) and its art. Run: python3 -I dist/test_arbor_app.py

The static checks run anywhere. The profile test runs the real script through the Windows host's powershell.exe
(only when it exists, e.g. under WSL) against a COPY of a launcher_profiles.json, with -NoLaunch -Quiet so no window
opens and no launcher starts. Set ARBOR_TEST_SCRATCH to a Linux directory the Windows host can reach (default
/root/scratch)."""
import base64
import json
import os
import re
import shutil
import struct
import subprocess
import tempfile
import unittest

HERE = os.path.dirname(os.path.abspath(__file__))
PS1 = os.path.join(HERE, "arbor-app.ps1")
POWERSHELL = shutil.which("powershell.exe")


def png_size(data):
    assert data[:8] == b"\x89PNG\r\n\x1a\n", "not a PNG"
    return struct.unpack(">II", data[16:24])


def read(name):
    with open(os.path.join(HERE, name), "rb") as f:
        return f.read()


class Art(unittest.TestCase):
    def test_icon_png_is_128(self):
        self.assertEqual(png_size(read("arbor.png")), (128, 128))

    def test_icon_ico_header(self):
        d = read("arbor.ico")
        reserved, kind, count = struct.unpack("<HHH", d[:6])
        self.assertEqual((reserved, kind), (0, 1))
        self.assertGreaterEqual(count, 1)

    def test_splash_art_sizes(self):
        self.assertEqual(png_size(read("arbor_splash_banner.png")), (960, 320))
        self.assertEqual(png_size(read("arbor_splash_bg.png")), (960, 540))

    def test_art_license_is_cc0(self):
        self.assertIn(b"CC0", read("ART-LICENSE.txt"))


class Script(unittest.TestCase):
    def setUp(self):
        self.text = read("arbor-app.ps1").decode("utf-8")

    def test_no_inline_compilation(self):
        # Avast quarantined an earlier ad-hoc script that compiled C# with Add-Type
        self.assertNotRegex(self.text, r"(?i)add-type\s+(-typedefinition|-memberdefinition|-path|-literalpath)")
        for m in re.finditer(r"(?i)add-type\b[^\n]*", self.text):
            self.assertRegex(m.group(0), r"(?i)-AssemblyName", m.group(0))

    def test_splash_switch_and_paths(self):
        self.assertIn("[switch]$NoSplash", self.text)
        self.assertIn("XamlReader]::Parse", self.text)
        self.assertIn("-not ($NoSplash -or $NoLaunch -or $Quiet)", self.text)

    def test_install_copies_splash_files(self):
        for f in ("arbor_splash_banner.png", "arbor_splash_bg.png", "ART-LICENSE.txt", "VERSION.txt"):
            self.assertIn(f"'{f}'", self.text)


@unittest.skipUnless(POWERSHELL, "needs powershell.exe on the Windows host")
class ProfileCopy(unittest.TestCase):
    def winpath(self, p):
        return subprocess.run(["wslpath", "-w", p], capture_output=True, text=True, check=True).stdout.strip()

    def prepare(self, app):
        # powershell.exe -File on a \\wsl$ path hangs, so the script text is run as a script block with its
        # $PSScriptRoot replaced by the (Windows form of the) app folder; everything else is the real script.
        script = os.path.join(app, "arbor-app.ps1")
        with open(script, encoding="utf-8") as f:
            text = f.read().replace("$PSScriptRoot", "'" + self.winpath(app) + "'")
        # File.Replace is not supported on a \\wsl$ share; swap that one call for copy + move (NTFS has it for real)
        swap = '[IO.File]::Replace($tmp, $path, "$path.arbor-backup")'
        self.assertIn(swap, text)
        text = text.replace(swap, 'Copy-Item -LiteralPath $path -Destination "$path.arbor-backup" -Force; Move-Item -LiteralPath $tmp -Destination $path -Force')
        with open(script, "w", encoding="utf-8") as f:
            f.write(text)

    def run_app(self, app, profiles):
        script = os.path.join(app, "arbor-app.ps1")
        command = "& ([scriptblock]::Create([IO.File]::ReadAllText('%s'))) -ProfilesPath '%s' -AssumeLauncherClosed -NoLaunch -Quiet" % (
            self.winpath(script), self.winpath(profiles))
        r = subprocess.run([POWERSHELL, "-NoProfile", "-ExecutionPolicy", "Bypass", "-Command", command],
                           capture_output=True, text=True, timeout=180, stdin=subprocess.DEVNULL)
        self.assertEqual(r.returncode, 0, r.stdout + r.stderr)

    def test_icon_written_and_other_profiles_untouched(self):
        scratch = os.environ.get("ARBOR_TEST_SCRATCH", "/root/scratch")
        work = tempfile.mkdtemp(prefix="arbor-app-test-", dir=scratch)
        try:
            app = os.path.join(work, "app")
            os.makedirs(app)
            for f in os.listdir(HERE):
                if f.endswith((".ps1", ".png", ".ico", ".txt")):
                    shutil.copy(os.path.join(HERE, f), app)
            for jar in ("arbor-agent.jar", "arbor-bridge.jar"):
                open(os.path.join(app, jar), "wb").close()
            other = {"name": "Latest release é", "type": "latest-release", "lastVersionId": "latest-release", "icon": "Grass",
                     "javaArgs": "-Xmx4G", "created": "2020-01-01T00:00:00.000Z", "extra": {"a": [1, 2, {"b": None}]}}
            profiles = os.path.join(work, "launcher_profiles.json")
            original = {"profiles": {"abc": other}, "settings": {"crashAssistance": True}, "version": 3,
                        "authenticationDatabase": {"k": {"username": "x"}}}
            with open(profiles, "w", encoding="utf-8") as f:
                json.dump(original, f)
            self.prepare(app)
            for _ in range(2):  # the second run must change nothing but lastUsed
                self.run_app(app, profiles)
                with open(profiles, encoding="utf-8-sig") as f:
                    now = json.load(f)
                self.assertEqual(now["profiles"]["abc"], other)
                self.assertEqual({k: v for k, v in now.items() if k != "profiles"}, {k: v for k, v in original.items() if k != "profiles"})
                self.assertEqual(set(now["profiles"]), {"abc", "arbor"})
                p = now["profiles"]["arbor"]
                self.assertEqual(p["name"], "Arbor (Minecraft 26.3)")
                self.assertEqual(p["lastVersionId"], "26.3")
                self.assertIn("-javaagent:", p["javaArgs"])
                prefix = "data:image/png;base64,"
                self.assertTrue(p["icon"].startswith(prefix))
                self.assertEqual(png_size(base64.b64decode(p["icon"][len(prefix):])), (128, 128))
            self.assertTrue(os.path.exists(profiles + ".before-arbor"))
        finally:
            shutil.rmtree(work, ignore_errors=True)


if __name__ == "__main__":
    unittest.main()
