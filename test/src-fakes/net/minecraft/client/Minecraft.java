package net.minecraft.client;

import net.minecraft.client.gui.Gui;

/** Test stand-in (not game code): public final {@code gui}; {@code execute} runs at once. */
public class Minecraft {
    public final Gui gui = new Gui();

    public void execute(Runnable task) { task.run(); }
}
