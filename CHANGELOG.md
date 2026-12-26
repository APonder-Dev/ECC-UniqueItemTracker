# Changelog

All notable changes to this project are documented here.

## [1.1.0] - 2026-12-26

### Added
- Support for Minecraft 26.4 and 26.4.1. The 26.4 jar needs Fabric Loader 0.20.1 or newer, since
  Fabric API for 26.4 does.

### Changed
- Build tooling: Fabric Loom 1.19.7 (from 1.18), which is needed to set up 26.4, and
  loom-back-compat 0.4.4.

### Fixed
- Saving no longer freezes the game for a moment with a large item list: the list is written on a
  background thread, and `items.json` is now compact (about 45% smaller).
- Items found only through a plugin's custom data are no longer merged together when the tag holds
  the owner's UUID (e.g. `owner_uuid`) rather than the item's own.
- Items with no `#code` no longer get logged again as a new item when a number in their lore changes
  (e.g. "Uses: 5" to "Uses: 4"). Items already split this way are merged back together on load.
- Putting a watched item in a chest, dropping it or framing it yourself no longer sets off a watch
  alert; finding it there later, or on someone else, still does.
- The tracker screen's buttons no longer overlap on narrow windows (e.g. GUI scale 3 at 1280x720).

## [1.0.0] - 2026-11-05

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
- Watchlist: watch an item code or a player and get alerted whenever it's seen somewhere new.
  Toggle from the tracker's watch button, `/uit watch <code or player>`, or the `[Watch]` link in
  `/uit info`; `/uit watch` lists everything being watched.
- Owner-change alerts when an item's owner line changes (toggle in Settings).
- Alerts can now show as toasts, chat messages, or both (Settings > Alerts; toasts by default).
- Press the tracker key (`U`) while hovering a tracked item in any inventory to jump to it.
- Tooltips now also show your favorite star, watch status and note, plus a look-up hint.
- Clickable chat: items in `/uit list` / `/uit search` open their details; `/uit info` has a
  `[/toolsearch]` link that puts the server's lookup command in the chat box.
- Daily backups of the item list, keeping the last 7, in `config/uniqueitemtracker/backups/`.
- Source split from one flat package into `command`/`data`/`parse`/`scan`/`gui`/`compat`
  packages; tests split to mirror it.

### Changed
- Delete now fires instantly (no confirm step) and auto-advances to the next item, so
  repeated presses clear the list down to empty.
- Build output jar naming changed to `uniqueitemtracker-<mod version>-mc<minecraft version>.jar`
  (e.g. `uniqueitemtracker-1.0.0-mc26.3.jar`).
- Dropped items and mobs are now tracked by entity rather than by block position, so an item
  drifting in water or a mob walking around no longer logs a new sighting (and possibly a lost-item
  alert) for every block it moves.

### Fixed
- Possible startup crash with ModMenu installed, if ModMenu loaded before this mod.
- Importing a malformed or hand-edited share file could crash the game; bad entries are now
  cleaned up or skipped on import and on load.
- New-item and lost-item chat alerts, and the `/uit` category summary, were still hardcoded
  English; they now go through the lang file like everything else.
- Unstarring an item while the Favorites filter is on now removes it from the list immediately.

[1.1.0]: https://github.com/APonder-Dev/ECC-UniqueItemTracker/releases/tag/v1.1.0
[1.0.0]: https://github.com/APonder-Dev/ECC-UniqueItemTracker/releases/tag/v1.0.0
