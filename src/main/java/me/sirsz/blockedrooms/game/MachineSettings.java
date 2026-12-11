package me.sirsz.blockedrooms.game;

import org.bukkit.Bukkit;
import org.bukkit.Material;
import org.bukkit.block.data.BlockData;
import org.bukkit.configuration.ConfigurationSection;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.logging.Logger;

/**
 * config.yml machines.*: the vending and gambling machines that turn up in later rounds (one per round at most).
 * Both are a column of two blocks, the output block (a crafter: what you get comes out of it) with the display block
 * on top (vending: a chiseled bookshelf full of books, gambling: a shelf whose three items roll), plus any blocks
 * around them (trapdoors on the sides).
 */
public record MachineSettings(int firstRound, double chance, int vendingWeight, int gamblingWeight, Vending vending,
                              Gambling gambling) {

    /**
     * One block of a machine as if its front faced south (+z): x is east, y up, z south; 0 0 0 is the output block,
     * 0 1 0 the display block. The plugin turns the whole machine to face the hallway.
     */
    public record Part(int x, int y, int z, BlockData block) {
    }

    /** A column of the vending machine's bookshelf: its price, and the items its two books are picked from. */
    public record Column(int price, List<ShopItem> items) {
    }

    /**
     * {@code priceTag}: an item shown on the output block under each column (a name tag), with the price written on
     * it ({@code price-tag} in messages.yml).
     */
    public record Vending(List<Part> blocks, Material book, List<Column> columns, Material priceTag) {
    }

    /** What a gambling outcome does once the three reels show it. */
    public enum Effect {
        /** {@code points} for the player who rolled, if they're within {@code radius}. */
        POINTS,
        /** Blows up everyone within {@code radius}. */
        EXPLODE,
        NOTHING,
        /** A random one of {@code items} (all items if empty), for the player who rolled if they're within radius. */
        ITEM
    }

    /** {@code item} is what the reels show; {@code weight} how often it comes up compared to the others. */
    public record Outcome(String id, Material item, int weight, Effect effect, int points, double radius,
                          List<ShopItem> items) {
    }

    /**
     * One roll costs {@code price}. Each reel changes every {@code changeTicks} for {@code spinTicks}, the next ones
     * {@code stopGapTicks} later; {@code prizeDelayTicks} after the last one stops the prize comes out.
     */
    public record Gambling(List<Part> blocks, int price, int spinTicks, int stopGapTicks, int changeTicks,
                           int prizeDelayTicks, List<Outcome> outcomes) {

        public int totalWeight() {
            int total = 0;
            for (Outcome outcome : outcomes) {
                total += outcome.weight();
            }
            return total;
        }
    }

    static final List<String> DEFAULT_VENDING = List.of(
            "0 0 0 minecraft:crafter[orientation=south_up]",
            "0 1 0 minecraft:chiseled_bookshelf[facing=south]",
            "-1 0 0 minecraft:oak_trapdoor[facing=west,open=true]",
            "-1 1 0 minecraft:oak_trapdoor[facing=west,open=true]",
            "1 0 0 minecraft:oak_trapdoor[facing=east,open=true]",
            "1 1 0 minecraft:oak_trapdoor[facing=east,open=true]");
    static final List<String> DEFAULT_GAMBLING = List.of(
            "0 0 0 minecraft:crafter[orientation=south_up]",
            "0 1 0 minecraft:oak_shelf[facing=south]",
            "-1 0 0 minecraft:oak_trapdoor[facing=west,open=true]",
            "-1 1 0 minecraft:oak_trapdoor[facing=west,open=true]",
            "1 0 0 minecraft:oak_trapdoor[facing=east,open=true]",
            "1 1 0 minecraft:oak_trapdoor[facing=east,open=true]");

    public static MachineSettings from(ConfigurationSection config, Logger logger) {
        if (config == null) {
            config = new org.bukkit.configuration.MemoryConfiguration();
        }
        ConfigurationSection vendingConfig = section(config, "vending");
        List<Column> columns = new ArrayList<>();
        for (Object entry : vendingConfig.getMapList("columns")) {
            if (entry instanceof java.util.Map<?, ?> map) {
                Object price = map.get("price");
                Object items = map.get("items");
                List<ShopItem> list = items instanceof List<?> ids ? items(ids, logger) : List.of();
                if (price instanceof Number number && !list.isEmpty()) {
                    columns.add(new Column(Math.max(0, number.intValue()), list));
                }
            }
        }
        if (columns.isEmpty()) {
            columns = List.of(new Column(20, List.of(ShopItem.CRYSTAL, ShopItem.ENERGY_SHOT, ShopItem.WOODEN_PICKAXE)),
                    new Column(30, List.of(ShopItem.TELEPORTER, ShopItem.REVIVE, ShopItem.SUS_PRESSURE_PLATE)),
                    new Column(40, List.of(ShopItem.TOTEM, ShopItem.WOODEN_SWORD, ShopItem.BACKSHROOM)));
        }
        Vending vending = new Vending(
                parts(vendingConfig, DEFAULT_VENDING, Material.CHISELED_BOOKSHELF, "vending", logger),
                material(vendingConfig.getString("book", "BOOK"), Material.BOOK, logger),
                columns,
                material(vendingConfig.getString("price-tag", "NAME_TAG"), Material.NAME_TAG, logger));

        ConfigurationSection gamblingConfig = section(config, "gambling");
        List<Outcome> outcomes = new ArrayList<>();
        ConfigurationSection outcomeConfig = gamblingConfig.getConfigurationSection("outcomes");
        if (outcomeConfig != null) {
            for (String id : outcomeConfig.getKeys(false)) {
                ConfigurationSection o = outcomeConfig.getConfigurationSection(id);
                if (o == null) {
                    continue;
                }
                Effect effect;
                try {
                    effect = Effect.valueOf(o.getString("effect", "nothing").toUpperCase(Locale.ROOT));
                } catch (IllegalArgumentException e) {
                    logger.warning("machines.gambling.outcomes." + id + ": unknown effect " + o.getString("effect")
                            + " (points, explode, nothing or item)");
                    continue;
                }
                outcomes.add(new Outcome(id, material(o.getString("item", "STONE"), Material.STONE, logger),
                        Math.max(0, o.getInt("weight", 1)), effect, o.getInt("points", 0),
                        Math.max(0, o.getDouble("radius", 3)), items(o.getList("items", List.of()), logger)));
            }
        }
        if (outcomes.isEmpty()) {
            outcomes = List.of(new Outcome("snowballs", Material.SNOWBALL, 40, Effect.POINTS, 20, 3, List.of()),
                    new Outcome("tnt", Material.TNT, 20, Effect.EXPLODE, 0, 4, List.of()),
                    new Outcome("dirt", Material.DIRT, 10, Effect.NOTHING, 0, 0, List.of()),
                    new Outcome("chest", Material.CHEST, 30, Effect.ITEM, 0, 3, List.of()));
        }
        Gambling gambling = new Gambling(
                parts(gamblingConfig, DEFAULT_GAMBLING, null, "gambling", logger),
                Math.max(0, gamblingConfig.getInt("price", 10)),
                ticks(gamblingConfig.getDouble("spin-seconds", 2)),
                ticks(gamblingConfig.getDouble("stop-gap-seconds", 0.5)),
                Math.max(1, ticks(gamblingConfig.getDouble("change-seconds", 0.1))),
                ticks(gamblingConfig.getDouble("prize-delay-seconds", 0.5)),
                outcomes);

        return new MachineSettings(
                Math.max(1, config.getInt("first-round", 3)),
                Math.max(0, Math.min(1, config.getDouble("chance", 1))),
                Math.max(0, config.getInt("vending-weight", 1)),
                Math.max(0, config.getInt("gambling-weight", 1)),
                vending, gambling);
    }

    private static ConfigurationSection section(ConfigurationSection config, String path) {
        ConfigurationSection section = config.getConfigurationSection(path);
        return section != null ? section : config.createSection(path);
    }

    private static int ticks(double seconds) {
        return (int) Math.max(0, Math.round(seconds * 20));
    }

    /** machines.<kind>.blocks: "x y z block" lines; falls back to the built-in machine if they don't make one. */
    private static List<Part> parts(ConfigurationSection config, List<String> defaults, Material display,
                                    String kind, Logger logger) {
        List<String> lines = config.getStringList("blocks");
        List<Part> parts = parse(lines.isEmpty() ? defaults : lines, kind, logger);
        boolean hasOutput = parts.stream().anyMatch(p -> p.x() == 0 && p.y() == 0 && p.z() == 0);
        boolean displayOk = parts.stream().anyMatch(p -> p.x() == 0 && p.y() == 1 && p.z() == 0
                && (display == null ? p.block() instanceof org.bukkit.block.data.type.Shelf
                : p.block().getMaterial() == display));
        if (!hasOutput || !displayOk) {
            logger.warning("machines." + kind + ".blocks needs the output block at 0 0 0 and a "
                    + (display == null ? "shelf" : display.name().toLowerCase(Locale.ROOT)) + " at 0 1 0;"
                    + " using the built-in machine.");
            return parse(defaults, kind, logger);
        }
        return parts;
    }

    static List<Part> parse(List<String> lines, String kind, Logger logger) {
        List<Part> parts = new ArrayList<>();
        for (String line : lines) {
            String[] words = line.trim().split("\\s+", 4);
            try {
                parts.add(new Part(Integer.parseInt(words[0]), Integer.parseInt(words[1]), Integer.parseInt(words[2]),
                        Bukkit.createBlockData(words[3])));
            } catch (RuntimeException e) {
                logger.warning("machines." + kind + ".blocks: can't read '" + line + "' (x y z block)");
            }
        }
        return parts;
    }

    private static List<ShopItem> items(List<?> ids, Logger logger) {
        List<ShopItem> items = new ArrayList<>();
        for (Object id : ids) {
            ShopItem item = ShopItem.byId(String.valueOf(id));
            if (item == null) {
                logger.warning("machines: unknown item '" + id + "'");
            } else {
                items.add(item);
            }
        }
        return items;
    }

    private static Material material(String name, Material fallback, Logger logger) {
        Material material = name == null ? null : Material.matchMaterial(name);
        if (material == null) {
            logger.warning("machines: unknown item/block '" + name + "', using " + fallback.name());
            return fallback;
        }
        return material;
    }
}
