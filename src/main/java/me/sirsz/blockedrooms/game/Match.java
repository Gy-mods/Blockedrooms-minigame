package me.sirsz.blockedrooms.game;

import me.sirsz.blockedrooms.BlockedRooms;
import me.sirsz.blockedrooms.Settings;
import me.sirsz.blockedrooms.arena.Arena;
import me.sirsz.blockedrooms.maze.ChunkTickets;
import me.sirsz.blockedrooms.maze.MazeGeometry;
import me.sirsz.blockedrooms.maze.MazeLayout;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.title.Title;
import org.bukkit.EntityEffect;
import org.bukkit.FluidCollisionMode;
import org.bukkit.GameMode;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.Particle;
import org.bukkit.Sound;
import org.bukkit.SoundCategory;
import org.bukkit.World;
import org.bukkit.attribute.Attribute;
import org.bukkit.attribute.AttributeInstance;
import org.bukkit.block.Block;
import org.bukkit.block.BlockFace;
import org.bukkit.entity.Entity;
import org.bukkit.entity.Interaction;
import org.bukkit.entity.Mannequin;
import org.bukkit.entity.Player;
import org.bukkit.entity.Pose;
import org.bukkit.inventory.EquipmentSlot;
import org.bukkit.inventory.ItemStack;
import org.bukkit.persistence.PersistentDataType;
import org.bukkit.potion.PotionEffect;
import org.bukkit.potion.PotionEffectType;
import org.bukkit.scheduler.BukkitTask;
import org.bukkit.util.Vector;

import java.time.Duration;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Random;
import java.util.Set;
import java.util.UUID;

import static me.sirsz.blockedrooms.Messages.ph;

/**
 * A running game: rounds of {@code round-seconds}, each starting with new monsters (see {@link SpawnPlan}), millet
 * puffs and barrels in the maze players are in. At the end of a round comes the mazeshift: all of that is removed and
 * everyone moves to the nearest open spot of the other maze (original <-> clone); {@code rebuild-after-seconds} later
 * the maze they left gets a new layout for the next shift. From a later round a machine may turn up too (see
 * {@link Machines}), and players may put down sus pressure plates. Caught players are down: their body lies on the
 * floor and their camera stays on it until the game ends or someone revives them. Whoever still stands after the last
 * round wins.
 */
final class Match {

    static final NamespacedKey BODY_TAG = new NamespacedKey("brooms", "body");
    private static final Title.Times TITLE_TIMES = Title.Times.times(Duration.ofMillis(250), Duration.ofSeconds(2),
            Duration.ofMillis(750));
    /** With 6 or less food the client doesn't let a player sprint. */
    private static final int NO_SPRINT_FOOD = 6;
    /** After a totem save or a revive, nothing can catch the player for this long (a backshroom: longer). */
    private static final int GRACE_TICKS = 30;
    /** Teleporters never land closer than this to a monster. */
    private static final double TELEPORT_SAFE_DISTANCE = 8;

    /** A down player's body, and a big click box for reviving (the lying body itself is tiny). */
    private record Down(Mannequin body, Interaction hitbox) {
        void remove() {
            body.remove();
            hitbox.remove();
        }
    }

    private final BlockedRooms plugin;
    private final Game game;
    private final Mazes mazes;
    private final Settings settings;
    private final Monsters monsters;
    private final ShopItems shopItems;
    private final Puffs puffs = new Puffs();
    private final Barrels barrels = new Barrels();
    private final Mines mines = new Mines();
    private final Machines machines;
    private final Map<UUID, Integer> points = new HashMap<>();
    private final Map<UUID, StaminaBar> stamina = new HashMap<>();
    private final Map<UUID, Down> downed = new HashMap<>();
    /** Player -> tick until which nothing can catch them. */
    private final Map<UUID, Integer> grace = new HashMap<>();
    private final Random random = new Random();
    private final World world;
    private ChunkTickets.Lease chunks;
    private BukkitTask ticker;
    private int ticks;
    private int round;
    private int secondsLeft;
    private int active = Mazes.ORIGINAL;
    /** Seconds until the maze players left is rebuilt; -1 when nothing is due. */
    private int rebuildIn = -1;
    private boolean over;

