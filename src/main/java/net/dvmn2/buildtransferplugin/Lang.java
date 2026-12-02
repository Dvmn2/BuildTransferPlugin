package net.dvmn2.buildtransferplugin;

import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.minimessage.MiniMessage;
import net.kyori.adventure.text.minimessage.tag.resolver.TagResolver;
import org.bukkit.command.CommandSender;
import org.bukkit.entity.Player;

import java.util.EnumMap;
import java.util.Map;

/** Russian and English messages in MiniMessage format. */
public final class Lang {

    /** Message keys. */
    public enum Key {
        RELOADED,
        TRANSFER_STARTED,
        AREA_SELECTED,
        ENTITIES_WILL_MOVE,
        TRANSFER_Y_CUT,
        BUSY,
        SOURCE_WORLD_MISSING,
        TARGET_WORLD_MISSING,
        SAME_WORLD,
        NO_Y_OVERLAP,
        SCAN_FAILED,
        NOTHING_TO_TRANSFER,
        NOTHING_IN_AREA,
        SCAN_FINISHED,
        STATUS_SCANNING,
        PROGRESS,
        FINISHED,
        CANCELLED,
        CANCEL_REQUESTED,
        NOT_RUNNING,
        WORLD_UNLOADED
    }

    private static final MiniMessage MINI = MiniMessage.miniMessage();
    private static final Map<Key, String> RU = new EnumMap<>(Key.class);
    private static final Map<Key, String> EN = new EnumMap<>(Key.class);
    private static volatile String language = "auto";

