package dev.aponder.uniqueitemtracker.compat;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.Screen;

/** Screen access moved from {@code Minecraft} onto {@code Minecraft.gui} at Minecraft 26.2. */
public final class ClientScreens {
	private ClientScreens() {}

	public static Screen get(Minecraft client) {
		//? if >=26.2 {
		return client.gui.screen();
		//?} else
		/*return client.screen;*/
	}

	public static void set(Minecraft client, Screen screen) {
		//? if >=26.2 {
		client.gui.setScreen(screen);
		//?} else
		/*client.setScreen(screen);*/
	}
}
