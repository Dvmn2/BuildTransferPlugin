package net.dvmn2.buildtransferplugin.transfer;

import net.dvmn2.buildtransferplugin.model.ChunkCopyResult;
import org.bukkit.Chunk;
import org.bukkit.ChunkSnapshot;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.block.Biome;
import org.bukkit.block.Block;
import org.bukkit.block.BlockState;
import org.bukkit.block.TileState;
import org.bukkit.block.data.BlockData;
import org.bukkit.entity.ArmorStand;
import org.bukkit.entity.Display;
import org.bukkit.entity.Entity;
import org.bukkit.entity.EntityType;
import org.bukkit.entity.Hanging;
import org.bukkit.entity.Interaction;
import org.bukkit.entity.LeashHitch;
import org.bukkit.scoreboard.Objective;
import org.bukkit.scoreboard.Score;
import org.bukkit.scoreboard.Scoreboard;
import org.bukkit.scoreboard.Team;
import org.jetbrains.annotations.Nullable;

import java.util.List;
import java.util.Map;

/**
 * Copies one source chunk into the chunk with the same coordinates in the target world.
 * Work is split into steps so that it can pause when the tick budget runs out.
 * Only the differences are written, so repeating a copy is cheap. Main thread only.
 */
public final class ChunkCopier {

    private enum Stage { BLOCKS, BIOMES, ENTITIES, DONE }

    private static final int CHUNK_SIZE = 16;
    private static final int LAYER_BLOCKS = CHUNK_SIZE * CHUNK_SIZE;
    private static final int BIOME_CELL = 4;
    private static final int BUDGET_CHECK_INTERVAL = 256;
    private static final double ENTITY_MATCH_DISTANCE_SQUARED = 1.0E-4;

    private final Chunk source;
    private final Chunk target;
    private final ChunkSnapshot sourceSnapshot;
    private final ChunkSnapshot targetSnapshot;
    private final int yFrom;
    private final int yTo;
    private final boolean copyBiomes;
    private final boolean copyEntities;
    @Nullable
    private final Scoreboard scoreboard;
    private final Map<Material, Boolean> tileMaterials;

    private Stage stage = Stage.BLOCKS;
    private int cursor;
    private long blocksWritten;
    private long biomesWritten;
    private long entitiesCopied;
    private long entitiesFailed;

    /**
     * Creates a copier and takes snapshots of both chunks.
     *
     * @param source        loaded source chunk
     * @param target        loaded target chunk
     * @param yFrom         lowest Y to copy (inclusive)
     * @param yTo           highest Y to copy (exclusive)
     * @param copyBiomes    whether biomes are copied
     * @param copyEntities  whether entities are copied
     * @param scoreboard    main scoreboard whose tags, team and scores are copied to entity copies;
     *                      null to skip them
     * @param tileMaterials shared cache: does this material have a tile entity
     */
    public ChunkCopier(Chunk source, Chunk target, int yFrom, int yTo, boolean copyBiomes, boolean copyEntities,
            @Nullable Scoreboard scoreboard, Map<Material, Boolean> tileMaterials) {
        this.source = source;
        this.target = target;
        this.yFrom = yFrom;
        this.yTo = yTo;
        this.copyBiomes = copyBiomes;
        this.copyEntities = copyEntities;
        this.scoreboard = scoreboard;
        this.tileMaterials = tileMaterials;
        this.sourceSnapshot = source.getChunkSnapshot(false, copyBiomes, false);
        this.targetSnapshot = target.getChunkSnapshot(false, copyBiomes, false);
    }

    /**
     * Continues the copy until it finishes or the deadline passes.
     *
     * @param deadlineNanos {@link System#nanoTime()} value after which the copier should pause
     * @return true if the chunk is completely copied
     */
    public boolean step(long deadlineNanos) {
        if (stage == Stage.BLOCKS) {
            if (!copyBlocks(deadlineNanos)) {
                return false;
            }
            stage = Stage.BIOMES;
        }
        if (stage == Stage.BIOMES) {
            if (copyBiomes) {
                writeBiomes();
            }
            stage = Stage.ENTITIES;
        }
        if (stage == Stage.ENTITIES) {
            if (copyEntities) {
                writeEntities();
            }
            stage = Stage.DONE;
        }
        return true;
    }

    /** Returns the counters collected so far. */
    public ChunkCopyResult result() {
        return new ChunkCopyResult(blocksWritten, biomesWritten, entitiesCopied, entitiesFailed);
    }

