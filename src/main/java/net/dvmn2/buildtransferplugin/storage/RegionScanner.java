package net.dvmn2.buildtransferplugin.storage;

import net.dvmn2.buildtransferplugin.model.ChunkArea;
import net.dvmn2.buildtransferplugin.model.ChunkPos;
import org.jetbrains.annotations.Nullable;

import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.channels.FileChannel;
import java.nio.file.DirectoryStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.logging.Level;
import java.util.logging.Logger;

/**
 * Lists the chunks that exist on disk by reading only the 4 KiB header of each region file.
 * Safe to call from any thread.
 */
public final class RegionScanner {

    private static final List<String> REGION_DIRECTORIES = List.of("region", "DIM-1/region", "DIM1/region");
    private static final String REGION_GLOB = "r.*.*.mca";
    private static final int NAME_PARTS = 4;
    private static final int REGION_SIZE = 32;
    private static final int CHUNKS_PER_REGION = REGION_SIZE * REGION_SIZE;
    private static final int HEADER_BYTES = CHUNKS_PER_REGION * Integer.BYTES;
    private static final int MIN_SECTOR_OFFSET = 2;
    private static final int OFFSET_SHIFT = 8;
    private static final int SECTOR_COUNT_MASK = 0xFF;
    private static final int MAX_REGION_COORDINATE = 100_000;

    private RegionScanner() {
    }

    /**
     * Scans the region files of a world folder.
     *
     * @param worldFolder   folder of the world on disk
     * @param dimensionPath data-pack dimension folder relative to the world folder, such as
     *                      {@code dimensions/superflat/flat_dim}; tried before the plain layouts
     * @param area          only chunks inside this area are listed, and region files outside it are not
     *                      opened; null lists every chunk
     * @param log           logger for skipped or unreadable files
     * @return existing chunks sorted by X, then Z; empty if the world has no region directory
     * @throws IOException if the region directory cannot be listed
     */
    public static List<ChunkPos> scan(Path worldFolder, String dimensionPath, @Nullable ChunkArea area,
            Logger log) throws IOException {
        Path regionDirectory = locateRegionDirectory(worldFolder, dimensionPath);
        if (regionDirectory == null) {
            log.warning("No region directory found in " + worldFolder + ".");
            return List.of();
        }
        List<ChunkPos> chunks = new ArrayList<>();
        try (DirectoryStream<Path> files = Files.newDirectoryStream(regionDirectory, REGION_GLOB)) {
            for (Path file : files) {
                readRegion(file, area, chunks, log);
            }
        }
        chunks.sort(Comparator.comparingInt(ChunkPos::x).thenComparingInt(ChunkPos::z));
        return chunks;
    }

    private static Path locateRegionDirectory(Path worldFolder, String dimensionPath) {
        Path dimensionRegions = worldFolder.resolve(dimensionPath).resolve("region");
        if (Files.isDirectory(dimensionRegions)) {
            return dimensionRegions;
        }
        for (String candidate : REGION_DIRECTORIES) {
            Path directory = worldFolder.resolve(candidate);
            if (Files.isDirectory(directory)) {
                return directory;
            }
        }
        return null;
    }

    private static void readRegion(Path file, @Nullable ChunkArea area, List<ChunkPos> out, Logger log) {
        String name = file.getFileName().toString();
        String[] parts = name.split("\\.");
        if (parts.length != NAME_PARTS) {
            log.warning("Skipped region file with an unexpected name: " + name + ".");
            return;
        }
        int regionX;
        int regionZ;
        try {
            regionX = Integer.parseInt(parts[1]);
            regionZ = Integer.parseInt(parts[2]);
        } catch (NumberFormatException ex) {
            log.warning("Skipped region file with non-numeric coordinates: " + name + ".");
            return;
        }
        if (Math.abs(regionX) > MAX_REGION_COORDINATE || Math.abs(regionZ) > MAX_REGION_COORDINATE) {
            log.warning("Skipped region file with out-of-range coordinates: " + name + ".");
            return;
        }
        if (area != null && !area.intersectsRegion(regionX, regionZ)) {
            return;
        }

        ByteBuffer header = ByteBuffer.allocate(HEADER_BYTES);
        try (FileChannel channel = FileChannel.open(file, StandardOpenOption.READ)) {
            while (header.hasRemaining() && channel.read(header) >= 0) {
                // keep reading until the header is full or the file ends
            }
        } catch (IOException ex) {
            log.log(Level.WARNING, "Cannot read region file " + name + "; skipped.", ex);
            return;
        }
        if (header.hasRemaining()) {
            log.warning("Region file " + name + " is truncated; skipped.");
            return;
        }

        header.flip();
        for (int index = 0; index < CHUNKS_PER_REGION; index++) {
            int entry = header.getInt();
            boolean exists = (entry >>> OFFSET_SHIFT) >= MIN_SECTOR_OFFSET && (entry & SECTOR_COUNT_MASK) > 0;
            if (!exists) {
                continue;
            }
            int chunkX = regionX * REGION_SIZE + index % REGION_SIZE;
            int chunkZ = regionZ * REGION_SIZE + index / REGION_SIZE;
            if (area == null || area.contains(chunkX, chunkZ)) {
                out.add(new ChunkPos(chunkX, chunkZ));
            }
        }
    }
}
