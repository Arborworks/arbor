# Real-client proof of the minimap core (Client.world(), HudCanvas.image, the server feature policy), sourced by
# client-steps-all.sh (or run alone: ARBOR_CLIENT_STEPS=scripts/client-steps-minimap.sh scripts/run-test-client.sh).
# The example server mod sets minimap=surface; key N asks it to flip the policy to off and back.
wait_client 'network: server feature policies: .*minimap=surface' 30
wait_client 'minimap: server policy is surface' 30
wait_client 'minimap: drawn 32x32 around the player, [1-9][0-9]* columns loaded, dimension minecraft:overworld' 60
sleep 2
client_shot 50-minimap-surface
mkdir -p "$REPO/docs/media"
cp "$SHOTS/50-minimap-surface.png" "$REPO/docs/media/ui-minimap-core.png"
client_key n
wait_for 'minimap policy flipped to off' 20
wait_client 'network: server feature policies: .*minimap=off' 20
wait_client 'minimap: disabled by server, note shown' 20
sleep 1
client_shot 51-minimap-off
client_key n
wait_for 'minimap policy flipped to surface' 20
wait_client 'minimap: server policy is surface' 20
echo "STEPS: the minimap drew from Client.world() and obeyed the server's policy (surface, off, surface) on a real client"