    private boolean copyBlocks(long deadlineNanos) {
        int total = (yTo - yFrom) * LAYER_BLOCKS;
        int untilCheck = BUDGET_CHECK_INTERVAL;
        while (cursor < total) {
            int inLayer = cursor % LAYER_BLOCKS;
            copyBlock(inLayer % CHUNK_SIZE, yFrom + cursor / LAYER_BLOCKS, inLayer / CHUNK_SIZE);
            cursor++;
            untilCheck--;
            if (untilCheck == 0) {
                untilCheck = BUDGET_CHECK_INTERVAL;
                if (cursor < total && System.nanoTime() >= deadlineNanos) {
                    return false;
                }
            }
        }
        return true;
    }

    private void copyBlock(int x, int y, int z) {
        BlockData data = sourceSnapshot.getBlockData(x, y, z);
        boolean tile = hasTileEntity(data.getMaterial(), x, y, z);
        if (!tile && data.equals(targetSnapshot.getBlockData(x, y, z))) {
            return;
        }
        Block targetBlock = target.getBlock(x, y, z);
        if (tile) {
            BlockState state = source.getBlock(x, y, z).getState();
            state.copy(targetBlock.getLocation()).update(true, false);
        } else {
            targetBlock.setBlockData(data, false);
        }
        blocksWritten++;
    }

    private boolean hasTileEntity(Material material, int x, int y, int z) {
        if (material.isAir()) {
            return false;
        }
        Boolean cached = tileMaterials.get(material);
        if (cached == null) {
            cached = source.getBlock(x, y, z).getState() instanceof TileState;
            tileMaterials.put(material, cached);
        }
        return cached;
    }

    private void writeBiomes() {
        int originX = target.getX() * CHUNK_SIZE;
        int originZ = target.getZ() * CHUNK_SIZE;
        for (int y = yFrom; y < yTo; y += BIOME_CELL) {
            for (int z = 0; z < CHUNK_SIZE; z += BIOME_CELL) {
                for (int x = 0; x < CHUNK_SIZE; x += BIOME_CELL) {
                    Biome biome = sourceSnapshot.getBiome(x, y, z);
                    if (!biome.equals(targetSnapshot.getBiome(x, y, z))) {
                        target.getWorld().setBiome(originX + x, y, originZ + z, biome);
                        biomesWritten++;
                    }
                }
            }
        }
    }

    private void writeEntities() {
        List<Entity> existing = List.of(target.getEntities());
        for (Entity entity : source.getEntities()) {
            if (!isCopyable(entity)) {
                continue;
            }
            Location location = entity.getLocation();
            location.setWorld(target.getWorld());
            if (hasTwin(existing, entity.getType(), location)) {
                continue;
            }
            Entity copy = entity.copy(location);
            if (copy.spawnAt(location)) {
                copyMetadata(entity, copy);
                entitiesCopied++;
            } else {
                entitiesFailed++;
            }
        }
    }

    /**
     * Copies data that is not stored in the entity itself or may be lost by the copy: the persistent
     * data container always; scoreboard tags, team and scores when a scoreboard is given. Team and
     * scores are keyed by UUID in the main scoreboard, and the copy has a new UUID.
     */
    private void copyMetadata(Entity from, Entity to) {
        from.getPersistentDataContainer().copyTo(to.getPersistentDataContainer(), true);
        if (scoreboard == null) {
            return;
        }
        for (String tag : from.getScoreboardTags()) {
            to.addScoreboardTag(tag);
        }
        String fromId = from.getUniqueId().toString();
        String toId = to.getUniqueId().toString();
        if (fromId.equals(toId)) {
            return;
        }
        Team team = scoreboard.getEntryTeam(fromId);
        if (team != null) {
            team.addEntry(toId);
        }
        for (Objective objective : scoreboard.getObjectives()) {
            if (!objective.isModifiable()) {
                continue;
            }
            Score score = objective.getScore(fromId);
            if (score.isScoreSet()) {
                objective.getScore(toId).setScore(score.getScore());
            }
        }
    }

    private static boolean isCopyable(Entity entity) {
        return entity instanceof ArmorStand
                || entity instanceof Display
                || entity instanceof Interaction
                || (entity instanceof Hanging && !(entity instanceof LeashHitch));
    }

    private static boolean hasTwin(List<Entity> existing, EntityType type, Location location) {
        for (Entity candidate : existing) {
            if (candidate.getType() == type
                    && candidate.getLocation().distanceSquared(location) < ENTITY_MATCH_DISTANCE_SQUARED) {
                return true;
            }
        }
        return false;
    }
}
