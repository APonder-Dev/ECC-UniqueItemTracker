plugins {
	// Applies the correct Loom variant based on the Minecraft version (obfuscated vs. not).
	id("dev.kikugie.loom-back-compat")
}

repositories {
	maven("https://maven.terraformersmc.com/releases/") { name = "TerraformersMC" } // ModMenu
}

// DO NOT set group = ... here - Stonecutter manages it from stonecutter.properties.toml.
version = "${property("mod.version")}-mc${sc.current.version}"
base.archivesName = property("mod.id") as String

val requiredJava: JavaVersion = when {
	sc.current.parsed >= "26.1" -> JavaVersion.VERSION_25
	sc.current.parsed >= "1.20.5" -> JavaVersion.VERSION_21
	else -> JavaVersion.VERSION_21
}

dependencies {
	minecraft("com.mojang:minecraft:${sc.current.version}")
	// No-op on 26.1+ (already Mojang-mapped); remaps 1.21.x's obfuscated jar when those nodes land.
	loomx.applyMojangMappings()

	// `mod...` works even on 26.1+ - loom-back-compat converts it as needed.
	modImplementation("net.fabricmc:fabric-loader:${sc.properties.get<String>("deps.fabric_loader")}")
	modImplementation("net.fabricmc.fabric-api:fabric-api:${sc.properties.get<String>("deps.fabric_api")}")
	// Optional: only wired at compile time so the Settings screen shows up in the Mods menu.
	// Never bundled or required - the mod works fine without ModMenu installed.
	modCompileOnly("com.terraformersmc:modmenu:${sc.properties.get<String>("deps.modmenu")}")

	testImplementation(platform("org.junit:junit-bom:5.13.4"))
	testImplementation("org.junit.jupiter:junit-jupiter")
	testRuntimeOnly("org.junit.platform:junit-platform-launcher")
}

loom {
	fabricModJsonPath = rootProject.file("src/main/resources/fabric.mod.json")

	runConfigs.all {
		preferGradleTask = true
		generateRunConfig = true
		runDirectory = rootProject.file("run") // shared across version nodes
	}
}

java {
	targetCompatibility = requiredJava
	sourceCompatibility = requiredJava

	toolchain {
		languageVersion = JavaLanguageVersion.of(requiredJava.majorVersion)
	}
}

tasks {
	processResources {
		val props = buildMap {
			put("version", sc.properties.get<String>("mod.version"))
			put("minecraft_dep", sc.properties.get<String>("mod.mc_compat"))
			put("java_dep", requiredJava.majorVersion)
			put("loader_dep", sc.properties.get<String>("deps.fabric_loader"))
		}
		inputs.properties(props)
		filesMatching("fabric.mod.json") { expand(props) }
	}

	test {
		useJUnitPlatform()
	}

	register<Copy>("buildAndCollect") {
		group = "build"
		description = "Builds the mod jar and copies it to build/libs/{mod version}/"
		from(loomx.modJar.flatMap { it.archiveFile })
		into(rootProject.layout.buildDirectory.file("libs/${property("mod.version")}"))
	}
}
