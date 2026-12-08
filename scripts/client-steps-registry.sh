# Phase-3 proof for scripts/run-test-client.sh: an Arbor client with hello-registry's registered item joins a
# server that has it too:
#   ARBOR_SERVER_MODS=build/jars/hello-registry.jar ARBOR_CLIENT_MODS=build/jars/hello-registry.jar \
#     ARBOR_CLIENT_STEPS=scripts/client-steps-registry.sh scripts/run-test-client.sh
# Sourced once the player is in the world (helpers: client_key, client_shot, wait_client, wait_for).
wait_client 'registered item hello-registry:gem (id [0-9]*)' 5
wait_client 'network: registered items match the server.s (hello-registry:gem,block hello-registry:marble)' 30
wait_for 'network: ArborDev has the same registered items (hello-registry:gem,block hello-registry:marble)' 30
echo "give ArborDev hello-registry:gem 5" >&3
wait_for 'Gave 5 \[item.hello-registry.gem\] to ArborDev' 20
sleep 3
client_shot 05-registered-gem
# Hotbar slot 1 (the first free hotbar slot of the fresh player) must show the pack's blue gem, drawn by the
# real client from an item that really is in its registry: not the missing-model magenta, not an error.
GEM_PIXEL=$(convert "$SHOTS/05-registered-gem.png" -format '%[pixel:p{350,537}]' info:)
python3 -I -c 'import re,sys; r,g,b=map(int,re.findall(r"\d+",sys.argv[1])[:3]); sys.exit(0 if b>180 and r<90 else 1)' "$GEM_PIXEL" \
  || { echo "the registered gem in hotbar slot 1 is not the pack's blue gem: $GEM_PIXEL" >&2; exit 1; }
echo "proof: the registered hello-registry:gem renders on the real client with the pushed pack's model (hotbar pixel $GEM_PIXEL)"
# The server's own /gem (the API's ItemHandle.give) puts one more on the stack.
echo "gem ArborDev" >&3
wait_for 'gave 1 x hello-registry:gem (registered item) to ArborDev' 20
! grep -q 'ArborDev lost connection' "$LOG" || { echo "the Arbor client was disconnected" >&2; exit 1; }
echo "proof: Arbor client with the same mod joined, holds the registered item, stays connected"
# EXPERIMENTAL registered block (docs/registries-phase0.md "Phase 0 for blocks"): the same mod's block, placed with
# /setblock in front of the player, must be drawn by the real client from the pack's blockstate and model: not the
# missing-model magenta/black cube, and the client stays connected.
wait_client 'registered block hello-registry:marble' 5
echo "execute at ArborDev run setblock ~ ~1 ~3 hello-registry:marble" >&3
wait_for 'Changed the block at' 20
sleep 4
client_shot 06-registered-block
W=$(convert "$SHOTS/06-registered-block.png" -format '%w' info:); H=$(convert "$SHOTS/06-registered-block.png" -format '%h' info:)
# the average colour of a patch left of the crosshair, inside the block's face
MARBLE_PIXEL=$(convert "$SHOTS/06-registered-block.png" -crop "20x20+$((W / 2 - 40))+$((H / 2 + 10))" +repage -resize '1x1!' -format '%[pixel:p{0,0}]' info:)
python3 -I -c 'import re,sys; r,g,b=map(int,re.findall(r"\d+",sys.argv[1])[:3]); sys.exit(0 if r>150 and 70<g<190 and b<90 else 1)' "$MARBLE_PIXEL" \
  || { echo "the registered block in front of the player is not the pack's orange marble: $MARBLE_PIXEL" >&2; exit 1; }
echo "proof: the registered hello-registry:marble block renders on the real client from the pushed pack's blockstate and model (face patch average $MARBLE_PIXEL)"
! grep -q 'ArborDev lost connection' "$LOG" || { echo "the Arbor client was disconnected by the block" >&2; exit 1; }
echo "proof: Arbor client with the same mod sees the registered block and stays connected"
