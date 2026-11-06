package dev.aponder.uniqueitemtracker.compat;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.components.toasts.SystemToast;
import net.minecraft.network.chat.Component;

/**
 * Where toasts live: {@code Minecraft.getToasts()} on 1.21.1, {@code getToastManager()} from 1.21.11,
 * and {@code Minecraft.gui.toastManager()} from 26.2 (with the same move as screens, see ClientScreens),
 * where {@code SystemToast.multiline(...)} is also gone.
 */
public final class ClientToasts {
	private ClientToasts() {}

	public static void show(Minecraft client, SystemToast.SystemToastId id, Component title, Component body) {
		//? if >=26.2 {
		client.gui.toastManager().addToast(new SystemToast(id, title, body));
		//?} else if >=1.21.11 {
		/*client.getToastManager().addToast(SystemToast.multiline(client, id, title, body));*/
		//?} else
		/*client.getToasts().addToast(SystemToast.multiline(client, id, title, body));*/
	}
}
