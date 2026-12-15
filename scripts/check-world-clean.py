#!/usr/bin/env python3
"""Fails if a saved world holds a text_display entity (or the word text_display anywhere in its saved data).

Holograms are packets only, so a world that ran with them must look as if they never existed. Reads every
chunk of every region, entities and poi file (zlib, gzip or uncompressed chunks; the game's default is zlib) and
every .dat file (gzip NBT), and looks for the entity id. Prints what it scanned, so an empty scan is not a pass.

    python3 -I scripts/check-world-clean.py <world folder> [--chunks-only] [needle ...]
"""
import gzip
import os
import struct
import sys
import zlib


def chunks(path):
    with open(path, "rb") as f:
        raw = f.read()
    if len(raw) < 8192:
        return
    for i in range(1024):
        (entry,) = struct.unpack(">I", raw[i * 4:i * 4 + 4])
        offset, count = entry >> 8, entry & 0xFF
        if offset == 0 or count == 0:
            continue
        start = offset * 4096
        (length,) = struct.unpack(">I", raw[start:start + 4])
        kind = raw[start + 4]
        body = raw[start + 5:start + 4 + length]
        if kind == 1:
            yield gzip.decompress(body)
        elif kind == 2:
            yield zlib.decompress(body)
        elif kind == 3:
            yield body
        else:
            raise SystemExit("unsupported chunk compression %d in %s" % (kind, path))


def main():
    world = sys.argv[1]
    args = sys.argv[2:]
    chunks_only = "--chunks-only" in args   # skip level.dat and other .dat files (they name enabled data packs such as arbor/<mod>)
    needles = [n.encode() for n in args if n != "--chunks-only"] or [b"text_display"]
    n_chunks = n_files = bad = 0
    for root, _, files in os.walk(world):
        for name in files:
            path = os.path.join(root, name)
            if name.endswith(".mca"):
                for data in chunks(path):
                    n_chunks += 1
                    if any(n in data for n in needles):
                        print("FOUND in a chunk of", path)
                        bad += 1
            elif name.endswith((".dat", ".dat_old")) and not chunks_only:
                try:
                    data = gzip.open(path).read()
                except OSError:
                    continue
                n_files += 1
                if any(n in data for n in needles):
                    print("FOUND in", path)
                    bad += 1
    print("world check: %d chunk(s) and %d data file(s) scanned for %s, %d hold it"
          % (n_chunks, n_files, ",".join(n.decode() for n in needles), bad))
    if n_chunks == 0 or (n_files == 0 and not chunks_only):
        print("FAIL: nothing was scanned")
        return 1
    return 1 if bad else 0


if __name__ == "__main__":
    sys.exit(main())
