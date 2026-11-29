package net.dvmn2.buildtransferplugin;

import net.dvmn2.buildtransferplugin.model.ChunkCopyResult;
import net.dvmn2.buildtransferplugin.model.ChunkPos;
import net.dvmn2.buildtransferplugin.model.TransferOutcome;
import net.dvmn2.buildtransferplugin.model.TransferProgress;
import net.dvmn2.buildtransferplugin.transfer.ChunkCopier;
import org.bukkit.Chunk;
import org.bukkit.Material;
import org.bukkit.World;
import org.bukkit.plugin.Plugin;
import org.bukkit.scoreboard.Scoreboard;
import org.bukkit.scoreboard.ScoreboardManager;
import org.bukkit.scheduler.BukkitTask;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayDeque;
import java.util.Deque;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.TimeUnit;
import java.util.function.Supplier;
import java.util.logging.Level;

/**
 * One running transfer. Loads chunk pairs ahead of time and copies them one by one within a
 * per-tick time budget. Main thread only, except for the chunk-load callbacks, which hop back
 * to the main thread before touching any state.
 */
public final class TransferJob {

    /** Receives job events on the main thread. */
    public interface Callbacks {

        /**
         * Called periodically while the job runs.
         *
         * @param progress current snapshot
         */
        void onProgress(TransferProgress progress);

        /**
         * Called once when the job ends.
         *
         * @param progress final snapshot
         * @param outcome  why the job ended
         */
        void onFinished(TransferProgress progress, TransferOutcome outcome);
    }

    /** A chunk pair that finished loading; source or target is null if it could not be loaded. */
    private record LoadedChunks(ChunkPos pos, @Nullable Chunk source, @Nullable Chunk target) {
    }

    private static final long TASK_DELAY_TICKS = 1L;
    private static final long TASK_PERIOD_TICKS = 1L;

    private final Plugin plugin;
    private final Supplier<TransferSettings> settings;
    private final World source;
    private final World target;
    private final int yFrom;
    private final int yTo;
    private final int totalChunks;
    private final Callbacks callbacks;
    private final Deque<ChunkPos> queue;
    private final Deque<LoadedChunks> ready = new ArrayDeque<>();
    private final Map<Material, Boolean> tileMaterials = new EnumMap<>(Material.class);

    private volatile boolean stopped;
    private BukkitTask task;
    private ChunkCopier current;
    private LoadedChunks currentChunks;
    private int loading;
    private long startedNanos;
    private long lastProgressNanos;
    private boolean failureLogged;
    private int doneChunks;
    private int skippedChunks;
    private int failedChunks;
    private long blocksWritten;
    private long biomesWritten;
    private long entitiesCopied;
    private long entitiesFailed;

    /**
     * Creates a job; call {@link #start()} to run it.
     *
     * @param plugin    owning plugin
     * @param settings  live settings
     * @param source    world to copy from
     * @param target    world to copy into
     * @param chunks    chunks to copy
     * @param yFrom     lowest Y to copy (inclusive)
     * @param yTo       highest Y to copy (exclusive)
     * @param callbacks progress and completion receiver
     */
    public TransferJob(Plugin plugin, Supplier<TransferSettings> settings, World source, World target,
            List<ChunkPos> chunks, int yFrom, int yTo, Callbacks callbacks) {
        this.plugin = plugin;
        this.settings = settings;
        this.source = source;
        this.target = target;
        this.yFrom = yFrom;
        this.yTo = yTo;
        this.callbacks = callbacks;
        this.queue = new ArrayDeque<>(chunks);
        this.totalChunks = chunks.size();
    }

    /** Starts the per-tick work. */
    public void start() {
        startedNanos = System.nanoTime();
        lastProgressNanos = startedNanos;
        task = plugin.getServer().getScheduler().runTaskTimer(plugin, this::tick, TASK_DELAY_TICKS,
                TASK_PERIOD_TICKS);
    }

    /** Stops the job and reports {@link TransferOutcome#CANCELLED}. */
    public void cancel() {
        if (stopped) {
            return;
        }
        stop();
        callbacks.onFinished(progress(), TransferOutcome.CANCELLED);
    }

    /** Stops the job silently and releases all chunk tickets. Safe to call repeatedly. */
    public void stop() {
        if (stopped) {
            return;
        }
        stopped = true;
        if (task != null) {
            task.cancel();
        }
        releaseCurrent();
        for (LoadedChunks loaded : ready) {
            release(loaded);
        }
        ready.clear();
        queue.clear();
    }

