# Phase-3 proof for scripts/run-test-client.sh: an Arbor client with hello-registry's registered item joins a
# server that has it too:
#   ARBOR_SERVER_MODS=build/jars/hello-registry.jar ARBOR_CLIENT_MODS=build/jars/hello-registry.jar \
#     ARBOR_CLIENT_STEPS=scripts/client-steps-registry.sh scripts/run-test-client.sh
# Sourced once the player is in the world (helpers: client_key, client_shot, wait_client, wait_for).
wait_client 'registered item hello-registry:gem (id [0-9]*)' 5
wait_client 'network: registered items match the server.s (hello-registry:gem)' 30
wait_for 'network: ArborDev has the same registered items (hello-registry:gem)' 30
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
