package dev.aponder.uniqueitemtracker.compat;

import net.minecraft.network.chat.ClickEvent;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.HoverEvent;
import net.minecraft.network.chat.Style;

/** Click/hover events became one record per action (ClickEvent.RunCommand etc.) by 1.21.11; before that, one class with an Action enum. */
public final class ChatEvents {
	private ChatEvents() {}

	/** Clicking runs {@code command}; hovering shows {@code hover}. */
	public static Style runCommand(Style style, String command, Component hover) {
		//? if >=1.21.11 {
		return style.withClickEvent(new ClickEvent.RunCommand(command)).withHoverEvent(new HoverEvent.ShowText(hover));
		//?} else
		/*return style.withClickEvent(new ClickEvent(ClickEvent.Action.RUN_COMMAND, command)).withHoverEvent(new HoverEvent(HoverEvent.Action.SHOW_TEXT, hover));*/
	}

	/** Clicking puts {@code command} in the chat box without sending it; hovering shows {@code hover}. */
	public static Style suggestCommand(Style style, String command, Component hover) {
		//? if >=1.21.11 {
		return style.withClickEvent(new ClickEvent.SuggestCommand(command)).withHoverEvent(new HoverEvent.ShowText(hover));
		//?} else
		/*return style.withClickEvent(new ClickEvent(ClickEvent.Action.SUGGEST_COMMAND, command)).withHoverEvent(new HoverEvent(HoverEvent.Action.SHOW_TEXT, hover));*/
	}
}
