package me.sirsz.blockedrooms.game;

import me.sirsz.blockedrooms.BlockedRooms;
import me.sirsz.blockedrooms.maze.MazeGeometry;
import me.sirsz.blockedrooms.maze.MazeLayout;
import net.kyori.adventure.text.Component;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.Sound;
import org.bukkit.World;
import org.bukkit.block.Block;
import org.bukkit.block.BlockFace;
import org.bukkit.block.ChiseledBookshelf;
import org.bukkit.block.Shelf;
import org.bukkit.block.data.BlockData;
import org.bukkit.block.data.type.Crafter;
import org.bukkit.block.structure.StructureRotation;
import org.bukkit.entity.Display;
import org.bukkit.entity.Entity;
import org.bukkit.entity.Interaction;
import org.bukkit.entity.ItemDisplay;
import org.bukkit.entity.Player;
import org.bukkit.entity.TextDisplay;
import org.bukkit.inventory.ItemStack;
import org.bukkit.persistence.PersistentDataType;
import org.bukkit.util.Transformation;
import org.bukkit.util.Vector;
import org.joml.AxisAngle4f;
import org.joml.Vector3f;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Random;
import java.util.Set;
import java.util.UUID;

import static me.sirsz.blockedrooms.Messages.ph;

/**
 * The machine of the round (at most one; see {@link MachineSettings}): a vending machine sells the books in its
 * chiseled bookshelf, each column at the price on its tag; a gambling machine rolls the three items on its shelf
 * for a price. What you get comes out of the crafter at the bottom. Machines stand against a wall inside a room,
 * off the hallway middles, and are taken away at the mazeshift.
 */
public final class Machines {

    static final NamespacedKey TAG = new NamespacedKey("brooms", "machine");
    /** Facings: south (+z), west, north, east; a machine facing south needs no turning. */
    private static final int[] DX = {0, -1, 0, 1};
    private static final int[] DZ = {1, 0, -1, 0};
    private static final BlockFace[] FRONT = {BlockFace.SOUTH, BlockFace.WEST, BlockFace.NORTH, BlockFace.EAST};
    private static final StructureRotation[] ROTATION = {StructureRotation.NONE, StructureRotation.CLOCKWISE_90,
            StructureRotation.CLOCKWISE_180, StructureRotation.COUNTERCLOCKWISE_90};
    private static final int BOOK_SLOTS = 6;
    private static final int POP_TICKS = 12;

    public enum Kind {
        VENDING, GAMBLING
    }

    private final class Machine {
        private final Kind kind;
        private final int facing;
        private final Block output;
        private final Block display;
        private final List<Block> blocks = new ArrayList<>();
        private final List<Entity> entities = new ArrayList<>();
        private final ShopItem[] stock = new ShopItem[BOOK_SLOTS];
        private final int[] prices = new int[BOOK_SLOTS];
        private final Material[] reels = new Material[3];
        private Interaction hitbox;
        private UUID gambler;
        private MachineSettings.Outcome result;
        private int rollStart = -1;

        private Machine(Kind kind, int facing, Block output) {
            this.kind = kind;
            this.facing = facing;
            this.output = output;
            this.display = output.getRelative(BlockFace.UP);
        }

        private Vector front() {
            return new Vector(DX[facing], 0, DZ[facing]);
        }

        /** Where things come out: just in front of the output block. */
        private Location mouth() {
            return output.getLocation().add(0.5, 0.5, 0.5).add(front().multiply(0.7));
        }
    }

    private final BlockedRooms plugin;
    private final Match match;
    private final Random random = new Random();
    private Machine machine;
    private int now;

    Machines(BlockedRooms plugin, Match match) {
        this.plugin = plugin;
        this.match = match;
    }

    private MachineSettings settings() {
        return plugin.settings().machines();
    }

    // ---- placing ----

