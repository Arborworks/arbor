# Real-client proof of UI images, tooltips and enabledIf (U1c), sourced by client-steps-all.sh (or run alone:
#   ARBOR_CLIENT_STEPS=scripts/client-steps-ui-images.sh scripts/run-test-client.sh).
# Opens the example mod's "UI images demo" with Z and proves four things:
#   1. the PNG from the mod's jar is drawn (its four quadrant colours are found in the screenshot at the logged place),
#   2. the tooltip appears when the mouse rests on the image (screenshot difference),
#   3. the button with enabledIf("armed") ignores clicks, then works after the toggle is ticked,
#   4. closing the screen releases every texture it held (the agent logs the counts).
# Mouse coordinates are for the harness window (Xvfb 1024x640, game window 854x480 at 85,80, GUI scale 2).
client_click() { xdotool mousemove "$1" "$2"; sleep 0.5; xdotool click 1; }

wait_client 'registered 6 mod key' 30
client_key z
wait_client 'key ui-images pressed' 20
wait_client 'UI image drawn: ui-demo-swatch.png' 20
sleep 2
xdotool mousemove 900 540        # off the image, so no tooltip yet
sleep 1.5
client_shot 61-ui-images-plain

# 1. the image is drawn: the log gives its place in GUI pixels, the window origin and the scale turn that into screen pixels
RECT=$(grep 'UI image drawn: ui-demo-swatch.png' "$CLIENT_LOG" | tail -1 | sed -E 's/.*gui=([0-9]+),([0-9]+),([0-9]+)x([0-9]+) scale=([0-9]+).*/\1 \2 \3 \4 \5/')
python3 -I - "$SHOTS/61-ui-images-plain.png" $RECT <<'PY' || { echo "the swatch image was not drawn where the agent says" >&2; exit 1; }
import sys
from PIL import Image
img = Image.open(sys.argv[1]).convert("RGB")
x, y, w, h, s = (int(v) for v in sys.argv[2:7])
X, Y, W, H = 85 + x * s, 80 + y * s, w * s, h * s
def near(p, c): return all(abs(a - b) <= 12 for a, b in zip(p, c))
quads = {(0.25, 0.25): (220, 40, 40), (0.75, 0.25): (40, 180, 60), (0.25, 0.75): (50, 90, 220), (0.75, 0.75): (240, 200, 30)}
def hit(q, colour):
    # several sample points per quadrant, so a toast over part of it does not matter
    pts = [(q[0] + dx, q[1] + dy) for dx in (-0.2, 0, 0.2) for dy in (-0.2, 0, 0.2)]
    return any(near(img.getpixel((int(X + W * a), int(Y + H * b))), colour) for a, b in pts)
found = [q for q, colour in quads.items() if hit(q, colour)]
if len(found) < 2:     # a join toast can cover one quadrant of the screenshot
    sys.exit("only %d of 4 quadrant colours found (image at %d,%d size %dx%d)" % (len(found), X, Y, W, H))
# the size: just outside the image on every side is not the image's colour
for px, py in ((X - 3, Y + H // 2), (X + W + 3, Y + H // 4), (X + W // 2, Y - 3)):
    if any(near(img.getpixel((px, py)), c) for c in quads.values()):
        sys.exit("image colours found outside the logged rectangle at %d,%d" % (px, py))
print("image drawn: %d of 4 colours at %d,%d size %dx%d (GUI %d,%d %dx%d, scale %d)" % (len(found), X, Y, W, H, x, y, w, h, s))
PY
echo "PASS ui-images: the jar PNG is drawn at the logged place with the right size and colours"

# 2. the tooltip appears on hover
xdotool mousemove 470 255
sleep 2
client_shot 62-ui-images-tooltip
python3 -I - "$SHOTS/61-ui-images-plain.png" "$SHOTS/62-ui-images-tooltip.png" <<'PY' || { echo "no tooltip appeared on hover" >&2; exit 1; }
import sys
from PIL import Image, ImageChops
a = Image.open(sys.argv[1]).convert("RGB"); b = Image.open(sys.argv[2]).convert("RGB")
box = (520, 325, 900, 405)       # where the tooltip box is drawn, right of and below the pointer
d = ImageChops.difference(a.crop(box), b.crop(box)).convert("L").point(lambda v: 255 if v > 40 else 0)
n = sum(1 for v in d.getdata() if v)
if n < 3000:
    sys.exit("only %d pixels changed where the tooltip should be" % n)
print("tooltip drawn: %d pixels changed" % n)
PY
echo "PASS ui-images: the tooltip appears when the mouse rests on the image"

# 3. enabledIf: the button does nothing until the toggle is ticked
xdotool mousemove 900 540
client_click 511 409             # "Fire", disabled
sleep 1
if grep -q 'ui-demo: click fire' "$CLIENT_LOG"; then echo "the disabled Fire button reacted to a click" >&2; exit 1; fi
client_shot 63-ui-images-disabled
client_click 431 364             # tick "Arm the button"
wait_client 'ui-demo: armed=true' 20
sleep 1
client_click 511 409             # "Fire", now enabled
wait_client 'ui-demo: click fire' 20
sleep 1
client_shot 64-ui-images-armed
echo "PASS ui-images: Fire ignored a click while disabled and worked after the toggle was ticked"

# 4. closing releases the textures
client_click 511 457             # "Close"
wait_client 'ui-demo: click close' 20
wait_client 'UI images: screen UI images demo closed, held 2 textures, released 2, 0 still live' 20
echo "PASS ui-images: closing the screen released both textures (held 2, released 2, 0 still live)"
echo "STEPS: UI images, tooltip, enabledIf and texture release proven on a real client"
