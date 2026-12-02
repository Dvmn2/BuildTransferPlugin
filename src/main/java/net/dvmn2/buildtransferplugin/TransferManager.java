package net.dvmn2.buildtransferplugin;

import net.dvmn2.buildtransferplugin.model.ChunkArea;
import net.dvmn2.buildtransferplugin.model.ChunkPos;
import net.dvmn2.buildtransferplugin.model.TransferOutcome;
import net.dvmn2.buildtransferplugin.model.TransferProgress;
import net.dvmn2.buildtransferplugin.storage.RegionScanner;
import net.dvmn2.buildtransferplugin.util.Placeholders;
import net.kyori.adventure.text.minimessage.tag.resolver.Placeholder;
import net.kyori.adventure.text.minimessage.tag.resolver.TagResolver;
import org.bukkit.NamespacedKey;
import org.bukkit.World;
import org.bukkit.command.CommandSender;
import org.bukkit.plugin.Plugin;
import org.jetbrains.annotations.Nullable;

import java.io.IOException;
import java.nio.file.Path;
import java.util.List;
import java.util.Locale;
import java.util.UUID;
import java.util.function.Supplier;
import java.util.logging.Level;

/**
 * Owns the single active transfer: validates the request, scans the source world on disk
 * and drives the {@link TransferJob}. Main thread only.
 */
public final class TransferManager implements TransferJob.Callbacks {

    /** Result of {@link #start(UUID, ChunkArea)}. */
    public enum StartResult {
        STARTED,
        BUSY,
        SOURCE_WORLD_MISSING,
        TARGET_WORLD_MISSING,
        SAME_WORLD,
        NO_Y_OVERLAP
    }

    /** Result of {@link #cancel()}. */
    public enum CancelResult {
        CANCELLED,
        NOT_RUNNING
    }

    private final Plugin plugin;
    private final Supplier<TransferSettings> settings;

    private TransferJob job;
    private boolean scanning;
    private boolean scanCancelled;
    private volatile boolean shuttingDown;
    @Nullable
    private UUID initiator;

    /**
     * Creates the manager.
     *
     * @param plugin   owning plugin
     * @param settings live settings
     */
    public TransferManager(Plugin plugin, Supplier<TransferSettings> settings) {
        this.plugin = plugin;
        this.settings = settings;
    }

    /**
     * Starts a transfer between the configured worlds.
     *
     * @param starter player who started it, or null for the console; receives progress messages
     * @param area    chunks to copy, or null to copy every saved chunk of the source world
     * @return what happened
     */
    public StartResult start(@Nullable UUID starter, @Nullable ChunkArea area) {
        if (job != null || scanning) {
            return StartResult.BUSY;
        }
        TransferSettings cfg = settings.get();
        World source = findWorld(cfg.sourceWorld());
        if (source == null) {
            return StartResult.SOURCE_WORLD_MISSING;
        }
        World target = findWorld(cfg.targetWorld());
        if (target == null) {
            return StartResult.TARGET_WORLD_MISSING;
        }
        if (source.equals(target)) {
            return StartResult.SAME_WORLD;
        }
        int yFrom = Math.max(source.getMinHeight(), target.getMinHeight());
        int yTo = Math.min(source.getMaxHeight(), target.getMaxHeight());
        if (yFrom >= yTo) {
            return StartResult.NO_Y_OVERLAP;
        }

        initiator = starter;
        scanning = true;
        scanCancelled = false;
        // Flush loaded chunks so that the region files on disk are complete. This blocks the main
        // thread, but the scan needs up-to-date region files and World#save() is Bukkit API, so it
        // cannot run asynchronously.
        source.save();
        Path worldFolder = source.getWorldFolder().toPath();
        NamespacedKey key = source.getKey();
        String dimensionPath = "dimensions/" + key.getNamespace() + "/" + key.getKey();
        plugin.getServer().getScheduler().runTaskAsynchronously(plugin,
                () -> scanAsync(source, target, worldFolder, dimensionPath, area, yFrom, yTo));
        return StartResult.STARTED;
    }

    /** Cancels the running transfer or the scan that precedes it. */
    public CancelResult cancel() {
        if (scanning) {
            scanCancelled = true;
            return CancelResult.CANCELLED;
        }
        if (job == null) {
            return CancelResult.NOT_RUNNING;
        }
        job.cancel();
        return CancelResult.CANCELLED;
    }