    Match(BlockedRooms plugin, Game game, Arena arena, Mazes mazes) {
        this.plugin = plugin;
        this.game = game;
        this.mazes = mazes;
        this.settings = plugin.settings();
        this.monsters = new Monsters(settings.monsters());
        this.shopItems = plugin.shopItems();
        this.world = arena.world();
        this.machines = new Machines(plugin, this);
    }

    /** Drops the players at random spots of the original maze and starts round 1. */
    void start(List<Player> players) {
        MazeGeometry geometry = mazes.geometry(Mazes.ORIGINAL);
        MazeLayout maze = mazes.layout(Mazes.ORIGINAL);
        chunks = plugin.chunkTickets().acquire(world, geometry);
        List<int[]> cells = new ArrayList<>();
        for (int cx = 0; cx < geometry.cellsX(); cx++) {
            for (int cz = 0; cz < geometry.cellsZ(); cz++) {
                cells.add(new int[]{cx, cz});
            }
        }
        Collections.shuffle(cells, random);
        int next = 0;
        for (Player player : players) {
            int[] cell = cells.get(next++ % cells.size());
            player.setLevel(0);
            player.setExp(1);
            player.teleport(spawnPoint(geometry, maze, cell[0], cell[1]));
            plugin.messages().send(player, "game-started");
            player.playSound(player, Sound.ENTITY_SKELETON_AMBIENT, 1, 0.8f);
        }
        mazes.markUsed(Mazes.ORIGINAL);
        round = 1;
        secondsLeft = settings.roundSeconds();
        startRound(players);
        ticker = plugin.getServer().getScheduler().runTaskTimer(plugin, this::tick, 1, 1);
    }

    /** Middle of a cell, looking down one of its hallways. */
    private Location spawnPoint(MazeGeometry geometry, MazeLayout maze, int cx, int cz) {
        List<Float> yaws = new ArrayList<>();
        if (maze.isOpenSouth(cx, cz)) yaws.add(0f);
        if (maze.isOpenWest(cx, cz)) yaws.add(90f);
        if (maze.isOpenNorth(cx, cz)) yaws.add(180f);
        if (maze.isOpenEast(cx, cz)) yaws.add(-90f);
        float yaw = yaws.isEmpty() ? 0 : yaws.get(random.nextInt(yaws.size()));
        return new Location(world, geometry.cellCenterX(cx), geometry.floorY() + 1, geometry.cellCenterZ(cz), yaw, 0);
    }

    /** New monsters, puffs, barrels and maybe a machine in the maze players are in now. */
    private void startRound(List<Player> players) {
        MazeGeometry geometry = mazes.geometry(active);
        MazeLayout maze = mazes.layout(active);
        Settings.PickupSettings pickups = settings.pickups();
        puffs.spawn(world, geometry, maze, pickups.bigPuffChance());
        Set<Long> taken = new HashSet<>(puffs.columns());
        Machines.Kind machine = machines.spawnRound(round, world, geometry, maze, taken, players);
        taken.addAll(machines.footprint());
        barrels.spawn(shopItems.pick(pickups.barrels()), world, geometry, maze, taken, players,
                item -> plugin.messages().get("barrel-label", ph("name", shopItems.name(item)),
                        ph("price", pickups.offer(item).price())));
        long area = (long) geometry.sizeX() * geometry.sizeZ();
        SpawnPlan plan = SpawnPlan.forRound(area, round, settings.rounds(), settings.monsters().spawning());
        monsters.spawnRound(world, geometry, maze, players, plan);
        plugin.getLogger().info("Round " + round + " in arena " + game.arenaName() + ": " + plan.skeletons()
                + " skeletons, " + plan.mimics() + " mimics, " + plan.armorStands() + " armor stands.");
        for (Player player : game.onlinePlayers()) {
            plugin.messages().send(player, "round-started", ph("round", round), ph("rounds", settings.rounds()),
                    ph("monsters", plan.total()));
            if (machine != null) {
                plugin.messages().send(player, "machine-appeared-" + machine.name().toLowerCase(Locale.ROOT));
            }
        }
    }

