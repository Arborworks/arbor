# check.sh's client steps: keys, chat, action bar, mod screens and rebinding, the UI tree demo, widgets, images and the
# canvas demo, screen hooks on the pause and options screens, then the Mods screen, HUD anchors and join/leave events
# (which ends by disconnecting to the title screen).
source "$REPO/scripts/client-steps-keys-screens.sh"
source "$REPO/scripts/client-steps-ui-layout.sh"
source "$REPO/scripts/client-steps-ui-list.sh"
source "$REPO/scripts/client-steps-ui-slider.sh"
source "$REPO/scripts/client-steps-ui-toggle-cycle.sh"
source "$REPO/scripts/client-steps-ui-images.sh"
source "$REPO/scripts/client-steps-ui-canvas.sh"
source "$REPO/scripts/client-steps-screen-hooks.sh"
source "$REPO/scripts/client-steps-mods-screen.sh"
screen_hooks_title
