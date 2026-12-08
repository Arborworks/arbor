#!/usr/bin/env python3
"""Read-only: list, per saved chunk of a world, its status and every section's block palette (names only).
Used by scripts/measure-unknown-block.sh to see what a save really holds. Anvil region format and NBT as
documented by the format itself; reads files, never writes. Usage: dump-sections.py <world folder>"""
import glob, os, struct, sys, zlib


def read_nbt(buf):
    pos = 0

    def u(fmt, n):
        nonlocal pos
        v = struct.unpack_from(fmt, buf, pos)[0]
        pos += n
        return v

    def string():
        nonlocal pos
        n = u('>H', 2)
        s = buf[pos:pos + n].decode('utf-8', 'replace')
        pos += n
        return s

    def payload(t):
        nonlocal pos
        if t == 1: return u('>b', 1)
        if t == 2: return u('>h', 2)
        if t == 3: return u('>i', 4)
        if t == 4: return u('>q', 8)
        if t == 5: return u('>f', 4)
        if t == 6: return u('>d', 8)
        if t == 7:
            n = u('>i', 4); pos += n; return '<bytes %d>' % n
        if t == 8: return string()
        if t == 9:
            it = u('>b', 1); n = u('>i', 4)
            return [payload(it) for _ in range(n)]
        if t == 10:
            d = {}
            while True:
                it = u('>b', 1)
                if it == 0: return d
                name = string()
                d[name] = payload(it)
        if t == 11:
            n = u('>i', 4); pos += 4 * n; return '<ints %d>' % n
        if t == 12:
            n = u('>i', 4); pos += 8 * n; return '<longs %d>' % n
        raise ValueError('tag %d' % t)

    t = u('>b', 1)
    string()
    return payload(t)


def main(world):
    for dim, sub in (('overworld', 'region'),):
        for f in sorted(glob.glob(os.path.join(world, 'dimensions', 'minecraft', 'overworld', sub, 'r.*.mca'))):
            data = open(f, 'rb').read()
            for i in range(1024):
                off = struct.unpack_from('>I', data, i * 4)[0]
                if off == 0:
                    continue
                start = (off >> 8) * 4096
                length, comp = struct.unpack_from('>IB', data, start)
                raw = data[start + 5:start + 4 + length]
                nbt = read_nbt(zlib.decompress(raw) if comp == 2 else raw)
                cx, cz = nbt.get('xPos'), nbt.get('zPos')
                print('chunk %s,%s status=%s' % (cx, cz, nbt.get('Status')))
                for s in sorted(nbt.get('sections', []), key=lambda s: s.get('Y', 0)):
                    pal = [p if isinstance(p, str) else p.get('Name') for p in s.get('block_states', {}).get('palette', [])]
                    if pal != ['minecraft:air']:
                        print('  section %s: %s' % (s.get('Y'), pal))


main(sys.argv[1])
