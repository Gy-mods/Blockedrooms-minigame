package me.sirsz.blockedrooms.maze;

import org.bukkit.Material;
import org.bukkit.configuration.ConfigurationSection;

import java.util.logging.Logger;

/** The blocks a maze is built from (config.yml maze.blocks). */
public record MazeTheme(Material floor, Material wall, Material roof, Material roofLight, boolean openLights) {

    public static MazeTheme from(ConfigurationSection maze, Logger logger) {
        ConfigurationSection blocks = maze.getConfigurationSection("blocks");
        return new MazeTheme(
                block(blocks, "floor", Material.YELLOW_TERRACOTTA, logger),
                block(blocks, "wall", Material.SMOOTH_SANDSTONE, logger),
                block(blocks, "roof", Material.SMOOTH_QUARTZ, logger),
                block(blocks, "roof-light", Material.SEA_LANTERN, logger),
                maze.getBoolean("open-maze-lights", true));
    }

    private static Material block(ConfigurationSection blocks, String key, Material fallback, Logger logger) {
        String name = blocks == null ? null : blocks.getString(key);
        if (name == null) {
            return fallback;
        }
        Material material = Material.matchMaterial(name);
        if (material == null || !material.isBlock()) {
            logger.warning("config.yml maze.blocks." + key + ": '" + name + "' isn't a block, using " + fallback);
            return fallback;
        }
        return material;
    }
}
