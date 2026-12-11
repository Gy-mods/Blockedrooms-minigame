package me.sirsz.blockedrooms.game;

import com.destroystokyo.paper.entity.Pathfinder;
import io.papermc.paper.datacomponent.item.ResolvableProfile;
import me.sirsz.blockedrooms.Settings;
import me.sirsz.blockedrooms.maze.MazeGeometry;
import me.sirsz.blockedrooms.maze.MazeLayout;
import net.kyori.adventure.text.Component;
import org.bukkit.Bukkit;
import org.bukkit.FluidCollisionMode;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.Particle;
import org.bukkit.Sound;
import org.bukkit.World;
import org.bukkit.attribute.Attribute;
import org.bukkit.attribute.AttributeInstance;
import org.bukkit.entity.ArmorStand;
import org.bukkit.entity.Entity;
import org.bukkit.entity.LivingEntity;
import org.bukkit.entity.Mannequin;
import org.bukkit.entity.Player;
import org.bukkit.entity.Skeleton;
import org.bukkit.inventory.ItemStack;
import org.bukkit.persistence.PersistentDataType;
import org.bukkit.util.BoundingBox;
import org.bukkit.util.Vector;

import java.util.ArrayList;
import java.util.Collections;
import java.util.Iterator;
import java.util.List;
import java.util.Random;

/**
 * The monsters of one game round. Each walks on a skeleton driven through Paper's pathfinder (vanilla AI goals
 * removed): it follows the hallways (straight on until a wall makes it turn, now and then a side hallway), runs at any
 * player it can see, and catches a player by touching them. Skeletons are that walker itself; mimics and armor
 * stands ride an invisible, silent one and follow it every tick. None of them can be hurt; one knocked out by a totem
 * or the wooden sword rises again somewhere else.
 */
final class Monsters {

    static final NamespacedKey TAG = new NamespacedKey("brooms", "monster");
    /** Directions: south (+z), west (-x), north (-z), east (+x); yaw = index * 90. */
    private static final int[] DX = {0, -1, 0, 1};
    private static final int[] DZ = {1, 0, -1, 0};
    private static final int THINK_TICKS = 4;
    private static final double CATCH_REACH = 0.15;
    private static final double EYE_HEIGHT = 1.74;
    /** Closer than this a monster notices a player whichever way it faces. */
    private static final double NOTICE_DISTANCE = 2;
    /** Like a creaking: something is "looked at" when it's within about 60 degrees of where a player looks. */
    private static final double WATCH_DOT = 0.5;

    /** {@code monster} is the walker entity of the monster that caught {@code player}. */
    record Catch(Player player, MonsterKind kind, Entity monster) {
    }

    /** What a mimic looks like: a player's skin and their name with one letter wrong. */
    private record Look(ResolvableProfile skin, String name) {
    }

    private final Settings.MonsterSettings settings;
    private final Random random = new Random();
    private final List<Hunter> hunters = new ArrayList<>();
    private int ticks;

    Monsters(Settings.MonsterSettings settings) {
        this.settings = settings;
    }

    static boolean isOurs(Entity entity) {
        return entity.getPersistentDataContainer().has(TAG);
    }

    /** The kind of monster this entity is (or carries), null if it isn't one. */
    static MonsterKind kindOf(Entity entity) {
        String kind = entity.getPersistentDataContainer().get(TAG, PersistentDataType.STRING);
        try {
            return kind == null ? null : MonsterKind.valueOf(kind);
        } catch (IllegalArgumentException e) {
            return null;
        }
    }

