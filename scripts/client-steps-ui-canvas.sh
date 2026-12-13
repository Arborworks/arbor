# Real-client proof of the UI canvas (Ui.canvas), sourced by client-steps-all.sh (or run alone:
#   ARBOR_CLIENT_STEPS=scripts/client-steps-ui-canvas.sh scripts/run-test-client.sh).
# Opens the example mod's "Canvas demo" with V: a gradient, outlines, scaled text, a vanilla texture and items drawn by
# a mod painter, plus two magenta bands that deliberately overflow the canvas. The agent logs the canvas rectangle in GUI
# coordinates; the pixel check maps it to the screenshot (window offset and GUI scale are measured from the window
# size) and requires magenta INSIDE the rectangle and none OUTSIDE it (scissor clipping). Then the Pose button opens the
# pose demo (nested clips, rotation, scaled items, the player model), which gets the same outside-the-rectangle check.
client_click() { xdotool mousemove "$1" "$2"; sleep 0.5; xdotool click 1; }

# clip_check <shot> <WxH>: reads the agent's last "canvas: drawing WxH at X,Y on a SWxSH screen" line, assumes the
# 854x480 game window at (85,80) (the harness layout) and counts magenta pixels (r>220, g<40, b>220) with ImageMagick:
# at least 50 inside the canvas rectangle (1 px slack) and none outside it.
clip_check() {
    local shot="$SHOTS/$1.png" line cw ch cx cy sw x0 y0 x1 y1 mask total inside outside
    line=$(grep -oE "canvas: drawing $2 at [0-9]+,[0-9]+ on a [0-9]+x[0-9]+ screen" "$CLIENT_LOG" | tail -1 || true)
    [ -n "$line" ] || { echo "clip-check $1: no canvas rectangle logged for $2"; return 1; }
    read -r cw ch cx cy sw < <(echo "$line" | sed -E 's/.* ([0-9]+)x([0-9]+) at ([0-9]+),([0-9]+) on a ([0-9]+)x[0-9]+ screen/\1 \2 \3 \4 \5/')
    read -r x0 y0 x1 y1 < <(awk -v cw="$cw" -v ch="$ch" -v cx="$cx" -v cy="$cy" -v sw="$sw" 'BEGIN {
        s = 854 / sw; x0 = cx * s - 1; y0 = cy * s - 1; x1 = (cx + cw) * s + 1; y1 = (cy + ch) * s + 1
        if (x0 < 0) x0 = 0; if (y0 < 0) y0 = 0; if (x1 > 854) x1 = 854; if (y1 > 480) y1 = 480
        printf "%d %d %d %d\n", int(x0), int(y0), int(x1 + 0.999), int(y1 + 0.999) }')
    mask=$(mktemp --suffix=.png)
    convert "$shot" -crop 854x480+85+80 +repage -fx '(r>220/255 && g<40/255 && b>220/255) ? 1 : 0' -colorspace Gray "$mask"
    total=$(convert "$mask" -format '%[fx:round(mean*w*h)]' info:)
    inside=$(convert "$mask" -crop "$((x1 - x0))x$((y1 - y0))+$x0+$y0" +repage -format '%[fx:round(mean*w*h)]' info:)
    rm -f "$mask"
    outside=$((total - inside))
    echo "clip-check $1: window rect $x0,$y0..$x1,$y1 magenta inside=$inside outside=$outside"
    [ "$inside" -ge 50 ] && [ "$outside" -eq 0 ]
}

wait_client 'registered 8 mod key' 30
client_key v
wait_client 'key canvas-demo pressed' 20
wait_client 'canvas-demo: drawn 240x110' 20
wait_client 'canvas: drawing 240x110 at' 20
sleep 8                         # the chat-verification toast of a fresh join has gone by then
client_shot 42-ui-canvas
sleep 1
client_shot 43-ui-canvas-steady
clip_check 42-ui-canvas 240x110 || { echo "STEPS-FAIL: canvas drawing escaped its rectangle (or never appeared)"; return 1 2>/dev/null || exit 1; }
echo "STEPS: scissor clipping held: magenta overflow drawn by the painter stayed inside the canvas rectangle"
client_click 405 457            # "Pose"
wait_client 'canvas-demo: click pose' 20
wait_client 'canvas-pose: drawn 240x130' 20
wait_client 'canvas: drawing 240x130 at' 20
sleep 3
client_shot 44-ui-canvas-pose
clip_check 44-ui-canvas-pose 240x130 || { echo "STEPS-FAIL: pose canvas drawing escaped its rectangle"; return 1 2>/dev/null || exit 1; }
echo "STEPS: nested clip regions, rotation and scaled items stayed clipped on a real client"
client_click 510 477            # "Close" of the pose screen
wait_client 'canvas-pose: click close' 20
client_click 617 457            # closing the pose screen returns to the canvas demo: "Close" there
wait_client 'canvas-demo: click close' 20
sleep 1
echo "STEPS: the UI canvas drew a gradient, outlines, scaled text, a texture, items, a pose and clip demo on a real client"
