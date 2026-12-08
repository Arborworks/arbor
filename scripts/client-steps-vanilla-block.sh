# Phase-0 probe for scripts/run-test-client.sh with ARBOR_CLIENT_VANILLA=1 (a plain 26.3 client, no agent) on a
# server that has hello-registry's registered block: what does a vanilla client do when it is sent a block-state
# id the game's own registry does not have?  Documented in docs/registries-phase0.md, "Phase 0 for blocks".
wait_for 'ArborDev joined the game' 300
sleep 5
echo "execute at ArborDev run setblock ~ ~1 ~3 hello-registry:marble" >&3
sleep 8
client_shot vanilla-after-block
grep -E 'Disconnect|disconnect|lost connection|Exception|Error|Can.t find' "$CLIENT_LOG" | head -12 || true
grep -E 'ArborDev (lost connection|left the game)' "$LOG" | head || true
