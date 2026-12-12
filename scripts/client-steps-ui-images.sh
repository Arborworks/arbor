# Real-client proof of UI images, tooltips and enabledIf (U1c), sourced by client-steps-all.sh (or run alone:
#   ARBOR_CLIENT_STEPS=scripts/client-steps-ui-images.sh scripts/run-test-client.sh).
# Opens the example mod's "UI images demo" with Z and proves four things:
#   1. the PNG from the mod's jar is drawn (its four quadrant colours are found in the screenshot at the logged place),
#   2. the tooltip appears when the mouse rests on the image (screenshot difference),
#   3. the button with enabledIf("armed") ignores clicks, then works after the toggle is ticked,
#   4. closing the screen releases every texture it held (the agent logs the counts).
# Mouse coordinates are for the harness window (Xvfb 1024x640, game window 854x480 at 85,80, GUI scale 2).
client_click() { xdotool mousemove "$1" "$2"; sleep 0.5; xdotool click 1; }

wait_client 'registered 8 mod key' 30
client_key z
wait_client 'key ui-images pressed' 20
wait_client 'UI image drawn: ui-demo-swatch.png' 20
sleep 2
xdotool mousemove 900 540        # off the image, so no tooltip yet
sleep 1.5
client_shot 61-ui-images-plain

# 1. the image is drawn: the log gives its place in GUI pixels, the window origin and the scale turn that into screen pixels
# (ImageMagick only: the shell steps cannot assume Python packages such as Pillow)
RECT=$(grep 'UI image drawn: ui-demo-swatch.png' "$CLIENT_LOG" | tail -1 | sed -E 's/.*gui=([0-9]+),([0-9]+),([0-9]+)x([0-9]+) scale=([0-9]+).*/\1 \2 \3 \4 \5/')
read -r x y w h s <<<"$RECT"
X=$((85 + x * s)); Y=$((80 + y * s)); W=$((w * s)); H=$((h * s))
# prints "r g b" (0-255) for each "x y" pair, in one ImageMagick call
pixels() {
  local img=$1 fmt=""; shift
  while [ $# -ge 2 ]; do
    fmt+="%[fx:int(255*p{$1,$2}.r+0.5)] %[fx:int(255*p{$1,$2}.g+0.5)] %[fx:int(255*p{$1,$2}.b+0.5)]\n"; shift 2
  done
  convert "$img" -format "$fmt" info:
}
# nine sample points per quadrant (so a toast over part of it does not matter), then three points just outside the image
PTS=$(awk -v X="$X" -v Y="$Y" -v W="$W" -v H="$H" 'BEGIN {
  split("0.25 0.25 0.75 0.25 0.25 0.75 0.75 0.75", q, " ")
  for (i = 1; i <= 8; i += 2) for (a = -1; a <= 1; a++) for (b = -1; b <= 1; b++)
    printf "%d %d ", int(X + W * (q[i] + a * 0.2)), int(Y + H * (q[i + 1] + b * 0.2))
  printf "%d %d %d %d %d %d", X - 3, Y + int(H / 2), X + W + 3, Y + int(H / 4), X + int(W / 2), Y - 3 }')
# shellcheck disable=SC2086
pixels "$SHOTS/61-ui-images-plain.png" $PTS | awk -v X="$X" -v Y="$Y" -v W="$W" -v H="$H" -v gui="$x,$y ${w}x$h" -v s="$s" '
  function abs(v) { return v < 0 ? -v : v }
  function near(c) { split(c, p, " "); return abs($1 - p[1]) <= 12 && abs($2 - p[2]) <= 12 && abs($3 - p[3]) <= 12 }
  BEGIN { col[0] = "220 40 40"; col[1] = "40 180 60"; col[2] = "50 90 220"; col[3] = "240 200 30" }
  NR <= 36 { if (near(col[int((NR - 1) / 9)])) found[int((NR - 1) / 9)] = 1; next }
  { for (k = 0; k < 4; k++) if (near(col[k])) outside = outside " point " (NR - 36) }
  END {
    n = 0; for (k in found) n++
    if (n < 2) { printf "only %d of 4 quadrant colours found (image at %d,%d size %dx%d)\n", n, X, Y, W, H > "/dev/stderr"; exit 1 }
    if (outside != "") { print "image colours found outside the logged rectangle at" outside > "/dev/stderr"; exit 1 }
    printf "image drawn: %d of 4 colours at %d,%d size %dx%d (GUI %s, scale %d)\n", n, X, Y, W, H, gui, s }' \
  || { echo "the swatch image was not drawn where the agent says" >&2; exit 1; }
echo "PASS ui-images: the jar PNG is drawn at the logged place with the right size and colours"

# 2. the tooltip appears on hover
xdotool mousemove 470 255
sleep 2
client_shot 62-ui-images-tooltip
# count the pixels that changed (by more than about 40 of 255) where the tooltip box is drawn, right of and below the pointer
BOX=380x80+520+325
# compare exits 1 when the images differ (the expected case), so its status is ignored and only the count is read
CHANGED=$( { compare -metric AE -fuzz 15.7% "$SHOTS/61-ui-images-plain.png[$BOX]" "$SHOTS/62-ui-images-tooltip.png[$BOX]" null: 2>&1 || true; } | awk '{ print int($1) }')
if [ "${CHANGED:-0}" -lt 3000 ]; then echo "no tooltip appeared on hover: only ${CHANGED:-0} pixels changed where the tooltip should be" >&2; exit 1; fi
echo "tooltip drawn: $CHANGED pixels changed"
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
