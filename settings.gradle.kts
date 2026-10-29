pluginManagement {
	repositories {
		mavenCentral()
		gradlePluginPortal()
		maven("https://maven.fabricmc.net/") { name = "FabricMC" }
		maven("https://maven.kikugie.dev/releases") { name = "KikuGie Releases" }
		maven("https://maven.kikugie.dev/snapshots") { name = "KikuGie Snapshots" }
	}
}

plugins {
	// Check the latest version at https://stonecutter.kikugie.dev/blog/changes/0.9
	id("dev.kikugie.stonecutter") version "0.9.8"

	// Picks the right Loom variant per Minecraft version (obfuscated 1.21.x vs. unobfuscated 26.x+).
	// https://codeberg.org/KikuGie/loom-back-compat
	id("dev.kikugie.loom-back-compat") version "0.4.3"

	id("org.gradle.toolchains.foojay-resolver-convention") version "1.0.0"
}

stonecutter {
	create(rootProject) {
		// Wired up now: both already on the current GuiGraphicsExtractor/KeyEvent GUI API, so this
		// proves the Stonecutter mechanism without also needing the 1.21.x API port.
		// 1.21.1 and 1.21.11 are pre-staged in stonecutter.properties.toml and can be added here
		// once the old-API restructure (TrackerScreen/SettingsScreen/UniqueItemTrackerClient) lands.
		versions("26.1", "26.3")
		vcsVersion = "26.3"
	}
}

rootProject.name = "unique-item-tracker"