    /** Every tick: stamina, puffs, and monsters moving and catching. */
    private void tick() {
        if (over) {
            return;
        }
        ticks++;
        List<Player> standing = standing();
        for (Player player : standing) {
            tickStamina(player);
        }
        Settings.PickupSettings pickups = settings.pickups();
        for (Puffs.Pickup pickup : puffs.tick(standing)) {
            Player player = pickup.player();
            points.merge(player.getUniqueId(), pickup.big() ? pickups.bigPuffPoints() : pickups.puffPoints(),
                    Integer::sum);
            player.playSound(player.getLocation(), pickups.puffSound(), SoundCategory.PLAYERS, pickup.big() ? 1 : 0.8f,
                    pickup.big() ? pickups.puffPitch() * 0.6f : pickups.puffPitch());
        }
        for (Location boom : mines.tick(ticks, standing, settings.pickups().mines().monstersTrigger()
                ? monsters.walkers() : List.of())) {
            explosion(boom, settings.pickups().mines().radius(), "blown-up-by-mine");
        }
        machines.tick(ticks);
        standing = standing();
        for (Monsters.Catch caught : monsters.tick(standing)) {
            Player player = caught.player();
            if (isProtected(player) || saveWithTotem(player, caught.monster())) {
                continue;
            }
            game.down(player, caught.kind());
        }
        if (ticks % 20 == 0) {
            for (Player player : game.onlinePlayers()) {
                keepWatchingBody(player);
            }
        }
    }

    private void tickStamina(Player player) {
        StaminaBar bar = stamina(player);
        if (bar.tick(player.isSprinting())) {
            if (bar.exhausted()) {
                player.setSprinting(false);
                player.setFoodLevel(NO_SPRINT_FOOD);
            } else {
                player.setFoodLevel(20);
            }
        }
        float shown = (float) bar.value();
        if (Math.abs(player.getExp() - shown) > 0.002f || (shown == 1 && player.getExp() != 1)) {
            player.setExp(shown);
        }
        // An energy shot's seconds left as the XP level
        int level = (bar.boostTicks() + 19) / 20;
        if (player.getLevel() != level) {
            player.setLevel(level);
        }
    }

    private StaminaBar stamina(Player player) {
        Settings.StaminaSettings config = settings.stamina();
        return stamina.computeIfAbsent(player.getUniqueId(), id -> new StaminaBar(config.sprintSeconds(),
                config.refillSeconds(), config.restSeconds(), config.unlockAt()));
    }

    /** Every second: the mazeshift countdown and the rebuild of the maze players left. */
    void tickSecond() {
        if (over) {
            return;
        }
        if (rebuildIn > 0 && --rebuildIn == 0) {
            rebuildIn = -1;
            mazes.rebuild(1 - active);
        }
        if (secondsLeft > 0) {
            secondsLeft--;
            if (secondsLeft > 0 && secondsLeft <= 3) {
                for (Player player : game.onlinePlayers()) {
                    player.playSound(player, Sound.BLOCK_NOTE_BLOCK_BASEDRUM, 1, 0.7f);
                }
            }
        }
        if (secondsLeft > 0) {
            return;
        }
        if (round >= settings.rounds()) {
            finish();
            return;
        }
        int next = 1 - active;
        if (mazes.ready(next)) {
            shift();
        } else if (!mazes.building(next)) {
            // The rebuild was due later than the shift (or got cancelled): do it now and hold the shift until done
            rebuildIn = -1;
            mazes.rebuild(next);
        }
    }

    private void shift() {
        clearRound();
        int next = 1 - active;
        MazeGeometry from = mazes.geometry(active);
        MazeGeometry to = mazes.geometry(next);
        MazeLayout toMaze = mazes.layout(next);
        List<Player> standing = standing();
        for (Player player : standing) {
            player.teleport(moved(player.getLocation(), from, to, toMaze));
            player.setFallDistance(0);
        }
        // Bodies come along; their players' cameras follow them
        for (Down down : downed.values()) {
            Location at = moved(down.body().getLocation(), from, to, toMaze);
            down.body().teleport(at);
            down.hitbox().teleport(at);
        }
        mazes.markUsed(next);
        active = next;
        round++;
        secondsLeft = settings.roundSeconds();
        rebuildIn = settings.rebuildAfterSeconds();
        if (rebuildIn <= 0) {
            rebuildIn = -1;
            mazes.rebuild(1 - active);
        }
        Title title = Title.title(plugin.messages().get("mazeshift-title"),
                plugin.messages().get("mazeshift-subtitle", ph("round", round), ph("rounds", settings.rounds())),
                TITLE_TIMES);
        for (Player player : game.onlinePlayers()) {
            player.showTitle(title);
            player.playSound(player, Sound.ENTITY_ENDERMAN_TELEPORT, 1, 0.5f);
        }
        startRound(standing);
    }

