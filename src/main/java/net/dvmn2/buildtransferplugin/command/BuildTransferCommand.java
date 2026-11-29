package net.dvmn2.buildtransferplugin.command;

import com.mojang.brigadier.Command;
import com.mojang.brigadier.context.CommandContext;
import com.mojang.brigadier.tree.LiteralCommandNode;
import io.papermc.paper.command.brigadier.CommandSourceStack;
import io.papermc.paper.command.brigadier.Commands;
import net.dvmn2.buildtransferplugin.BuildTransferPlugin;
import net.dvmn2.buildtransferplugin.Lang;
import net.dvmn2.buildtransferplugin.Permissions;
import net.dvmn2.buildtransferplugin.TransferManager;
import net.dvmn2.buildtransferplugin.TransferSettings;
import net.dvmn2.buildtransferplugin.model.TransferProgress;
import net.dvmn2.buildtransferplugin.util.Placeholders;
import net.kyori.adventure.text.minimessage.tag.resolver.Placeholder;
import net.kyori.adventure.text.minimessage.tag.resolver.TagResolver;
import org.bukkit.command.CommandSender;
import org.bukkit.entity.Player;

import java.util.UUID;
import java.util.function.Supplier;
import java.util.stream.Collectors;

/**
 * The /buildtransfer command.
 *
 * <pre>
 * /buildtransfer
 * ├── start    buildtransfer.start    start the transfer (worlds come from config.yml)
 * ├── status   buildtransfer.status   show progress
 * ├── cancel   buildtransfer.cancel   stop the running transfer
 * └── reload   buildtransfer.reload   reload config.yml
 * </pre>
 */
public final class BuildTransferCommand {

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
                        .executes(this::start))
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

    private int start(CommandContext<CommandSourceStack> context) {
        CommandSender sender = context.getSource().getSender();
        UUID starter = sender instanceof Player player ? player.getUniqueId() : null;
        TransferSettings cfg = settings.get();
        return switch (manager.start(starter)) {
            case STARTED -> started(sender, cfg);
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

    private int started(CommandSender sender, TransferSettings cfg) {
        sender.sendMessage(Lang.get(Lang.Key.TRANSFER_STARTED, sender,
                Placeholder.unparsed("source", cfg.sourceWorld()),
                Placeholder.unparsed("target", cfg.targetWorld())));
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
