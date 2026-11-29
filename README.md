# BuildTransferPlugin

Paper plugin that copies builds from a low world (256 blocks tall) into a tall world (2000 blocks)
when both worlds are flat with the ground at the same coordinates.

- Minecraft: 1.21.11, Paper API, Java 21.
- Package: `net.dvmn2.buildtransferplugin`.
- License: all rights reserved.

## 1. Behavior

1. `/buildtransfer start` saves the source world, then scans its `region/*.mca` headers on an
   async thread to list every chunk that exists on disk. Nothing is generated in the source world.
2. Each chunk is copied 1:1 to the same X/Z in the target world, for the Y range that both worlds
   have in common (absolute Y, no offset).
3. Only differences are written: a block equal to the target block is skipped. Because of this a
   repeated run (for example after a cancel or a restart) continues where the previous one stopped.
4. Copied: block states, tile-entity data (chests, signs, banners, spawners, command blocks, heads,
   lecterns and so on), biomes and entities of these types: armor stands, item frames, glow item
   frames, paintings, display entities, interaction entities.
   Copied entities also get the persistent data container of the original (always) and, with
   `copy-entity-scoreboard`, its scoreboard tags, team and scores from the main scoreboard.
5. Not copied: players, mobs (villagers included), dropped items, projectiles, boats, minecarts,
   leash knots. The source world is never modified.

## 2. Commands and permissions

```text
/buildtransfer
├── start    buildtransfer.start    start the transfer (worlds come from config.yml)
├── status   buildtransfer.status   show progress
├── cancel   buildtransfer.cancel   stop the running transfer
└── reload   buildtransfer.reload   reload config.yml
```

The root command needs `buildtransfer.use`. `buildtransfer.admin` includes all of the above.
Every permission defaults to `op`.

## 3. Configuration

See the commented [config.yml](src/main/resources/config.yml). Keys under `settings`:

| Key | Default | Range |
|---|---|---|
| `language` | `auto` | `ru`, `en`, `auto` |
| `source-world` | `superflat:flat_dim` | namespaced key or world name |
| `target-world` | `temp_flat_world:flat_dim` | namespaced key or world name |
| `tick-budget-ms` | `20` | `1..45` |
| `chunks-in-flight` | `4` | `1..16` |
| `progress-interval-seconds` | `5` | `1..60` |
| `copy-biomes` | `true` | `true`, `false` |
| `copy-entities` | `true` | `true`, `false` |
| `copy-entity-scoreboard` | `true` | `true`, `false` |

## 4. Architecture

```text
net.dvmn2.buildtransferplugin
├── BuildTransferPlugin   composition root
├── TransferManager       one active transfer: validation, async scan, job lifecycle
├── TransferJob           per-tick scheduler: chunk prefetch, time budget, progress
├── TransferSettings      immutable config snapshot
├── Lang, Permissions
├── command/              BuildTransferCommand (Brigadier)
├── model/                ChunkPos, ChunkCopyResult, TransferProgress, TransferOutcome
├── storage/              RegionScanner (reads region file headers only)
├── transfer/             ChunkCopier (blocks, biomes, entities of one chunk)
└── util/                 Placeholders
```

Threading: only `RegionScanner` runs off the main thread, and it touches no Bukkit API. All world
work is done on the main thread inside a per-tick time budget (`tick-budget-ms`). Chunk-load
callbacks hop back to the main thread before touching any state. Loaded chunk pairs are kept with
plugin chunk tickets, which are released when the chunk is done, on cancel and on shutdown.

## 5. Known limits

- Entities that already exist in the target (same type and position) are skipped on a repeated run; their metadata is not updated.
- Scoreboards created by other plugins and not saved with the world are not read.
- Blocks with a tile entity are rewritten on every run (their data is not compared).
- Biome changes are saved to the world but already loaded clients may need to rejoin to see them.
- Only chunks saved on disk are copied. Chunks that exist only in memory are flushed first by `World#save()`.
- Region files are looked up in `dimensions/<namespace>/<path>/region` first (data-pack dimensions),
  then in `region`, `DIM-1/region` and `DIM1/region` of the world folder. If none exists, the scan
  finds nothing and a warning is logged.
- A `source-world` or `target-world` value with a colon is a namespaced key; otherwise it is a world name.

## 6. Public API and protocol

None. The plugin exposes no API and has no network protocol or companion mod.

## 7. Build

```text
gradle wrapper      # once, if the wrapper is missing
./gradlew build     # jar: build/libs/BuildTransferPlugin-1.0.0.jar
```