    /** The nearest open spot of the other maze. */
    private Location moved(Location at, MazeGeometry from, MazeGeometry to, MazeLayout toMaze) {
        int[] open = to.nearestOpen(toMaze, at.getX() - from.minX(), at.getZ() - from.minZ());
        return new Location(world, to.minX() + open[0] + 0.5, to.floorY() + 1, to.minZ() + open[1] + 0.5,
                at.getYaw(), at.getPitch());
    }

    // ---- down and up ----

    /** Caught: the player's body lies down where they were, and their camera stays on it. */
    void down(Player player) {
        if (downed.containsKey(player.getUniqueId())) {
            return;
        }
        Location at = player.getLocation().clone();
        at.setY(mazes.geometry(active).floorY() + 1);
        at.setPitch(0);
        Mannequin body = world.spawn(at, Mannequin.class, mannequin -> {
            mannequin.setProfile(Monsters.skinOf(player));
            mannequin.customName(Component.text(player.getName()));
            mannequin.setCustomNameVisible(true);
            mannequin.setDescription(null);
            mannequin.setPose(Pose.SLEEPING, true);
            mannequin.setImmovable(true);
            mannequin.setGravity(false);
            mannequin.setCollidable(false);
            mannequin.setInvulnerable(true);
            mannequin.setPersistent(false);
            mannequin.getPersistentDataContainer().set(BODY_TAG, PersistentDataType.BYTE, (byte) 1);
        });
        Interaction hitbox = world.spawn(at, Interaction.class, box -> {
            box.setInteractionWidth(2);
            box.setInteractionHeight(0.8f);
            box.setResponsive(true);
            box.setPersistent(false);
            box.getPersistentDataContainer().set(BODY_TAG, PersistentDataType.BYTE, (byte) 1);
        });
        downed.put(player.getUniqueId(), new Down(body, hitbox));
        stamina.remove(player.getUniqueId());
        player.setFoodLevel(20);
        player.setExp(0);
        player.setLevel(0);
        player.setGameMode(GameMode.SPECTATOR);
        player.setSpectatorTarget(body);
        // The client may not know the body yet on the first try
        plugin.getServer().getScheduler().runTaskLater(plugin, () -> keepWatchingBody(player), 3);
    }

    private void keepWatchingBody(Player player) {
        Down down = downed.get(player.getUniqueId());
        if (down == null || !player.isOnline() || !down.body().isValid()) {
            return;
        }
        if (player.getGameMode() != GameMode.SPECTATOR) {
            player.setGameMode(GameMode.SPECTATOR);
        }
        if (player.getSpectatorTarget() != down.body()) {
            player.setSpectatorTarget(down.body());
        }
    }

    /**
     * {@code reviver} used a revive potion on a body ({@code bodyPart}: the body or its click box). Returns the player
     * who got back up, or null if it wasn't a body of this game.
     */
    Player revive(Player reviver, Entity bodyPart) {
        for (Map.Entry<UUID, Down> entry : downed.entrySet()) {
            Down down = entry.getValue();
            if (!down.body().equals(bodyPart) && !down.hitbox().equals(bodyPart)) {
                continue;
            }
            Player player = plugin.getServer().getPlayer(entry.getKey());
            if (player == null) {
                return null;
            }
            Location at = down.body().getLocation();
            // Out of the map first, so leaving the body isn't blocked
            downed.remove(entry.getKey());
            down.remove();
            player.setSpectatorTarget(null);
            player.setGameMode(GameMode.ADVENTURE);
            player.teleport(at);
            player.setFallDistance(0);
            AttributeInstance maxHealth = player.getAttribute(Attribute.MAX_HEALTH);
            player.setHealth(maxHealth == null ? 1 : maxHealth.getValue());
            player.setFoodLevel(20);
            player.setExp(1);
            grace.put(player.getUniqueId(), ticks + GRACE_TICKS);
            world.spawnParticle(Particle.HEART, at.clone().add(0, 1, 0), 8, 0.4, 0.4, 0.4);
            world.playSound(at, Sound.ITEM_TOTEM_USE, 0.6f, 1.4f);
            return player;
        }
        return null;
    }

