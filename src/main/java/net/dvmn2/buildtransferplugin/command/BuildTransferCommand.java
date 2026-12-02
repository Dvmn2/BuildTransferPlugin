package net.dvmn2.buildtransferplugin.command;

import com.mojang.brigadier.Command;
import com.mojang.brigadier.arguments.IntegerArgumentType;
import com.mojang.brigadier.builder.LiteralArgumentBuilder;
import com.mojang.brigadier.builder.RequiredArgumentBuilder;
import com.mojang.brigadier.context.CommandContext;
import com.mojang.brigadier.suggestion.Suggestions;
import com.mojang.brigadier.suggestion.SuggestionsBuilder;
import com.mojang.brigadier.tree.LiteralCommandNode;
import io.papermc.paper.command.brigadier.CommandSourceStack;
import io.papermc.paper.command.brigadier.Commands;
import net.dvmn2.buildtransferplugin.BuildTransferPlugin;
import net.dvmn2.buildtransferplugin.Lang;
import net.dvmn2.buildtransferplugin.Permissions;
import net.dvmn2.buildtransferplugin.TransferManager;
import net.dvmn2.buildtransferplugin.TransferSettings;
import net.dvmn2.buildtransferplugin.model.ChunkArea;
import net.dvmn2.buildtransferplugin.model.TransferProgress;
import net.dvmn2.buildtransferplugin.util.Placeholders;
import net.kyori.adventure.text.minimessage.tag.resolver.Placeholder;
import net.kyori.adventure.text.minimessage.tag.resolver.TagResolver;
import org.bukkit.command.CommandSender;
import org.bukkit.entity.Player;
import org.jetbrains.annotations.Nullable;

import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.function.Supplier;
import java.util.stream.Collectors;

/**
 * The /buildtransfer command.
 *
 * <pre>
 * /buildtransfer
 * ├── start    buildtransfer.start    start the transfer (worlds come from config.yml)
 * │   ├── chunks &lt;x1&gt; &lt;z1&gt; &lt;x2&gt; &lt;z2&gt;   copy only this chunk rectangle (inclusive)
 * │   └── blocks &lt;x1&gt; &lt;z1&gt; &lt;x2&gt; &lt;z2&gt;   copy every chunk touched by this block rectangle
 * ├── status   buildtransfer.status   show progress
 * ├── cancel   buildtransfer.cancel   stop the running transfer
 * └── reload   buildtransfer.reload   reload config.yml
 * </pre>
 */
public final class BuildTransferCommand {

    private static final String ARG_X1 = "x1";
    private static final String ARG_Z1 = "z1";
    private static final String ARG_X2 = "x2";
    private static final String ARG_Z2 = "z2";
    /** Largest chunk coordinate inside the maximum world border (30,000,000 blocks / 16, rounded up). */
    private static final int MAX_CHUNK_COORDINATE = 1_875_000;
    /** Largest block coordinate inside the maximum world border. */
    private static final int MAX_BLOCK_COORDINATE = 30_000_000;

    /** Unit of the coordinates of an area selection. */
    private enum AreaUnit {
        CHUNKS(MAX_CHUNK_COORDINATE),
        BLOCKS(MAX_BLOCK_COORDINATE);

        private final int limit;

        AreaUnit(int limit) {
            this.limit = limit;
        }
    }

    private final BuildTransferPlugin plugin;
    private final TransferManager manager;
    private final Supplier<TransferSettings> settings;

    /**
     * Creates the command.
     *
     * @param plugin   owning plugin, used for reload
     * @param manager  transfer manager
     * @param settings live settings
     */
    public BuildTransferCommand(BuildTransferPlugin plugin, TransferManager manager,
            Supplier<TransferSettings> settings) {
        this.plugin = plugin;
        this.manager = manager;
        this.settings = settings;
    }

    /** Builds the command tree. */
    public LiteralCommandNode<CommandSourceStack> build() {
        return Commands.literal("buildtransfer")
                .requires(source -> source.getSender().hasPermission(Permissions.USE))
                .then(Commands.literal("start")
                        .requires(source -> source.getSender().hasPermission(Permissions.START))
                        .executes(context -> begin(context.getSource().getSender(), null))
                        .then(areaNode("chunks", AreaUnit.CHUNKS))
                        .then(areaNode("blocks", AreaUnit.BLOCKS)))
                .then(Commands.literal("status")
                        .requires(source -> source.getSender().hasPermission(Permissions.STATUS))
                        .executes(this::status))
                .then(Commands.literal("cancel")
                        .requires(source -> source.getSender().hasPermission(Permissions.CANCEL))
                        .executes(this::cancel))
                .then(Commands.literal("reload")
                        .requires(source -> source.getSender().hasPermission(Permissions.RELOAD))
                        .executes(this::reload))
                .build();
    }

    private LiteralArgumentBuilder<CommandSourceStack> areaNode(String name, AreaUnit unit) {
        return Commands.literal(name)
                .then(coordinate(ARG_X1, unit, true)
                        .then(coordinate(ARG_Z1, unit, false)
                                .then(coordinate(ARG_X2, unit, true)
                                        .then(coordinate(ARG_Z2, unit, false)
                                                .executes(context -> beginArea(context, unit))))));
    }

