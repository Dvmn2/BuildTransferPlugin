package net.dvmn2.buildtransferplugin.model;

/**
 * Inclusive rectangle of chunks. The bounds are always ordered: {@code min <= max} on both axes.
 *
 * @param minX lowest chunk X
 * @param minZ lowest chunk Z
 * @param maxX highest chunk X
 * @param maxZ highest chunk Z
 */
public record ChunkArea(int minX, int minZ, int maxX, int maxZ) {

    /** Chunk width in blocks. */
    private static final int CHUNK_SIZE_BLOCKS = 16;
    /** Shift that converts a block coordinate to a chunk coordinate. */
    private static final int BLOCK_SHIFT = 4;
    /** Region width in chunks. */
    private static final int REGION_SIZE_CHUNKS = 32;

    /**
     * Validates the bounds.
     *
     * @throws IllegalArgumentException if a minimum is greater than its maximum
     */
    public ChunkArea {
        if (minX > maxX || minZ > maxZ) {
            throw new IllegalArgumentException("Chunk area bounds are not ordered");
        }
    }

    /**
     * Creates an area from two opposite corner chunks given in any order.
     *
     * @param x1 chunk X of the first corner
     * @param z1 chunk Z of the first corner
     * @param x2 chunk X of the second corner
     * @param z2 chunk Z of the second corner
     * @return the area covering both corner chunks
     */
    public static ChunkArea ofChunks(int x1, int z1, int x2, int z2) {
        return new ChunkArea(Math.min(x1, x2), Math.min(z1, z2), Math.max(x1, x2), Math.max(z1, z2));
    }

    /**
     * Creates the smallest chunk-aligned area that contains the block rectangle; partially covered
     * chunks are included whole because chunks are copied as a unit.
     *
     * @param x1 block X of the first corner
     * @param z1 block Z of the first corner
     * @param x2 block X of the second corner
     * @param z2 block Z of the second corner
     * @return the area of every chunk touched by the rectangle
     */
    public static ChunkArea ofBlocks(int x1, int z1, int x2, int z2) {
        return ofChunks(toChunk(x1), toChunk(z1), toChunk(x2), toChunk(z2));
    }

    /**
     * Converts a block coordinate to the coordinate of the chunk that contains it.
     *
     * @param block block coordinate on one axis
     * @return chunk coordinate on the same axis
     */
    public static int toChunk(int block) {
        return block >> BLOCK_SHIFT;
    }

    /** Returns true if the chunk lies inside the area. */
    public boolean contains(int chunkX, int chunkZ) {
        return chunkX >= minX && chunkX <= maxX && chunkZ >= minZ && chunkZ <= maxZ;
    }

    /** Returns true if the region file {@code r.<regionX>.<regionZ>.mca} can hold a chunk of the area. */
    public boolean intersectsRegion(int regionX, int regionZ) {
        int firstX = regionX * REGION_SIZE_CHUNKS;
        int firstZ = regionZ * REGION_SIZE_CHUNKS;
        return firstX <= maxX && firstX + REGION_SIZE_CHUNKS - 1 >= minX
                && firstZ <= maxZ && firstZ + REGION_SIZE_CHUNKS - 1 >= minZ;
    }

    /** Returns the lowest block X covered by the area. */
    public int minBlockX() {
        return minX * CHUNK_SIZE_BLOCKS;
    }

    /** Returns the lowest block Z covered by the area. */
    public int minBlockZ() {
        return minZ * CHUNK_SIZE_BLOCKS;
    }

    /** Returns the highest block X covered by the area. */
    public int maxBlockX() {
        return maxX * CHUNK_SIZE_BLOCKS + CHUNK_SIZE_BLOCKS - 1;
    }

    /** Returns the highest block Z covered by the area. */
    public int maxBlockZ() {
        return maxZ * CHUNK_SIZE_BLOCKS + CHUNK_SIZE_BLOCKS - 1;
    }
}