    /**
     * Caught while holding a totem: it's used up, the monster that did it ({@code killer}, may be null) is knocked out
     * (it rises again somewhere else) and the player stays up. Returns whether a totem saved them.
     */
    boolean saveWithTotem(Player player, Entity killer) {
        ItemStack held = player.getInventory().getItemInMainHand();
        if (ShopItem.of(held) != ShopItem.TOTEM) {
            return false;
        }
        player.getInventory().setItemInMainHand(held.subtract());
        player.playEffect(EntityEffect.PROTECTED_FROM_DEATH);
        grace.put(player.getUniqueId(), ticks + GRACE_TICKS);
        MonsterKind kind = killer == null ? null : monsters.knockOut(killer, standing());
        plugin.messages().send(player, kind == null ? "totem-saved" : "totem-saved-killed",
                ph("monster", kind == null ? "" : monsterName(kind)));
        return true;
    }

    /** Nothing can catch the player right now (just saved or revived, or a backshroom). */
    boolean isProtected(Player player) {
        return ticks < grace.getOrDefault(player.getUniqueId(), 0);
    }

    private static String monsterName(MonsterKind kind) {
        return kind.name().toLowerCase(Locale.ROOT).replace('_', ' ');
    }

    // ---- items ----

    /** Crystal: a short burst of speed. */
    void crystal(Player player) {
        Settings.PickupSettings pickups = settings.pickups();
        player.addPotionEffect(new PotionEffect(PotionEffectType.SPEED, pickups.crystalSeconds() * 20,
                pickups.crystalLevel() - 1));
        player.playSound(player, Sound.BLOCK_AMETHYST_BLOCK_CHIME, 1, 1.2f);
        plugin.messages().send(player, "crystal-used", ph("level", ShopItems.roman(pickups.crystalLevel())),
                ph("seconds", pickups.crystalSeconds()));
    }

    /**
     * Backshroom: nothing can catch the player for a few seconds (Resistance shows the time left), but everything goes
     * dark for a bit longer.
     */
    void backshroom(Player player) {
        Settings.PickupSettings pickups = settings.pickups();
        int protectedTicks = pickups.backshroomSeconds() * 20;
        grace.merge(player.getUniqueId(), ticks + protectedTicks, Math::max);
        player.addPotionEffect(new PotionEffect(PotionEffectType.RESISTANCE, protectedTicks, 4, false, false, true));
        if (pickups.backshroomDarknessSeconds() > 0) {
            player.addPotionEffect(new PotionEffect(PotionEffectType.DARKNESS,
                    pickups.backshroomDarknessSeconds() * 20, 0, false, false, true));
        }
        player.playSound(player, Sound.ENTITY_GENERIC_EAT, 1, 0.8f);
        player.playSound(player, Sound.BLOCK_BEACON_POWER_SELECT, 0.7f, 1.5f);
        plugin.messages().send(player, "backshroom-used", ph("seconds", pickups.backshroomSeconds()),
                ph("darkness", pickups.backshroomDarknessSeconds()));
    }

    /** Energy shot: full stamina that doesn't drain for a while. */
    void energize(Player player) {
        int ticksLeft = settings.pickups().energySeconds() * 20;
        stamina(player).boost(ticksLeft);
        player.setFoodLevel(20);
        player.setExp(1);
        player.playSound(player, Sound.ENTITY_GENERIC_DRINK, 1, 1.4f);
        player.playSound(player, Sound.ENTITY_PLAYER_BURP, 0.6f, 1.2f);
        plugin.messages().send(player, "energy-shot-used", ph("seconds", settings.pickups().energySeconds()));
    }

