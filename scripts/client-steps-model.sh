# A screenshot of a display model on the real client: the example mod's windmill (/arbormodel) built from block and item
# display entities that exist only as packets, seen by a vanilla-protocol player (no model code on the client).
# Rerun (JDK 25 and the client files as in scripts/run-test-client.sh):
#   ARBOR_SHOTS=<folder> ARBOR_CLIENT_STEPS=scripts/client-steps-model.sh scripts/run-test-client.sh
# Then crop: convert in.png -crop 854x480+85+80 +repage -strip out.png
# Sourced once the player is in the world with no screen open (1024x640 display, game window 854x480 at 85,80).
sleep 14
echo "op ArborDev" >&3
echo "gamemode spectator ArborDev" >&3
for r in advance_time advance_weather spawn_mobs spawn_monsters send_command_feedback; do echo "gamerule $r false" >&3; done
echo "difficulty peaceful" >&3
sleep 2
echo "execute as ArborDev at @s run arbormodel ArborDev" >&3
wait_for 'model made: windmill with 14 parts' 30
# where the model stands (the example mod logs "<dimension> x, y, z (yaw .., pitch ..)")
read -r MX MY MZ <<< "$(grep -m1 'model made: windmill' "$LOG" | sed -E 's/.* at [^ ]+ ([-0-9.]+), ([-0-9.]+), ([-0-9.]+) \(.*/\1 \2 \3/')"
# the player stands 9 blocks south of the windmill (it faces south), looking north at it
echo "tp ArborDev $MX $(awk "BEGIN{print $MY + 2}") $(awk "BEGIN{print $MZ + 9}") 180 -8" >&3
echo "time set noon" >&3
client_key F1        # hide the HUD and the chat: the example mod's "CENTER" lines and the command echoes stay out of the shot
sleep 8
client_shot model-01
sleep 2
client_shot model-02
echo "execute as ArborDev run arbormodeloff" >&3
wait_for 'model removed: true' 30
sleep 3
client_shot model-03-removed
