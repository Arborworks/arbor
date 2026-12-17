import numpy as np
from PIL import Image
from common import *
import scene

def build_all(seed=7):
    canvas, solid, sky0, CL, rng = scene.build_strip(seed)
    up_ = scene.build_up(canvas, solid, sky0, np.random.RandomState(seed + 1))
    down = scene.build_down(canvas, np.random.RandomState(seed + 2))
    coll = np.zeros((512, 1024, 3)); coll[:256] = canvas; coll[256:, :256] = up_; coll[256:, 256:512] = down
    img = to_img(coll).quantize(colors=72, method=Image.MEDIANCUT, dither=Image.Dither.NONE).convert('RGB')
    a = np.array(img)
    strip = a[:256].copy(); upf = a[256:, :256].copy(); dnf = a[256:, 256:512].copy()
    # fireflies
    fr = np.random.RandomState(seed + 3)
    pts = [(fr.randint(1024), fr.randint(168, 236)) for _ in range(16)] + [(fr.randint(1024), fr.randint(50, 100)) for _ in range(6)]
    for x, y in pts:
        for dx, dy, w in [(-1, 0, .4), (1, 0, .4), (0, -1, .4), (0, 1, .4), (-1, -1, .15), (1, 1, .15), (-1, 1, .15), (1, -1, .15)]:
            strip[y + dy, (x + dx) % 1024] = lerp(strip[y + dy, (x + dx) % 1024].astype(float), hexc('#f2d56b'), w)
        strip[y, x] = hexc('#fff3a8')
    return strip.astype(np.uint8), upf, dnf

def faces(strip, up_, dn):
    f = [Image.fromarray(strip[:, i * 256:(i + 1) * 256]) for i in range(4)] + [Image.fromarray(up_), Image.fromarray(dn)]
    return f   # internal 256x256

if __name__ == '__main__':
    import sys
    s, u, d = build_all()
    for i, f in enumerate(faces(s, u, d)):
        up(f, 4).save(f'{OUT}/panorama_{i}.png')
    Image.fromarray(s).save('/tmp/claude-0/s/591960506719/scratchpad/strip.png')
