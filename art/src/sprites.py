"""Leaves, tree icon, wordmark, buttons (CC0, procedural)."""
import numpy as np
from PIL import Image
from common import *

def px(img, x, y, c):
    if 0 <= x < img.shape[1] and 0 <= y < img.shape[0]: img[y, x] = list(c) + ([255] if len(c) == 3 else [])

def make_leaf(a, b, theta_deg, cols, flip=False):
    out = np.zeros((8, 8, 4), np.uint8)
    th = np.radians(theta_deg); m = np.zeros((8, 8), bool); v = np.zeros((8, 8)); uu = np.zeros((8, 8))
    for j in range(8):
        for i in range(8):
            x, y = i - 3.5, j - 3.5
            u = x * np.cos(th) + y * np.sin(th); vv = -x * np.sin(th) + y * np.cos(th)
            w = b * np.sqrt(max(0, 1 - (u / a) ** 2))
            m[j, i] = abs(u) <= a and abs(vv) <= w + 0.15; v[j, i] = vv; uu[j, i] = u
    dark, mid, light, vein, stem = [hexc(c) for c in cols]
    for j in range(8):
        for i in range(8):
            if not m[j, i]: continue
            edge = any(not m[min(7, j + dj), min(7, i + di)] or (j + dj > 7 or i + di > 7) for di, dj in [(1, 0), (0, 1)])
            c = light if v[j, i] < -0.4 else mid
            if abs(v[j, i]) < 0.55: c = vein
            if edge and abs(v[j, i]) >= 0.55: c = dark
            out[j, i] = list(c.astype(np.uint8)) + [255]
    # stem at tail
    tx, ty = 3.5 - (a + 0.8) * np.cos(th), 3.5 - (a + 0.8) * np.sin(th)
    i, j = int(round(tx)), int(round(ty))
    if 0 <= i < 8 and 0 <= j < 8 and out[j, i, 3] == 0: out[j, i] = list(stem.astype(np.uint8)) + [255]
    if flip: out = out[:, ::-1].copy()
    return out

LEAVES = [
    (3.7, 2.5, -45, ['#1d4a24', '#3f8a3a', '#6fb954', '#2d6a30', '#5a3b22']),
    (3.8, 1.6, -20, ['#1d4a24', '#4f9a3c', '#8ccf5a', '#2f7230', '#5a3b22']),
    (3.0, 2.7, -60, ['#17402a', '#2f7a4a', '#58a863', '#25613b', '#5a3b22']),
    (3.7, 2.3, -35, ['#7a2f12', '#c8641f', '#efa13c', '#9a4318', '#5a3b22']),
]
def build_leaves(out):
    imgs = []
    for k, (a, b, t, c) in enumerate(LEAVES):
        l = make_leaf(a, b, t, c); Image.fromarray(l, 'RGBA').save(f'{out}/leaf_{k}.png'); imgs.append(l)
    Image.fromarray(np.concatenate(imgs, 1), 'RGBA').save(f'{out}/leaves_sheet.png')
    return imgs

def outline(mask):
    p = np.pad(mask, 1); o = np.zeros_like(mask)
    for dy in (-1, 0, 1):
        for dx in (-1, 0, 1):
            o |= p[1 + dy:1 + dy + mask.shape[0], 1 + dx:1 + dx + mask.shape[1]]
    return o & ~mask

