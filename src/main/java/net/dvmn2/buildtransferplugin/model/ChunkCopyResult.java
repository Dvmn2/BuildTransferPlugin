package net.dvmn2.buildtransferplugin.model;

/**
 * Counters of one finished chunk copy.
 *
 * @param blocksWritten  blocks written to the target chunk (tile-entity blocks included)
 * @param biomesWritten  biome cells (4x4x4) written
 * @param entitiesCopied entities spawned in the target chunk
 * @param entitiesFailed entities that could not be spawned
 */
public record ChunkCopyResult(long blocksWritten, long biomesWritten, long entitiesCopied, long entitiesFailed) {
}
