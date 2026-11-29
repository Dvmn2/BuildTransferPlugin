package net.dvmn2.buildtransferplugin.transfer;

import net.dvmn2.buildtransferplugin.model.ChunkCopyResult;
import org.bukkit.Chunk;
import org.bukkit.ChunkSnapshot;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.World;
import org.bukkit.block.Biome;
import org.bukkit.block.Block;
import org.bukkit.block.BlockState;
import org.bukkit.block.TileState;
import org.bukkit.block.data.BlockData;
import org.bukkit.entity.ArmorStand;
import org.bukkit.entity.Display;
import org.bukkit.entity.Entity;
import org.bukkit.entity.Hanging;
import org.bukkit.entity.Interaction;
import org.bukkit.entity.LeashHitch;
import org.bukkit.event.player.PlayerTeleportEvent.TeleportCause;

import java.util.Map;

/**
 * Copies the blocks and biomes of one source chunk into the chunk with the same coordinates in
 * the target world and moves the supported entities there by teleporting them.
 * Work is split into steps so that it can pause when the tick budget runs out.
 * Only block and biome differences are written, so repeating a copy is cheap; entities that were
 * already moved are no longer in the source chunk. Main thread only.
 */
public final class ChunkCopier {

    private static final int CHUNK_SIZE = 16;
    private static final int LAYER_BLOCKS = CHUNK_SIZE * CHUNK_SIZE;
    private static final int BIOME_CELL = 4;
    private static final int BUDGET_CHECK_INTERVAL = 256;

    private enum Stage { BLOCKS, BIOMES, ENTITIES, DONE }

    private final Chunk source;
    private final Chunk target;
    private final ChunkSnapshot sourceSnapshot;
    private final ChunkSnapshot targetSnapshot;
    private final int yFrom;
    private final int yTo;
    private final boolean copyBiomes;
    private final boolean moveEntities;
    private final Map<Material, Boolean> tileMaterials;

    private Stage stage = Stage.BLOCKS;
    private int cursor;
    private long blocksWritten;
    private long biomesWritten;
    private long entitiesMoved;
    private long entitiesFailed;

    /**
     * Creates a copier and takes snapshots of both chunks.
     *
     * @param source        loaded source chunk
     * @param target        loaded target chunk
     * @param yFrom         lowest Y to copy (inclusive)
     * @param yTo           highest Y to copy (exclusive)
     * @param copyBiomes    whether biomes are copied
     * @param moveEntities  whether supported entities are teleported to the target chunk
     * @param tileMaterials shared cache: does this material have a tile entity
     */
    public ChunkCopier(Chunk source, Chunk target, int yFrom, int yTo, boolean copyBiomes, boolean moveEntities,
            Map<Material, Boolean> tileMaterials) {
        this.source = source;
        this.target = target;
        this.yFrom = yFrom;
        this.yTo = yTo;
        this.copyBiomes = copyBiomes;
        this.moveEntities = moveEntities;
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
            if (moveEntities) {
                teleportEntities();
            }
            stage = Stage.DONE;
        }
        return true;
    }

    /** Returns the counters collected so far. */
    public ChunkCopyResult result() {
        return new ChunkCopyResult(blocksWritten, biomesWritten, entitiesMoved, entitiesFailed);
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

    /**
     * Teleports the supported entities to the same position in the target world. The UUID, the
     * persistent data container, scoreboard tags, team and scores travel with the entity. An entity
     * that rides or is ridden is not touched: teleporting it would dismount it from, or fail
     * because of, a mob that stays in the source world.
     */
    private void teleportEntities() {
        World targetWorld = target.getWorld();
        // getEntities() returns a copy, so moving entities out of the source chunk is safe here.
        for (Entity entity : source.getEntities()) {
            if (!isMovable(entity)) {
                continue;
            }
            if (entity.isInsideVehicle() || !entity.getPassengers().isEmpty()) {
                entitiesFailed++;
                continue;
            }
            Location location = entity.getLocation();
            location.setWorld(targetWorld);
            if (entity.teleport(location, TeleportCause.PLUGIN)) {
                entitiesMoved++;
            } else {
                entitiesFailed++;
            }
        }
    }

    private static boolean isMovable(Entity entity) {
        return entity instanceof ArmorStand
                || entity instanceof Display
                || entity instanceof Interaction
                || (entity instanceof Hanging && !(entity instanceof LeashHitch));
    }
}
