plugins {
	id("dev.kikugie.stonecutter")
}

stonecutter active "26.3"

// See https://stonecutter.kikugie.dev/wiki/config/params
stonecutter parameters {
	swaps["mod_version"] = "\"${property("mod.version")}\";"
	swaps["minecraft"] = "\"${node.metadata.version}\";"

	// Pre-staged for when 1.21.x nodes are added: ResourceLocation was renamed to Identifier
	// in Mojang mappings at 1.21.11; this mod's source already uses the newer "Identifier" name,
	// so this swap goes the other way for anything built *before* 1.21.11.
	replacements {
		string(current.parsed < "1.21.11") {
			replace("Identifier", "ResourceLocation")
		}
	}
}
