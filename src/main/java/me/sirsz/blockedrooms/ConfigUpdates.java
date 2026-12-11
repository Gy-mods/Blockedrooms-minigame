package me.sirsz.blockedrooms;

import org.bukkit.configuration.Configuration;
import org.bukkit.configuration.ConfigurationSection;

import java.util.List;

/**
 * Brings a config.yml written by an older version up to date (config-version), keeping what the server owner
 * changed: new settings are added with their defaults and comments, settings that still have an old default get the
 * new one.
 */
final class ConfigUpdates {

    static final int CURRENT = 3;
    private static final String VERSION = "config-version";

    private ConfigUpdates() {
    }

    /** Updates {@code config} (the file's values, {@code defaults} the built-in ones); true if it changed. */
    static boolean apply(Configuration config, Configuration defaults) {
        int version = config.contains(VERSION, true) ? config.getInt(VERSION) : 1;
        if (version >= CURRENT) {
            return false;
        }
        if (version < 2) {
            // 0.6.0: crystal (sugar) instead of the swiftness potion, the backshroom, fewer big puffs
            if (config.contains("millet-puffs.big-chance", true)
                    && config.getDouble("millet-puffs.big-chance") == 0.03) {
                config.set("millet-puffs.big-chance", 0.02);
            }
            config.set("barrels.items.swiftness", null);
            addFromDefaults(config, defaults, "barrels.items.crystal");
            addFromDefaults(config, defaults, "barrels.items.backshroom");
            for (String path : List.of("monsters", "barrels", "barrels.items.totem", "barrels.items.wooden-sword")) {
                copyComments(config, defaults, path);
            }
        }
        if (version < 3) {
            // 0.7.0: wooden pickaxe, sus pressure plate, vending and gambling machines
            addFromDefaults(config, defaults, "barrels.items.wooden-pickaxe");
            addFromDefaults(config, defaults, "barrels.items.sus-pressure-plate");
            addFromDefaults(config, defaults, "machines");
        }
        // Set again so it stays the file's last line
        config.set(VERSION, null);
        config.set(VERSION, CURRENT);
        copyComments(config, defaults, VERSION);
        return true;
    }

    /** Adds a section the file doesn't have yet, with its default values and comments. */
    private static void addFromDefaults(Configuration config, Configuration defaults, String path) {
        ConfigurationSection section = defaults.getConfigurationSection(path);
        if (section == null || config.contains(path, true)) {
            return;
        }
        for (String key : section.getKeys(true)) {
            if (!section.isConfigurationSection(key)) {
                config.set(path + "." + key, section.get(key));
            }
        }
        copyComments(config, defaults, path);
        for (String key : section.getKeys(true)) {
            copyComments(config, defaults, path + "." + key);
        }
    }

    private static void copyComments(Configuration config, Configuration defaults, String path) {
        List<String> comments = defaults.getComments(path);
        if (!comments.isEmpty() && config.contains(path, true)) {
            config.setComments(path, comments);
        }
    }
}
