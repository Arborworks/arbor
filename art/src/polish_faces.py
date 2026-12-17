"""Overhead (face 4) and forest-floor (face 5) panorama faces. CC0, procedural.
make(strip_uint8_256x1024) -> (up_img, down_img) as 256x256 PIL images (internal res)."""
import os, sys, numpy as np
from PIL import Image
from common import *
import scene
S = 256
HERO_X = 190   # hero tree x on face 0

def solid_mask(a):
    r, g, b = [a[..., i].astype(int) for i in range(3)]
    return ((g >= b + 6) & (g >= r - 2)) | ((r + g + b) < 230)

def snap(a, pal):
    d = ((a[:, :, None, :] - pal[None, None]) ** 2).sum(-1)
    return pal[d.argmin(-1)].astype(np.uint8)

def erode_depth(m, k=4):
    depth = np.zeros(m.shape, int); cur = m.copy()
    for _ in range(k):
        p = np.pad(cur, 1, mode='edge')
        cur = cur & p[:-2, 1:-1] & p[2:, 1:-1] & p[1:-1, :-2] & p[1:-1, 2:]
        depth += cur
    return depth

def palette(strip):
    u = np.unique(strip.reshape(-1, 3), axis=0).astype(float)
    extra = ['#16301f', '#234a2c', '#35693a', '#538f44', '#82b24e', '#c3d466',
             '#1f150f', '#3a2519', '#5e3f27', '#835a35', '#a87a45', '#cf9f60',
             '#2a1f16', '#3a2a1c', '#4d3a24', '#5a4430',
             '#c8553a', '#f0dcc0', '#e8d6b4', '#1a1210', '#a63f2c',
             '#244f2c', '#2f6a34', '#4f9a3c', '#86c85a',
             '#c8641f', '#efa13c', '#7a2f12', '#d9c24a',
             '#7fb6b4', '#6aa3ae', '#8fc3bb', '#9bc7c0', '#f3cfa6', '#ffd9a0', '#5d8fb3', '#7aa9c0']
    return np.concatenate([u, np.array([hexc(c) for c in extra])])

def sky_profile(strip):
    sol = solid_mask(strip[:24]); prof = np.zeros((1024, 3)); W = 1024
    colsum = np.zeros((1024, 3)); cnt = np.zeros(1024)
    for x in range(W):
        m = ~sol[:, x]
        if m.any(): colsum[x] = strip[:24, x][m].astype(float).mean(0); cnt[x] = 1
    for x in range(W):
        idx = [(x + k) % W for k in range(-20, 21)]
        c = cnt[idx].sum()
        prof[x] = (colsum[idx].sum(0) / c) if c else hexc('#5d8fb3')
    return prof, sol