    /**
     * Spawns the round's monsters in cells no player can see, as far from everyone as the maze allows. Mimics copy
     * the skins of {@code players}.
     */
    void spawnRound(World world, MazeGeometry geometry, MazeLayout maze, List<Player> players, SpawnPlan plan) {
        List<int[]> cells = spawnCells(world, geometry, players);
        if (cells.isEmpty()) {
            return;
        }
        List<Player> skins = new ArrayList<>(players);
        Collections.shuffle(skins, random);
        int next = 0;
        for (int i = 0; i < plan.skeletons(); i++) {
            int[] cell = cells.get(next++ % cells.size());
            hunters.add(new Hunter(MonsterKind.SKELETON, world, geometry, maze, cell[0], cell[1], null));
        }
        for (int i = 0; i < plan.mimics() && !skins.isEmpty(); i++) {
            int[] cell = cells.get(next++ % cells.size());
            Player skin = skins.get(i % skins.size());
            hunters.add(new Hunter(MonsterKind.MIMIC, world, geometry, maze, cell[0], cell[1],
                    new Look(skinOf(skin), Misspell.of(skin.getName(), random))));
        }
        for (int i = 0; i < plan.armorStands(); i++) {
            int[] cell = cells.get(next++ % cells.size());
            hunters.add(new Hunter(MonsterKind.ARMOR_STAND, world, geometry, maze, cell[0], cell[1], null));
        }
    }

    /** Cells hidden from every player and spawn-distance away first, then hidden ones, then the farthest. */
    private List<int[]> spawnCells(World world, MazeGeometry geometry, List<Player> players) {
        List<int[]> good = new ArrayList<>();
        List<int[]> hidden = new ArrayList<>();
        List<int[]> rest = new ArrayList<>();
        for (int cx = 0; cx < geometry.cellsX(); cx++) {
            for (int cz = 0; cz < geometry.cellsZ(); cz++) {
                int[] cell = {cx, cz};
                boolean seen = seenByAnyone(world, geometry, cell, players);
                if (!seen && distanceToPlayers(geometry, cell, players) >= settings.spawnDistance()) {
                    good.add(cell);
                } else if (!seen) {
                    hidden.add(cell);
                } else {
                    rest.add(cell);
                }
            }
        }
        Collections.shuffle(good, random);
        Collections.shuffle(hidden, random);
        rest.sort((a, b) -> Double.compare(distanceToPlayers(geometry, b, players),
                distanceToPlayers(geometry, a, players)));
        List<int[]> cells = new ArrayList<>(good);
        cells.addAll(hidden);
        cells.addAll(rest);
        return cells;
    }

    private static double distanceToPlayers(MazeGeometry geometry, int[] cell, List<Player> players) {
        double nearest = Double.MAX_VALUE;
        for (Player player : players) {
            double dx = player.getX() - geometry.cellCenterX(cell[0]);
            double dz = player.getZ() - geometry.cellCenterZ(cell[1]);
            nearest = Math.min(nearest, Math.sqrt(dx * dx + dz * dz));
        }
        return nearest;
    }

    /** Could a monster standing in the middle of {@code cell} see a player right away? */
    private boolean seenByAnyone(World world, MazeGeometry geometry, int[] cell, List<Player> players) {
        Location eye = new Location(world, geometry.cellCenterX(cell[0]), geometry.floorY() + 1 + EYE_HEIGHT,
                geometry.cellCenterZ(cell[1]));
        for (Player player : players) {
            Location target = player.getEyeLocation();
            if (target.getWorld() != world) {
                continue;
            }
            double distance = eye.distance(target);
            if (distance > settings.sightRange()) {
                continue;
            }
            if (distance < 0.01 || clearView(world, eye, target.toVector().subtract(eye.toVector()), distance)) {
                return true;
            }
        }
        return false;
    }

    private static boolean clearView(World world, Location from, Vector direction, double distance) {
        return world.rayTraceBlocks(from, direction, distance, FluidCollisionMode.NEVER, true) == null;
    }

    /** Moves the monsters; returns the players caught this tick. */
    List<Catch> tick(List<Player> players) {
        ticks++;
        List<Catch> caught = new ArrayList<>();
        List<Player> free = new ArrayList<>(players);
        int index = 0;
        for (Iterator<Hunter> it = hunters.iterator(); it.hasNext(); index++) {
            Hunter hunter = it.next();
            if (!hunter.mob.isValid()) {
                hunter.remove();
                it.remove();
                continue;
            }
            if (hunter.kind == MonsterKind.ARMOR_STAND) {
                hunter.updateFrozen(players);
            }
            BoundingBox reach = hunter.mob.getBoundingBox().expand(CATCH_REACH);
            for (Iterator<Player> p = free.iterator(); p.hasNext(); ) {
                Player player = p.next();
                if (player.getWorld() == hunter.mob.getWorld() && reach.overlaps(player.getBoundingBox())) {
                    caught.add(new Catch(player, hunter.kind, hunter.mob));
                    p.remove();
                }
            }
            if (!hunter.frozen && (ticks + index) % THINK_TICKS == 0) {
                hunter.think(players);
            }
            hunter.syncVisual();
        }
        return caught;
    }