    /**
     * Maybe puts a machine in the maze (from the first round machines appear in, by chance and weights), against a
     * wall where it doesn't stand on {@code taken} columns (puffs) or next to a player. Returns its kind, or null.
     */
    Kind spawnRound(int round, World world, MazeGeometry geometry, MazeLayout maze, Set<Long> taken,
                    List<Player> players) {
        clear();
        MachineSettings config = settings();
        int total = config.vendingWeight() + config.gamblingWeight();
        if (round < config.firstRound() || total <= 0 || random.nextDouble() >= config.chance()) {
            return null;
        }
        Kind kind = random.nextInt(total) < config.vendingWeight() ? Kind.VENDING : Kind.GAMBLING;
        List<MachineSettings.Part> parts = kind == Kind.VENDING ? config.vending().blocks()
                : config.gambling().blocks();
        List<int[]> spots = new ArrayList<>();
        int pitch = geometry.pitch();
        for (int lx = 0; lx < geometry.sizeX(); lx++) {
            for (int lz = 0; lz < geometry.sizeZ(); lz++) {
                if (lx % pitch == 0 || lz % pitch == 0 || geometry.isWall(maze, lx, lz)) {
                    continue;
                }
                for (int facing = 0; facing < 4; facing++) {
                    int bx = lx - DX[facing];
                    int bz = lz - DZ[facing];
                    if (bx >= 0 && bz >= 0 && bx < geometry.sizeX() && bz < geometry.sizeZ()
                            && geometry.isWall(maze, bx, bz)
                            && fits(world, geometry, maze, parts, lx, lz, facing, taken, players)) {
                        spots.add(new int[]{lx, lz, facing});
                    }
                }
            }
        }
        if (spots.isEmpty()) {
            plugin.getLogger().info("No room for a machine in this maze.");
            return null;
        }
        int[] spot = spots.get(random.nextInt(spots.size()));
        machine = build(world, geometry.minX() + spot[0], geometry.floorY() + 1, geometry.minZ() + spot[1], spot[2],
                kind);
        return kind;
    }

    /** Every block of the machine on an empty floor column of the same room, none on puffs or a room's middle. */
    private boolean fits(World world, MazeGeometry geometry, MazeLayout maze, List<MachineSettings.Part> parts,
                         int lx, int lz, int facing, Set<Long> taken, List<Player> players) {
        int pitch = geometry.pitch();
        for (MachineSettings.Part part : parts) {
            int[] offset = turn(part.x(), part.z(), facing);
            int cx = lx + offset[0];
            int cz = lz + offset[1];
            int x = geometry.minX() + cx;
            int z = geometry.minZ() + cz;
            int y = geometry.floorY() + 1 + part.y();
            if (part.y() < 0 || part.y() >= geometry.wallHeight() || cx <= 0 || cz <= 0
                    || cx >= geometry.sizeX() || cz >= geometry.sizeZ() || cx % pitch == 0 || cz % pitch == 0
                    || cx / pitch != lx / pitch || cz / pitch != lz / pitch
                    || geometry.isWall(maze, cx, cz) || geometry.isCellCenter(cx, cz)
                    || taken.contains(Puffs.key(x, z)) || !world.getBlockAt(x, y, z).isEmpty()) {
                return false;
            }
        }
        double x = geometry.minX() + lx + 0.5;
        double z = geometry.minZ() + lz + 0.5;
        for (Player player : players) {
            double dx = player.getX() - x;
            double dz = player.getZ() - z;
            if (dx * dx + dz * dz < 9) {
                return false;
            }
        }
        return true;
    }

    /** (x, z) of a machine facing south, turned to face {@code facing}. */
    private static int[] turn(int x, int z, int facing) {
        for (int i = 0; i < facing; i++) {
            int turned = -z;
            z = x;
            x = turned;
        }
        return new int[]{x, z};
    }

    /** A point in a block (0-1, front facing south) of a machine turned to face {@code facing}. */
    private static Vector inBlock(double x, double y, double z, int facing) {
        return offset(x - 0.5, y, z - 0.5, facing).add(new Vector(0.5, 0, 0.5));
    }

    /** A direction or distance of a machine facing south, turned to face {@code facing}. */
    private static Vector offset(double x, double y, double z, int facing) {
        for (int i = 0; i < facing; i++) {
            double turned = -z;
            z = x;
            x = turned;
        }
        return new Vector(x, y, z);
    }