    /** Returns a snapshot of the current progress. */
    public TransferProgress progress() {
        long elapsedMillis = TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - startedNanos);
        return new TransferProgress(totalChunks, doneChunks, skippedChunks, failedChunks, blocksWritten,
                biomesWritten, entitiesCopied, entitiesFailed, elapsedMillis);
    }

    private void tick() {
        if (stopped) {
            return;
        }
        if (plugin.getServer().getWorld(source.getUID()) == null
                || plugin.getServer().getWorld(target.getUID()) == null) {
            finish(TransferOutcome.WORLD_UNLOADED);
            return;
        }
        TransferSettings cfg = settings.get();
        long deadline = System.nanoTime() + TimeUnit.MILLISECONDS.toNanos(cfg.tickBudgetMs());
        process(deadline);
        prefetch(cfg.chunksInFlight());
        if (isFinished()) {
            finish(TransferOutcome.COMPLETED);
            return;
        }
        reportProgress(cfg.progressIntervalSeconds());
    }

    private void process(long deadline) {
        while (System.nanoTime() < deadline) {
            if (current == null) {
                LoadedChunks next = ready.poll();
                if (next == null) {
                    return;
                }
                begin(next);
            } else if (!runCurrent(deadline)) {
                return;
            }
        }
    }

    private void begin(LoadedChunks loaded) {
        TransferSettings cfg = settings.get();
        currentChunks = loaded;
        try {
            Scoreboard scoreboard = cfg.copyEntityScoreboard() ? mainScoreboard() : null;
            current = new ChunkCopier(loaded.source(), loaded.target(), yFrom, yTo, cfg.copyBiomes(),
                    cfg.copyEntities(), scoreboard, tileMaterials);
        } catch (RuntimeException ex) {
            // A broken chunk must not stop the whole transfer.
            failCurrent(ex);
        }
    }

    /** Runs the current chunk; returns true if it is finished (done or failed). */
    private boolean runCurrent(long deadline) {
        try {
            if (!current.step(deadline)) {
                return false;
            }
        } catch (RuntimeException ex) {
            // A broken chunk must not stop the whole transfer.
            failCurrent(ex);
            return true;
        }
        ChunkCopyResult result = current.result();
        blocksWritten += result.blocksWritten();
        biomesWritten += result.biomesWritten();
        entitiesCopied += result.entitiesCopied();
        entitiesFailed += result.entitiesFailed();
        doneChunks++;
        releaseCurrent();
        return true;
    }

    @Nullable
    private Scoreboard mainScoreboard() {
        ScoreboardManager manager = plugin.getServer().getScoreboardManager();
        return manager == null ? null : manager.getMainScoreboard();
    }

    private void failCurrent(RuntimeException ex) {
        logFailure(currentChunks.pos(), ex);
        failedChunks++;
        doneChunks++;
        releaseCurrent();
    }

    private void prefetch(int limit) {
        while (!queue.isEmpty() && loading + ready.size() < limit) {
            requestChunks(queue.poll());
        }
    }

    private void requestChunks(ChunkPos pos) {
        loading++;
        // The source is never generated: only chunks that already exist are copied.
        source.getChunkAtAsync(pos.x(), pos.z(), false)
                .thenCombine(target.getChunkAtAsync(pos.x(), pos.z(), true),
                        (sourceChunk, targetChunk) -> new LoadedChunks(pos, sourceChunk, targetChunk))
                .whenComplete((loaded, error) -> {
                    if (stopped) {
                        return;
                    }
                    plugin.getServer().getScheduler().runTask(plugin, () -> onLoaded(pos, loaded, error));
                });
    }

    private void onLoaded(ChunkPos pos, @Nullable LoadedChunks loaded, @Nullable Throwable error) {
        loading--;
        if (stopped) {
            return;
        }
        if (error != null || loaded == null || loaded.target() == null) {
            logFailure(pos, error);
            failedChunks++;
            doneChunks++;
            return;
        }
        if (loaded.source() == null) {
            skippedChunks++;
            doneChunks++;
            return;
        }
        loaded.source().addPluginChunkTicket(plugin);
        loaded.target().addPluginChunkTicket(plugin);
        ready.add(loaded);
    }

    private boolean isFinished() {
        return queue.isEmpty() && loading == 0 && ready.isEmpty() && current == null;
    }

    private void finish(TransferOutcome outcome) {
        if (stopped) {
            return;
        }
        stop();
        callbacks.onFinished(progress(), outcome);
    }

    private void reportProgress(int intervalSeconds) {
        long now = System.nanoTime();
        if (now - lastProgressNanos >= TimeUnit.SECONDS.toNanos(intervalSeconds)) {
            lastProgressNanos = now;
            callbacks.onProgress(progress());
        }
    }

    private void releaseCurrent() {
        if (currentChunks != null) {
            release(currentChunks);
        }
        current = null;
        currentChunks = null;
    }

    private void release(LoadedChunks loaded) {
        loaded.source().removePluginChunkTicket(plugin);
        loaded.target().removePluginChunkTicket(plugin);
    }

    private void logFailure(ChunkPos pos, @Nullable Throwable error) {
        if (failureLogged) {
            return;
        }
        failureLogged = true;
        plugin.getLogger().log(Level.WARNING, "Failed to copy chunk " + pos.x() + ", " + pos.z()
                + "; further chunk failures are only counted.", error);
    }
}
