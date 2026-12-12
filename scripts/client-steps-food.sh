# Food probe (A6) for scripts/run-test-client.sh, usually with ARBOR_CLIENT_VANILLA=1 (a plain 26.3 client, no
# agent): hello-arbor's Berry Pie is a paper stand-in with vanilla food, consumable, use_remainder and profile
# components. Does a vanilla client show the head model, eat it (hold right click) and get Speed and a bowl back?
#   ARBOR_CLIENT_VANILLA=1 ARBOR_CLIENT_STEPS=scripts/client-steps-food.sh scripts/run-test-client.sh
wait_for 'ArborDev joined the game' 300
sleep 5
echo "gamemode survival ArborDev" >&3
echo "clear ArborDev" >&3
# Hungry, so the pie can be eaten even without alwaysEdible; the pie is in the selected hotbar slot.
echo "effect give ArborDev minecraft:hunger 5 255 true" >&3
sleep 6
echo "pie ArborDev" >&3
wait_for 'gave 1 x hello-arbor:pie (stand-in minecraft:paper) to ArborDev' 30
sleep 3
client_shot food-01-holding-pie
w=$(client_window); [ -n "$w" ] && xdotool windowfocus --sync "$w" 2>/dev/null || true
xdotool mousedown 3; sleep 4; xdotool mouseup 3
sleep 2
client_shot food-02-after-eating
echo "data get entity ArborDev active_effects" >&3
wait_for 'ArborDev has the following entity data: .*minecraft:speed' 30
echo "data get entity ArborDev Inventory" >&3
wait_for 'ArborDev has the following entity data: .*minecraft:bowl' 30
echo "STEPS: a vanilla client ate the Berry Pie (Speed applied, bowl left); see food-01/food-02 screenshots"
