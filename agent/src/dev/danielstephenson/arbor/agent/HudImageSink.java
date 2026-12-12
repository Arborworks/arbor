package dev.danielstephenson.arbor.agent;

import dev.danielstephenson.arbor.api.HudCanvas;

/** A {@link HudCanvas} that can also draw a registered game texture (the part of image drawing that touches the game). */
interface HudImageSink extends HudCanvas {
    /** Draws the texture {@code id} (a game {@code Identifier}) stretched over {@code x, y, width, height} GUI pixels. */
    void drawTexture(Object id, int x, int y, int width, int height);
}
