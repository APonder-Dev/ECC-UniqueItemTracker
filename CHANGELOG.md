# Changelog

All notable changes to this project are documented here.

## [1.0.0] - 2026-11-04

Initial public release, with support for Minecraft 1.21.1, 1.21.11, 26.1, and 26.3.

### Added
- Keyboard navigation in the tracker list: up/down to move one item, page up/down to move
  a full panel, home/end to jump to the top/bottom.
- Show and Sort are now click-to-open dropdowns instead of click-to-cycle buttons.
- Favorites: pin items from the detail panel; filter the list to favorites only.
- Multi-version build support via Stonecutter, targeting Minecraft 1.21.1, 1.21.11, 26.1
  and 26.3 from one shared source tree. See [COMPATIBILITY.md](COMPATIBILITY.md) for the
  API differences handled between versions.
- `ClientScreens` and `ClientChat` shims to bridge API changes across versions
  (`Minecraft.gui.screen()`/`setScreen(...)` split, `sendSystemMessage` vs
  `displayClientMessage`).
- CI build workflow (`.github/workflows/build.yml`) matrixed over all four supported
  Minecraft versions.
- Optional ModMenu integration: the Settings screen is reachable from the Mods menu when
  ModMenu is installed; the mod works identically without it.
- All player-facing text (chat messages, GUI labels, tooltips, settings) now goes through
  the Fabric lang system, making the mod translatable.
- `LICENSE` (MIT) and a mod icon.
- Source split from one flat package into `command`/`data`/`parse`/`scan`/`gui`/`compat`
  packages; tests split to mirror it.

### Changed
- Delete now fires instantly (no confirm step) and auto-advances to the next item, so
  repeated presses clear the list down to empty.
- Build output jar naming changed to `uniqueitemtracker-<mod version>-mc<minecraft version>.jar`
  (e.g. `uniqueitemtracker-1.0.0-mc26.3.jar`).
