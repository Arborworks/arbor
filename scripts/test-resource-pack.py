"""Test-only resource pack for the virtual-item proofs (docs/registries-phase0.md): builds a tiny pack and
serves it over loopback HTTP, so a server can push it (server.properties resource-pack settings).

    python3 -I test-resource-pack.py build OUT.zip      # writes the pack, prints its sha1
    python3 -I test-resource-pack.py serve OUT.zip PORT # serves it at http://127.0.0.1:PORT/pack.zip until killed

The pack gives the example mod's item (hello-arbor:ruby) a model: assets/hello-arbor/items/ruby.json (an
item definition, the same shape as the game's own assets/minecraft/items/emerald.json), the model
assets/hello-arbor/models/item/ruby.json (parent minecraft:item/generated, like the game's emerald model)
and a 16x16 red gem texture generated here (no outside art; released as CC0 with this repo's code).
pack.mcmeta has the same `pack` layout as the game's bundled data packs (description, min_format,
max_format) with the resource pack format 97 from version.json; UNVERIFIED until a real client loads it.
The zip is byte-for-byte reproducible (fixed timestamps), so its sha1 is stable.

Loopback only (127.0.0.1): this serves a test file to the test bot, nothing else.
"""
import hashlib
import http.server
import json
import struct
import sys
import zipfile
import zlib

GEM = [
    "................",
    ".....rrrrrr.....",
    "....rRRRRRRr....",
    "...rRRwwRRRRr...",
    "..rRRwRRRRRRRr..",
    ".rRRRRRRRRRRRRr.",
    ".rRRRRRRRRRRRRr.",
    "..rRRRRRRRRRRr..",
    "...rRRRRRRRRr...",
    "....rRRRRRRr....",
    ".....rRRRRr.....",
    "......rRRr......",
    ".......rr.......",
    "................",
    "................",
    "................",
]
COLORS = {".": (0, 0, 0, 0), "r": (110, 0, 20, 255), "R": (220, 30, 60, 255), "w": (255, 190, 200, 255)}


BLUE = dict(COLORS, r=(10, 30, 110, 255), R=(40, 90, 230, 255), w=(190, 210, 255, 255))   # hello-registry:gem


MARBLE = [
    "oooooooooooooooo",
    "oOOOOOOOwOOOOOOo",
    "oOOOOOOwOOOOOOOo",
    "oOOOOOOOOOOwOOOo",
    "oOOwOOOOOOwOOOOo",
    "oOOOwOOOOOOOOOOo",
    "oOOOOOOOOOOOOwOo",
    "oOOOOOOwOOOOOOOo",
    "oOwOOOOOOOOOOOOo",
    "oOOOOOOOOwOOOOOo",
    "oOOOOOOOwOOOOOOo",
    "oOOOwOOOOOOOOOOo",
    "oOOOOOOOOOOwOOOo",
    "oOwOOOOOOOOOOOOo",
    "oOOOOOOOOOOOOOOo",
    "oooooooooooooooo",
]
ORANGE = {"o": (180, 80, 10, 255), "O": (235, 125, 20, 255), "w": (255, 200, 120, 255)}   # hello-registry:marble


def png(rows, colors=COLORS):
    """A minimal RGBA PNG (8 bit, no interlace) from rows of color keys."""
    raw = b"".join(b"\x00" + b"".join(bytes(colors[ch]) for ch in row) for row in rows)

    def chunk(kind, data):
        body = kind + data
        return struct.pack(">I", len(data)) + body + struct.pack(">I", zlib.crc32(body))

    header = struct.pack(">IIBBBBB", len(rows[0]), len(rows), 8, 6, 0, 0, 0)
    return b"\x89PNG\r\n\x1a\n" + chunk(b"IHDR", header) + chunk(b"IDAT", zlib.compress(raw, 9)) + chunk(b"IEND", b"")


def files():
    return {
        "pack.mcmeta": json.dumps({"pack": {"description": "Arbor test pack", "min_format": 97, "max_format": 97}}, indent=2),
        "assets/hello-arbor/items/ruby.json": json.dumps(
            {"model": {"type": "minecraft:model", "model": "hello-arbor:item/ruby"}}, indent=2),
        "assets/hello-arbor/models/item/ruby.json": json.dumps(
            {"parent": "minecraft:item/generated", "textures": {"layer0": "hello-arbor:item/ruby"}}, indent=2),
        "assets/hello-arbor/textures/item/ruby.png": png(GEM),
        # the really registered item of the hello-registry example mod (docs/registries-phase0.md, phase 3)
        "assets/hello-registry/items/gem.json": json.dumps(
            {"model": {"type": "minecraft:model", "model": "hello-registry:item/gem"}}, indent=2),
        "assets/hello-registry/models/item/gem.json": json.dumps(
            {"parent": "minecraft:item/generated", "textures": {"layer0": "hello-registry:item/gem"}}, indent=2),
        "assets/hello-registry/textures/item/gem.png": png(GEM, BLUE),
        # the really registered block (EXPERIMENTAL, docs/registries-phase0.md "Phase 0 for blocks"): state, model, item
        "assets/hello-registry/blockstates/marble.json": json.dumps(
            {"variants": {"": {"model": "hello-registry:block/marble"}}}, indent=2),
        "assets/hello-registry/models/block/marble.json": json.dumps(
            {"parent": "minecraft:block/cube_all", "textures": {"all": "hello-registry:block/marble"}}, indent=2),
        "assets/hello-registry/textures/block/marble.png": png(MARBLE, ORANGE),
        "assets/hello-registry/items/marble.json": json.dumps(
            {"model": {"type": "minecraft:model", "model": "hello-registry:block/marble"}}, indent=2),
    }


def build(out):
    with zipfile.ZipFile(out, "w", zipfile.ZIP_DEFLATED) as z:
        for name, data in sorted(files().items()):
            info = zipfile.ZipInfo(name, date_time=(1980, 2, 1, 0, 0, 0))
            info.compress_type = zipfile.ZIP_DEFLATED
            z.writestr(info, data if isinstance(data, bytes) else data.encode())
    with open(out, "rb") as f:
        print(hashlib.sha1(f.read()).hexdigest())


def serve(path, port):
    with open(path, "rb") as f:
        body = f.read()

    class Handler(http.server.BaseHTTPRequestHandler):
        def do_GET(self):
            if self.path != "/pack.zip":
                self.send_error(404)
                return
            self.send_response(200)
            self.send_header("Content-Type", "application/zip")
            self.send_header("Content-Length", str(len(body)))
            self.end_headers()
            self.wfile.write(body)
            print("served /pack.zip (%d bytes)" % len(body), flush=True)

        def log_message(self, *args):
            pass

    http.server.ThreadingHTTPServer(("127.0.0.1", port), Handler).serve_forever()


if __name__ == "__main__":
    if len(sys.argv) == 3 and sys.argv[1] == "build":
        build(sys.argv[2])
    elif len(sys.argv) == 4 and sys.argv[1] == "serve":
        serve(sys.argv[2], int(sys.argv[3]))
    else:
        sys.exit(__doc__)
