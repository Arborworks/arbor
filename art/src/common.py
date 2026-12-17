import numpy as np
from PIL import Image
import os
OUT = os.environ.get('ARBOR_ART_OUT', 'build/art')
os.makedirs(OUT, exist_ok=True)

def hexc(h):
    h = h.lstrip('#'); return np.array([int(h[i:i+2], 16) for i in (0, 2, 4)], float)
def lerp(a, b, t): return a + (b - a) * t
def sstep(x):
    x = np.clip(x, 0, 1); return x * x * (3 - 2 * x)

def pnoise(W, H, cx, cy, rng):
    """value noise, cell cx x cy, periodic in x (W % cx == 0)."""
    gw = W // cx; gh = H // cy + 2
    g = rng.random_sample((gh, gw))
    xs = np.arange(W) / cx; ys = np.arange(H) / cy
    x0 = np.floor(xs).astype(int); fx = xs - x0; x1 = (x0 + 1) % gw; x0 = x0 % gw
    y0 = np.floor(ys).astype(int); fy = ys - y0; y1 = y0 + 1
    fx = fx * fx * (3 - 2 * fx); fy = fy * fy * (3 - 2 * fy)
    a = g[y0][:, x0]; b = g[y0][:, x1]; c = g[y1][:, x0]; d = g[y1][:, x1]
    top = a + (b - a) * fx[None, :]; bot = c + (d - c) * fx[None, :]
    return top + (bot - top) * fy[:, None]

_B = np.array([[0, 8, 2, 10], [12, 4, 14, 6], [3, 11, 1, 9], [15, 7, 13, 5]]) / 16.0 - 0.47
def bayer(H, W): return np.tile(_B, (H // 4 + 1, W // 4 + 1))[:H, :W]

def to_img(a): return Image.fromarray(np.clip(a + 0.5, 0, 255).astype(np.uint8))
def up(img, k): return img.resize((img.width * k, img.height * k), Image.NEAREST)

def ramp_col(l, ramp):
    r = np.array(ramp); q = np.clip((l * len(ramp)).astype(int), 0, len(ramp) - 1)
    return r[q]

class Layer:
    def __init__(s, W, H):
        s.W, s.H = W, H; s.m = np.zeros((H, W), bool); s.l = np.zeros((H, W))
    def blob(s, cx, cy, rx, ry, l0, gx=0.3, gy=0.35, nz=0.8, noise=None, sun=1.0):
        R = int(rx * 1.5) + 2; Ry = int(ry * 1.5) + 2
        y0 = max(0, int(cy) - Ry); y1 = min(s.H, int(cy) + Ry + 1)
        if y1 <= y0: return
        lx = np.arange(-R, R + 1); cols = (int(round(cx)) + lx) % s.W
        rows = np.arange(y0, y1); ly = rows - cy
        n = noise[y0:y1][:, cols] if noise is not None else 0.5
        d = (lx[None, :] / rx) ** 2 + (ly[:, None] / ry) ** 2 + (n - 0.5) * nz
        m = d < 1
        l = l0 - gy * (ly[:, None] / ry) + gx * sun * (lx[None, :] / rx)
        ix = np.ix_(rows, cols)
        sm = s.m[ix]; sl = s.l[ix]; sm[m] = True; sl[m] = l[m]
        s.m[ix] = sm; s.l[ix] = sl
    def rect(s, cx, y0, y1, hw, l0, gx=0.3):
        y0 = max(0, y0); y1 = min(s.H, y1)
        if y1 <= y0: return
        x0 = int(np.floor(cx - hw)); x1 = int(np.ceil(cx + hw))
        lx = np.arange(x0, x1 + 1); cols = lx % s.W
        u = (lx - cx) / max(hw, 0.5); rows = np.arange(y0, y1)
        s.m[np.ix_(rows, cols)] = True
        s.l[np.ix_(rows, cols)] = np.tile(l0 + gx * u, (len(rows), 1))
    def cone(s, cx, ytop, ybase, hw, l0, sun):
        for y in range(max(0, ytop), min(s.H, ybase)):
            t = (y - ytop) / max(1, ybase - ytop)
            w = max(hw * (t ** 0.9) * (0.75 + 0.25 * ((t * 5) % 1)), 0.6)
            lx = np.arange(int(np.floor(cx - w)), int(np.ceil(cx + w)) + 1); cols = lx % s.W
            s.m[y, cols] = True; s.l[y, cols] = l0 - 0.15 * t + 0.3 * sun * (lx - cx) / w