def build_icon(out):
    S = 32; img = np.zeros((S, S, 4), np.uint8)
    Y, X = np.mgrid[0:S, 0:S]
    canopy = np.zeros((S, S), bool); light = np.zeros((S, S))
    for cx, cy, r in [(10, 17, 7), (22, 17, 7), (16, 18, 8.5), (12, 11, 8), (21, 11, 7.5), (16, 9, 8)]:
        m = (X - cx) ** 2 + (Y - cy) ** 2 <= r * r
        l = 0.6 - 0.5 * (Y - cy) / r - 0.3 * (X - cx) / r
        canopy |= m; light = np.where(m, l, light)
    canopy &= (Y < 25)
    trunk = (np.abs(X - 15.5) <= 2) & (Y >= 20) & (Y <= 28)
    trunk |= (np.abs(X - 15.5) <= 4) & (Y >= 27) & (Y <= 28)
    trunk |= (np.abs(X - 15.5) <= 5) & (Y == 29) & False
    sil = canopy | trunk
    ol = outline(sil)
    shadow = ((X - 16) / 9.0) ** 2 + ((Y - 29.5) / 1.6) ** 2 <= 1
    img[shadow & ~sil & ~ol] = [20, 30, 20, 90]
    gr = [hexc(c) for c in ['#1f4d2b', '#2f7a38', '#4fa142', '#86c85a', '#c3e27a']]
    q = np.clip((light * 5).astype(int), 0, 4)
    rng = np.random.RandomState(3)
    for j in range(S):
        for i in range(S):
            if trunk[j, i]:
                c = hexc('#8a6038') if i < 15.5 else hexc('#5e3f26')
                if i == 13 or i == 12 and j > 26: c = hexc('#a9804f')
                img[j, i] = list(c.astype(np.uint8)) + [255]
    for j in range(S):
        for i in range(S):
            if canopy[j, i]: img[j, i] = list(gr[q[j, i]].astype(np.uint8)) + [255]
    # sparkle clumps
    for (i, j) in [(9, 9), (13, 6), (19, 8), (22, 12), (11, 14), (17, 13)]:
        if canopy[j, i]: img[j, i] = [195, 226, 122, 255]; img[j + 1, i] = [134, 200, 90, 255]
    for (i, j) in [(24, 18), (20, 21), (8, 20), (15, 22)]:
        if canopy[j, i]: img[j, i] = [31, 77, 43, 255]
    # a little red fruit / autumn accent
    for (i, j) in [(12, 17), (19, 15)]:
        if canopy[j, i]: img[j, i] = [231, 122, 52, 255]
    img[ol] = [14, 38, 26, 255]
    i32 = Image.fromarray(img, 'RGBA'); i32.save(f'{out}/arbor_tree_icon_32.png')
    i128 = up(i32, 4); i128.save(f'{out}/arbor_tree_icon.png')
    big = up(i32, 8)
    big.save(f'{out}/arbor_tree_icon.ico', sizes=[(16, 16), (24, 24), (32, 32), (48, 48), (64, 64), (128, 128), (256, 256)])
    return i32

# ---------- wordmark
GL = {
 'A': ['.XXX.', 'X...X', 'X...X', 'X...X', 'XXXXX', 'X...X', 'X...X', 'X...X', 'X...X'],
 'R': ['XXXX.', 'X...X', 'X...X', 'X...X', 'XXXX.', 'X.X..', 'X..X.', 'X...X', 'X...X'],
 'B': ['XXXX.', 'X...X', 'X...X', 'X...X', 'XXXX.', 'X...X', 'X...X', 'X...X', 'XXXX.'],
 'O': ['.XXX.', 'X...X', 'X...X', 'X...X', 'X...X', 'X...X', 'X...X', 'X...X', '.XXX.'],
}
def build_wordmark(out, leaves):
    Wd, Hd, cell, gap = 160, 64, 5, 4
    mask = np.zeros((Hd, Wd), bool); x = 9
    for ch in 'ARBOR':
        for r, row in enumerate(GL[ch]):
            for c, v in enumerate(row):
                if v == 'X': mask[14 + r * cell:14 + (r + 1) * cell, x + c * cell:x + (c + 1) * cell] = True
        x += 5 * cell + gap
    rng = np.random.RandomState(11)
    S1 = pnoise(Wd, Hd, 2, 16, rng) * 0.6 + pnoise(Wd, Hd, 4, 8, rng) * 0.4
    S2 = pnoise(Wd, Hd, 8, 8, rng)
    up2 = np.pad(mask, ((2, 0), (0, 0)))[:Hd]; dn2 = np.pad(mask, ((0, 2), (0, 0)))[2:]
    lf2 = np.pad(mask, ((0, 0), (1, 0)))[:, :Wd]; rt2 = np.pad(mask, ((0, 0), (0, 1)))[:, 1:]
    l = 0.55 + (S1 - 0.5) * 0.5
    l = np.where(mask & ~up2, l + 0.3, l); l = np.where(mask & ~dn2, l - 0.3, l)
    l = np.where(mask & ~lf2, l + 0.1, l); l = np.where(mask & ~rt2, l - 0.1, l)
    l = np.where(S2 < 0.07, 0.05, l)
    bark = [hexc(c) for c in ['#3a2618', '#5b3b22', '#82552f', '#a9743c', '#d29b55']]
    col = ramp_col(np.clip(l, 0, 0.999), bark)
    moss = mask & ~np.pad(mask, ((1, 0), (0, 0)))[:Hd]
    mm = moss & (pnoise(Wd, Hd, 4, 4, rng) > 0.5)
    col = np.where(mm[..., None], ramp_col(np.clip(l, 0, .999), [hexc(c) for c in ['#2f6a34', '#4f9a3c', '#86c85a']]), col)
    ol = outline(mask)
    sh = np.zeros_like(mask); sm = mask | ol
    sh[3:, 2:] = sm[:-3, :-2]; sh &= ~sm
    img = np.zeros((Hd, Wd, 4), np.uint8)
    img[sh] = [8, 12, 8, 140]
    img[ol] = [20, 12, 8, 255]
    img[mask] = np.concatenate([col[mask].astype(np.uint8), np.full((mask.sum(), 1), 255, np.uint8)], 1)
    tops = [(xx, yy) for yy in range(2, Hd) for xx in range(Wd) if mask[yy, xx] and not mask[yy - 1, xx]]
    chosen = []
    for xx, yy in sorted(tops, key=lambda t: (t[0] * 7 + t[1] * 3) % 17):
        if all(abs(xx - cx) + abs(yy - cy) > 26 for cx, cy in chosen) and 6 < xx < Wd - 12: chosen.append((xx, yy))
        if len(chosen) >= 7: break
    for k, (xx, yy) in enumerate(chosen):
        lf = leaves[[0, 1, 2, 3, 1, 2, 0][k]]; fl = k % 2 == 1
        if fl: lf = lf[:, ::-1]
        ox, oy = xx - (3 if not fl else 4), yy - 7
        for j in range(8):
            for i in range(8):
                if lf[j, i, 3] and 0 <= oy + j < Hd and 0 <= ox + i < Wd and not mask[oy + j, ox + i]:
                    img[oy + j, ox + i] = lf[j, i]
    im = Image.fromarray(img, 'RGBA')
    up(im, 2).save(f'{out}/arbor_wordmark.png'); im.save(f'{out}/arbor_wordmark_small.png')
    return up(im, 2)

