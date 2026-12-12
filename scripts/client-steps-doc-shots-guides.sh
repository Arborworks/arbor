# Screenshots for README.md, docs/getting-started.md, docs/hooks.md and docs/mod-metadata.md: the tutorial mod
# (greeter) as server and client mod next to the example mod. Rerun (from this checkout, jars built with
# `./gradlew jars :examples:getting-started:jar`; JDK 25 and the client files as in scripts/run-test-client.sh):
#   ARBOR_SHOTS=<folder> ARBOR_SERVER_MODS=examples/getting-started/build/libs/greeter.jar \
#   ARBOR_CLIENT_MODS=examples/getting-started/build/libs/greeter.jar \
#   ARBOR_CLIENT_STEPS=scripts/client-steps-doc-shots-guides.sh scripts/run-test-client.sh
# Then crop each shot: convert in.png -crop 854x480+85+80 +repage -strip out.png
# Sourced once the player is in the world with no screen open (1024x640 display, game window 854x480 at 85,80).
client_click() { xdotool mousemove "$1" "$2"; sleep 0.5; xdotool click 1; }
chat_cmd() { client_key t; sleep 1; xdotool type --delay 40 "$1"; sleep 0.5; client_key Return; }

wait_client 'HUD text drawn' 60
sleep 12
# Chat history open: the join greetings of the server mods (greeter and the example mod) and the client mod's line
client_key t
sleep 2
client_shot g01-chat-greeting
client_key Escape
sleep 1
chat_cmd "/greet Alex"
sleep 1.5
client_shot g02-greet-reply
sleep 9
chat_cmd "/hello"
sleep 1.5
client_shot g03-hello-reply
sleep 9
# Mods screen from the pause menu
client_key Escape
sleep 2
client_click 153 108
wait_client 'mods screen:' 20
sleep 2
client_shot g04-mods-screen
