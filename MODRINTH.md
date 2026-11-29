# BuildTransferPlugin

Copies builds from a low world into a tall world. Both worlds must be flat with the ground at the
same coordinates; every chunk is copied to the same X/Z and the same absolute Y.

## Features

- Copies block states, chests, signs, banners, spawners, command blocks, heads and other tile-entity data.
- Keeps entity PDC, scoreboard tags, teams and scores.
- Copies biomes and armor stands, item frames, paintings, display and interaction entities.
- Never touches players or mobs. The source world is never modified.
- Writes only what differs, so you can cancel at any time and run again to continue.
- Works inside a per-tick time budget, so the server keeps running while it copies.
- Messages in English and Russian.

## Requirements

- Paper 1.21.11, Java 21.
- Both worlds loaded on the same server.

## Installation

1. Put `BuildTransferPlugin-1.0.0.jar` into `plugins/`.
2. Start the server once, then set `source-world` and `target-world` in `plugins/BuildTransferPlugin/config.yml`
   (a namespaced key such as `superflat:flat_dim` or a plain world name).
3. Run `/buildtransfer reload`, then `/buildtransfer start`.

## Commands

| Command | Permission | Description |
|---|---|---|
| `/buildtransfer start` | `buildtransfer.start` | Start the transfer |
| `/buildtransfer status` | `buildtransfer.status` | Show progress |
| `/buildtransfer cancel` | `buildtransfer.cancel` | Stop the running transfer |
| `/buildtransfer reload` | `buildtransfer.reload` | Reload config.yml |

The root command needs `buildtransfer.use`. `buildtransfer.admin` includes everything. All default to `op`.

## Configuration

| Key | Default | Description |
|---|---|---|
| `settings.language` | `auto` | `ru`, `en` or `auto` |
| `settings.source-world` | `superflat:flat_dim` | World to copy from: namespaced key or world name |
| `settings.target-world` | `temp_flat_world:flat_dim` | World to copy into: namespaced key or world name |
| `settings.tick-budget-ms` | `20` | Main-thread time per tick, 1..45 |
| `settings.chunks-in-flight` | `4` | Chunk pairs loaded ahead, 1..16 |
| `settings.progress-interval-seconds` | `5` | Progress message interval, 1..60 |
| `settings.copy-biomes` | `true` | Copy biomes |
| `settings.copy-entities` | `true` | Copy supported entities (PDC is always copied) |
| `settings.copy-entity-scoreboard` | `true` | Copy tags, team and scores of entities from the main scoreboard |

## Data

The plugin stores nothing except `config.yml`.

## Companion mod

None.

## Troubleshooting

- **"World ... is not found or not loaded"**: the message lists the loaded worlds as `name [key]`; copy one of them into config.yml.
- **"No saved chunks found"**: the source world has no `region` folder or no generated chunks. Check `source-world`.
- **Lag during transfer**: lower `tick-budget-ms` or `chunks-in-flight`.
- **Height range is limited**: the source is taller than the target in that range; only the common range is copied.
- **Biomes look unchanged**: rejoin the server; biome changes are sent to clients with the chunk.

## License

All rights reserved.
