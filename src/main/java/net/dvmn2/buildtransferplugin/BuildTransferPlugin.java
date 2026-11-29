package net.dvmn2.buildtransferplugin;

import io.papermc.paper.plugin.lifecycle.event.types.LifecycleEvents;
import net.dvmn2.buildtransferplugin.command.BuildTransferCommand;
import org.bukkit.plugin.java.JavaPlugin;

/** Composition root: wires settings, the transfer manager and the command. */
public final class BuildTransferPlugin extends JavaPlugin {

    private volatile TransferSettings settings;
    private TransferManager manager;

    @Override
    public void onEnable() {
        saveDefaultConfig();
        reloadSettings();

        manager = new TransferManager(this, () -> settings);

        BuildTransferCommand command = new BuildTransferCommand(this, manager, () -> settings);
        getLifecycleManager().registerEventHandler(LifecycleEvents.COMMANDS, event ->
                event.registrar().register(command.build(), "Copy builds between two worlds"));

        getLogger().info("Enabled: " + settings.sourceWorld() + " -> " + settings.targetWorld() + ".");
    }

    @Override
    public void onDisable() {
        if (manager != null) {
            manager.shutdown();
        }
    }

    /** Reloads config.yml and applies the new settings. */
    public void reloadAll() {
        reloadConfig();
        reloadSettings();
    }

    private void reloadSettings() {
        settings = TransferSettings.parse(getConfig(), getLogger());
        Lang.setLanguage(settings.language());
    }
}
