package me.sirsz.blockedrooms.game;

import me.sirsz.blockedrooms.maze.MazeGeometry;
import me.sirsz.blockedrooms.maze.MazeLayout;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.World;
import org.bukkit.entity.Display;
import org.bukkit.entity.ItemDisplay;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;
import org.bukkit.persistence.PersistentDataType;
import org.bukkit.util.Transformation;
import org.joml.AxisAngle4f;
import org.joml.Vector3f;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.Set;

/**
 * Millet puffs along the middle line of every hallway of the maze players are in: little white balls (a snowball item
 * display that always faces the viewer), and now and then a big one (a small snow block). Walking through one collects
 * it; the game turns that into points.
 */
final class Puffs {

    static final NamespacedKey TAG = new NamespacedKey("brooms", "puff");
    private static final float SMALL_SCALE = 0.35f;
    private static final float BIG_SCALE = 0.4f;
    /** Middle above the floor, about knee height. */
    private static final double HEIGHT = 0.45;
    /** How close (horizontally) a player's middle must come to a puff's middle to collect it. */
    private static final double SMALL_REACH = 0.6;
    private static final double BIG_REACH = 0.7;

    record Pickup(Player player, boolean big) {
    }

    private record Puff(ItemDisplay display, boolean big) {
    }

    private final Random random = new Random();
    private final Map<Long, Puff> puffs = new HashMap<>();
    private MazeGeometry geometry;

    /** Lines the hallways of a maze with puffs (replacing any from before); {@code bigChance} of them are big. */
    void spawn(World world, MazeGeometry geometry, MazeLayout maze, double bigChance) {
        clear();
        this.geometry = geometry;
        ItemStack snowball = new ItemStack(Material.SNOWBALL);
        ItemStack snowBlock = new ItemStack(Material.SNOW_BLOCK);
        Transformation small = scaled(SMALL_SCALE);
        Transformation big = scaled(BIG_SCALE);
        for (int[] column : geometry.puffColumns(maze)) {
            int x = geometry.minX() + column[0];
            int z = geometry.minZ() + column[1];
            boolean isBig = random.nextDouble() < bigChance;
            Location at = new Location(world, x + 0.5, geometry.floorY() + 1 + HEIGHT, z + 0.5);
            ItemDisplay display = world.spawn(at, ItemDisplay.class, puff -> {
                puff.setItemStack(isBig ? snowBlock : snowball);
                puff.setTransformation(isBig ? big : small);
                if (isBig) {
                    puff.setRotation(random.nextFloat() * 90, 0);
                } else {
                    // A flat sprite: always turned to whoever looks at it
                    puff.setBillboard(Display.Billboard.CENTER);
                }
                puff.setBrightness(new Display.Brightness(15, 15));
                puff.setViewRange(0.5f);
                puff.setPersistent(false);
                puff.getPersistentDataContainer().set(TAG, PersistentDataType.BYTE, (byte) 1);
            });
            puffs.put(key(x, z), new Puff(display, isBig));
        }
    }

    private static Transformation scaled(float scale) {
        return new Transformation(new Vector3f(), new AxisAngle4f(), new Vector3f(scale, scale, scale),
                new AxisAngle4f());
    }

    /** Collects the puffs the players walk through this tick. */
    List<Pickup> tick(List<Player> players) {
        List<Pickup> collected = new ArrayList<>();
        if (puffs.isEmpty() || geometry == null) {
            return collected;
        }
        for (Player player : players) {
            double y = player.getY();
            if (y < geometry.floorY() + 0.5 || y > geometry.floorY() + 2) {
                continue;
            }
            int bx = (int) Math.floor(player.getX());
            int bz = (int) Math.floor(player.getZ());
            for (int x = bx - 1; x <= bx + 1; x++) {
                for (int z = bz - 1; z <= bz + 1; z++) {
                    Puff puff = puffs.get(key(x, z));
                    if (puff == null) {
                        continue;
                    }
                    double dx = player.getX() - (x + 0.5);
                    double dz = player.getZ() - (z + 0.5);
                    double reach = puff.big() ? BIG_REACH : SMALL_REACH;
                    if (dx * dx + dz * dz <= reach * reach) {
                        puff.display().remove();
                        puffs.remove(key(x, z));
                        collected.add(new Pickup(player, puff.big()));
                    }
                }
            }
        }
        return collected;
    }

    /** Block columns (x, z keys) that have a puff, so barrels go elsewhere. */
    Set<Long> columns() {
        return new HashSet<>(puffs.keySet());
    }

    void clear() {
        for (Puff puff : puffs.values()) {
            puff.display().remove();
        }
        puffs.clear();
    }

    static long key(int x, int z) {
        return ((long) x << 32) | (z & 0xffffffffL);
    }
}
