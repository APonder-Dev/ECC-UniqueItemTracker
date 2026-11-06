package dev.aponder.uniqueitemtracker;

import com.terraformersmc.modmenu.api.ConfigScreenFactory;
import com.terraformersmc.modmenu.api.ModMenuApi;

/** Only loaded if ModMenu is installed (optional dependency); lets the Mods screen open Settings directly. */
public class ModMenuIntegration implements ModMenuApi {
	@Override
	public ConfigScreenFactory<?> getModConfigScreenFactory() {
		// Lazy: ModMenu may call this before our client entrypoint has run, while instance() is still null.
		return parent -> UniqueItemTrackerClient.instance().settingsScreen(parent);
	}
}
