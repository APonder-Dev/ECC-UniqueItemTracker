# Cross-version compatibility notes

Where the Minecraft/Fabric API genuinely differs between supported versions, and how this repo
handles it. Keep this updated whenever a new `//? if` guard is added - it's the fastest way to
remember why a line looks the way it does.

## 26.1 -> 26.2: screen access moved onto `Minecraft.gui`

`Minecraft.setScreen(Screen)` / `Minecraft.screen` (direct methods/field on `Minecraft`) became
`Minecraft.gui.setScreen(Screen)` / `Minecraft.gui.screen()` (moved onto the `Gui` HUD object) at
26.2. Confirmed by decompiling both versions' `Minecraft.class` - not from secondary sources.

Handled by `ClientScreens.get(Minecraft)` / `ClientScreens.set(Minecraft, Screen)`
([src/main/java/dev/aponder/uniqueitemtracker/ClientScreens.java](src/main/java/dev/aponder/uniqueitemtracker/ClientScreens.java)),
called from `ItemScanner`, `SettingsScreen`, `TrackerScreen` and `UniqueItemTrackerClient` instead
of touching `Minecraft.gui`/`Minecraft.screen` directly.

## 1.21.x -> 26.1: GUI rendering and input APIs rewritten (not yet ported)

Per Fabric/NeoForge migration notes (unverified against actual 1.21.x mappings - verify before
relying on this when porting):

- `Screen.render(GuiGraphics, int, int, float)` became `Screen.extractRenderState(GuiGraphicsExtractor, int, int, float)`.
  `GuiGraphics` drawing methods (e.g. `drawString`, `blit`) were renamed on `GuiGraphicsExtractor`
  (e.g. `text`, `item`).
- `Screen.mouseClicked(double, double, int)` became `Screen.mouseClicked(MouseButtonEvent, boolean)`.
- `Screen.keyPressed(int, int, int)` became `Screen.keyPressed(KeyEvent)`.

`TrackerScreen.java` and `SettingsScreen.java` are saturated with the new-era API (not just a
handful of calls), so porting to 1.21.x needs the method bodies themselves gated with `//? if`,
not a shim like `ClientScreens`.

## 1.21.10 -> 1.21.11: `ResourceLocation` renamed to `Identifier` (not yet ported)

Per NeoForge 1.21.11 release notes (unverified against actual mappings diff - verify before
relying on this). This mod's source already uses `Identifier` (the newer name); a pre-staged
`replacements` block in `stonecutter.gradle.kts` swaps it back to `ResourceLocation` for versions
before 1.21.11, but hasn't been exercised by an actual build yet since no 1.21.x node is wired up.

## Fabric API / loader coordinates

Each version's exact `fabric_api`/`fabric_loader` coordinates live in
`stonecutter.properties.toml`, looked up from Fabric's Modrinth listings rather than guessed.