    /**
     * Knocks out the monster {@code part} belongs to (its walker or what it looks like) with a puff of smoke. It
     * rises again right away, as good as new, where none of {@code players} can see it and as far from them as the
     * maze allows. Returns its kind, or null if it isn't one of this round's monsters.
     */
    MonsterKind knockOut(Entity part, List<Player> players) {
        for (int i = 0; i < hunters.size(); i++) {
            Hunter hunter = hunters.get(i);
            if (!hunter.mob.equals(part) && !part.equals(hunter.visual)) {
                continue;
            }
            World world = hunter.mob.getWorld();
            Location at = hunter.mob.getLocation().add(0, 1, 0);
            world.spawnParticle(Particle.POOF, at, 20, 0.3, 0.6, 0.3, 0.02);
            world.playSound(at, Sound.ENTITY_SKELETON_DEATH, 1, 1);
            hunter.remove();
            List<int[]> cells = spawnCells(world, hunter.geometry, players);
            if (cells.isEmpty()) {
                hunters.remove(i);
            } else {
                int[] cell = cells.getFirst();
                hunters.set(i, new Hunter(hunter.kind, world, hunter.geometry, hunter.maze, cell[0], cell[1],
                        hunter.look));
            }
            return hunter.kind;
        }
        return null;
    }

    /** The monsters' walkers (what moves, touches and gets blown up). */
    List<Entity> walkers() {
        List<Entity> walkers = new ArrayList<>();
        for (Hunter hunter : hunters) {
            walkers.add(hunter.mob);
        }
        return walkers;
    }

    /** Where the monsters are, so nobody gets teleported next to one. */
    List<Location> positions() {
        List<Location> positions = new ArrayList<>();
        for (Hunter hunter : hunters) {
            positions.add(hunter.mob.getLocation());
        }
        return positions;
    }

    /** Removes every monster (mazeshift, game over). */
    void clear() {
        for (Hunter hunter : hunters) {
            hunter.remove();
        }
        hunters.clear();
    }

    /**
     * A player's skin exactly as other players see it: their skin data (none on offline servers, where everyone sees
     * the default skin picked by the UUID), and no name for the client to look a skin up by.
     */
    static ResolvableProfile skinOf(Player player) {
        return ResolvableProfile.resolvableProfile()
                .uuid(player.getUniqueId())
                .addProperties(player.getPlayerProfile().getProperties())
                .build();
    }

    private static void tag(Entity entity, MonsterKind kind) {
        entity.getPersistentDataContainer().set(TAG, PersistentDataType.STRING, kind.name());
        // Never saved: a crash can't leave monsters behind
        entity.setPersistent(false);
        entity.setInvulnerable(true);
    }

    private final class Hunter {

        private final MonsterKind kind;
        private final Skeleton mob;
        private final LivingEntity visual;
        private final Look look;
        private final MazeGeometry geometry;
        private final MazeLayout maze;
        private final double wanderSpeed;
        private final double chaseSpeed;
        private int heading;
        private int targetCx;
        private int targetCz;
        private boolean hasTarget;
        private boolean chasing;
        private boolean frozen;
        private Location lastSeen;

