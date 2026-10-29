plugins {
	id("dev.kikugie.stonecutter")
}

stonecutter active "26.3"

// See https://stonecutter.kikugie.dev/wiki/config/params
stonecutter parameters {
	swaps["mod_version"] = "\"${property("mod.version")}\";"
	swaps["minecraft"] = "\"${node.metadata.version}\";"

	replacements {
		// ResourceLocation was renamed to Identifier in Mojang mappings at 1.21.11; this mod's
		// source already uses the newer names, so these swaps go the other way before that.
		// Confirmed by decompiling both 1.21.1 and 1.21.11's actual classes.
		string(current.parsed < "1.21.11") {
			replace("Identifier", "ResourceLocation")
			replace(".identifier()", ".location()") // ResourceKey<Level>.identifier() -> .location()
			replace("BuiltInRegistries.ITEM.getValue(", "BuiltInRegistries.ITEM.get(")
		}

		// The GUI rewrite (Screen.render -> Screen.extractRenderState, GuiGraphics ->
		// GuiGraphicsExtractor) landed at 26.1. Everything renamed below is a 1:1 mechanical
		// rename with identical parameters on both sides - confirmed by decompiling both
		// GuiGraphics (1.21.11) and GuiGraphicsExtractor (26.1).
		string(current.parsed < "26.1") {
			replace("extractRenderState", "render")
			replace("GuiGraphicsExtractor", "GuiGraphics")
			replace("graphics.text(", "graphics.drawString(")
			replace("graphics.centeredText(", "graphics.drawCenteredString(")
			replace("graphics.outline(", "graphics.renderOutline(")
			replace("graphics.item(", "graphics.renderItem(")
		}
	}
}
