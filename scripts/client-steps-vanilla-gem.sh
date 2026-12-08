# Phase-2 probe for scripts/run-test-client.sh with ARBOR_CLIENT_VANILLA=1 (a plain 26.3 client, no agent) on a
# server that has hello-registry's registered item: what does a vanilla client do when it is sent an item
# id the game's own registry does not have?  The result is documented in docs/registries-phase0.md.
wait_for 'ArborDev joined the game' 300
sleep 5
echo "give ArborDev hello-registry:gem 1" >&3
sleep 8
client_shot vanilla-after-gem
grep -E 'Disconnect|disconnect|lost connection|Exception|Error|Can.t find' "$CLIENT_LOG" | head -12 || true
grep -E 'ArborDev (lost connection|left the game)|Gave' "$LOG" | head || true