    /** Builds a machine with its output block at (x, y, z), its front facing {@code facing}. */
    private Machine build(World world, int x, int y, int z, int facing, Kind kind) {
        MachineSettings config = settings();
        Machine built = new Machine(kind, facing, world.getBlockAt(x, y, z));
        List<MachineSettings.Part> parts = kind == Kind.VENDING ? config.vending().blocks()
                : config.gambling().blocks();
        for (MachineSettings.Part part : parts) {
            int[] offset = turn(part.x(), part.z(), facing);
            Block block = world.getBlockAt(x + offset[0], y + part.y(), z + offset[1]);
            BlockData data = part.block().clone();
            data.rotate(ROTATION[facing]);
            block.setBlockData(data, false);
            built.blocks.add(block);
        }
        if (kind == Kind.VENDING) {
            stock(built, config.vending());
        } else {
            for (int i = 0; i < 3; i++) {
                List<MachineSettings.Outcome> outcomes = config.gambling().outcomes();
                built.reels[i] = outcomes.get(i % outcomes.size()).item();
                showReel(built, i);
            }
            Location base = built.output.getLocation().add(0.5, 0, 0.5);
            built.hitbox = world.spawn(base, Interaction.class, box -> {
                box.setInteractionWidth(1.2f);
                box.setInteractionHeight(2.1f);
                box.setResponsive(true);
                mark(box);
            });
            built.entities.add(built.hitbox);
        }
        return built;
    }

    /** Two random books per column (from its items), and the price tags under the columns. */
    private void stock(Machine built, MachineSettings.Vending config) {
        BlockData data = built.display.getBlockData();
        for (int column = 0; column < 3; column++) {
            MachineSettings.Column offer = config.columns().get(column % config.columns().size());
            List<ShopItem> choices = new ArrayList<>(offer.items());
            Collections.shuffle(choices, random);
            for (int row = 0; row < 2; row++) {
                int slot = column + row * 3;
                built.stock[slot] = choices.get(row % choices.size());
                built.prices[slot] = offer.price();
                if (data instanceof org.bukkit.block.data.type.ChiseledBookshelf shelf) {
                    shelf.setSlotOccupied(slot, true);
                }
            }
            priceTag(built, column, offer.price(), config.priceTag());
        }
        built.display.setBlockData(data, false);
        if (built.display.getState(false) instanceof ChiseledBookshelf shelf) {
            for (int slot = 0; slot < BOOK_SLOTS; slot++) {
                shelf.getInventory().setItem(slot, new ItemStack(config.book()));
            }
        }
    }

    /** A name tag with the price on the output block's front, under the bookshelf column. */
    private void priceTag(Machine built, int column, int price, Material tag) {
        World world = built.output.getWorld();
        float yaw = built.facing * 90f;
        // Columns run from the left (seen from the front): for a machine facing south that's west to east
        Vector at = inBlock((2 * column + 1) / 6.0, 0.82, 1.02, built.facing);
        Location base = built.output.getLocation().add(at);
        base.setYaw(yaw);
        ItemDisplay icon = world.spawn(base, ItemDisplay.class, d -> {
            d.setItemStack(new ItemStack(tag));
            d.setItemDisplayTransform(ItemDisplay.ItemDisplayTransform.FIXED);
            d.setTransformation(new Transformation(new Vector3f(), new AxisAngle4f(),
                    new Vector3f(0.3f, 0.3f, 0.3f), new AxisAngle4f()));
            d.setRotation(yaw, 0);
            mark(d);
        });
        Location textAt = base.clone().add(offset(0, -0.07, 0.02, built.facing));
        TextDisplay text = world.spawn(textAt, TextDisplay.class, t -> {
            t.text(plugin.messages().get("price-tag", ph("price", price)));
            t.setBillboard(Display.Billboard.FIXED);
            t.setRotation(yaw, 0);
            t.setBackgroundColor(org.bukkit.Color.fromARGB(0, 0, 0, 0));
            t.setTransformation(new Transformation(new Vector3f(), new AxisAngle4f(),
                    new Vector3f(0.35f, 0.35f, 0.35f), new AxisAngle4f()));
            mark(t);
        });
        built.entities.add(icon);
        built.entities.add(text);
    }

