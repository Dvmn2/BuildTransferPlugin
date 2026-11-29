package net.dvmn2.buildtransferplugin;

import org.bukkit.configuration.ConfigurationSection;

import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.logging.Logger;

/**
 * Immutable snapshot of config.yml.
 *
 * @param language                language code: ru, en or auto
 * @param sourceWorld             name or namespaced key of the world to copy from
 * @param targetWorld             name or namespaced key of the world to copy into
 * @param tickBudgetMs            main-thread time per tick spent copying, in milliseconds
 * @param chunksInFlight          chunk pairs loaded ahead of the copier
 * @param progressIntervalSeconds seconds between progress messages
 * @param copyBiomes              whether biomes are copied
 * @param moveEntities            whether supported entities are teleported to the target world
 */
public record TransferSettings(
        String language,
        String sourceWorld,
        String targetWorld,
        int tickBudgetMs,
        int chunksInFlight,
        int progressIntervalSeconds,
        boolean copyBiomes,
        boolean moveEntities) {

    private static final String ROOT = "settings.";
    private static final Set<String> LANGUAGES = Set.of("ru", "en", "auto");
    private static final String DEFAULT_LANGUAGE = "auto";
    private static final String DEFAULT_SOURCE_WORLD = "superflat:flat_dim";
    private static final String DEFAULT_TARGET_WORLD = "temp_flat_world:flat_dim";
    private static final List<String> REMOVED_KEYS = List.of("copy-entities", "copy-entity-scoreboard");
    private static final int DEFAULT_TICK_BUDGET_MS = 20;
    private static final int MIN_TICK_BUDGET_MS = 1;
    private static final int MAX_TICK_BUDGET_MS = 45;
    private static final int DEFAULT_CHUNKS_IN_FLIGHT = 4;
    private static final int MIN_CHUNKS_IN_FLIGHT = 1;
    private static final int MAX_CHUNKS_IN_FLIGHT = 16;
    private static final int DEFAULT_PROGRESS_INTERVAL_SECONDS = 5;
    private static final int MIN_PROGRESS_INTERVAL_SECONDS = 1;
    private static final int MAX_PROGRESS_INTERVAL_SECONDS = 60;

    /**
     * Reads and validates the settings; invalid values fall back to defaults with a warning.
     *
     * @param config config.yml contents
     * @param log    logger for warnings
     * @return validated settings
     */
    public static TransferSettings parse(ConfigurationSection config, Logger log) {
        warnAboutRemovedKeys(config, log);
        return new TransferSettings(
                parseLanguage(config, log),
                parseWorld(config, log, "source-world", DEFAULT_SOURCE_WORLD),
                parseWorld(config, log, "target-world", DEFAULT_TARGET_WORLD),
                parseRange(config, log, "tick-budget-ms",
                        DEFAULT_TICK_BUDGET_MS, MIN_TICK_BUDGET_MS, MAX_TICK_BUDGET_MS),
                parseRange(config, log, "chunks-in-flight",
                        DEFAULT_CHUNKS_IN_FLIGHT, MIN_CHUNKS_IN_FLIGHT, MAX_CHUNKS_IN_FLIGHT),
                parseRange(config, log, "progress-interval-seconds",
                        DEFAULT_PROGRESS_INTERVAL_SECONDS, MIN_PROGRESS_INTERVAL_SECONDS,
                        MAX_PROGRESS_INTERVAL_SECONDS),
                config.getBoolean(ROOT + "copy-biomes", true),
                config.getBoolean(ROOT + "move-entities", true));
    }

    /** Entities are moved now, so the old copy keys are ignored; say so instead of silently changing behavior. */
    private static void warnAboutRemovedKeys(ConfigurationSection config, Logger log) {
        for (String key : REMOVED_KEYS) {
            if (config.contains(ROOT + key)) {
                log.warning("Key " + ROOT + key + " is no longer used and is ignored; entities are now moved with"
                        + " " + ROOT + "move-entities (default true). Remove the old key from config.yml.");
            }
        }
    }

    private static String parseLanguage(ConfigurationSection config, Logger log) {
        String value = config.getString(ROOT + "language", DEFAULT_LANGUAGE).trim().toLowerCase(Locale.ROOT);
        if (!LANGUAGES.contains(value)) {
            log.warning("Invalid " + ROOT + "language '" + value + "'; using '" + DEFAULT_LANGUAGE + "'.");
            return DEFAULT_LANGUAGE;
        }
        return value;
    }

    private static String parseWorld(ConfigurationSection config, Logger log, String key, String fallback) {
        String value = config.getString(ROOT + key, fallback).trim();
        if (value.isEmpty()) {
            log.warning("Empty " + ROOT + key + "; using '" + fallback + "'.");
            return fallback;
        }
        return value;
    }

    private static int parseRange(ConfigurationSection config, Logger log, String key, int fallback, int min,
            int max) {
        int value = config.getInt(ROOT + key, fallback);
        if (value < min || value > max) {
            log.warning("Invalid " + ROOT + key + " " + value + " (allowed " + min + ".." + max
                    + "); using " + fallback + ".");
            return fallback;
        }
        return value;
    }
}