    /** Stops everything silently; called when the plugin is disabled. */
    public void shutdown() {
        shuttingDown = true;
        if (job != null) {
            job.stop();
            job = null;
        }
    }

    /** Returns true while region files are being scanned. */
    public boolean isScanning() {
        return scanning;
    }

    /** Returns progress of the running transfer, or null if none is running. */
    @Nullable
    public TransferProgress getProgress() {
        return job == null ? null : job.progress();
    }

    @Override
    public void onProgress(TransferProgress progress) {
        notifyInitiator(Lang.Key.PROGRESS, Placeholders.progress(progress));
    }

    @Override
    public void onFinished(TransferProgress progress, TransferOutcome outcome) {
        job = null;
        Lang.Key key = switch (outcome) {
            case COMPLETED -> Lang.Key.FINISHED;
            case CANCELLED -> Lang.Key.CANCELLED;
            case WORLD_UNLOADED -> Lang.Key.WORLD_UNLOADED;
        };
        notifyInitiator(key, Placeholders.progress(progress));
        plugin.getLogger().info("Transfer " + outcome.name().toLowerCase(Locale.ROOT) + ": "
                + progress.doneChunks() + "/" + progress.totalChunks() + " chunks, "
                + progress.blocksWritten() + " blocks, " + progress.entitiesMoved() + " entities moved ("
                + progress.entitiesFailed() + " failed).");
    }

    /** Runs on an async thread: reads only file headers, never the Bukkit API. */
    private void scanAsync(World source, World target, Path worldFolder, String dimensionPath,
            @Nullable ChunkArea area, int yFrom, int yTo) {
        List<ChunkPos> chunks;
        try {
            chunks = RegionScanner.scan(worldFolder, dimensionPath, area, plugin.getLogger());
        } catch (IOException ex) {
            if (!shuttingDown) {
                plugin.getServer().getScheduler().runTask(plugin, () -> onScanFailed(ex));
            }
            return;
        }
        if (!shuttingDown) {
            plugin.getServer().getScheduler().runTask(plugin,
                    () -> onScanFinished(source, target, chunks, area, yFrom, yTo));
        }
    }

    private void onScanFailed(IOException ex) {
        scanning = false;
        plugin.getLogger().log(Level.WARNING, "Failed to scan region files.", ex);
        notifyInitiator(Lang.Key.SCAN_FAILED);
    }

    private void onScanFinished(World source, World target, List<ChunkPos> chunks, @Nullable ChunkArea area,
            int yFrom, int yTo) {
        scanning = false;
        if (shuttingDown || scanCancelled) {
            scanCancelled = false;
            return;
        }
        if (chunks.isEmpty()) {
            notifyInitiator(area == null ? Lang.Key.NOTHING_TO_TRANSFER : Lang.Key.NOTHING_IN_AREA);
            return;
        }
        notifyInitiator(Lang.Key.SCAN_FINISHED, Placeholder.unparsed("count", String.valueOf(chunks.size())));
        if (yFrom != source.getMinHeight() || yTo != source.getMaxHeight()) {
            notifyInitiator(Lang.Key.TRANSFER_Y_CUT,
                    Placeholder.unparsed("from", String.valueOf(yFrom)),
                    Placeholder.unparsed("to", String.valueOf(yTo - 1)),
                    Placeholder.unparsed("src_min", String.valueOf(source.getMinHeight())),
                    Placeholder.unparsed("src_max", String.valueOf(source.getMaxHeight() - 1)),
                    Placeholder.unparsed("dst_min", String.valueOf(target.getMinHeight())),
                    Placeholder.unparsed("dst_max", String.valueOf(target.getMaxHeight() - 1)));
        }
        job = new TransferJob(plugin, settings, source, target, chunks, yFrom, yTo, this);
        job.start();
    }

    /** Finds a world by namespaced key (when the value contains a colon) or by name. */
    @Nullable
    private World findWorld(String id) {
        if (id.indexOf(':') >= 0) {
            NamespacedKey key = NamespacedKey.fromString(id);
            return key == null ? null : plugin.getServer().getWorld(key);
        }
        return plugin.getServer().getWorld(id);
    }

    private void notifyInitiator(Lang.Key key, TagResolver... resolvers) {
        CommandSender recipient = initiator == null ? null : plugin.getServer().getPlayer(initiator);
        if (recipient == null) {
            recipient = plugin.getServer().getConsoleSender();
        }
        recipient.sendMessage(Lang.get(key, recipient, resolvers));
    }
}
