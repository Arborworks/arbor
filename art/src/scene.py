"""Procedural pixel-art forest panorama (CC0). Strip 1024x256 wraps horizontally."""
import numpy as np
from common import *
W, H = 1024, 256
SUNX, SUNY = 470, 122
X, Y = np.meshgrid(np.arange(W), np.arange(H))
def wdx(cx): return ((X - cx + W // 2) % W) - W // 2
def sunsign(x):
    d = ((SUNX - x + W // 2) % W) - W // 2
    return float(np.clip(d / 200.0, -1, 1))

def meadow_color(Wd, Hd, rng, CLn, fade=40.0):
    ramp = [hexc(c) for c in ['#16261a', '#1f3820', '#2e4d29', '#456e33', '#6c9540']]
    Yg = np.arange(Hd)[:, None] * np.ones((1, Wd))
    l = 0.45 + (CLn - 0.5) * 0.95 - np.clip(Yg / fade, 0, 1) * 0.12
    col = ramp_col(l, ramp)
    for i in range(Wd * Hd // 70):
        x = rng.randint(Wd); y = rng.randint(2, Hd)
        c = ramp[3 + rng.randint(2)]; col[y - 2:y + 1, x] = c
    for i in range(Wd * Hd // 1500):
        x = rng.randint(Wd - 1); y = rng.randint(Hd)
        c = hexc(['#b3652c', '#d99a3a', '#8a5226'][rng.randint(3)]); col[y, x:x + 2] = c
    return col

def build_strip(seed=7):
    rng = np.random.RandomState(seed)
    HF = pnoise(W, H, 4, 4, rng) * 0.6 + pnoise(W, H, 2, 2, rng) * 0.4
    CL = pnoise(W, H, 4, 4, rng)
    solid = np.zeros((H, W), bool)
    # ---- sky
    top, mid, hor = hexc('#5d8fb3'), hexc('#a8c7cc'), hexc('#f4dcae')
    t = Y / 134.0
    f1 = np.clip(t / 0.6, 0, 1)[..., None]; f2 = np.clip((t - 0.6) / 0.4, 0, 1)[..., None]
    sky = lerp(lerp(top, mid, f1), hor, f2)
    g = np.exp(-(wdx(SUNX) / 170.0) ** 2 - ((Y - SUNY) / 80.0) ** 2)[..., None]
    sky = lerp(sky, hexc('#ffd9a0'), g * 0.65)
    sky = np.where(((wdx(SUNX) ** 2 + (Y - SUNY) ** 2) < 49)[..., None], hexc('#fff4d2'), sky)
    cm = pnoise(W, H, 64, 16, rng) * 0.7 + pnoise(W, H, 32, 8, rng) * 0.3
    ca = (np.clip((cm - 0.56) * 6, 0, 1) * 0.5 * ((Y > 14) & (Y < 104)))[..., None]
    cc = lerp(hexc('#e6e0d4'), hexc('#f7c9a0'), np.clip(g * 1.3 + (Y / 120.0)[..., None] * 0.3, 0, 1))
    sky = lerp(sky, cc, ca)
    sky0 = sky[0].copy()
    canvas = sky.copy()
    fogc = sky[134][None]
    def fog(c, f):
        wy = np.clip((Y - 40) / 90.0, 0, 1)[..., None]
        return lerp(c, fogc, f * wy)
    # ---- far hills
    hy = 116 + 12 * pnoise(W, 1, 128, 1, rng)[0] + 5 * pnoise(W, 1, 32, 1, rng)[0]
    hm = Y >= hy[None, :]
    canvas[hm] = lerp(hexc('#b4c6c0'), hexc('#a3b9b4'), CL[hm][:, None]); solid |= hm
    def ground(base, ca_, cb_, jag=2.0):
        nonlocal canvas, solid
        edge = base + (pnoise(W, 1, 16, 1, rng)[0] - 0.5) * 2 * jag
        m = Y >= edge[None, :]
        gg = np.clip((Y - base) / 60.0, 0, 1)[..., None]
        c = lerp(hexc(ca_), hexc(cb_), gg) * (0.8 + 0.4 * CL[..., None]) * (1 + 0.1 * (pnoise(W, H, 64, 4, rng) > 0.62)[..., None])
        canvas[m] = c[m]; solid |= m
    def paint(L, ramp, clump=0.3):
        nonlocal canvas, solid
        l = L.l + (CL - 0.5) * clump
        col = ramp_col(l, [hexc(c) for c in ramp])
        canvas[L.m] = col[L.m]; solid |= L.m
    def tree_layer(base, n, hr, rr, pcon):
        L = Layer(W, H)
        xs = (np.arange(n) + rng.random_sample(n) * 0.9) * W / n
        for x in xs:
            by = base + rng.randint(-2, 6); h = rng.uniform(*hr); r = rng.uniform(*rr); sun = sunsign(x)
            if rng.rand() < pcon:
                L.cone(x, int(by - h), int(by), r * 0.8, 0.45, sun)
            else:
                cy = by - h * 0.6
                L.rect(x, int(cy), int(by), max(0.8, r * 0.13), 0.1, 0.1)
                L.blob(x, cy, r, r * 0.9, 0.55, noise=HF, sun=sun)
                L.blob(x - r * 0.6, cy + r * 0.25, r * 0.7, r * 0.65, 0.5, noise=HF, sun=sun)
                L.blob(x + r * 0.6, cy + r * 0.2, r * 0.7, r * 0.65, 0.5, noise=HF, sun=sun)
        return L
    layers = [
        (134, 120, (22, 40), (7, 12), 0.25, '#a9b98c', '#93a97b', ['#5f8686', '#6f9794', '#85a9a0', '#9dbcaa'], 0.15),
        (141, 80, (30, 55), (9, 15), 0.3, '#8aa072', '#728b5f', ['#3f6a63', '#527d6f', '#6a9576', '#85aa7c'], 0.28),
        (151, 46, (45, 80), (13, 20), 0.2, '#6a8750', '#527044', ['#2c5545', '#3d6c4c', '#548458', '#76a05f'], 0.28),
        (165, 22, (70, 110), (18, 28), 0.1, '#4c6c3a', '#37552f', ['#1f4034', '#2d5a40', '#437848', '#66964d', '#8fb458'], 0.24),
    ]
    for base, n, hr, rr, pc, ga, gb, ramp, fg in layers:
        canvas = fog(canvas, fg)
        ground(base, ga, gb)
        paint(tree_layer(base, n, hr, rr, pc), ramp, 0.3)
    # ---- light shafts
    n1 = pnoise(W, 1, 32, 1, rng)[0]
    ray = np.clip((n1[(X + (Y * 0.55).astype(int)) % W] - 0.55) * 4, 0, 1) * np.clip(1 - Y / 230.0, 0, 1)
    canvas = lerp(canvas, hexc('#ffe2a8'), (ray * 0.2)[..., None])
    # ---- hero tree
    HX = 190
    bark = ['#1f150f', '#3a2519', '#5e3f27', '#835a35', '#a87a45', '#cf9f60']
    Bl = Layer(W, H)
    segs = [[(178, 104, 9), (120, 78, 6), (70, 62, 4), (30, 52, 3)],
            [(205, 96, 9), (262, 74, 6), (318, 62, 4), (360, 48, 3)],
            [(186, 70, 6), (150, 42, 4), (128, 18, 3)],
            [(200, 66, 6), (236, 38, 4), (262, 14, 3)]]
    for sg in segs:
        for (x0, y0, r0), (x1, y1, r1) in zip(sg[:-1], sg[1:]):
            k = int(max(abs(x1 - x0), abs(y1 - y0)) / 2) + 1
            for i in range(k + 1):
                a = i / k
                Bl.blob(x0 + (x1 - x0) * a, y0 + (y1 - y0) * a, lerp(r0, r1, a), lerp(r0, r1, a), 0.6, 0.2, 0.55, 0.2, HF)
    paint(Bl, bark, 0.0)
    dxh = wdx(HX).astype(float)
    hw = 20 + 6 * sstep((Y - 40) / 120.0) + 34 * (np.maximum(0, Y - 190) / 50.0) ** 2
    u = dxh / hw + (HF - 0.5) * 0.08
    tm = (np.abs(u) <= 1) & (Y <= 240)
    S1 = pnoise(W, H, 4, 64, rng) * 0.6 + pnoise(W, H, 2, 24, rng) * 0.4
    S2 = pnoise(W, H, 8, 48, rng)
    l = 0.5 + 0.30 * u + (S1 - 0.5) * 0.8
    l = np.where(S2 < 0.22, 0.02, l); l = np.where(S1 > 0.72, l + 0.15, l)
    l = np.where(u > 0.82, 0.97, l)
    col = ramp_col(np.clip(l, 0, 0.999), [hexc(c) for c in bark])
    mossm = tm & (u < 0.1) & ((pnoise(W, H, 16, 16, rng) + 0.15 * (Y - 110) / 100.0) > 0.74) & (Y > 100)
    mcol = ramp_col(np.clip(l, 0, 0.999), [hexc(c) for c in ['#1f3d26', '#2f5a30', '#4c7f3a']])
    col = np.where(mossm[..., None], mcol, col)
    canvas[tm] = col[tm]; solid |= tm
    # canopy
    Cl = Layer(W, H); blobs = []
    for i in range(95):
        a = rng.rand() * 6.283; rr = np.sqrt(rng.rand())
        blobs.append((190 + 190 * np.cos(a) * rr, 38 + 46 * np.sin(a) * rr, rng.uniform(13, 26), rng.rand() * 0.5))
    for cx_, cy_ in [(90, 52), (30, 44), (300, 58), (350, 42), (140, 24), (250, 22)]:
        for j in range(5):
            blobs.append((cx_ + rng.uniform(-18, 18), cy_ + rng.uniform(-12, 12), rng.uniform(10, 18), rng.rand() * 0.5))
    for x in range(30, 360, 14):
        blobs.append((x + rng.uniform(-3, 3), rng.uniform(-2, 8), 20, 0.1 + rng.rand() * 0.3))
    blobs.sort(key=lambda b: -b[3])
    for bx, by_, br, dk in blobs:
        Cl.blob(bx, by_, br, br * 0.8, 0.72 - dk * 0.55, 0.3, 0.35, 0.9, HF, 1.0)
    leaf = ['#16301f', '#234a2c', '#35693a', '#538f44', '#82b24e', '#c3d466']
    l = Cl.l + (CL - 0.5) * 0.4
    l = np.where((HF > 0.78) & (l > 0.5), l + 0.2, l)
    col = ramp_col(np.clip(l, 0, 0.999), [hexc(c) for c in leaf])
    warm = ((X > HX) & (l > 0.6))[..., None] * 0.2
    col = lerp(col, hexc('#e8c85a'), warm)
    canvas[Cl.m] = col[Cl.m]; solid |= Cl.m
    for i in range(6):
        x = rng.uniform(40, 340); y = rng.uniform(26, 72)
        O = Layer(W, H); O.blob(x, y, rng.uniform(5, 8), 5, 0.6, 0.3, 0.3, 0.9, HF, 1.0)
        l = O.l + (CL - 0.5) * 0.3
        c2 = ramp_col(np.clip(l, 0, 0.999), [hexc(c) for c in ['#8a3d1a', '#b4541f', '#d9822b', '#efb04a']])
        canvas[O.m] = c2[O.m]
    # ---- meadow
    def meadow(top):
        nonlocal canvas, solid
        edge = top + (pnoise(W, 1, 32, 1, rng)[0] - 0.5) * 6
        tuft = np.zeros(W)
        for i in range(W // 3): tuft[rng.randint(W)] = rng.randint(1, 5)
        sm = np.maximum(tuft, np.maximum(np.roll(tuft, 1), np.roll(tuft, -1)) - 1)
        m = Y >= (edge - sm)[None, :]
        mc = meadow_color(W, H, rng, CL)
        canvas[m] = mc[m]; solid |= m
    meadow(228)
    # ---- near trunks
    SN = pnoise(W, H, 4, 48, rng)
    nt = [(372, 14), (610, 17), (768, 12), (930, 16)]
    for x, hwid in nt:
        L = Layer(W, H); sun = sunsign(x)
        for y in range(0, 250):
            w = hwid * (1 + 0.12 * np.sin(y / 37.0 + x)) + 12 * (max(0, y - 205) / 45.0) ** 2
            L.rect(x, y, y + 1, w, 0.36, 0.38)
        for k in range(3):
            L.blob(x + rng.uniform(-20, 20), rng.uniform(-4, 10), rng.uniform(14, 24), 12, 0.25, 0.2, 0.3, 0.9, HF, sun)
        l = L.l + (CL - 0.5) * 0.15 + (SN - 0.5) * 0.5
        l = np.where(L.m & (np.abs(wdx(x)) > hwid * 0.7) & (wdx(x) * sun > 0) & (Y > 18), 0.95, l)
        col = ramp_col(np.clip(l, 0, 0.999), [hexc(c) for c in ['#10211a', '#1a3026', '#27463a', '#7f8d4c']])
        canvas[L.m] = col[L.m]; solid |= L.m
    meadow(248)
    # ---- overhang fringe (faces 1-3 only)
    O = Layer(W, H)
    for i in range(34):
        O.blob(rng.uniform(300, 950), rng.uniform(-6, 8), rng.uniform(10, 20), 9, 0.3, 0.2, 0.3, 0.9, HF, 1.0)
    l = O.l + (CL - 0.5) * 0.3
    col = ramp_col(np.clip(l, 0, 0.999), [hexc(c) for c in ['#0f2018', '#18301f', '#244a2b']])
    canvas[O.m] = col[O.m]; solid |= O.m
    # ---- vignette near bottom
    canvas *= (1 - 0.25 * np.clip((Y - 196) / 60.0, 0, 1))[..., None]
    # sky dithering
    canvas = canvas + np.where(solid, 0, 1)[..., None] * (bayer(H, W) * 7)[..., None]
    return canvas, solid, sky0, CL, rng

def build_up(strip, solid, sky0, rng, S=256):
    Xs, Ys = np.meshgrid(np.arange(S), np.arange(S))
    dB, dR, dT, dL = S - 1 - Ys, S - 1 - Xs, Ys, Xs
    stack = np.stack([dB, dR, dT, dL]); which = stack.argmin(0); d = stack.min(0)
    tt = np.stack([Xs, S - 1 - Ys, S - 1 - Xs, Ys])
    t = np.take_along_axis(tt, which[None], 0)[0]
    sx = which * S + t
    zen = hexc('#4a7aa3')
    base = lerp(zen, sky0[sx], (np.clip(1 - d / 120.0, 0, 1) ** 1.4)[..., None])
    N = pnoise(S, S, 8, 8, rng); N2 = pnoise(S, S, 4, 4, rng)
    cm = pnoise(S, S, 64, 16, rng)
    base = lerp(base, hexc('#f0dccb'), (np.clip((cm - 0.6) * 5, 0, 1) * 0.3 * np.clip(d / 90.0, 0, 1))[..., None])
    out = base.copy()
    dd = np.minimum(d, 23)
    srow = strip[dd, sx]; ssol = solid[dd, sx]
    near = d < 24
    out = np.where((near & ssol)[..., None], srow, out)
    ext = (d >= 24) & (d < 70) & solid[23, sx] & (((d - 24) / 46.0 + N * 0.7) < 0.75)
    out = np.where(ext[..., None], strip[23, sx] * (0.85 - 0.2 * N2[..., None]), out)
    return out

def build_down(strip, rng, S=256):
    Xs, Ys = np.meshgrid(np.arange(S), np.arange(S))
    CLn = pnoise(S, S, 4, 4, rng)
    tex = meadow_color(S, S, rng, CLn, 1e9)
    # fall-off darker toward centre with leaf litter / roots
    dc = np.sqrt((Xs - 128) ** 2 + (Ys - 128) ** 2) / 128.0
    tex = tex * (1 - 0.25 * np.clip(1 - dc, 0, 1))[..., None]
    for i in range(14):
        cx_, cy_ = rng.randint(40, 216, 2); r = rng.randint(4, 9)
        m = (Xs - cx_) ** 2 + (Ys - cy_) ** 2 < r * r
        tex[m] = hexc(['#b3652c', '#8a5226', '#d99a3a', '#6e4326'][rng.randint(4)]) * (0.8 + 0.2 * CLn[m][:, None])
    dT, dR, dB, dL = Ys, S - 1 - Xs, S - 1 - Ys, Xs
    srcs = [(dT, Xs, 0), (dR, Ys, 1), (dB, S - 1 - Xs, 2), (dL, S - 1 - Ys, 3)]
    num = np.zeros((S, S, 3)); den = np.zeros((S, S))
    for dist, tt, k in srcs:
        w = np.clip(1 - dist / 30.0, 0, 1) ** 1.5
        src = strip[H - 1 - np.minimum(dist, 30), k * S + tt]
        num += w[..., None] * src; den += w
    wt = np.clip(den, 0, 1)[..., None]
    return lerp(tex, num / np.maximum(den, 1e-6)[..., None], wt)
