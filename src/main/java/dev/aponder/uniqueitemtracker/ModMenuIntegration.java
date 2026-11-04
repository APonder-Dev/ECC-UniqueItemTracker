package dev.aponder.uniqueitemtracker;

import com.terraformersmc.modmenu.api.ConfigScreenFactory;
import com.terraformersmc.modmenu.api.ModMenuApi;

/** Only loaded if ModMenu is installed (optional dependency); lets the Mods screen open Settings directly. */
public class ModMenuIntegration implements ModMenuApi {
	@Override
	public ConfigScreenFactory<?> getModConfigScreenFactory() {
		return UniqueItemTrackerClient.instance()::settingsScreen;
	}
}
