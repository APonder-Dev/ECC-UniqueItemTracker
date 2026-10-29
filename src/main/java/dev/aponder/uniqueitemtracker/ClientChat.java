package dev.aponder.uniqueitemtracker;

import net.minecraft.network.chat.Component;
import net.minecraft.world.entity.player.Player;

/** {@code Player.sendSystemMessage(Component)} was {@code displayClientMessage(Component, boolean)} before 26.1. */
final class ClientChat {
	private ClientChat() {}

	static void send(Player player, Component message) {
		//? if >=26.1 {
		player.sendSystemMessage(message);
		//?} else
		/*player.displayClientMessage(message, false);*/
	}
}