def build_up(strip):
    rng = np.random.RandomState(41)
    prof, sol = sky_profile(strip)
    Xs, Ys = np.meshgrid(np.arange(S), np.arange(S))
    dists = [S - 1 - Ys, S - 1 - Xs, Ys, Xs]
    tt = [Xs, S - 1 - Ys, S - 1 - Xs, Ys]
    stack = np.stack(dists); which = stack.argmin(0); d = stack.min(0)
    t = np.take_along_axis(np.stack(tt), which[None], 0)[0]; sx = which * S + t
    num = 0; den = 0
    for e in range(4):
        w = 1 / (dists[e] + 10.0) ** 2
        num = num + w[..., None] * prof[e * S + tt[e]]; den = den + w
    edge_c = num / den[..., None]
    base = lerp(edge_c, hexc('#7fb6b4'), (sstep((d - 10) / 110.0) * 0.85)[..., None])
    glow = np.exp(-((Xs - 255) / 95.0) ** 2 - ((Ys - 41) / 75.0) ** 2)
    base = lerp(base, hexc('#ffd9a0'), (glow * 0.4 * sstep(d / 40.0))[..., None])
    cm = pnoise(S, S, 64, 16, rng) * 0.7 + pnoise(S, S, 32, 8, rng) * 0.3
    base = lerp(base, hexc('#f3cfa6'), (np.clip((cm - 0.56) * 5, 0, 1) * 0.4 * sstep((d - 30) / 40.0))[..., None])
    dd = np.minimum(d, 23)
    srow = strip[dd, sx].astype(float); ssol = sol[dd, sx]; near = d < 24
    out = np.where((near & ssol)[..., None], srow,
                   np.where(near[..., None], lerp(srow, base, sstep((d - 14) / 10.0)[..., None]), base))
    # hand-shaped canopy ring: blobs seeded from the side faces' treetop depth
    p = np.zeros(1024, int)
    for x in range(1024):
        n = 0
        while n < 24 and sol[n, x]: n += 1
        p[x] = n
    HF = pnoise(512, S, 4, 4, rng) * 0.6 + pnoise(512, S, 2, 2, rng) * 0.4
    L = Layer(512, S); OFF = 128
    def put(x, y, r): L.blob(x + OFF, y, r, r * 0.88, 0.5, nz=0.9, noise=HF)
    for e in range(4):
        for tpos in range(0, S, 5):
            pm = p[e * S + tpos:e * S + tpos + 5].max()
            if pm < 3: continue
            dc = pm * 0.7 + rng.uniform(2, 6); r = 5 + 0.35 * pm + rng.uniform(0, 5)
            pos = [(tpos, S - 1 - dc), (S - 1 - dc, S - 1 - tpos), (S - 1 - tpos, dc), (dc, tpos)][e]
            put(pos[0], pos[1], r)
            if pm >= 20 and rng.rand() < 0.7:
                dc2 = pm + rng.uniform(2, 15); r2 = 9 + rng.uniform(0, 10)
                pos = [(tpos, S - 1 - dc2), (S - 1 - dc2, S - 1 - tpos), (S - 1 - tpos, dc2), (dc2, tpos)][e]
                put(pos[0], pos[1], r2)
    for cx, cy in [(14, 14), (S - 15, 14), (14, S - 15), (S - 15, S - 15)]:
        for k in range(3): put(cx + rng.uniform(-7, 7), cy + rng.uniform(-7, 7), rng.uniform(11, 17))
    M = L.m[:, OFF:OFF + S] & (d >= 3)
    solid_out = M | (near & ssol)
    depth = erode_depth(solid_out, 4)
    CLn = pnoise(S, S, 4, 4, rng)
    lv = np.array([0.72, 0.56, 0.46, 0.38, 0.30])[depth] + (CLn - 0.5) * 0.35
    lv = np.where((HF[:, OFF:OFF + S] > 0.8) & (depth > 0), lv + 0.2, lv)
    leaf = [hexc(c) for c in ['#16301f', '#234a2c', '#35693a', '#538f44', '#82b24e', '#c3d466']]
    bc = ramp_col(np.clip(lv, 0, .999), leaf)
    wsrc = (np.clip(1 - d / 30.0, 0, 1) * 0.85 * ssol * near)[..., None]
    bc = lerp(bc, srow, wsrc)
    out = np.where(M[..., None], bc, out)
    out = out + np.where(solid_out, 0, 1)[..., None] * (bayer(S, S) * 7)[..., None]
    return out

def lay(img, x, y, c):
    if 0 <= x < S and 0 <= y < S: img[y, x] = hexc(c) if isinstance(c, str) else c

