"""Regenerates every Arbor theme asset deterministically. Run: python3 build_all.py"""
import numpy as np, os
from PIL import Image, ImageDraw, ImageFont
from common import *
import panorama, sprites

SPLASH_X, SPLASH_Y = 385, 40   # crop origin in the strip for banner
def main():
    strip, upf, dnf = panorama.build_all()
    fs = panorama.faces(strip, upf, dnf)
    import polish_faces
    fs[4], fs[5] = [up(x, 1) for x in polish_faces.make(strip)]   # overhead canopy ring + root floor
    for i, f in enumerate(fs): up(f, 4).save(f'{OUT}/panorama_{i}.png')
    S = Image.fromarray(strip)
    # strip preview: 0,1,2,3,0 at 256 each
    sp = Image.new('RGB', (1280, 256))
    for k, i in enumerate([0, 1, 2, 3, 0]): sp.paste(fs[i], (k * 256, 0))
    sp.save(f'{OUT}/panorama_strip_preview.png')
    leaves = sprites.build_leaves(OUT)
    sprites.build_icon(OUT)
    wm = sprites.build_wordmark(OUT, leaves)
    btn = sprites.build_buttons(OUT)
    # banner 960x320: 480x160 crop at 2x
    wrap = np.concatenate([strip, strip], 1)
    crop = wrap[SPLASH_Y:SPLASH_Y + 160, SPLASH_X:SPLASH_X + 480]
    ban = up(Image.fromarray(crop), 2).convert('RGBA')
    a = np.array(ban).astype(float)
    xs = np.linspace(0, 1, 960)[None, :, None]
    a[..., :3] *= (1 - 0.18 * np.clip((0.4 - xs) / 0.4, 0, 1))   # slight dark on left for wordmark
    a[..., :3] = lerp(a[..., :3], np.array([28, 48, 40.]), 0.42 * np.clip((xs - 0.4) / 0.35, 0, 1))
    ban = Image.fromarray(a.astype(np.uint8), 'RGBA')
    ban.alpha_composite(wm, (34, 96))
    ban.convert('RGB').save(f'{OUT}/arbor_splash_banner.png')
    # background 960x540 : 320x180 at 3x, darker
    crop = wrap[30:210, 20:340]
    bg = np.array(up(Image.fromarray(crop), 3)).astype(float)
    g = bg.mean(2, keepdims=True)
    bg = lerp(bg, g, 0.3); bg = lerp(bg, bg.mean((0, 1)), 0.35) * 0.55
    Image.fromarray(np.clip(bg, 0, 255).astype(np.uint8)).save(f'{OUT}/arbor_splash_bg.png')
    # contact sheet
    sheet = Image.new('RGB', (1600, 1500), (40, 40, 44)); d = ImageDraw.Draw(sheet)
    try: font = ImageFont.truetype('/usr/share/fonts/truetype/dejavu/DejaVuSans-Bold.ttf', 14)
    except Exception: font = ImageFont.load_default()
    for i, f in enumerate(fs): sheet.paste(f, (10 + (i % 6) * 262, 10))
    sheet.paste(sp, (10, 280))
    pano = Image.fromarray(np.array(strip)[:, :256]).resize((768, 768), Image.NEAREST)
    bgp = Image.open(f'{OUT}/panorama_0.png').convert('RGB').resize((600, 600), Image.NEAREST)
    sheet.paste(bgp, (10, 550))
    bgp2 = bgp.convert('RGBA'); bgp2.alpha_composite(Image.open(f'{OUT}/arbor_wordmark.png'), (110, 40))
    for k, nm in enumerate(['button', 'button_highlighted', 'button_disabled']):
        b = Image.open(f'{OUT}/{nm}.png'); bgp2.alpha_composite(up(b, 1).resize((400, 40), Image.NEAREST), (100, 260 + k * 60))
        dd = ImageDraw.Draw(bgp2); dd.text((230, 270 + k * 60), 'Singleplayer', fill=(255, 255, 255), font=font, anchor='mm') if False else dd.text((200, 268 + k * 60), 'Singleplayer', fill=(255, 255, 255), font=font)
    sheet.paste(bgp2.convert('RGB'), (10, 550))
    sheet.paste(Image.open(f'{OUT}/arbor_splash_banner.png'), (630, 550))
    sheet.paste(Image.open(f'{OUT}/arbor_splash_bg.png').resize((480, 270), Image.NEAREST), (630, 880))
    ic = Image.open(f'{OUT}/arbor_tree_icon.png'); i32 = Image.open(f'{OUT}/arbor_tree_icon_32.png')
    chk = Image.new('RGBA', (400, 150), (200, 200, 200, 255)); chk.alpha_composite(ic, (10, 10)); chk.alpha_composite(i32, (150, 10)); chk.alpha_composite(up(i32, 2), (200, 10))
    sheet.paste(chk.convert('RGB'), (630, 1170))
    ls = Image.open(f'{OUT}/leaves_sheet.png'); ls4 = up(ls, 8)
    lb = Image.new('RGBA', ls4.size, (70, 90, 70, 255)); lb.alpha_composite(ls4)
    sheet.paste(lb.convert('RGB'), (1050, 1170))
    sheet.paste(Image.open(f'{OUT}/arbor_wordmark_small.png').convert('RGBA').convert('RGB'), (10, 1180))
    sheet.save(f'{OUT}/preview.png')
if __name__ == '__main__': main()
