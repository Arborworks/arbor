#!/usr/bin/env python3
"""Prints the exact JVM argument for the official Minecraft Launcher's installation settings.

    python arbor-launcher-args.py "C:\\Users\\Me\\Arbor 0.2.0"            (Windows paths are detected)
    python arbor-launcher-args.py /home/me/arbor --game-dir /home/me/.minecraft
    python arbor-launcher-args.py INSTALL_FOLDER [--game-dir DIR] [--os windows|posix] [--raw]

INSTALL_FOLDER is where arbor-agent.jar and arbor-bridge.jar are (the unzipped distribution). The
mods folder is <game dir>/mods; the game dir defaults to <INSTALL_FOLDER>/client-game (set it as
the installation's "Game directory" so nothing touches your normal .minecraft). Arbor writes its
config/ and arbor-data/ next to that mods folder.

Output: one line, to paste into "JVM arguments" (More options). A value with spaces is wrapped in
double quotes the way the launcher's argument splitter expects; --raw prints the bare value (what
the JVM receives; the test harness uses it). Nothing is written or edited: launcher_profiles.json
is never touched. Standard library only.
"""
import argparse
import ntpath
import posixpath
import re
import sys


def detect_style(path):
    """'windows' for C:\\... , \\\\server\\... or a path with backslashes and no slash; else 'posix'."""
    if re.match(r"^[A-Za-z]:[\\/]", path) or path.startswith("\\\\") or ("\\" in path and "/" not in path):
        return "windows"
    return "posix"


def agent_value(install, game_dir=None, style=None):
    """The bare -javaagent value (no launcher quoting): -javaagent:<jar>=<mods dir>."""
    style = style or detect_style(install)
    p = ntpath if style == "windows" else posixpath
    install = install.rstrip("\\/") or install
    jar = p.join(install, "arbor-agent.jar")
    mods = p.join((game_dir or p.join(install, "client-game")).rstrip("\\/"), "mods")
    for what, v in (("agent jar", jar), ("mods folder", mods)):
        if '"' in v or "\n" in v:
            raise ValueError(f"the {what} path contains a quote or newline: {v!r}")
    if "=" in jar:
        raise ValueError("the install folder path contains '=', which the JVM reads as the end of the agent path: " + jar)
    return f"-javaagent:{jar}={mods}", jar, mods


def launcher_quote(value):
    """Wraps the value in double quotes when it has whitespace (the whole token, like a shell would)."""
    return f'"{value}"' if re.search(r"\s", value) else value


def split_launcher_args(line):
    """Splits a JVM-arguments line the way the launcher is documented to: on spaces, double quotes group."""
    out, cur, in_q, started = [], [], False, False
    for ch in line:
        if ch == '"':
            in_q, started = not in_q, True
        elif ch.isspace() and not in_q:
            if started:
                out.append("".join(cur))
                cur, started = [], False
        else:
            cur.append(ch)
            started = True
    if in_q:
        raise ValueError("unbalanced quote")
    if started:
        out.append("".join(cur))
    return out


def main(argv):
    ap = argparse.ArgumentParser(description=__doc__.split("\n")[0])
    ap.add_argument("install", help="folder holding arbor-agent.jar (the unzipped distribution)")
    ap.add_argument("--game-dir", help="the installation's game directory (default <install>/client-game)")
    ap.add_argument("--os", choices=("windows", "posix"), help="path style (default: guessed from the path)")
    ap.add_argument("--raw", action="store_true", help="print the bare value, without launcher quoting")
    a = ap.parse_args(argv)
    try:
        value, jar, mods = agent_value(a.install, a.game_dir, a.os)
    except ValueError as e:
        print("arbor-launcher-args: " + str(e), file=sys.stderr)
        return 2
    print(value if a.raw else launcher_quote(value))
    if re.search(r"\s", value):
        print("note: the path has a space. Arbor handles that (proven on Linux), but a path without spaces,\n"
              "      such as C:\\Arbor, is the safest choice with the launcher's argument box.", file=sys.stderr)
    print(f"mods folder (create it, put client mods in it): {mods}", file=sys.stderr)
    print(f"arbor-bridge.jar must sit next to {jar}", file=sys.stderr)
    return 0


if __name__ == "__main__":
    sys.exit(main(sys.argv[1:]))