        private Hunter(MonsterKind kind, World world, MazeGeometry geometry, MazeLayout maze, int cx, int cz,
                       Look look) {
            this.kind = kind;
            this.look = look;
            this.geometry = geometry;
            this.maze = maze;
            List<Integer> open = openDirections(cx, cz);
            heading = open.isEmpty() ? 0 : open.get(random.nextInt(open.size()));
            Location at = new Location(world, geometry.cellCenterX(cx), geometry.floorY() + 1,
                    geometry.cellCenterZ(cz), heading * 90f, 0);
            boolean carrier = kind != MonsterKind.SKELETON;
            mob = world.spawn(at, Skeleton.class, skeleton -> {
                skeleton.getEquipment().clear();
                skeleton.setCanPickupItems(false);
                skeleton.setRemoveWhenFarAway(false);
                skeleton.setShouldBurnInDay(false);
                if (carrier) {
                    skeleton.setInvisible(true);
                    skeleton.setSilent(true);
                }
                AttributeInstance followRange = skeleton.getAttribute(Attribute.FOLLOW_RANGE);
                if (followRange != null) {
                    followRange.setBaseValue(Math.max(followRange.getBaseValue(), settings.sightRange() + 16));
                }
                tag(skeleton, kind);
            });
            Bukkit.getMobGoals().removeAllGoals(mob);
            visual = switch (kind) {
                case SKELETON -> null;
                case MIMIC -> spawnMimic(at, look);
                case ARMOR_STAND -> spawnArmorStand(at);
            };
            if (kind == MonsterKind.ARMOR_STAND) {
                // A mob's speed grows with the square of the pathfinder speed value
                wanderSpeed = settings.wanderSpeed() * Math.sqrt(settings.armorStandWanderFactor());
                chaseSpeed = settings.chaseSpeed() * Math.sqrt(settings.armorStandChaseFactor());
            } else {
                wanderSpeed = settings.wanderSpeed();
                chaseSpeed = settings.chaseSpeed();
            }
        }

        private Mannequin spawnMimic(Location at, Look look) {
            return at.getWorld().spawn(at, Mannequin.class, mannequin -> {
                mannequin.setProfile(look.skin());
                mannequin.customName(Component.text(look.name()));
                mannequin.setCustomNameVisible(true);
                mannequin.setDescription(null);
                mannequin.setImmovable(true);
                mannequin.setGravity(false);
                mannequin.setCollidable(false);
                tag(mannequin, MonsterKind.MIMIC);
            });
        }

        private ArmorStand spawnArmorStand(Location at) {
            return at.getWorld().spawn(at, ArmorStand.class, stand -> {
                stand.setMarker(true);
                stand.setGravity(false);
                stand.setArms(true);
                stand.setBasePlate(true);
                stand.getEquipment().setHelmet(new ItemStack(Material.SKELETON_SKULL));
                tag(stand, MonsterKind.ARMOR_STAND);
            });
        }

        /** Mimics and armor stands stand where their walker is. */
        private void syncVisual() {
            if (visual == null || !visual.isValid()) {
                return;
            }
            Location at = mob.getLocation();
            Location current = visual.getLocation();
            if (current.distanceSquared(at) > 1.0E-6 || Math.abs(current.getYaw() - at.getYaw()) > 0.5f) {
                visual.teleport(at);
                visual.setRotation(at.getYaw(), 0);
                visual.setBodyYaw(at.getYaw());
            }
        }

        /** Armor stands: no move at all while anyone looks at them. */
        private void updateFrozen(List<Player> players) {
            boolean watched = false;
            for (Player player : players) {
                if (isWatchedBy(player)) {
                    watched = true;
                    break;
                }
            }
            if (watched) {
                if (!frozen) {
                    mob.getPathfinder().stopPathfinding();
                }
                mob.setVelocity(new Vector());
                frozen = true;
            } else if (frozen) {
                frozen = false;
                think(players);
            }
        }

        private boolean isWatchedBy(Player player) {
            if (player.getWorld() != mob.getWorld()) {
                return false;
            }
            Location eye = player.getEyeLocation();
            Vector look = eye.getDirection();
            for (double height : new double[]{1.75, 1.0, 0.3}) {
                Vector to = new Vector(mob.getX() - eye.getX(), mob.getY() + height - eye.getY(),
                        mob.getZ() - eye.getZ());
                double distance = to.length();
                if (distance < 0.01) {
                    return true;
                }
                to.multiply(1 / distance);
                if (look.dot(to) > WATCH_DOT && clearView(mob.getWorld(), eye, to, distance)) {
                    return true;
                }
            }
            return false;
        }

