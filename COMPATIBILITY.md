# Cross-version compatibility notes

Where the Minecraft/Fabric API genuinely differs between supported versions, and how this repo
handles it. Keep this updated whenever a new `//? if` guard is added - it's the fastest way to
remember why a line looks the way it does.

Everything below is confirmed by actually compiling and testing that version (`./gradlew
:<version>:build`), not by reading migration notes - several things researched ahead of time
(see git history) turned out wrong once checked against the real decompiled classes:
- The input-event rewrite (`KeyEvent`/`MouseButtonEvent`/`keyPressed(KeyEvent)`) does **not** line
  up with the 1.21.x/26.x version-number switch at all - it's already present at 1.21.11, but not
  at 1.21.1. The exact version it landed at, between 1.21.1 and 1.21.11, is still unverified.
- The GUI rewrite (`GuiGraphics` -> `GuiGraphicsExtractor`) **does** land exactly at 26.1, as
  researched - this part held up.

## 26.1 -> 26.2: screen access moved onto `Minecraft.gui`

`Minecraft.setScreen(Screen)` / `Minecraft.screen` (direct methods/field on `Minecraft`) became
`Minecraft.gui.setScreen(Screen)` / `Minecraft.gui.screen()` (moved onto the `Gui` HUD object) at
26.2. Confirmed by decompiling both versions' `Minecraft.class` - not from secondary sources.

Handled by `ClientScreens.get(Minecraft)` / `ClientScreens.set(Minecraft, Screen)`
([src/main/java/dev/aponder/uniqueitemtracker/ClientScreens.java](src/main/java/dev/aponder/uniqueitemtracker/ClientScreens.java)),
called from `ItemScanner`, `SettingsScreen`, `TrackerScreen` and `UniqueItemTrackerClient` instead
of touching `Minecraft.gui`/`Minecraft.screen` directly.

## Pre-1.21.11 -> 26.1+: GUI rendering rewritten

`Screen.render(GuiGraphics, int, int, float)` became `Screen.extractRenderState(GuiGraphicsExtractor,
int, int, float)` at 26.1 (confirmed: present on 1.21.11, absent on 26.1's predecessor-equivalent
check against 1.21.11's jar). The rename is 1:1 mechanical - every drawing method kept its exact
parameter list, just a new name on a renamed class:

| Old (`GuiGraphics`, pre-26.1) | New (`GuiGraphicsExtractor`, 26.1+) |
| --- | --- |
| `drawString(...)` | `text(...)` |
| `drawCenteredString(...)` | `centeredText(...)` |
| `renderOutline(...)` | `outline(...)` |
| `renderItem(...)` | `item(...)` |
| `fill`, `enableScissor`, `disableScissor` | unchanged |

Handled entirely by `stonecutter.gradle.kts`'s `replacements` block (text substitution on the
chiseled copy) - no `//? if` needed in `TrackerScreen.java`/`SettingsScreen.java` for this one,
since every call site maps 1:1.

`graphics.nextStratum()` is a separate, narrower case: it doesn't exist at all before 1.21.11
(not even on old `GuiGraphics`), so it's gated with its own `//? if >=1.21.11` at its one call
site in `TrackerScreen.java` and simply skipped on older versions - draw order alone already
gives the same visual stacking there.

## Input events: landed somewhere before 1.21.11, exact version unverified

`Screen.mouseClicked(double, double, int)` -> `mouseClicked(MouseButtonEvent, boolean)` and
`Screen.keyPressed(int, int, int)` -> `keyPressed(KeyEvent)`. Originally assumed (wrongly) to line
up with the 26.1 GUI rewrite above - confirmed by decompiling 1.21.1 and 1.21.11 directly that
**both already use the new event-wrapper signatures at 1.21.11**, while 1.21.1 still uses the old
raw-primitive ones. `mouseScrolled(double, double, double, double)` never changed at all across
any of the four wired versions.

Handled in `TrackerScreen.java` by extracting the logic into version-agnostic private helpers
(`handlePopupClick`, `handleListClick`, `handleKeyPressed`) that take plain `double`/`int`, with
two thin `//? if >=1.21.11` gated overrides on top - duplicating only the signature and the
super-call, not the logic.

## 1.21.10 -> 1.21.11: several renames together, not just `ResourceLocation`

Confirmed by decompiling 1.21.1 vs 1.21.11 directly (not from migration notes, which only
mentioned the headline rename):
- `ResourceLocation` -> `Identifier` (the headline rename).
- `ResourceKey<Level>.location()` -> `.identifier()`.
- `Registry<T>.get(ResourceLocation)` -> `.getValue(ResourceLocation)` (only checked for
  `BuiltInRegistries.ITEM`, the one this mod calls - not verified for every registry).
- `KeyMapping`'s plain-`String` category constructor + `KeyMapping.CATEGORY_MISC` etc. constants
  were replaced by the `KeyMapping.Category` record and `KeyMapping.Category.register(Identifier)`.

All four are handled as text `replacements` in `stonecutter.gradle.kts` except the `KeyMapping`
category change, which needed an actual `//? if >=1.21.11` branch in `UniqueItemTrackerClient.java`
since the constructor call itself differs, not just a renamed identifier.

## Fabric API / loader coordinates

Each version's exact `fabric_api`/`fabric_loader` coordinates live in
`stonecutter.properties.toml`, looked up from Fabric's Modrinth listings rather than guessed.