    private static void mark(Entity entity) {
        entity.setPersistent(false);
        entity.getPersistentDataContainer().set(TAG, PersistentDataType.BYTE, (byte) 1);
    }

    // ---- using ----

    boolean isMachineBlock(Block block) {
        return machine != null && machine.blocks.contains(block);
    }

    boolean isHitbox(Entity entity) {
        return machine != null && entity.equals(machine.hitbox);
    }

    /** Columns the machine stands on, so barrels go elsewhere. */
    Set<Long> footprint() {
        Set<Long> columns = new HashSet<>();
        if (machine != null) {
            for (Block block : machine.blocks) {
                columns.add(Puffs.key(block.getX(), block.getZ()));
            }
        }
        return columns;
    }

    /** A right-click on one of the machine's blocks ({@code at}: where on the block, {@code face}: which side). */
    void clickBlock(Player player, Block block, Vector at, BlockFace face) {
        if (machine == null || !machine.blocks.contains(block)) {
            return;
        }
        if (machine.kind == Kind.GAMBLING) {
            roll(player);
        } else if (block.equals(machine.display) && face == FRONT[machine.facing] && at != null
                && block.getState(false) instanceof ChiseledBookshelf shelf) {
            buy(player, shelf.getSlot(at));
        }
    }

    /** Either click on the gambling machine's hitbox. */
    void clickHitbox(Player player) {
        if (machine != null && machine.kind == Kind.GAMBLING) {
            roll(player);
        }
    }

    private void buy(Player player, int slot) {
        if (slot < 0 || slot >= BOOK_SLOTS) {
            return;
        }
        ShopItem item = machine.stock[slot];
        if (item == null) {
            plugin.messages().send(player, "vending-empty");
            return;
        }
        int price = machine.prices[slot];
        int have = match.points(player);
        if (have < price) {
            plugin.messages().send(player, "vending-too-expensive", ph("price", price), ph("points", have));
            player.playSound(player, Sound.ENTITY_VILLAGER_NO, 1, 1);
            return;
        }
        if (!match.give(player, item)) {
            plugin.messages().send(player, "hotbar-full");
            player.playSound(player, Sound.ENTITY_VILLAGER_NO, 1, 1);
            return;
        }
        match.addPoints(player, -price);
        machine.stock[slot] = null;
        if (machine.display.getBlockData() instanceof org.bukkit.block.data.type.ChiseledBookshelf shelf) {
            shelf.setSlotOccupied(slot, false);
            machine.display.setBlockData(shelf, false);
        }
        if (machine.display.getState(false) instanceof ChiseledBookshelf books) {
            books.getInventory().setItem(slot, null);
        }
        machine.display.getWorld().playSound(machine.display.getLocation(), Sound.BLOCK_CHISELED_BOOKSHELF_PICKUP,
                1, 1);
        pop(new ItemStack(item.material()), player);
        plugin.messages().send(player, "vending-bought", ph("name", plugin.shopItems().name(item)),
                ph("points", have - price));
    }

    private void roll(Player player) {
        MachineSettings.Gambling config = settings().gambling();
        if (machine.rollStart >= 0) {
            plugin.messages().send(player, "gamble-busy");
            return;
        }
        int have = match.points(player);
        if (have < config.price()) {
            plugin.messages().send(player, "gamble-too-expensive", ph("price", config.price()), ph("points", have));
            player.playSound(player, Sound.ENTITY_VILLAGER_NO, 1, 1);
            return;
        }
        match.addPoints(player, -config.price());
        machine.gambler = player.getUniqueId();
        machine.result = pick(config);
        machine.rollStart = now;
        machine.display.getWorld().playSound(machine.display.getLocation(), Sound.BLOCK_NOTE_BLOCK_CHIME, 1, 1.2f);
        plugin.messages().send(player, "gamble-started", ph("price", config.price()), ph("points", have
                - config.price()));
    }

    private MachineSettings.Outcome pick(MachineSettings.Gambling config) {
        int total = config.totalWeight();
        if (total <= 0) {
            return config.outcomes().get(random.nextInt(config.outcomes().size()));
        }
        int roll = random.nextInt(total);
        for (MachineSettings.Outcome outcome : config.outcomes()) {
            roll -= outcome.weight();
            if (roll < 0) {
                return outcome;
            }
        }
        return config.outcomes().getLast();
    }