# ---------- buttons
def build_buttons(out):
    W_, H_ = 200, 20; rng = np.random.RandomState(5)
    g1 = pnoise(W_, H_, 25, 1, rng); g2 = pnoise(W_, H_, 5, 1, rng)
    base = 0.5 + (g1 - 0.5) * 0.55 + (g2 - 0.5) * 0.3
    wood = [hexc(c) for c in ['#46301f', '#573b26', '#664630', '#765238']]
    def make(kind):
        l = base.copy()
        if kind == 'hi': l = l + 0.12
        col = ramp_col(np.clip(l, 0, .999), wood).astype(float)
        a = np.full((H_, W_), 255, np.uint8)
        col[10, :] = hexc('#34221a'); col[11, :] = hexc('#7c583a') if kind != 'hi' else hexc('#8a6542')
        Y, X = np.mgrid[0:H_, 0:W_]
        edge = np.minimum.reduce([X, W_ - 1 - X, Y, H_ - 1 - Y])
        bev_light, bev_dark = hexc('#a07a4c'), hexc('#2e1d12')
        inner = (edge == 1) | (edge == 2)
        col = np.where((inner & ((Y <= 2) | (X <= 2)) & (edge >= 1))[..., None], bev_light, col)
        col = np.where((inner & ((H_ - 1 - Y <= 2) | (W_ - 1 - X <= 2)) & ~((Y <= 2) | (X <= 2)))[..., None], bev_dark, col)
        out_c = hexc('#1c130d')
        if kind == 'hi':
            col = np.where((edge == 0)[..., None], hexc('#3f7a34'), col)
            col = np.where((edge == 1)[..., None], hexc('#9bd35f'), col)
            col = np.where((edge == 2)[..., None], hexc('#5a9a45'), col)
            for x in range(9, 195, 17):
                for (dx, dy) in [(0, 0), (1, 0), (0, 1)]:
                    col[dy + (x % 2), x + dx] = hexc('#b7e47a')
            for x, y in [(3, 3), (196, 3), (3, 16), (196, 16)]:
                col[y, x] = hexc('#c8ef8a')
        else:
            col = np.where((edge == 0)[..., None], out_c, col)
        if kind == 'dis':
            gray = col.mean(2, keepdims=True)
            col = lerp(col, gray, 0.8) * 0.62 + 8
            col = np.where((edge == 0)[..., None], hexc('#222120'), col)
        for (x, y) in [(0, 0), (W_ - 1, 0), (0, H_ - 1), (W_ - 1, H_ - 1)]: a[y, x] = 0
        im = Image.fromarray(np.dstack([np.clip(col, 0, 255).astype(np.uint8), a]), 'RGBA')
        return im
    names = {'n': 'button', 'hi': 'button_highlighted', 'dis': 'button_disabled'}
    ims = {}
    for k, nm in [('n', 'button'), ('hi', 'button_highlighted'), ('dis', 'button_disabled')]:
        im = make({'n': 'n', 'hi': 'hi', 'dis': 'dis'}[k]); im.save(f'{out}/{nm}.png'); ims[nm] = im
        open(f'{out}/{nm}.png.mcmeta', 'w').write('{"gui":{"scaling":{"type":"nine_slice","width":200,"height":20,"border":3}}}\n')
    return ims