    /** Teleporter: a random cell of the maze, not next to a monster. */
    void teleportRandomly(Player player) {
        MazeGeometry geometry = mazes.geometry(active);
        MazeLayout maze = mazes.layout(active);
        List<Location> monsterSpots = monsters.positions();
        List<int[]> cells = new ArrayList<>();
        for (int cx = 0; cx < geometry.cellsX(); cx++) {
            for (int cz = 0; cz < geometry.cellsZ(); cz++) {
                cells.add(new int[]{cx, cz});
            }
        }
        Collections.shuffle(cells, random);
        int[] target = cells.getFirst();
        for (int[] cell : cells) {
            if (isSafe(geometry, cell, monsterSpots, player)) {
                target = cell;
                break;
            }
        }
        Location from = player.getLocation();
        world.spawnParticle(Particle.PORTAL, from.clone().add(0, 1, 0), 40, 0.3, 0.6, 0.3, 0.5);
        world.playSound(from, Sound.ENTITY_ENDERMAN_TELEPORT, 1, 1);
        Location to = spawnPoint(geometry, maze, target[0], target[1]);
        player.teleport(to);
        world.spawnParticle(Particle.PORTAL, to.clone().add(0, 1, 0), 40, 0.3, 0.6, 0.3, 0.5);
        world.playSound(to, Sound.ENTITY_ENDERMAN_TELEPORT, 1, 1);
    }

    private static boolean isSafe(MazeGeometry geometry, int[] cell, List<Location> monsterSpots, Player player) {
        double x = geometry.cellCenterX(cell[0]);
        double z = geometry.cellCenterZ(cell[1]);
        double dx = player.getX() - x;
        double dz = player.getZ() - z;
        if (dx * dx + dz * dz < 4 * 4) {
            return false;
        }
        for (Location spot : monsterSpots) {
            double mx = spot.getX() - x;
            double mz = spot.getZ() - z;
            if (mx * mx + mz * mz < TELEPORT_SAFE_DISTANCE * TELEPORT_SAFE_DISTANCE) {
                return false;
            }
        }
        return true;
    }

    /** A hit with the wooden sword: the monster is knocked out (it rises again somewhere else) and the sword breaks. */
    boolean slay(Player player, Entity monsterPart) {
        MonsterKind kind = monsters.knockOut(monsterPart, standing());
        if (kind == null) {
            return false;
        }
        // Breaks like a worn-out tool
        player.broadcastSlotBreak(EquipmentSlot.HAND);
        ItemStack sword = player.getInventory().getItemInMainHand();
        player.getInventory().setItemInMainHand(sword.subtract());
        plugin.messages().send(player, "sword-used", ph("monster", monsterName(kind)));
        return true;
    }

    /** The player leaves the game: their body goes too. */
    void forget(Player player) {
        stamina.remove(player.getUniqueId());
        grace.remove(player.getUniqueId());
        Down down = downed.remove(player.getUniqueId());
        if (down != null) {
            if (player.isOnline() && player.getSpectatorTarget() != null) {
                player.setSpectatorTarget(null);
            }
            down.remove();
        }
    }

    boolean isDown(Player player) {
        return downed.containsKey(player.getUniqueId());
    }

    List<Player> standing() {
        List<Player> standing = new ArrayList<>();
        for (Player player : game.onlinePlayers()) {
            if (!downed.containsKey(player.getUniqueId())) {
                standing.add(player);
            }
        }
        return standing;
    }

    int downCount() {
        return downed.size();
    }

    // ---- wooden pickaxe, sus pressure plates, explosions ----

