package net.dvmn2.buildtransferplugin.model;

/**
 * Immutable snapshot of a running or finished transfer.
 *
 * @param totalChunks    chunks queued at the start
 * @param doneChunks     chunks handled so far (copied, skipped and failed)
 * @param skippedChunks  chunks that were not available in the source world
 * @param failedChunks   chunks that failed with an error
 * @param blocksWritten  blocks written so far
 * @param biomesWritten  biome cells written so far
 * @param entitiesMoved  entities teleported so far
 * @param entitiesFailed entities that could not be teleported
 * @param elapsedMillis  time since the job started, in milliseconds
 */
public record TransferProgress(
        int totalChunks,
        int doneChunks,
        int skippedChunks,
        int failedChunks,
        long blocksWritten,
        long biomesWritten,
        long entitiesMoved,
        long entitiesFailed,
        long elapsedMillis) {

    /** Returns completion in whole percent, 0..100. */
    public int percent() {
        if (totalChunks == 0) {
            return 100;
        }
        return (int) (doneChunks * 100L / totalChunks);
    }
}