    static {
        put(Key.RELOADED,
                "<green>Конфигурация перезагружена.",
                "<green>Configuration reloaded.");
        put(Key.TRANSFER_STARTED,
                "<green>Перенос начат: <gold><source></gold> → <gold><target></gold>. Сканирую файлы региона…",
                "<green>Transfer started: <gold><source></gold> → <gold><target></gold>. Scanning region files…");
        put(Key.AREA_SELECTED,
                "<gray>Область: чанки <white><from_chunk></white> .. <white><to_chunk></white> "
                        + "(блоки <white><from_block></white> .. <white><to_block></white>).",
                "<gray>Area: chunks <white><from_chunk></white> .. <white><to_chunk></white> "
                        + "(blocks <white><from_block></white> .. <white><to_block></white>).");
        put(Key.ENTITIES_WILL_MOVE,
                "<yellow>Сущности (рамки, картины, стойки для брони, дисплеи) будут перемещены в целевой мир "
                        + "и исчезнут из исходного.",
                "<yellow>Entities (item frames, paintings, armor stands, displays) will be moved to the target "
                        + "world and will disappear from the source world.");
        put(Key.TRANSFER_Y_CUT,
                "<yellow>Диапазон высот ограничен: переносятся Y от <from> до <to> "
                        + "(источник <src_min>..<src_max>, цель <dst_min>..<dst_max>).",
                "<yellow>Height range is limited: copying Y <from> to <to> "
                        + "(source <src_min>..<src_max>, target <dst_min>..<dst_max>).");
        put(Key.BUSY,
                "<red>Перенос уже выполняется.",
                "<red>A transfer is already running.");
        put(Key.SOURCE_WORLD_MISSING,
                "<red>Исходный мир <white><world></white> не найден или не загружен. "
                        + "Загруженные миры: <gray><loaded></gray>.",
                "<red>Source world <white><world></white> is not found or not loaded. "
                        + "Loaded worlds: <gray><loaded></gray>.");
        put(Key.TARGET_WORLD_MISSING,
                "<red>Целевой мир <white><world></white> не найден или не загружен. "
                        + "Загруженные миры: <gray><loaded></gray>.",
                "<red>Target world <white><world></white> is not found or not loaded. "
                        + "Loaded worlds: <gray><loaded></gray>.");
        put(Key.SAME_WORLD,
                "<red>Исходный и целевой миры совпадают. Проверьте config.yml.",
                "<red>Source and target worlds are the same. Check config.yml.");
        put(Key.NO_Y_OVERLAP,
                "<red>Диапазоны высот миров не пересекаются.",
                "<red>The height ranges of the worlds do not overlap.");
        put(Key.SCAN_FAILED,
                "<red>Не удалось просканировать файлы региона. Подробности в консоли.",
                "<red>Failed to scan region files. See the console for details.");
        put(Key.NOTHING_TO_TRANSFER,
                "<yellow>В исходном мире не найдено сохранённых чанков.",
                "<yellow>No saved chunks found in the source world.");
        put(Key.NOTHING_IN_AREA,
                "<yellow>В выбранной области нет сохранённых чанков исходного мира.",
                "<yellow>No saved chunks of the source world in the selected area.");
        put(Key.SCAN_FINISHED,
                "<gray>Найдено чанков для переноса: <white><count></white>.",
                "<gray>Chunks to transfer: <white><count></white>.");
        put(Key.STATUS_SCANNING,
                "<gray>Идёт сканирование файлов региона…",
                "<gray>Scanning region files…");
        put(Key.PROGRESS,
                "<gray>Чанков: <white><done>/<total></white> (<percent>%), "
                        + "блоков записано: <white><blocks></white>, сущностей перенесено: <white><entities></white>.",
                "<gray>Chunks: <white><done>/<total></white> (<percent>%), "
                        + "blocks written: <white><blocks></white>, entities moved: <white><entities></white>.");
        put(Key.FINISHED,
                "<green>Перенос завершён за <time>. Чанков: <done> (пропущено: <skipped>, с ошибками: <failed>), "
                        + "блоков: <blocks>, биомов: <biomes>, "
                        + "сущностей перенесено: <entities> (не удалось: <entities_failed>).",
                "<green>Transfer finished in <time>. Chunks: <done> (skipped: <skipped>, failed: <failed>), "
                        + "blocks: <blocks>, biomes: <biomes>, "
                        + "entities moved: <entities> (failed: <entities_failed>).");
        put(Key.CANCELLED,
                "<yellow>Перенос остановлен. Обработано чанков: <done>/<total>. "
                        + "Повторный запуск пропустит уже перенесённое.",
                "<yellow>Transfer stopped. Chunks handled: <done>/<total>. "
                        + "Starting again skips what is already transferred.");
        put(Key.CANCEL_REQUESTED,
                "<yellow>Остановка запрошена.",
                "<yellow>Stop requested.");
        put(Key.NOT_RUNNING,
                "<red>Сейчас перенос не выполняется.",
                "<red>No transfer is running.");
        put(Key.WORLD_UNLOADED,
                "<red>Перенос прерван: один из миров выгружен. Обработано чанков: <done>/<total>.",
                "<red>Transfer aborted: one of the worlds was unloaded. Chunks handled: <done>/<total>.");

        for (Key key : Key.values()) {
            if (!RU.containsKey(key) || !EN.containsKey(key)) {
                throw new IllegalStateException("Missing translation for " + key);
            }
        }
    }

    private Lang() {
    }

    /**
     * Sets the language mode.
     *
     * @param value ru, en or auto
     */
    public static void setLanguage(String value) {
        language = value;
    }

    /**
     * Renders a message for the given recipient.
     *
     * @param key       message key
     * @param recipient who will read it; decides the language in auto mode
     * @param resolvers placeholder values
     * @return the formatted component
     */
    public static Component get(Key key, CommandSender recipient, TagResolver... resolvers) {
        String template = useRussian(recipient) ? RU.get(key) : EN.get(key);
        return MINI.deserialize(template, resolvers);
    }

    private static boolean useRussian(CommandSender recipient) {
        return switch (language) {
            case "ru" -> true;
            case "en" -> false;
            default -> recipient instanceof Player player && "ru".equals(player.locale().getLanguage());
        };
    }

    private static void put(Key key, String ru, String en) {
        RU.put(key, ru);
        EN.put(key, en);
    }
}
