# BuildTransferPlugin

Paper plugin that copies builds from a low world into a tall world when both worlds are flat with the
ground at the same coordinates. Blocks and biomes are copied; supported entities are moved by teleporting
them. No companion mod.

## Requirements

- Minecraft 1.21.11, Paper, Java 21
- Companion mod: none

## Build and run

```bash
gradle wrapper       # once, if the wrapper is missing
./gradlew build      # build/libs/BuildTransferPlugin-1.1.0.jar
./gradlew runServer  # Paper 1.21.11 test server
```

## Architecture

```text
net.dvmn2.buildtransferplugin
├── BuildTransferPlugin   composition root
├── TransferManager       one active transfer: validation, async scan, job lifecycle
├── TransferJob           per-tick scheduler: chunk prefetch, time budget, progress
├── TransferSettings      immutable config snapshot
├── Lang, Permissions
├── command/              BuildTransferCommand (Brigadier)
├── model/                ChunkArea, ChunkPos, ChunkCopyResult, TransferProgress, TransferOutcome
├── storage/              RegionScanner (reads region file headers only, filtered by ChunkArea)
├── transfer/             ChunkCopier (blocks, biomes, entities of one chunk)
└── util/                 Placeholders
```

| Step | What happens |
|---|---|
| Start | `World#save()` flushes the source world, then `RegionScanner` lists the chunks present in its region files; with an area selected, region files outside it are not opened and only chunks inside it are listed |
| Area | `/buildtransfer start chunks <x1> <z1> <x2> <z2>` or `start blocks ...` builds a `ChunkArea`; block coordinates are converted to chunks and rounded outward, because chunks are copied whole |
| Per chunk | the pair (source, target) is loaded with plugin chunk tickets; `ChunkCopier` copies blocks, then biomes, then moves entities |
| Blocks | 1:1 to the same X/Z and absolute Y over the Y range both worlds share; a block equal to the target block is skipped; tile-entity blocks are always rewritten with `BlockState#copy` |
| Entities | armor stands, item frames, glow item frames, paintings, display and interaction entities are moved with `Entity#teleport(Location, TeleportCause.PLUGIN)` |

Threading: only `RegionScanner` runs off the main thread, and it touches no Bukkit API. All world work is
done on the main thread inside a per-tick time budget (`settings.tick-budget-ms`). Chunk-load callbacks hop
back to the main thread before touching any state. Chunk tickets are released when the chunk is done, on
cancel and on shutdown.

Lifecycle: `onEnable` saves the default config, parses settings and registers the command; `onDisable` stops
the running job and releases its chunk tickets. `reload` re-reads `config.yml`; a running job picks up the
new values on its next tick.

## Public API

None.

## Protocol

None.

## Data and files

None. The plugin reads `config.yml` and writes no data files. The only data it reads from disk is the header
of the source world's region files (`RegionScanner`). Region files are looked up in
`dimensions/<namespace>/<path>/region` first (data-pack dimensions), then in `region`, `DIM-1/region` and
`DIM1/region` of the world folder.

## Conventions and constraints

- Entities are moved, not copied. The source world is modified: moved entities disappear from it.
  Blocks, biomes and everything else in the source world are left unchanged.
- The UUID of a moved entity does not change, so its persistent data container, scoreboard tags, team and
  scores (keyed by UUID in the scoreboard) stay valid. The plugin therefore does not read scoreboards.
- Because moved entities leave the source chunk, a repeated run does not duplicate them; it needs no
  duplicate check. Entities copied by plugin version 1.0.x are not recognised: clear them from the target
  world before running a newer version on the same worlds.
- An entity that rides or is ridden is not teleported and counts as failed: teleporting it would dismount it
  from a mob that stays in the source world, or fail because of its passengers. An entity is also counted as
  failed when `teleport` returns false (for example another plugin cancelled `EntityTeleportEvent`); it then
  stays in the source world.
- An area is a rectangle of chunks, inclusive on both ends, with corners in any order. It applies to the
  source and the target world alike (same X/Z). It is not stored in `config.yml` and is not limited in size:
  only chunks saved on disk are copied. Entities are moved together with the chunk they are in.
- Players, mobs, dropped items, projectiles, boats, minecarts and leash knots are never moved.
- Tile-entity blocks are rewritten on every run (their data is not compared).
- Only chunks saved on disk are copied. `World#save()` runs on the main thread because it is Bukkit API;
  the scan needs complete region files, so this blocking call is accepted.
- Biome changes are saved to the world, but already loaded clients may need to rejoin to see them.
- A `settings.source-world` or `settings.target-world` value with a colon is a namespaced key; otherwise it
  is a world name.
- Removed keys `settings.copy-entities` and `settings.copy-entity-scoreboard` are ignored with a warning.
- Item frames and paintings are teleported through the same call as other entities; verify on a test server
  that their position is correct after a cross-world move.

## License

All rights reserved.
