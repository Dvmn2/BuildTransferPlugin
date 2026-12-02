package net.dvmn2.buildtransferplugin.util;

import net.dvmn2.buildtransferplugin.model.ChunkArea;
import net.dvmn2.buildtransferplugin.model.TransferProgress;
import net.kyori.adventure.text.minimessage.tag.resolver.Placeholder;
import net.kyori.adventure.text.minimessage.tag.resolver.TagResolver;

/** Builds MiniMessage placeholders for transfer messages. */
public final class Placeholders {

    private static final long MILLIS_PER_SECOND = 1000L;
    private static final long SECONDS_PER_MINUTE = 60L;
    private static final long SECONDS_PER_HOUR = 3600L;
    private static final long TWO_DIGIT_LIMIT = 10L;

    private Placeholders() {
    }

    /**
     * Returns placeholders for every field of the progress snapshot.
     *
     * @param progress snapshot to expose
     * @return one combined resolver
     */
    public static TagResolver progress(TransferProgress progress) {
        return TagResolver.resolver(
                Placeholder.unparsed("done", String.valueOf(progress.doneChunks())),
                Placeholder.unparsed("total", String.valueOf(progress.totalChunks())),
                Placeholder.unparsed("percent", String.valueOf(progress.percent())),
                Placeholder.unparsed("skipped", String.valueOf(progress.skippedChunks())),
                Placeholder.unparsed("failed", String.valueOf(progress.failedChunks())),
                Placeholder.unparsed("blocks", String.valueOf(progress.blocksWritten())),
                Placeholder.unparsed("biomes", String.valueOf(progress.biomesWritten())),
                Placeholder.unparsed("entities", String.valueOf(progress.entitiesMoved())),
                Placeholder.unparsed("entities_failed", String.valueOf(progress.entitiesFailed())),
                Placeholder.unparsed("time", formatDuration(progress.elapsedMillis())));
    }

    /**
     * Returns placeholders describing a selected area in chunks and in blocks.
     *
     * @param area area to describe
     * @return one combined resolver
     */
    public static TagResolver area(ChunkArea area) {
        return TagResolver.resolver(
                Placeholder.unparsed("from_chunk", pair(area.minX(), area.minZ())),
                Placeholder.unparsed("to_chunk", pair(area.maxX(), area.maxZ())),
                Placeholder.unparsed("from_block", pair(area.minBlockX(), area.minBlockZ())),
                Placeholder.unparsed("to_block", pair(area.maxBlockX(), area.maxBlockZ())));
    }

    private static String pair(int x, int z) {
        return x + ", " + z;
    }

    private static String formatDuration(long millis) {
        long totalSeconds = millis / MILLIS_PER_SECOND;
        long hours = totalSeconds / SECONDS_PER_HOUR;
        long minutes = totalSeconds % SECONDS_PER_HOUR / SECONDS_PER_MINUTE;
        long seconds = totalSeconds % SECONDS_PER_MINUTE;
        return hours + ":" + pad(minutes) + ":" + pad(seconds);
    }

    private static String pad(long value) {
        return value < TWO_DIGIT_LIMIT ? "0" + value : String.valueOf(value);
    }
}