def build_down(strip):
    rng = np.random.RandomState(51)
    Xs, Ys = np.meshgrid(np.arange(S), np.arange(S))
    CLn = pnoise(S, S, 4, 4, rng)
    tex = scene.meadow_color(S, S, rng, CLn, 1e9)
    dT, dR, dB, dL = Ys, S - 1 - Xs, S - 1 - Ys, Xs
    d = np.minimum.reduce([dT, dR, dB, dL])
    srcs = [(dT, Xs, 0), (dR, Ys, 1), (dB, S - 1 - Xs, 2), (dL, S - 1 - Ys, 3)]
    num = np.zeros((S, S, 3)); den = np.zeros((S, S))
    for dist, tp, k in srcs:
        w = np.clip(1 - dist / 30.0, 0, 1) ** 1.5
        src = strip[255 - np.minimum(dist, 30), k * S + tp].astype(float)
        num += w[..., None] * src; den += w
    img = lerp(tex, num / np.maximum(den, 1e-6)[..., None], np.clip(den, 0, 1)[..., None])
    # soil + moss around the hero tree's base (edge touching face 0)
    dist0 = np.sqrt((Xs - HERO_X) ** 2 + (Ys + 6.0) ** 2)
    soilm = (dist0 < 60 + (pnoise(S, S, 8, 8, rng) - 0.5) * 30) & (d >= 8)
    sl = 0.4 + (CLn - 0.5) * 0.7 + 0.3 * (1 - dist0 / 75)
    soil = ramp_col(np.clip(sl, 0, .999), [hexc(c) for c in ['#2a1f16', '#3a2a1c', '#4d3a24', '#5a4430']])
    img = np.where(soilm[..., None], soil, img)
    moss = (pnoise(S, S, 16, 16, rng) > 0.64) & (d >= 12) & ~soilm
    img = np.where(moss[..., None], ramp_col(np.clip(0.3 + (CLn - 0.5) * 0.8, 0, .999), [hexc(c) for c in ['#244f2c', '#2f6a34', '#3d7f3a']]), img)
    # roots radiating from the tree base
    R = Layer(S, S)
    def root(x0, y0, ang, length, r0, depth=0):
        x, y = x0, y0; phi = rng.uniform(0, 6.28); s = 0.0
        branches = []
        while s < length:
            a = np.radians(ang * (1 + 0.3 * s / length) + 16 * np.sin(s / 17.0 + phi))
            x += np.sin(a) * 1.5; y += np.cos(a) * 1.5; s += 1.5
            r = max(1.2, r0 * max(0.0, 1 - s / length) ** 0.8 + 0.8)
            R.blob(x, y, r, r, 0.62, 0.15, 0.5, 0.25, None)
            if depth == 0 and 0.3 < s / length < 0.7 and rng.rand() < 0.06: branches.append((x, y, ang))
        for bx, by, ba in branches[:2]:
            root(bx, by, ba + rng.choice([-38, 38]), length * 0.45, r0 * 0.4, 1)
    for ang, off in [(-74, -32), (-48, -20), (-24, -9), (-3, 0), (18, 8), (40, 18), (66, 30), (86, 38)]:
        root(HERO_X + off, -3, ang, rng.uniform(70, 125) * (1 - abs(ang) / 260), 8.0)
    rm = R.m & (d >= 3) & (Ys >= 2)
    lv = R.l * 0.78 - 0.04 + (CLn - 0.5) * 0.25
    bark = [hexc(c) for c in ['#1f150f', '#3a2519', '#5e3f27', '#835a35', '#a87a45', '#cf9f60']]
    rc = ramp_col(np.clip(lv, 0, .999), bark)
    mm = (pnoise(S, S, 8, 8, rng) > 0.5) & (lv > 0.42)
    rc = np.where(mm[..., None], ramp_col(np.clip(lv, 0, .999), [hexc(c) for c in ['#1c3d22', '#244f2c', '#2f6a34', '#3d7f3a']]), rc)
    p = np.pad(rm, 1); ol = np.zeros_like(rm)
    for dy in (-1, 0, 1):
        for dx in (-1, 0, 1): ol |= p[1 + dy:1 + dy + S, 1 + dx:1 + dx + S]
    ol &= ~rm & (d >= 3) & (Ys >= 2)
    img = np.where(ol[..., None], hexc('#16100c'), img)
    img = np.where(rm[..., None], rc, img)
    # ferns (seen from above, fronds radiate)
    fern_cols = ['#244f2c', '#2f6a34', '#4f9a3c', '#86c85a']
    fx = [(48, 70), (70, 190), (130, 215), (215, 175), (35, 130), (160, 150), (225, 60), (110, 120), (200, 120)]
    for (x, y) in fx:
        nfr = rng.randint(6, 9)
        for k in range(nfr):
            a0 = 6.283 * k / nfr + rng.uniform(-0.3, 0.3); Lf = rng.randint(9, 15); curve = rng.uniform(-0.06, 0.06)
            for s in range(1, Lf):
                a = a0 + curve * s
                px_, py_ = x + np.cos(a) * s, y + np.sin(a) * s
                if d[int(np.clip(py_, 0, 255)), int(np.clip(px_, 0, 255))] < 10: break
                lay(img, int(round(px_)), int(round(py_)), fern_cols[0])
                if s % 2 == 0:
                    ln = max(1, int(3 * (1 - s / Lf) + 1.5))
                    for sg in (-1, 1):
                        for i in range(1, ln + 1):
                            qx = int(round(px_ + np.cos(a + 1.57 * sg) * i)); qy = int(round(py_ + np.sin(a + 1.57 * sg) * i))
                            if d[int(np.clip(qy, 0, 255)), int(np.clip(qx, 0, 255))] < 10: continue
                            lit = np.cos(a + 1.57 * sg - 3.93)
                            lay(img, qx, qy, fern_cols[1 + (1 if lit > -0.3 else 0) + (1 if lit > 0.5 and i == ln else 0)])
    # mushrooms
    cap = ['..CCC..', '.CCCCC.', 'CCCCCCC']
    mush = np.zeros((S, S), bool); mcol = np.zeros((S, S, 3))
    spots = [(150, 40), (158, 46), (228, 90), (78, 52), (72, 58), (40, 170), (185, 205), (120, 165)]
    for (mx, my) in spots:
        if d[my, mx] < 14: continue
        for j, row in enumerate(cap):
            for i, ch in enumerate(row):
                if ch == 'C':
                    yy, xx = my - 3 + j, mx - 3 + i
                    mush[yy, xx] = True; mcol[yy, xx] = hexc('#a63f2c') if j == 2 else hexc('#c8553a')
        for (i, j) in [(1, 1), (4, 1), (3, 2)]:
            mcol[my - 3 + j, mx - 3 + i] = hexc('#f0dcc0')
        for j in range(0, 3):
            mush[my + j, mx - 1:mx + 1] = True; mcol[my + j, mx - 1:mx + 1] = hexc('#e8d6b4')
    p = np.pad(mush, 1); mo = np.zeros_like(mush)
    for dy in (-1, 0, 1):
        for dx in (-1, 0, 1): mo |= p[1 + dy:1 + dy + S, 1 + dx:1 + dx + S]
    img = np.where((mo & ~mush)[..., None], hexc('#1a1210'), img)
    img = np.where(mush[..., None], mcol, img)
    # fallen leaves
    lc = ['#c8641f', '#efa13c', '#7a2f12', '#d9c24a', '#4f9a3c', '#2f6a34', '#86c85a', '#835a35']
    for i in range(120):
        x, y = rng.randint(4, S - 4), rng.randint(4, S - 4)
        if d[y, x] < 6: continue
        c = lc[rng.randint(0, 8) if rng.rand() < 0.45 else rng.randint(4, 7)]
        fl = rng.choice([-1, 1])
        lay(img, x, y, c); lay(img, x + 1, y, c); lay(img, x + fl, y + 1, c)
        if rng.rand() < 0.4: lay(img, x - 1, y, '#3a2519')
    return img