    /** Every tick: the gambling reels turn, stop one by one, and the prize comes out. */
    void tick(int tick) {
        now = tick;
        if (machine == null || machine.kind != Kind.GAMBLING || machine.rollStart < 0) {
            return;
        }
        MachineSettings.Gambling config = settings().gambling();
        int elapsed = now - machine.rollStart;
        World world = machine.display.getWorld();
        for (int reel = 0; reel < 3; reel++) {
            int stopsAt = config.spinTicks() + reel * config.stopGapTicks();
            if (elapsed < stopsAt && elapsed % config.changeTicks() == 0) {
                List<MachineSettings.Outcome> outcomes = config.outcomes();
                Material next = outcomes.get(random.nextInt(outcomes.size())).item();
                if (outcomes.size() > 1) {
                    while (next == machine.reels[reel]) {
                        next = outcomes.get(random.nextInt(outcomes.size())).item();
                    }
                }
                machine.reels[reel] = next;
                showReel(machine, reel);
                if (reel == 2) {
                    world.playSound(machine.display.getLocation(), Sound.BLOCK_NOTE_BLOCK_HAT, 0.6f, 1.6f);
                }
            } else if (elapsed == stopsAt) {
                machine.reels[reel] = machine.result.item();
                showReel(machine, reel);
                world.playSound(machine.display.getLocation(), Sound.BLOCK_NOTE_BLOCK_PLING, 1, 0.8f + 0.3f * reel);
            }
        }
        if (elapsed >= config.spinTicks() + 2 * config.stopGapTicks() + config.prizeDelayTicks()) {
            MachineSettings.Outcome outcome = machine.result;
            Player player = Bukkit.getPlayer(machine.gambler);
            machine.rollStart = -1;
            machine.gambler = null;
            machine.result = null;
            payOut(outcome, player);
        }
    }

    private void showReel(Machine target, int reel) {
        if (target.display.getState(false) instanceof Shelf shelf) {
            shelf.getInventory().setItem(reel, new ItemStack(target.reels[reel]));
        }
    }

    private void payOut(MachineSettings.Outcome outcome, Player player) {
        Location mouth = machine.mouth();
        boolean there = player != null && player.isOnline() && match.isStanding(player);
        Component itemName = Component.translatable(outcome.item().translationKey());
        switch (outcome.effect()) {
            case POINTS -> {
                pop(new ItemStack(outcome.item()), player);
                if (there && match.reaches(mouth, player, outcome.radius())) {
                    match.addPoints(player, outcome.points());
                    plugin.messages().send(player, "gamble-points", ph("item", itemName),
                            ph("points", outcome.points()), ph("total", match.points(player)));
                    player.playSound(player, Sound.ENTITY_EXPERIENCE_ORB_PICKUP, 1, 1);
                } else if (there) {
                    plugin.messages().send(player, "gamble-too-far", ph("item", itemName));
                }
            }
            case EXPLODE -> {
                if (there) {
                    plugin.messages().send(player, "gamble-explode", ph("item", itemName));
                }
                match.explosion(mouth, outcome.radius(), "blown-up-by-tnt");
            }
            case NOTHING -> {
                pop(new ItemStack(outcome.item()), player);
                if (there) {
                    plugin.messages().send(player, "gamble-nothing", ph("item", itemName));
                }
            }
            case ITEM -> {
                List<ShopItem> items = outcome.items().isEmpty() ? List.of(ShopItem.values()) : outcome.items();
                ShopItem item = items.get(random.nextInt(items.size()));
                pop(new ItemStack(item.material()), player);
                if (!there) {
                    return;
                }
                if (!match.reaches(mouth, player, outcome.radius())) {
                    plugin.messages().send(player, "gamble-too-far", ph("item", itemName));
                } else if (match.give(player, item)) {
                    plugin.messages().send(player, "gamble-item", ph("item", itemName),
                            ph("name", plugin.shopItems().name(item)));
                } else {
                    plugin.messages().send(player, "gamble-hotbar-full", ph("name", plugin.shopItems().name(item)));
                }
            }
        }
    }