    /**
     * Wooden pickaxe on a wall: a hole two blocks high at the floor, in a wall between two rooms (never the outer wall
     * or a corner pillar). Returns whether it worked (the pickaxe is used up then).
     */
    boolean smashWall(Player player, Block block) {
        MazeGeometry geometry = mazes.geometry(active);
        MazeLayout maze = mazes.layout(active);
        int pitch = geometry.pitch();
        int lx = block == null ? -1 : block.getX() - geometry.minX();
        int lz = block == null ? -1 : block.getZ() - geometry.minZ();
        boolean inside = block != null && block.getWorld() == world && lx > 0 && lz > 0
                && lx < geometry.cellsX() * pitch && lz < geometry.cellsZ() * pitch
                && block.getY() > geometry.floorY() && block.getY() <= geometry.topY();
        // On exactly one wall line: a wall between two rooms, not where walls cross
        if (!inside || (lx % pitch == 0) == (lz % pitch == 0) || !geometry.isWall(maze, lx, lz)) {
            plugin.messages().send(player, "pickaxe-not-here");
            return false;
        }
        int top = Math.min(geometry.floorY() + 2, geometry.topY());
        for (int y = geometry.floorY() + 1; y <= top; y++) {
            Block wall = world.getBlockAt(block.getX(), y, block.getZ());
            if (!wall.isEmpty()) {
                world.spawnParticle(Particle.BLOCK, wall.getLocation().add(0.5, 0.5, 0.5), 30, 0.3, 0.3, 0.3,
                        wall.getBlockData());
                world.playSound(wall.getLocation(), wall.getBlockSoundGroup().getBreakSound(), 1, 0.9f);
                wall.setType(Material.AIR, false);
            }
        }
        player.broadcastSlotBreak(EquipmentSlot.HAND);
        plugin.messages().send(player, "pickaxe-used");
        return true;
    }

    /**
     * Sus pressure plate on the floor (the top of a floor block, right-clicked): armed a moment later, then it goes
     * off under the first one to step on it. Returns whether it was put down.
     */
    boolean placeMine(Player player, Block floor, BlockFace face) {
        MazeGeometry geometry = mazes.geometry(active);
        MazeLayout maze = mazes.layout(active);
        int lx = floor == null ? -1 : floor.getX() - geometry.minX();
        int lz = floor == null ? -1 : floor.getZ() - geometry.minZ();
        int y = geometry.floorY() + 1;
        if (floor == null || face != BlockFace.UP || floor.getWorld() != world || floor.getY() != geometry.floorY()
                || lx < 0 || lz < 0 || lx >= geometry.sizeX() || lz >= geometry.sizeZ()
                || geometry.isWall(maze, lx, lz) || !world.getBlockAt(floor.getX(), y, floor.getZ()).isEmpty()
                || mines.isTaken(floor.getX(), y, floor.getZ())) {
            plugin.messages().send(player, "mine-bad-spot");
            return false;
        }
        Settings.MineSettings config = settings.pickups().mines();
        mines.place(world, floor.getX(), y, floor.getZ(), config.block(), ticks + config.armTicks());
        world.playSound(floor.getLocation().add(0.5, 1, 0.5), Sound.BLOCK_METAL_PRESSURE_PLATE_CLICK_OFF, 1, 0.7f);
        plugin.messages().send(player, "mine-placed", ph("seconds", config.armTicks() / 20.0));
        return true;
    }

    /**
     * A blast at {@code center}: every standing player it reaches (within {@code radius}, no wall in between) is down
     * ({@code cause}: the message), unless protected or holding a totem; monsters it reaches are knocked out.
     */
    void explosion(Location center, double radius, String cause) {
        world.spawnParticle(Particle.EXPLOSION_EMITTER, center, 1);
        world.playSound(center, Sound.ENTITY_GENERIC_EXPLODE, 1.2f, 1);
        for (Player player : standing()) {
            if (reaches(center, player, radius) && !isProtected(player) && !saveWithTotem(player, null)) {
                game.downBy(player, cause);
            }
        }
        List<Entity> hit = new ArrayList<>();
        for (Entity monster : monsters.walkers()) {
            if (reaches(center, monster, radius)) {
                hit.add(monster);
            }
        }
        for (Entity monster : hit) {
            monsters.knockOut(monster, standing());
        }
    }

    /** Is some part of {@code target} within {@code radius} of {@code from} with no wall in between? */
    boolean reaches(Location from, Entity target, double radius) {
        if (target.getWorld() != from.getWorld()) {
            return false;
        }
        for (double share : new double[]{0.15, 0.5, 0.9}) {
            Location point = target.getLocation().add(0, target.getHeight() * share, 0);
            double distance = from.distance(point);
            if (distance > radius) {
                continue;
            }
            if (distance < 0.01 || world.rayTraceBlocks(from, point.toVector().subtract(from.toVector()), distance,
                    FluidCollisionMode.NEVER, true) == null) {
                return true;
            }
        }
        return false;
    }

