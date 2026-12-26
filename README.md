# Unique Item Tracker

[![Build](https://github.com/APonder-Dev/ECC-UniqueItemTracker/actions/workflows/build.yml/badge.svg)](https://github.com/APonder-Dev/ECC-UniqueItemTracker/actions/workflows/build.yml)
[![Latest release](https://img.shields.io/github/v/release/APonder-Dev/ECC-UniqueItemTracker)](https://github.com/APonder-Dev/ECC-UniqueItemTracker/releases/latest)
[![License: MIT](https://img.shields.io/badge/license-MIT-blue.svg)](LICENSE)

Ever wondered where your enchanted pick ended up, who's holding it now, or whether that "rare"
item someone's showing off is actually yours? **Unique Item Tracker** keeps a log of every
uniquely-IDed item you come across — tools, weapons, armour, mission crystals, whatever your
server tags — so you always know who has it, where it's been, and when you last saw it.

It runs entirely on your end. No server plugin, no permissions, nothing for an admin to set up —
just drop it in your mods folder and play.

![The tracker screen: a searchable list of every tracked item on the left, full history and lore on the right](docs/images/tracker-overview.png)

## What it does

- **A searchable tracker screen** (press `U`, or type `/uit gui`) — type to filter, open the Show
  or Sort dropdown to narrow things down, or filter to one player at a time:

  <img src="docs/images/tracker-player-dropdown.png" alt="The Player dropdown, listing every player seen holding a tracked item along with how many" width="400">

  Arrow keys, Page Up/Down and Home/End all work for quick browsing.
- **Favorites** — star the items you care about and filter down to just those.
- **A full history on every item**: first seen, last seen, every owner it's had, every place it's
  turned up, every upgrade or enchant change, plus its raw lore if you need it:

  <img src="docs/images/tracker-detail.png" alt="The detail panel: history, lore, and every change an item has gone through" width="420">

- **Alerts** (as a popup toast, a chat message, or both; your pick in Settings) when:
  - a new item shows up,
  - something that was in *your* inventory turns up on someone else, on the ground, or in an item
    frame (it might be lost or stolen),
  - an item **changes hands** (its owner line changes),
  - anything on your **watchlist** is seen somewhere new.
- **Watchlist**: watch an item code, or a player name, and get alerted whenever it turns up. Watch
  an item from the ◎ button next to the favorite star in the tracker, or from chat with `/uit watch #CODE` or
  `/uit watch PlayerName`. It works for items you haven't seen yet too, which is handy when
  you're hunting for something stolen.
- **Look up any item instantly**: hover a tracked item in any inventory or chest and press `U` to
  jump straight to it in the tracker.
- **Tooltips** on tracked items show when you first saw them, how many times they've been seen,
  and your favorite star, watch status and note.
- **Clickable chat**: click any item in `/uit list` or `/uit search` to see its details, and click
  `[/toolsearch]` in those details to drop the server's lookup command straight into chat.
- **Daily backups** of your tracked items (the last 7 days) in `config/uniqueitemtracker/backups/`.
- **Share your list with a friend**: export a file, send it over, they drop it in a folder and
  import it — your two lists merge together.
- **CSV export** if you want to open everything in a spreadsheet.
- Works with [ModMenu](https://modrinth.com/mod/modmenu) if you have it installed, so Settings
  shows up in your normal Mods screen — but it's entirely optional.

## Getting started

1. Install [Fabric Loader](https://fabricmc.net/use/) and the [Fabric API](https://modrinth.com/mod/fabric-api)
   for your Minecraft version.
2. Grab the Unique Item Tracker `.jar` that matches your Minecraft version from the
   [latest release](https://github.com/APonder-Dev/ECC-UniqueItemTracker/releases/latest)
   (see the table below) and drop it in your `mods` folder.
3. Launch the game. Press `U` in-game to open the tracker, or type `/uit` in chat to see what it
   can do.

No server-side install needed — this is a client-only mod, so it works the same whether you're
playing singleplayer or on a server, and nobody else needs it installed for you to use it.

### A couple of honest caveats

- This mod reads the item-tracking lore/ID format used by the server it was originally built for
  (EcoCityCraft). On a server that tags items differently — or doesn't tag them at all — it may
  not pick anything up. If nothing's ever logging, that's almost certainly why.
- "Nearby" tracking (logging items on other players, mobs, and the ground) is off by default,
  since it's the one feature that looks at more than just your own inventory. Turn it on in
  Settings or with `/uit nearby` if you want it.

## Everyday commands

| Command | What it does |
| --- | --- |
| `U` (default keybind) | Open the tracker screen |
| `/uit` | Quick summary: how many items, a breakdown by category, your 5 most recent |
| `/uit gui [search text]` | Open the tracker, optionally pre-filled with a search |
| `/uit search <text>` | Search from chat without opening the GUI |
| `/uit held` | Info on whatever's in your hand right now |
| `/uit note <id> <text>` | Add a note to an item (leave off the text to clear it) |
| `/uit watch [code or player]` | Start or stop watching an item or player; on its own, lists your watchlist |
| `U` over an item | Look up the hovered item in the tracker |
| `/uit settings` | Open the settings screen |
| `/uit share` / `/uit import` | Share your list with a friend, or import theirs |
| `/uit export` | Save everything to a CSV file |

Run `/uit` with no arguments any time for the full list, including the toggle commands
(`/uit tooltip`, `/uit announce`, `/uit nearby`, `/uit lostalerts`, `/uit containers`) if you'd
rather flip settings from chat than from the Settings screen.

All of the mod's files — your tracked items, settings, exports, and share files — live in
`config/uniqueitemtracker/` inside your Minecraft folder.

## Supported Minecraft versions

| Minecraft version | Status |
| --- | --- |
| 26.4 (and 26.4.1) | Supported |
| 26.3 | Supported |
| 26.1 | Supported |
| 1.21.11 | Supported |
| 1.21.1 | Supported |

Other 1.21.x patch versions (1.21.2–1.21.10) and 26.2 aren't supported yet. Those 1.21.x
patches changed several APIs along the way, so they need real porting work rather than a version
bump; [COMPATIBILITY.md](COMPATIBILITY.md) has the details if you'd like to help.

## Developing this mod

Built with [Stonecutter](https://stonecutter.kikugie.dev/): one shared source tree with small
version-gated blocks (`//? if`) wherever the Minecraft API actually differs between the versions
above. [COMPATIBILITY.md](COMPATIBILITY.md) documents exactly what differs between eras and why.

```bash
./gradlew :26.4:build   # or :26.3:build, :26.1:build, :1.21.11:build, :1.21.1:build
./gradlew :26.3:runClient   # launches the game with the mod loaded, for testing
```

Each version is its own Gradle subproject under `versions/<id>/`, generated by Stonecutter from
the shared `src/` tree — run `./gradlew projects` to list them.

- `src/` is the single shared source tree all versions compile from. Most files have zero
  version-specific code; where the Minecraft API differs, look for `//? if` comments.
- `stonecutter.properties.toml` holds each version's Minecraft/Fabric API/loader coordinates.
- `settings.gradle.kts`'s `versions(...)` call controls which versions are actually wired up for
  building; `stonecutter.properties.toml` can have extra not-yet-wired entries pre-staged.

### Package layout

| Package | Holds |
| --- | --- |
| `dev.aponder.uniqueitemtracker` | Fabric entrypoint (`UniqueItemTrackerClient`), the `TrackerActions` interface, the optional `ModMenuIntegration` |
| `.command` | The `/uit` (and `/uniqueitems`) Brigadier command tree |
| `.data` | `ItemDatabase`, `TrackerConfig`, `Format`, `Backups` - persistence, the on-disk models and daily backups |
| `.parse` | `ItemIdParser`, `LoreDiff` - turning raw lore/NBT into a `ParsedId` |
| `.scan` | `ItemScanner`, `StrayAlerts`, `AlertRules` - the per-tick inventory/container/entity scan and its alert rules |
| `.gui` | `TrackerScreen`, `SettingsScreen` |
| `.compat` | `ClientScreens`, `ClientChat`, `ChatEvents`, `ClientToasts` - small shims where the Minecraft API differs across versions |

Tests mirror this layout under `src/test/java/.../<package>/`.
