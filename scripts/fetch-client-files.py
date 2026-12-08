"""Downloads what the official 26.3 client needs to run on Linux, next to the files check.sh already reads:
the Linux native-library jars and the game assets (sounds, textures, language files), exactly as listed
in Mojang's version JSON and asset index, each checked against its published sha1.

Nothing goes in this repo: everything lands under ARBOR_DL (default /root/scratch/arbor-dl):
  client/libs/<jar>                 libraries the version JSON allows on Linux (incl. natives-linux)
  assets/indexes/<id>.json          the asset index
  assets/objects/<xx>/<sha1>        the assets
Already present files with the right sha1 are skipped, so it is safe to run again.

Usage: python3 -I fetch-client-files.py [ARBOR_DL]
"""
import concurrent.futures, hashlib, json, os, sys, urllib.request

DL = sys.argv[1] if len(sys.argv) > 1 else os.environ.get("ARBOR_DL", "/root/scratch/arbor-dl")
VERSION_JSON = os.path.join(DL, "26.3.json")
ALLOWED_HOSTS = ("https://libraries.minecraft.net/", "https://piston-meta.mojang.com/",
                 "https://piston-data.mojang.com/", "https://resources.download.minecraft.net/")


def sha1_of(path):
    h = hashlib.sha1()
    with open(path, "rb") as f:
        for chunk in iter(lambda: f.read(1 << 20), b""):
            h.update(chunk)
    return h.hexdigest()


def fetch(url, sha1, dest):
    """Downloads url to dest unless dest already has sha1. Returns True if it downloaded."""
    if not url.startswith(ALLOWED_HOSTS):
        raise SystemExit("refusing a non-Mojang URL: " + url)
    if os.path.exists(dest) and sha1_of(dest) == sha1:
        return False
    os.makedirs(os.path.dirname(dest), exist_ok=True)
    tmp = dest + ".part"
    with urllib.request.urlopen(url, timeout=60) as r, open(tmp, "wb") as f:
        while True:
            chunk = r.read(1 << 20)
            if not chunk:
                break
            f.write(chunk)
    got = sha1_of(tmp)
    if got != sha1:
        os.remove(tmp)
        raise SystemExit("sha1 mismatch for %s: %s != %s" % (url, got, sha1))
    os.replace(tmp, dest)
    return True


def allowed_on_linux(lib):
    """Mojang's library rules: the last matching rule wins; no rules means allowed."""
    rules = lib.get("rules")
    if not rules:
        return True
    allowed = False
    for rule in rules:
        os_rule = rule.get("os", {})
        if not os_rule or os_rule.get("name") in (None, "linux"):
            allowed = rule["action"] == "allow"
    return allowed


def main():
    with open(VERSION_JSON) as f:
        version = json.load(f)
    jobs = []
    for lib in version["libraries"]:
        art = lib.get("downloads", {}).get("artifact")
        if art and allowed_on_linux(lib):
            jobs.append((art["url"], art["sha1"], os.path.join(DL, "client/libs", os.path.basename(art["path"]))))
    index = version["assetIndex"]
    index_path = os.path.join(DL, "assets/indexes", index["id"] + ".json")
    fetch(index["url"], index["sha1"], index_path)
    with open(index_path) as f:
        objects = json.load(f)["objects"]
    for obj in objects.values():
        h = obj["hash"]
        jobs.append(("https://resources.download.minecraft.net/%s/%s" % (h[:2], h), h,
                     os.path.join(DL, "assets/objects", h[:2], h)))
    done = new = 0
    with concurrent.futures.ThreadPoolExecutor(max_workers=16) as pool:
        for downloaded in pool.map(lambda j: fetch(*j), jobs):
            done += 1
            new += downloaded
            if done % 500 == 0:
                print("fetch-client-files: %d/%d" % (done, len(jobs)), flush=True)
    print("fetch-client-files: OK, %d files checked, %d downloaded, asset index %s" % (len(jobs), new, index["id"]))


if __name__ == "__main__":
    main()