    // ---- machines ----

    boolean isMachineBlock(Block block) {
        return machines.isMachineBlock(block);
    }

    boolean isMachineHitbox(Entity entity) {
        return machines.isHitbox(entity);
    }

    void clickMachineBlock(Player player, Block block, Vector at, BlockFace face) {
        if (!over && !isDown(player)) {
            machines.clickBlock(player, block, at, face);
        }
    }

    void clickMachineHitbox(Player player) {
        if (!over && !isDown(player)) {
            machines.clickHitbox(player);
        }
    }

    /** Puts one of {@code item} into the player's hotbar; false if it's full. */
    boolean give(Player player, ShopItem item) {
        return ShopItems.giveToHotbar(player, shopItems.create(item));
    }

    void addPoints(Player player, int amount) {
        points.merge(player.getUniqueId(), amount, Integer::sum);
    }

    boolean isStanding(Player player) {
        return game.onlinePlayers().contains(player) && !isDown(player);
    }

    /** A click on a barrel: buy what's in it if the player has the points. */
    void clickBarrel(Player player, Entity hitbox) {
        ShopItem item = barrels.contentOf(hitbox);
        if (over || isDown(player) || item == null) {
            return;
        }
        int price = settings.pickups().offer(item).price();
        int have = points(player);
        if (have < price) {
            plugin.messages().send(player, "barrel-too-expensive", ph("name", shopItems.name(item)),
                    ph("price", price), ph("points", have));
            player.playSound(player, Sound.ENTITY_VILLAGER_NO, 1, 1);
            return;
        }
        if (!ShopItems.giveToHotbar(player, shopItems.create(item))) {
            plugin.messages().send(player, "hotbar-full");
            player.playSound(player, Sound.ENTITY_VILLAGER_NO, 1, 1);
            return;
        }
        points.put(player.getUniqueId(), have - price);
        barrels.remove(hitbox);
        plugin.messages().send(player, "barrel-bought", ph("name", shopItems.name(item)), ph("price", price),
                ph("points", have - price));
        player.playSound(player, Sound.BLOCK_BARREL_OPEN, 1, 1);
    }

    /** The last round is over: whoever still stands wins; then everyone leaves. */
    private void finish() {
        over = true;
        clearRound();
        Title won = Title.title(plugin.messages().get("won-title"),
                plugin.messages().get("won-subtitle", ph("rounds", settings.rounds())), TITLE_TIMES);
        List<String> winners = new ArrayList<>();
        for (Player player : standing()) {
            winners.add(player.getName());
        }
        for (Player player : game.onlinePlayers()) {
            if (isDown(player)) {
                plugin.messages().send(player, "game-over-down", ph("winners", String.join(", ", winners)));
                game.quit(player, QuitReason.ELIMINATED);
            } else {
                plugin.messages().send(player, "won", ph("rounds", settings.rounds()), ph("points", points(player)));
                player.showTitle(won);
                player.playSound(player, Sound.UI_TOAST_CHALLENGE_COMPLETE, 1, 1);
                game.quit(player, QuitReason.WON);
            }
        }
    }

    private void clearRound() {
        monsters.clear();
        puffs.clear();
        barrels.clear();
        mines.clear();
        machines.clear();
    }

    /** Game over (everyone left): everything removed, chunks free. */
    void stop() {
        over = true;
        clearRound();
        for (Down down : downed.values()) {
            down.remove();
        }
        downed.clear();
        if (ticker != null) {
            ticker.cancel();
            ticker = null;
        }
        if (chunks != null) {
            chunks.release();
            chunks = null;
        }
    }

    int points(Player player) {
        return points.getOrDefault(player.getUniqueId(), 0);
    }

    /** The last round ended (or the game stopped). */
    boolean over() {
        return over;
    }

    int round() {
        return round;
    }

    int secondsLeft() {
        return secondsLeft;
    }
}
