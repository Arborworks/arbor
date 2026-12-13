"""Regenerates the theme art and copies what the pack uses into agent/resources/arbor-theme-pack.

Run from the repo root:  python3 art/src/make_pack.py   (needs numpy and Pillow)
edition.png is blank (it hides "Java Edition"); wordmark.png is drawn by TitleDecor under the logo.
"""
import os, shutil, subprocess, sys
from PIL import Image

here = os.path.dirname(os.path.abspath(__file__))
root = os.path.abspath(os.path.join(here, '..', '..'))
out = os.path.join(root, 'build', 'art')
env = dict(os.environ, ARBOR_ART_OUT=out)
subprocess.run([sys.executable, os.path.join(here, 'build_all.py')], cwd=here, env=env, check=True)
assets = os.path.join(root, 'agent', 'resources', 'arbor-theme-pack', 'assets')
tex = os.path.join(assets, 'minecraft', 'textures', 'gui')
for i in range(6):
    shutil.copy(os.path.join(out, f'panorama_{i}.png'), os.path.join(tex, 'title', 'background'))
for n in ('button', 'button_highlighted', 'button_disabled'):
    for ext in ('.png', '.png.mcmeta'):
        shutil.copy(os.path.join(out, n + ext), os.path.join(tex, 'sprites', 'widget'))
shutil.copy(os.path.join(out, 'leaves_sheet.png'), os.path.join(assets, 'arbor', 'textures', 'gui', 'theme'))
word = Image.open(os.path.join(out, 'arbor_wordmark.png')).convert('RGBA')
word = word.crop(word.getbbox())
# The wordmark the agent draws under the logo (TitleDecor): 2x of its largest on-screen size, in the pack.
width = round(word.size[0] * 56 / word.size[1])
word.resize((width, 56), Image.BOX).save(os.path.join(assets, 'arbor', 'textures', 'gui', 'theme', 'wordmark.png'))
# edition.png ("Java Edition" in vanilla) is left empty: the logo's subtitle slot is only 128x14, too small for the wordmark.
Image.new('RGBA', (128, 16), (0, 0, 0, 0)).save(os.path.join(tex, 'title', 'edition.png'))
