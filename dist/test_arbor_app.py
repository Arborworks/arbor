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

    def test_safety_rules_present(self):
        for s in ("function Get-BackupSet", "function Backup-File", "function Write-InstallRecord", "-RestoreBackup",
                  "The previous list was put back", "$KeepBackupSets = 5"):
            self.assertIn(s, self.text)
        self.assertNotRegex(self.text, r"Remove-Item[^\n]*arbor-agent")  # app files are never deleted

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

    def run_app(self, app, profiles, extra="", expect=0):
        script = os.path.join(app, "arbor-app.ps1")
        command = "& ([scriptblock]::Create([IO.File]::ReadAllText('%s'))) -ProfilesPath '%s' -AssumeLauncherClosed -NoLaunch -Quiet %s" % (
            self.winpath(script), self.winpath(profiles), extra)
        r = subprocess.run([POWERSHELL, "-NoProfile", "-ExecutionPolicy", "Bypass", "-Command", command],
                           capture_output=True, text=True, timeout=180, stdin=subprocess.DEVNULL)
        if expect is not None:
            self.assertEqual(r.returncode, expect, r.stdout + r.stderr)
        return r

    def make_app(self, work):
        app = os.path.join(work, "app")
        os.makedirs(app)
        for f in os.listdir(HERE):
            if f.endswith((".ps1", ".png", ".ico", ".txt")):
                shutil.copy(os.path.join(HERE, f), app)
        for jar in ("arbor-agent.jar", "arbor-bridge.jar"):
            with open(os.path.join(app, jar), "wb") as f:
                f.write(jar.encode())
        profiles = os.path.join(work, "launcher_profiles.json")
        with open(profiles, "w", encoding="utf-8") as f:
            json.dump({"profiles": {"abc": {"name": "Other", "type": "latest-release"}}, "version": 3}, f)
        self.prepare(app)
        return app, profiles

    def backup_sets(self, app):
        root = os.path.join(app, "backups")
        return sorted(os.listdir(root)) if os.path.isdir(root) else []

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

    def test_backups_rotate_and_hold_the_previous_list(self):
        scratch = os.environ.get("ARBOR_TEST_SCRATCH", "/root/scratch")
        work = tempfile.mkdtemp(prefix="arbor-app-test-", dir=scratch)
        try:
            app, profiles = self.make_app(work)
            with open(profiles, "rb") as f:
                first = f.read()
            for _ in range(7):
                self.run_app(app, profiles)
            sets = self.backup_sets(app)
            self.assertEqual(len(sets), 5, sets)  # newest 5 kept
            for s in sets:
                self.assertTrue(os.path.exists(os.path.join(app, "backups", s, "launcher_profiles.json")))
            # the oldest surviving set holds a list that already had the Arbor installation (run 3 of 7), never the original
            with open(os.path.join(app, "backups", sets[0], "launcher_profiles.json"), "rb") as f:
                self.assertNotEqual(f.read(), first)
            with open(profiles + ".before-arbor", "rb") as f:
                self.assertEqual(f.read(), first)  # the very first copy is kept forever
        finally:
            shutil.rmtree(work, ignore_errors=True)

    def test_failed_write_puts_the_list_back(self):
        scratch = os.environ.get("ARBOR_TEST_SCRATCH", "/root/scratch")
        work = tempfile.mkdtemp(prefix="arbor-app-test-", dir=scratch)
        try:
            app, profiles = self.make_app(work)
            script = os.path.join(app, "arbor-app.ps1")
            with open(script, encoding="utf-8") as f:
                text = f.read()
            ok = 'Copy-Item -LiteralPath $path -Destination "$path.arbor-backup" -Force; Move-Item -LiteralPath $tmp -Destination $path -Force'
            self.assertIn(ok, text)
            # simulate the swap dying after the file was half changed
            text = text.replace(ok, 'Set-Content -LiteralPath $path -Value "{ broken"; throw "disk full"')
            with open(script, "w", encoding="utf-8") as f:
                f.write(text)
            with open(profiles, "rb") as f:
                before = f.read()
            r = self.run_app(app, profiles, expect=1)
            self.assertIn("previous list was put back", r.stdout + r.stderr)
            with open(profiles, "rb") as f:
                self.assertEqual(f.read(), before)
        finally:
            shutil.rmtree(work, ignore_errors=True)

    def test_install_record_uninstall_and_restore(self):
        scratch = os.environ.get("ARBOR_TEST_SCRATCH", "/root/scratch")
        work = tempfile.mkdtemp(prefix="arbor-app-test-", dir=scratch)
        try:
            app, profiles = self.make_app(work)
            dest = os.path.join(work, "installed")
            links = os.path.join(work, "links")
            os.makedirs(dest)
            os.makedirs(links)
            old_agent = os.path.join(dest, "arbor-agent.jar")
            with open(old_agent, "wb") as f:
                f.write(b"older agent")
            mod = os.path.join(dest, "client-game", "mods", "mine.jar")
            os.makedirs(os.path.dirname(mod))
            with open(mod, "wb") as f:
                f.write(b"a mod")
            extra = "-Install -InstallTo '%s' -ShortcutDirs '%s'" % (self.winpath(dest), self.winpath(links))
            self.run_app(app, profiles, extra)
            with open(os.path.join(dest, "install-record.json"), encoding="utf-8-sig") as f:
                rec = json.load(f)
            names = {e["path"]: e["sha256"] for e in rec["files"]}
            import hashlib
            self.assertEqual(names["arbor-agent.jar"], hashlib.sha256(b"arbor-agent.jar").hexdigest())
            self.assertEqual(rec["launcherProfileKey"], "arbor")
            self.assertEqual(len(rec["shortcuts"]), 1)
            self.assertTrue(os.path.exists(os.path.join(links, "Arbor.lnk")))
            sets = self.backup_sets(dest)
            self.assertEqual(len(sets), 1, sets)
            s = os.path.join(dest, "backups", sets[0])
            with open(os.path.join(s, "app", "arbor-agent.jar"), "rb") as f:
                self.assertEqual(f.read(), b"older agent")  # the replaced file is kept
            with open(os.path.join(s, "mods", "mine.jar"), "rb") as f:
                self.assertEqual(f.read(), b"a mod")
            with open(profiles, encoding="utf-8-sig") as f:
                self.assertIn("arbor", json.load(f)["profiles"])
            # restore: the list as it was before the install comes back, the current one is kept aside
            self.run_app(app, profiles, "-RestoreBackup -InstallTo '%s'" % self.winpath(dest))
            with open(profiles, encoding="utf-8-sig") as f:
                self.assertEqual(set(json.load(f)["profiles"]), {"abc"})
            self.assertTrue(os.path.exists(profiles + ".before-restore"))
            # reinstall, then uninstall: only what the record names goes; mods and app files stay
            self.run_app(app, profiles, extra)
            self.run_app(app, profiles, "-Uninstall -InstallTo '%s' -ShortcutDirs '%s'" % (self.winpath(dest), self.winpath(links)))
            self.assertFalse(os.path.exists(os.path.join(links, "Arbor.lnk")))
            with open(profiles, encoding="utf-8-sig") as f:
                self.assertEqual(set(json.load(f)["profiles"]), {"abc"})
            self.assertTrue(os.path.exists(mod))
            self.assertTrue(os.path.exists(os.path.join(dest, "arbor-agent.jar")))
        finally:
            shutil.rmtree(work, ignore_errors=True)

    def test_fresh_machine_mode_passes_and_catches_a_broken_kit(self):
        scratch = os.environ.get("ARBOR_TEST_SCRATCH", "/root/scratch")
        work = tempfile.mkdtemp(prefix="arbor-app-test-", dir=scratch)
        try:
            app, profiles = self.make_app(work)
            box = os.path.join(work, "sandbox")
            os.makedirs(box)
            os.makedirs(box + "2")
            r = self.run_app(app, profiles, "-FreshMachineTest -SandboxDir '%s'" % self.winpath(box))
            out = r.stdout
            self.assertIn("FRESH MACHINE TEST: all checks passed", out)
            self.assertNotIn("FAIL ", out)
            for state in ("clean", "existing-launcher", "many-mods", "no-launcher"):
                self.assertIn("== state: " + state, out)
            self.assertGreaterEqual(out.count("PASS "), 40)
            self.assertTrue(os.path.isdir(box))
            # a kit missing its bridge jar: every state that installs reports it and the exit code is 5
            os.remove(os.path.join(app, "arbor-bridge.jar"))
            r = self.run_app(app, profiles, "-FreshMachineTest -SandboxDir '%s'" % self.winpath(box + "2"), expect=5)
            self.assertIn("FAIL  install finished without an error", r.stdout)
            self.assertIn("arbor-bridge.jar is missing", r.stdout)
            # the real profiles file was never touched by the test mode
            with open(profiles, encoding="utf-8") as f:
                self.assertEqual(set(json.load(f)["profiles"]), {"abc"})
        finally:
            shutil.rmtree(work, ignore_errors=True)


    def test_rotation_restore_and_uninstall_keep_user_data(self):
        """The profiles backup outlives mod-only sets; restores never overwrite an undo copy; uninstall deletes only .lnk."""
        scratch = os.environ.get("ARBOR_TEST_SCRATCH", "/root/scratch")
        work = tempfile.mkdtemp(prefix="arbor-app-test-", dir=scratch)
        try:
            app, profiles = self.make_app(work)
            dest = os.path.join(work, "installed")
            links = os.path.join(work, "links")
            os.makedirs(os.path.join(dest, "client-game", "mods"))
            os.makedirs(links)
            with open(os.path.join(dest, "client-game", "mods", "mine.jar"), "wb") as f:
                f.write(b"a mod")
            extra = "-Install -InstallTo '%s' -ShortcutDirs '%s'" % (self.winpath(dest), self.winpath(links))
            self.run_app(app, profiles, extra)
            sets = self.backup_sets(dest)
            self.assertEqual(len(sets), 1, sets)
            first = sets[0]
            self.assertTrue(os.path.exists(os.path.join(dest, "backups", first, "launcher_profiles.json")))
            # six newer sets with mods only (names sort after the first set, before any new one)
            for i in range(6):
                d = os.path.join(dest, "backups", "%s-m%d" % (first, i), "mods")
                os.makedirs(d)
                with open(os.path.join(d, "mine.jar"), "wb") as f:
                    f.write(b"a mod")
            self.run_app(app, profiles, extra)   # the profile is current: a mod-only set, then rotation
            sets = self.backup_sets(dest)
            self.assertIn(first, sets)            # the only set with the launcher list is kept
            self.assertEqual(len(sets), 6, sets)  # the newest five, plus that one
            # two restores: the first undo copy is not overwritten by the second
            self.run_app(app, profiles, "-RestoreBackup -InstallTo '%s'" % self.winpath(dest))
            with open(profiles + ".before-restore", "rb") as f:
                undo = f.read()
            self.run_app(app, profiles, "-RestoreBackup -InstallTo '%s'" % self.winpath(dest))
            with open(profiles + ".before-restore", "rb") as f:
                self.assertEqual(f.read(), undo)
            self.assertTrue([n for n in os.listdir(os.path.dirname(profiles)) if ".before-restore-" in n])
            newest = [n for n in sorted(self.backup_sets(dest), reverse=True)
                      if os.path.exists(os.path.join(dest, "backups", n, "launcher_profiles.json"))][0]
            with open(os.path.join(dest, "backups", newest, "launcher_profiles.json"), "rb") as f, open(profiles, "rb") as g:
                self.assertEqual(g.read(), f.read())   # the restore is the newest backup of the list, byte for byte
            # a damaged record that names a non-shortcut file: the uninstall leaves that file alone
            victim = os.path.join(work, "precious.txt")
            with open(victim, "w") as f:
                f.write("keep me")
            rec_path = os.path.join(dest, "install-record.json")
            with open(rec_path, encoding="utf-8-sig") as f:
                rec = json.load(f)
            rec["shortcuts"] = [self.winpath(victim), self.winpath(os.path.join(links, "Arbor.lnk"))]
            with open(rec_path, "w", encoding="utf-8") as f:
                json.dump(rec, f)
            self.run_app(app, profiles, "-Uninstall -InstallTo '%s' -ShortcutDirs '%s'" % (self.winpath(dest), self.winpath(links)))
            self.assertTrue(os.path.exists(victim))
            self.assertFalse(os.path.exists(os.path.join(links, "Arbor.lnk")))
        finally:
            shutil.rmtree(work, ignore_errors=True)


if __name__ == "__main__":
    unittest.main()