    private static RequiredArgumentBuilder<CommandSourceStack, Integer> coordinate(String name, AreaUnit unit,
            boolean xAxis) {
        return Commands.argument(name, IntegerArgumentType.integer(-unit.limit, unit.limit))
                .suggests((context, builder) -> suggestOwnPosition(context, builder, unit, xAxis));
    }

    /** Suggests the executor's own position in the unit of the selection, as a convenient starting corner. */
    private static CompletableFuture<Suggestions> suggestOwnPosition(CommandContext<CommandSourceStack> context,
            SuggestionsBuilder builder, AreaUnit unit, boolean xAxis) {
        if (context.getSource().getSender() instanceof Player player) {
            int block = xAxis ? player.getLocation().getBlockX() : player.getLocation().getBlockZ();
            String value = String.valueOf(unit == AreaUnit.CHUNKS ? ChunkArea.toChunk(block) : block);
            if (value.startsWith(builder.getRemaining())) {
                builder.suggest(value);
            }
        }
        return builder.buildFuture();
    }

    private int beginArea(CommandContext<CommandSourceStack> context, AreaUnit unit) {
        int x1 = IntegerArgumentType.getInteger(context, ARG_X1);
        int z1 = IntegerArgumentType.getInteger(context, ARG_Z1);
        int x2 = IntegerArgumentType.getInteger(context, ARG_X2);
        int z2 = IntegerArgumentType.getInteger(context, ARG_Z2);
        ChunkArea area = switch (unit) {
            case CHUNKS -> ChunkArea.ofChunks(x1, z1, x2, z2);
            case BLOCKS -> ChunkArea.ofBlocks(x1, z1, x2, z2);
        };
        return begin(context.getSource().getSender(), area);
    }

    private int begin(CommandSender sender, @Nullable ChunkArea area) {
        UUID starter = sender instanceof Player player ? player.getUniqueId() : null;
        TransferSettings cfg = settings.get();
        return switch (manager.start(starter, area)) {
            case STARTED -> started(sender, cfg, area);
            case BUSY -> fail(sender, Lang.Key.BUSY);
            case SOURCE_WORLD_MISSING -> fail(sender, Lang.Key.SOURCE_WORLD_MISSING,
                    Placeholder.unparsed("world", cfg.sourceWorld()),
                    Placeholder.unparsed("loaded", loadedWorlds()));
            case TARGET_WORLD_MISSING -> fail(sender, Lang.Key.TARGET_WORLD_MISSING,
                    Placeholder.unparsed("world", cfg.targetWorld()),
                    Placeholder.unparsed("loaded", loadedWorlds()));
            case SAME_WORLD -> fail(sender, Lang.Key.SAME_WORLD);
            case NO_Y_OVERLAP -> fail(sender, Lang.Key.NO_Y_OVERLAP);
        };
    }

    private int started(CommandSender sender, TransferSettings cfg, @Nullable ChunkArea area) {
        sender.sendMessage(Lang.get(Lang.Key.TRANSFER_STARTED, sender,
                Placeholder.unparsed("source", cfg.sourceWorld()),
                Placeholder.unparsed("target", cfg.targetWorld())));
        if (area != null) {
            sender.sendMessage(Lang.get(Lang.Key.AREA_SELECTED, sender, Placeholders.area(area)));
        }
        if (cfg.moveEntities()) {
            sender.sendMessage(Lang.get(Lang.Key.ENTITIES_WILL_MOVE, sender));
        }
        return Command.SINGLE_SUCCESS;
    }

    private int status(CommandContext<CommandSourceStack> context) {
        CommandSender sender = context.getSource().getSender();
        if (manager.isScanning()) {
            return succeed(sender, Lang.Key.STATUS_SCANNING);
        }
        TransferProgress progress = manager.getProgress();
        if (progress == null) {
            return fail(sender, Lang.Key.NOT_RUNNING);
        }
        return succeed(sender, Lang.Key.PROGRESS, Placeholders.progress(progress));
    }

    private int cancel(CommandContext<CommandSourceStack> context) {
        CommandSender sender = context.getSource().getSender();
        return switch (manager.cancel()) {
            case CANCELLED -> succeed(sender, Lang.Key.CANCEL_REQUESTED);
            case NOT_RUNNING -> fail(sender, Lang.Key.NOT_RUNNING);
        };
    }

    private int reload(CommandContext<CommandSourceStack> context) {
        plugin.reloadAll();
        return succeed(context.getSource().getSender(), Lang.Key.RELOADED);
    }

    /** Lists loaded worlds as "name [key]" so that the right config value can be copied. */
    private String loadedWorlds() {
        return plugin.getServer().getWorlds().stream()
                .map(world -> world.getName() + " [" + world.getKey().asString() + "]")
                .collect(Collectors.joining(", "));
    }

    private static int succeed(CommandSender sender, Lang.Key key, TagResolver... resolvers) {
        sender.sendMessage(Lang.get(key, sender, resolvers));
        return Command.SINGLE_SUCCESS;
    }

    private static int fail(CommandSender sender, Lang.Key key, TagResolver... resolvers) {
        sender.sendMessage(Lang.get(key, sender, resolvers));
        return 0;
    }
}
