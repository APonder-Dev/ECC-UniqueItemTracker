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
	id("dev.kikugie.loom-back-compat") version "0.4.4"

	id("org.gradle.toolchains.foojay-resolver-convention") version "1.0.0"
}

stonecutter {
	create(rootProject) {
		// 26.1/26.3/26.4: current GuiGraphicsExtractor/KeyEvent GUI API.
		// 1.21.1/1.21.11: old Screen.render/GuiGraphics API. See COMPATIBILITY.md.
		versions("1.21.1", "1.21.11", "26.1", "26.3", "26.4")
		vcsVersion = "26.3"
	}
}

rootProject.name = "unique-item-tracker"
