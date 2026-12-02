# BuildTransferPlugin

Paper plugin that copies builds from a low world into a tall world on your server. Both worlds must be flat
with the ground at the same coordinates; every chunk goes to the same X/Z and the same absolute Y.

## Features

- Copies block states and tile-entity data: chests, signs, banners, spawners, command blocks, heads, lecterns and more.
- Copies biomes.
- Copies the whole world or only a chosen area, given in chunk or block coordinates.
- Moves armor stands, item frames, paintings, display entities and interaction entities by teleporting them,
  so their UUID, tags, team, scores and persistent data are kept.
- Never touches players or mobs.
- Writes only block differences, so you can cancel at any time and run again to continue.
- Works inside a per-tick time budget, so the server keeps running while it copies.
- Messages in English and Russian.

Entities are moved, not copied: after the transfer they are gone from the source world. Blocks in the source
world are never changed.

## Requirements

- Paper 1.21.11, Java 21.
- Both worlds loaded on the same server.

## Installation

1. Put `BuildTransferPlugin-1.1.0.jar` into the `plugins` folder.
2. Start the server; `plugins/BuildTransferPlugin/config.yml` is created.
3. Set `settings.source-world` and `settings.target-world` (a namespaced key such as `superflat:flat_dim` or a plain world name).
4. Run `/buildtransfer reload`, then `/buildtransfer start` (whole world) or `/buildtransfer start chunks <x1> <z1> <x2> <z2>` (one area).

## Commands

| Command | Permission | Description |
|---|---|---|
| `/buildtransfer start` | `buildtransfer.start` | Start the transfer of every saved chunk of the source world |
| `/buildtransfer start chunks <x1> <z1> <x2> <z2>` | `buildtransfer.start` | Transfer only the chunks in the rectangle between two corner chunks (inclusive) |
| `/buildtransfer start blocks <x1> <z1> <x2> <z2>` | `buildtransfer.start` | Transfer every chunk touched by the rectangle between two corner blocks |
| `/buildtransfer status` | `buildtransfer.status` | Show progress |
| `/buildtransfer cancel` | `buildtransfer.cancel` | Stop the running transfer |
| `/buildtransfer reload` | `buildtransfer.reload` | Reload `config.yml` |

The root command `/buildtransfer` needs `buildtransfer.use`.

Corners can be given in any order. Chunk X/Z is the block coordinate divided by 16, rounded down (block `-1` is in chunk `-1`).
Block areas are widened to whole chunks, so the copied area can be slightly larger than the block rectangle.
The area uses the same X/Z in both worlds. Players get their own position as a tab-completion suggestion.

## Permissions

| Permission | Default | Description |
|---|---|---|
| `buildtransfer.use` | op | Use `/buildtransfer` |
| `buildtransfer.start` | op | Use `/buildtransfer start` |
| `buildtransfer.status` | op | Use `/buildtransfer status` |
| `buildtransfer.cancel` | op | Use `/buildtransfer cancel` |
| `buildtransfer.reload` | op | Use `/buildtransfer reload` |
| `buildtransfer.admin` | op | All BuildTransferPlugin permissions |

## Configuration

File: `plugins/BuildTransferPlugin/config.yml`

| Key | Type | Default | Range | Description |
|---|---|---|---|---|
| `settings.language` | string | `auto` | `ru`, `en`, `auto` | Message language; `auto` uses the player's client locale, the console always gets English |
| `settings.source-world` | string | `superflat:flat_dim` | namespaced key or world name | World to copy from |
| `settings.target-world` | string | `temp_flat_world:flat_dim` | namespaced key or world name | World to copy into |
| `settings.tick-budget-ms` | int | `20` | `1..45` | Main-thread time per tick spent copying, milliseconds |
| `settings.chunks-in-flight` | int | `4` | `1..16` | Chunk pairs loaded ahead of the copier |
| `settings.progress-interval-seconds` | int | `5` | `1..60` | Seconds between progress messages |
| `settings.copy-biomes` | boolean | `true` | `true`, `false` | Copy biomes |
| `settings.move-entities` | boolean | `true` | `true`, `false` | Move supported entities to the target world; they disappear from the source world |

The keys `settings.copy-entities` and `settings.copy-entity-scoreboard` from version 1.0.x are no longer used
and are ignored with a warning in the console.

```yaml
settings:
  language: auto
  source-world: "superflat:flat_dim"
  target-world: "temp_flat_world:flat_dim"
  tick-budget-ms: 20
  move-entities: true
```

## Data

The plugin stores nothing except `config.yml`. Back up the source world before the first transfer, because
moved entities are removed from it.

## Companion mod

None.

## Troubleshooting

- **"World ... is not found or not loaded"**: the message lists the loaded worlds as `name [key]`; copy one of them into `config.yml`.
- **"No saved chunks found"**: the source world has no `region` folder or no generated chunks. Check `settings.source-world`.
- **"No saved chunks of the source world in the selected area"**: nothing is saved there. Check the coordinates and their unit (`chunks` or `blocks`).
- **Lag during transfer**: lower `settings.tick-budget-ms` or `settings.chunks-in-flight`.
- **Height range is limited**: the source is taller than the target in that range; only the common range is copied.
- **Biomes look unchanged**: rejoin the server; biome changes are sent to clients with the chunk.
- **Duplicated entities in the target**: they were copied by version 1.0.x. Remove them from the target world before running again.
- **Some entities were not moved ("failed")**: they ride or carry a passenger, or another plugin cancelled their teleport. They stay in the source world.

## License

All rights reserved.