    /** The crafter works and {@code stack} comes out of it, flying towards {@code player} (if any). */
    private void pop(ItemStack stack, Player player) {
        Machine source = machine;
        World world = source.output.getWorld();
        if (source.output.getBlockData() instanceof Crafter crafter) {
            crafter.setCrafting(true);
            source.output.setBlockData(crafter, false);
            plugin.getServer().getScheduler().runTaskLater(plugin, () -> {
                if (source.output.getBlockData() instanceof Crafter working && machine == source) {
                    working.setCrafting(false);
                    source.output.setBlockData(working, false);
                }
            }, POP_TICKS);
        }
        world.playSound(source.output.getLocation(), Sound.BLOCK_CRAFTER_CRAFT, 1, 1);
        Location mouth = source.mouth();
        ItemDisplay item = world.spawn(mouth, ItemDisplay.class, d -> {
            d.setItemStack(stack);
            d.setTransformation(new Transformation(new Vector3f(), new AxisAngle4f(),
                    new Vector3f(0.5f, 0.5f, 0.5f), new AxisAngle4f()));
            d.setBillboard(Display.Billboard.CENTER);
            d.setTeleportDuration(POP_TICKS - 2);
            mark(d);
        });
        source.entities.add(item);
        Location target = player != null && player.getWorld() == world
                && player.getLocation().distanceSquared(mouth) < 36
                ? player.getEyeLocation().subtract(0, 0.4, 0)
                : mouth.clone().add(source.front().multiply(1.2)).add(0, -0.3, 0);
        plugin.getServer().getScheduler().runTaskLater(plugin, () -> item.teleport(target), 2);
        plugin.getServer().getScheduler().runTaskLater(plugin, item::remove, POP_TICKS + 2);
    }

    /** Takes the machine away (mazeshift, game over). */
    void clear() {
        if (machine == null) {
            return;
        }
        for (Entity entity : machine.entities) {
            entity.remove();
        }
        for (Block block : machine.blocks) {
            block.setType(Material.AIR, false);
        }
        machine = null;
    }

    // ---- admin: copying a machine someone built, and putting one down ----

    /** Is this the display block (top block) of a machine of this kind: a chiseled bookshelf or a shelf? */
    public static boolean isDisplay(Block block, Kind kind) {
        return kind == Kind.VENDING ? block.getType() == Material.CHISELED_BOOKSHELF
                : block.getBlockData() instanceof org.bukkit.block.data.type.Shelf;
    }

    /**
     * The blocks of a machine built in the world, as config lines (x y z block, front facing south): the output
     * block at {@code output}, its front facing {@code front}, and whatever is left and right of the column and on
     * top of it. Nothing in front or behind: in the maze the machine stands against a wall, facing a room's middle.
     */
    public static List<String> capture(Block output, BlockFace front) {
        int facing = List.of(FRONT).indexOf(front);
        if (facing < 0) {
            return List.of();
        }
        // Turning back to south: the opposite turn
        int back = (4 - facing) % 4;
        List<String> lines = new ArrayList<>();
        for (int y = 0; y <= 2; y++) {
            for (int x = -1; x <= 1; x++) {
                int[] offset = turn(x, 0, facing);
                Block block = output.getRelative(offset[0], y, offset[1]);
                if (block.isEmpty()) {
                    continue;
                }
                BlockData data = block.getBlockData().clone();
                data.rotate(ROTATION[back]);
                lines.add(x + " " + y + " 0 " + data.getAsString(true));
            }
        }
        return lines;
    }

    /** Puts a machine down for looking at (admin): output block at {@code at}, front facing {@code front}. */
    public static void place(BlockedRooms plugin, Block at, BlockFace front, Kind kind) {
        int facing = Math.max(0, List.of(FRONT).indexOf(front));
        Machines machines = new Machines(plugin, null);
        Machine built = machines.build(at.getWorld(), at.getX(), at.getY(), at.getZ(), facing, kind);
        // The price tags stay until the next restart; the hitbox belongs to a game
        if (built.hitbox != null) {
            built.hitbox.remove();
        }
    }
}
