"""Writes a test pack the way Arborworks/pack does (docs/pack-format.md): arbor-pack.json, arbor-pack.lock.json, mods/,
and with --site a published feed (latest.json, the lock and the jars named by sha256). Standard library only.

  python3 -I scripts/make-test-pack.py <out dir> <jar> [<jar> ...] [--site <site dir>] [--base-url <url>]

The fingerprint is computed here independently of the agent (docs/mod-set-sync.md, section 2).
"""
import hashlib
import json
import os
import shutil
import sys
import zipfile


def entry(path):
    props = dict(l.split("=", 1) for l in zipfile.ZipFile(path).read("arbor-mod.properties").decode().splitlines() if "=" in l)
    data = open(path, "rb").read()
    return {"id": props["id"], "version": props.get("version", "unknown"), "sha256": hashlib.sha256(data).hexdigest(),
            "size": len(data)}


def fingerprint(entries):
    text = "arbor-fp1" + "".join("\n%s %s %s" % (e["id"], e["version"], e["sha256"]) for e in sorted(entries, key=lambda e: (e["id"], e["version"], e["sha256"])))
    return hashlib.sha256(text.encode()).hexdigest()[:12]


def main(argv):
    args = argv[1:]
    site = base = None
    if "--site" in args:
        i = args.index("--site"); site = args[i + 1]; del args[i:i + 2]
    if "--base-url" in args:
        i = args.index("--base-url"); base = args[i + 1]; del args[i:i + 2]
    out, jars = args[0], args[1:]
    os.makedirs(os.path.join(out, "mods"), exist_ok=True)
    mods = []
    for jar in jars:
        e = entry(jar)
        e["file"] = "mods/" + os.path.basename(jar)
        shutil.copy(jar, os.path.join(out, e["file"]))
        mods.append(e)
    mods.sort(key=lambda e: e["id"])
    head = {"pack": "smp", "version": "1.0.0", "minecraft": "26.3", "arbor": "0.8.0"}
    pack = dict(format="arbor-pack/1", **head, client=[{"id": e["id"], "version": e["version"], "file": e["file"]} for e in mods], server=[])
    fp = fingerprint(mods)
    lock = dict(format="arbor-pack-lock/1", **head, client=mods, client_fingerprint=fp, server=[], server_fingerprint=fingerprint([]))
    json.dump(pack, open(os.path.join(out, "arbor-pack.json"), "w"), indent=2)
    json.dump(lock, open(os.path.join(out, "arbor-pack.lock.json"), "w"), indent=2)
    if site:
        os.makedirs(os.path.join(site, "mods"), exist_ok=True)
        feed_mods = []
        for e in mods:
            name = "mods/%s.jar" % e["sha256"]
            shutil.copy(os.path.join(out, e["file"]), os.path.join(site, name))
            feed_mods.append({"id": e["id"], "version": e["version"], "sha256": e["sha256"], "size": e["size"],
                              "url": (base.rstrip("/") + "/" + name) if base else name})
        feed = dict(format="arbor-feed/1", **head, fingerprint=fp, whatsnew="", published="2026-12-13T00:00:00Z", mods=feed_mods)
        json.dump(feed, open(os.path.join(site, "latest.json"), "w"), indent=2)
    print(fp)


main(sys.argv)
