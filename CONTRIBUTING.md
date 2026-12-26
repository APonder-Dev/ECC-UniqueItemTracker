# Contributing

Thanks for taking a look at this. A few things that'll save everyone time:

## Setup

```bash
./gradlew :26.4:build       # or :26.3:, :26.1:, :1.21.11:, :1.21.1: - build one version
./gradlew :26.3:runClient   # launch the game with the mod loaded
./gradlew test              # run the unit tests (version-agnostic, runs once)
```

This is a [Stonecutter](https://stonecutter.kikugie.dev/) project: one shared source tree under
`src/`, with small `//? if <condition>` blocks wherever the Minecraft/Fabric API actually differs
between the versions this mod supports. Most files have none of these - only the handful that
touch screens, input, or renamed Mojang APIs do. See [COMPATIBILITY.md](COMPATIBILITY.md) for
exactly what differs where, and why.

## Before opening a PR

- Run `./gradlew build` (builds and tests every wired version) and make sure it's green.
- If you're touching anything version-sensitive (screens, input, registries, `KeyMapping`), don't
  trust migration notes - this project's history is full of cases where they turned out wrong.
  Confirm by actually compiling against the real version. If you add or fix a `//? if` boundary,
  update [COMPATIBILITY.md](COMPATIBILITY.md) with what you found and how you confirmed it.
- Keep the package layout in mind: `command` (chat commands), `data` (persistence/models),
  `parse` (lore/NBT parsing), `scan` (per-tick scanning), `gui` (screens), `compat` (the one or two
  places the API itself differs across versions). Tests mirror this under `src/test/java/.../`.
- Add a line to `CHANGELOG.md` under `[Unreleased]`.
- Player-facing text (chat, GUI labels, tooltips, settings) goes through the lang file
  (`src/main/resources/assets/uniqueitemtracker/lang/en_us.json`) via `Component.translatable(...)`
  or `I18n.get(...)`, not hardcoded strings.

## Adding a new Minecraft version

See the "Adding a new Minecraft version" workflow implied by `stonecutter.properties.toml`'s
pre-staged entries (e.g. `26.2`): add its real Fabric API/ModMenu coordinates there (look them up,
don't guess), add it to `settings.gradle.kts`'s `versions(...)` call, and build it. If it needs new
`//? if` branches, confirm the exact boundary by compiling - don't assume it lines up with a
nearby version just because the numbers are close. See
[COMPATIBILITY.md](COMPATIBILITY.md#widening-121x-coverage-1212-12110-not-a-simple-range-widen)
for a concrete example of why that assumption failed here.

## Reporting bugs / suggesting features

Use the issue templates - they ask for the Minecraft version up front, which is the single most
useful piece of information for anything in this mod.
