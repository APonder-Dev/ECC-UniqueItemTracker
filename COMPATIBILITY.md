# Cross-version compatibility notes

Where the Minecraft/Fabric API genuinely differs between supported versions, and how this repo
handles it. Keep this updated whenever a new `//? if` guard is added - it's the fastest way to
remember why a line looks the way it does.

Everything below is confirmed by actually compiling and testing that version (`./gradlew
:<version>:build`), not by reading migration notes - several things researched ahead of time
(see git history) turned out wrong once checked against the real decompiled classes:
- The input-event rewrite (`KeyEvent`/`MouseButtonEvent`/`keyPressed(KeyEvent)`) does **not** line
  up with the 1.21.x/26.x version-number switch at all - it's already present at 1.21.11, but not
  at 1.21.1. The versions in between are messier still; see "Widening 1.21.x coverage" below.
- The GUI rewrite (`GuiGraphics` -> `GuiGraphicsExtractor`) **does** land exactly at 26.1, as
  researched - this part held up.

## 26.1 -> 26.2: screen access moved onto `Minecraft.gui`

`Minecraft.setScreen(Screen)` / `Minecraft.screen` (direct methods/field on `Minecraft`) became
`Minecraft.gui.setScreen(Screen)` / `Minecraft.gui.screen()` (moved onto the `Gui` HUD object) at
26.2. Confirmed by decompiling both versions' `Minecraft.class` - not from secondary sources.

Handled by `ClientScreens.get(Minecraft)` / `ClientScreens.set(Minecraft, Screen)`
([src/main/java/dev/aponder/uniqueitemtracker/compat/ClientScreens.java](src/main/java/dev/aponder/uniqueitemtracker/compat/ClientScreens.java)),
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

## Chat click/hover events, toasts and in-screen key presses

All confirmed with `javap` against each wired version's mapped jar, then by compiling:
- **Click/hover events** (`compat/ChatEvents`): 1.21.1 builds them with `new ClickEvent(Action, String)` /
  `new HoverEvent(Action, value)`; by 1.21.11 they're one record per action
  (`ClickEvent.RunCommand`, `ClickEvent.SuggestCommand`, `HoverEvent.ShowText`).
- **Toasts** (`compat/ClientToasts`): `Minecraft.getToasts()` (a `ToastComponent`) on 1.21.1;
  `Minecraft.getToastManager()` on 1.21.11 and 26.1; `Minecraft.gui.toastManager()` on 26.3, where
  `SystemToast.multiline(...)` no longer exists and the toast is built with its constructor. The
  `>=26.2` guard assumes this moved together with screens (see above); 26.2 itself isn't wired up,
  so that's unverified.
- **Key presses inside screens**: Fabric's `ScreenKeyboardEvents.AfterKeyPress` takes
  `(Screen, int key, int scancode, int modifiers)` on 1.21.1 and `(Screen, KeyEvent)` from 1.21.11,
  matching `KeyMapping.matches(int, int)` vs `matches(KeyEvent)`. Same boundary as the input-event
  rewrite above, so it shares its `//? if >=1.21.11`.

## Widening 1.21.x coverage (1.21.2-1.21.10): not a simple range-widen

Investigated 2026-11-04 by actually compiling probe `//? if` nodes for 1.21.2, 1.21.3, 1.21.5,
1.21.8, 1.21.9, and 1.21.10 against the old (pre-26.1/pre-1.21.11) API branch this mod's 1.21.1
and 1.21.11 nodes share. The result is **not monotonic** - it does not simply get "newer" from
1.21.1 to 1.21.11 - so widening the existing range is real porting work, not a config change:

- **1.21.1**: baseline. `BuiltInRegistries.ITEM.get(ResourceLocation)` returns `Item` directly;
  old `Screen.render`/`GuiGraphics`; old `mouseClicked`/`keyPressed` raw-primitive signatures;
  `KeyMapping.CATEGORY_MISC` exists.
- **1.21.2 through at least 1.21.8**: `BuiltInRegistries.ITEM.get(...)` already returns
  `Optional<Reference<Item>>` instead of `Item` - confirmed broken as early as 1.21.2, the very
  next patch after 1.21.1. Everything else (GUI, input events, `KeyMapping.CATEGORY_MISC`) is
  still exactly like 1.21.1 at 1.21.8.
- **1.21.9 and 1.21.10**: already use the *new* `GuiGraphicsExtractor`/`extractRenderState` GUI
  API, the new `mouseClicked(MouseButtonEvent, boolean)`/`keyPressed(KeyEvent)` signatures, and
  `KeyMapping.Category` (no more `CATEGORY_MISC`) - the same shape as 26.1+, not 1.21.11. Still
  uses `ResourceLocation`, not `Identifier`.
- **1.21.11**: reverts to the 1.21.1-style old GUI/input/`KeyMapping` API (confirmed earlier,
  see above) while adding `Identifier` and `BuiltInRegistries.ITEM.getValue(...)`. It is closer
  to 1.21.1 than to 1.21.9/1.21.10 immediately before it.

Net effect: properly covering 1.21.2-1.21.10 needs at least three more eras handled (the registry
`Optional` change, and the 1.21.9/1.21.10 "early" GUI+input+KeyMapping rewrite), on top of the two
already handled for 1.21.1/1.21.11/26.x. Deferred for v1.0.0 as a result - revisit as a follow-up
release, and re-probe rather than trust this summary once any new version is actually wired up,
since several boundaries here (e.g. the upper edge of the 1.21.2-1.21.8 Optional-registry era, and
the lower edge of the 1.21.9/1.21.10 early-rewrite era) were narrowed to a single patch but not
exhaustively checked between every version in the gaps (1.21.4, 1.21.6, 1.21.7).

## 26.3 -> 26.4: render parameters moved onto the graphics object

Confirmed with `javap` against the 26.3 and 26.4 mapped jars, then by compiling:
- `Screen.extractRenderState(GuiGraphicsExtractor, int mouseX, int mouseY, float partialTick)`
  became `extractRenderState(GuiGraphicsExtractor)`; the mouse position and partial tick are now
  `graphics.mouseX()` / `mouseY()` / `partialTicks()`. `TrackerScreen` and `SettingsScreen` each
  have a `//? if >=26.4` pair of method headers; the bodies are shared.
- `AbstractWidget.visible` became protected, with `setVisible(boolean)` added (26.4 only - older
  versions have no setter, so the field write stays behind the guard).
- `SimpleSoundInstance.forUI(Holder<SoundEvent>, float pitch)` was removed; `forUI(Holder)` uses the
  same default pitch of 1.
- Setting 26.4 up needs Fabric Loom 1.19 or newer: Loom 1.18 fails while reading 26.4's version
  metadata (`NumberFormatException: For input string: "3-mojang"`). Loom 1.20 needs Gradle 9.9+,
  so this repo is on 1.19.7 for now.
- Fabric API for 26.4 requires Fabric Loader 0.20.0+, so the 26.4 node overrides
  `deps.fabric_loader` in `stonecutter.properties.toml` (the jar then declares `>=0.20.1`); the
  other nodes keep the global 0.19.5.

## Fabric API / loader coordinates

Each version's exact `fabric_api`/`fabric_loader` coordinates live in
`stonecutter.properties.toml`, looked up from Fabric's Modrinth listings rather than guessed.