def make(strip):
    pal = palette(strip)
    u = Image.fromarray(snap(build_up(strip), pal)); dn = Image.fromarray(snap(build_down(strip), pal))
    return u, dn

def atomic_save(img, name):
    tmp = f'{OUT}/.{name}.tmp.png'; img.save(tmp); os.replace(tmp, f'{OUT}/{name}')

if __name__ == '__main__':
    strip = np.concatenate([np.array(Image.open(f'{OUT}/panorama_{i}.png').convert('RGB'))[::4, ::4] for i in range(4)], 1)
    u, dn = make(strip)
    up(u, 4).save('/tmp/claude-0/s/591960506719/scratchpad/up_new.png'); up(dn, 4).save('/tmp/claude-0/s/591960506719/scratchpad/dn_new.png')
    if len(sys.argv) > 1 and sys.argv[1] == 'write':
        atomic_save(up(u, 4), 'panorama_4.png'); atomic_save(up(dn, 4), 'panorama_5.png')
        pv = Image.open(f'{OUT}/preview.png').convert('RGB')
        pv.paste(u, (10 + 4 * 262, 10)); pv.paste(dn, (10 + 5 * 262, 10)); atomic_save(pv, 'preview.png')
        sp = Image.open(f'{OUT}/panorama_strip_preview.png')
    # debug adjacency: face2 rot180 above, up, face0 below
    f0 = Image.fromarray(strip[:, :256]); f2 = Image.fromarray(strip[:, 512:768]).rotate(180)
    dbg = Image.new('RGB', (256, 768)); dbg.paste(f2, (0, 0)); dbg.paste(u, (0, 256)); dbg.paste(f0, (0, 512)); up(dbg, 2).save('/tmp/claude-0/s/591960506719/scratchpad/dbg_up.png')
    dbg = Image.new('RGB', (256, 768)); dbg.paste(f0.rotate(0), (0, 0)); dbg.paste(dn, (0, 256)); dbg.paste(Image.fromarray(strip[:, 512:768]).rotate(180), (0, 512)); up(dbg, 2).save('/tmp/claude-0/s/591960506719/scratchpad/dbg_dn.png')