        private void think(List<Player> players) {
            Pathfinder pathfinder = mob.getPathfinder();
            Player seen = nearestVisible(players);
            if (seen != null) {
                chasing = true;
                // A fixed spot, renewed while it can see them: out of sight, it only knows where they were
                lastSeen = seen.getLocation();
                pathfinder.moveTo(lastSeen, chaseSpeed);
                return;
            }
            if (chasing) {
                // Lost sight: run on to where they were last seen, then walk on from there
                if (lastSeen != null && horizontalDistanceSquared(mob.getLocation(), lastSeen) > 1
                        && pathfinder.hasPath()) {
                    return;
                }
                chasing = false;
                lastSeen = null;
                hasTarget = false;
                heading = Math.floorMod(Math.round(mob.getLocation().getYaw() / 90f), 4);
            }
            if (!hasTarget || reachedTarget()) {
                int cx = hasTarget ? targetCx : geometry.cellX(mob.getX());
                int cz = hasTarget ? targetCz : geometry.cellZ(mob.getZ());
                chooseNext(cx, cz);
                walkToTarget();
            } else if (!pathfinder.hasPath()) {
                walkToTarget();
            }
        }

        /**
         * The nearest player it can see: within sight range, no wall in between, and in front of it (field of view)
         * unless it's already chasing or they're right next to it.
         */
        private Player nearestVisible(List<Player> players) {
            Player nearest = null;
            double best = settings.sightRange() * settings.sightRange();
            double yaw = Math.toRadians(mob.getLocation().getYaw());
            double facingX = -Math.sin(yaw);
            double facingZ = Math.cos(yaw);
            double minCos = Math.cos(Math.toRadians(settings.fieldOfView() / 2));
            for (Player player : players) {
                if (player.getWorld() != mob.getWorld()) {
                    continue;
                }
                double distance = player.getLocation().distanceSquared(mob.getLocation());
                if (distance >= best) {
                    continue;
                }
                if (!chasing && distance > NOTICE_DISTANCE * NOTICE_DISTANCE && settings.fieldOfView() < 360) {
                    double dx = player.getX() - mob.getX();
                    double dz = player.getZ() - mob.getZ();
                    double length = Math.sqrt(dx * dx + dz * dz);
                    if ((dx * facingX + dz * facingZ) / length < minCos) {
                        continue;
                    }
                }
                if (mob.hasLineOfSight(player)) {
                    best = distance;
                    nearest = player;
                }
            }
            return nearest;
        }

        /** Straight on if it can (mostly), else a random way that isn't back; back only at a dead end. */
        private void chooseNext(int cx, int cz) {
            int back = (heading + 2) % 4;
            List<Integer> ahead = new ArrayList<>();
            for (int dir : openDirections(cx, cz)) {
                if (dir != back) {
                    ahead.add(dir);
                }
            }
            int dir;
            if (ahead.isEmpty()) {
                dir = back;
            } else if (ahead.contains(heading) && (ahead.size() == 1 || random.nextDouble() >= settings.turnChance())) {
                dir = heading;
            } else {
                ahead.remove((Integer) heading);
                dir = ahead.get(random.nextInt(ahead.size()));
            }
            heading = dir;
            targetCx = cx + DX[dir];
            targetCz = cz + DZ[dir];
            hasTarget = true;
        }

        private void walkToTarget() {
            Location target = new Location(mob.getWorld(), geometry.cellCenterX(targetCx), geometry.floorY() + 1,
                    geometry.cellCenterZ(targetCz));
            mob.getPathfinder().moveTo(target, wanderSpeed);
        }

        private boolean reachedTarget() {
            double dx = mob.getX() - geometry.cellCenterX(targetCx);
            double dz = mob.getZ() - geometry.cellCenterZ(targetCz);
            return dx * dx + dz * dz < 0.5;
        }

        private List<Integer> openDirections(int cx, int cz) {
            List<Integer> open = new ArrayList<>(4);
            if (maze.isOpenSouth(cx, cz)) open.add(0);
            if (maze.isOpenWest(cx, cz)) open.add(1);
            if (maze.isOpenNorth(cx, cz)) open.add(2);
            if (maze.isOpenEast(cx, cz)) open.add(3);
            return open;
        }

        private void remove() {
            mob.remove();
            if (visual != null) {
                visual.remove();
            }
        }
    }

    private static double horizontalDistanceSquared(Location a, Location b) {
        double dx = a.getX() - b.getX();
        double dz = a.getZ() - b.getZ();
        return dx * dx + dz * dz;
    }
}
