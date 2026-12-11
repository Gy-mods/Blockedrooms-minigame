package me.sirsz.blockedrooms;

import me.sirsz.blockedrooms.game.MachineSettings;
import me.sirsz.blockedrooms.game.ShopItem;
import me.sirsz.blockedrooms.game.SpawnPlan;
import me.sirsz.blockedrooms.maze.MazeTheme;
import org.bukkit.Material;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.file.FileConfiguration;

import java.util.EnumMap;
import java.util.Map;
import java.util.logging.Logger;

/** config.yml, read once at startup. */
public record Settings(int countdownSeconds, boolean pvp, int rounds, int roundSeconds, int rebuildAfterSeconds,
                       double health, StaminaSettings stamina, int mazeCooldownSeconds, double millisPerTick,
                       double loops, double deadEnds, MazeTheme theme, MonsterSettings monsters,
                       PickupSettings pickups, MachineSettings machines, boolean sidebarOutsideGames) {

    /** config.yml stamina.* (see StaminaBar). */
    public record StaminaSettings(double sprintSeconds, double refillSeconds, double restSeconds, double unlockAt) {
    }

    /**
     * config.yml monsters.*. Skeleton speeds are pathfinder speed values (1 = normal mob speed); armor stand speeds are
     * factors of the skeleton's actual speed. Mimics move like skeletons.
     */
    public record MonsterSettings(double sightRange, double fieldOfView, double spawnDistance, double turnChance,
                                  SpawnPlan.Rules spawning,
                                  double wanderSpeed, double chaseSpeed, double armorStandWanderFactor,
                                  double armorStandChaseFactor) {
    }

    /** config.yml millet-puffs.* and barrels.* */
    public record PickupSettings(int puffPoints, int bigPuffPoints, double bigPuffChance, String puffSound,
                                 float puffPitch, int barrels, Map<ShopItem, Offer> offers, int crystalLevel,
                                 int crystalSeconds, int energySeconds, int backshroomSeconds,
                                 int backshroomDarknessSeconds, MineSettings mines) {

        public Offer offer(ShopItem item) {
            return offers.get(item);
        }
    }

    /** One barrel item's price and how often it turns up. */
    public record Offer(int price, int weight) {
    }

    /**
     * config.yml barrels.items.sus-pressure-plate.*: what a placed one looks like, how far its blast reaches, how long
     * until it's armed, and whether monsters set it off too.
     */
    public record MineSettings(Material block, double radius, int armTicks, boolean monstersTrigger) {
    }

    private static Map<ShopItem, Offer> offers(FileConfiguration config) {
        Map<ShopItem, Offer> offers = new EnumMap<>(ShopItem.class);
        for (ShopItem item : ShopItem.values()) {
            String path = "barrels.items." + item.id() + ".";
            offers.put(item, new Offer(Math.max(0, config.getInt(path + "price", item.defaultPrice())),
                    Math.max(0, config.getInt(path + "weight", item.defaultWeight()))));
        }
        return offers;
    }

    public static Settings from(FileConfiguration config, Logger logger) {
        ConfigurationSection maze = config.getConfigurationSection("maze");
        if (maze == null) {
            maze = config.createSection("maze");
        }
        StaminaSettings stamina = new StaminaSettings(
                config.getDouble("stamina.sprint-seconds", 5),
                config.getDouble("stamina.refill-seconds", 6),
                config.getDouble("stamina.rest-seconds", 1),
                config.getDouble("stamina.unlock-at", 0.2));
        SpawnPlan.Rules spawning = new SpawnPlan.Rules(
                config.getDouble("monsters.spawning.square-blocks-per-monster", 800),
                config.getDouble("monsters.spawning.growth", 1.0),
                config.getDouble("monsters.spawning.mimic-share-start", 0.15),
                config.getDouble("monsters.spawning.mimic-share-end", 0.5),
                config.getDouble("monsters.spawning.armor-stand-share", 0.2));
        MonsterSettings monsters = new MonsterSettings(
                config.getDouble("monsters.sight-range", 24),
                Math.max(1, Math.min(360, config.getDouble("monsters.field-of-view", 180))),
                config.getDouble("monsters.spawn-distance", 12),
                config.getDouble("monsters.turn-chance", 0.1),
                spawning,
                config.getDouble("monsters.skeletons.wander-speed", 0.9),
                config.getDouble("monsters.skeletons.chase-speed", 1.25),
                Math.max(0.05, config.getDouble("monsters.armor-stands.wander-speed", 0.5)),
                Math.max(0.05, config.getDouble("monsters.armor-stands.chase-speed", 2.0)));
        PickupSettings pickups = new PickupSettings(
                Math.max(0, config.getInt("millet-puffs.points", 1)),
                Math.max(0, config.getInt("millet-puffs.big-points", 5)),
                Math.max(0, Math.min(1, config.getDouble("millet-puffs.big-chance", 0.02))),
                config.getString("millet-puffs.sound", "entity.generic.eat"),
                (float) config.getDouble("millet-puffs.pitch", 1.6),
                Math.max(0, config.getInt("barrels.per-round", 9)),
                offers(config),
                Math.max(1, config.getInt("barrels.items.crystal.level", 2)),
                Math.max(1, config.getInt("barrels.items.crystal.seconds", 10)),
                Math.max(1, config.getInt("barrels.items.energy-shot.seconds", 15)),
                Math.max(1, config.getInt("barrels.items.backshroom.seconds", 5)),
                Math.max(0, config.getInt("barrels.items.backshroom.darkness-seconds", 6)),
                mines(config, logger));
        return new Settings(
                Math.max(1, config.getInt("lobby.countdown-seconds", 30)),
                config.getBoolean("game.pvp", false),
                Math.max(1, config.getInt("game.rounds", 9)),
                Math.max(5, config.getInt("game.round-seconds", 60)),
                Math.max(0, config.getInt("game.rebuild-after-seconds", 30)),
                Math.max(1, Math.min(20, config.getDouble("game.health", 1))),
                stamina,
                Math.max(0, maze.getInt("cooldown-seconds", 15)),
                maze.getDouble("millis-per-tick", 4),
                maze.getDouble("loops", 0.1),
                Math.max(0, Math.min(1, maze.getDouble("dead-ends", 0.1))),
                MazeTheme.from(maze, logger),
                monsters,
                pickups,
                MachineSettings.from(config.getConfigurationSection("machines"), logger),
                config.getBoolean("sidebar.show-outside-games", true));
    }

    private static MineSettings mines(FileConfiguration config, Logger logger) {
        String path = "barrels.items.sus-pressure-plate.";
        String name = config.getString(path + "block", "LIGHT_WEIGHTED_PRESSURE_PLATE");
        Material block = Material.matchMaterial(name);
        if (block == null || !block.isBlock()) {
            logger.warning(path + "block: '" + name + "' isn't a block, using LIGHT_WEIGHTED_PRESSURE_PLATE");
            block = Material.LIGHT_WEIGHTED_PRESSURE_PLATE;
        }
        return new MineSettings(block,
                Math.max(0, config.getDouble(path + "radius", 3)),
                (int) Math.round(Math.max(0, config.getDouble(path + "arm-seconds", 1.5)) * 20),
                config.getBoolean(path + "monsters-trigger", true));
    }
}
