package me.sirsz.blockedrooms.game;

import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.World;
import org.bukkit.entity.BlockDisplay;
import org.bukkit.entity.Entity;
import org.bukkit.entity.Player;
import org.bukkit.persistence.PersistentDataType;
import org.bukkit.util.BoundingBox;

import java.util.ArrayList;
import java.util.Iterator;
import java.util.List;

/**
 * Sus pressure plates put down in this round. Each one is armed a moment after it's placed (and once nobody stands
 * on it); then the first player (or monster) to step on it sets it off.
 */
final class Mines {

    static final NamespacedKey TAG = new NamespacedKey("brooms", "mine");

    private static final class Mine {
        private final int x;
        private final int y;
        private final int z;
        private final BlockDisplay display;
        private final int armAt;
        private boolean armed;

        private Mine(int x, int y, int z, BlockDisplay display, int armAt) {
            this.x = x;
            this.y = y;
            this.z = z;
            this.display = display;
            this.armAt = armAt;
        }

        private BoundingBox box() {
            return new BoundingBox(x + 0.0625, y, z + 0.0625, x + 0.9375, y + 0.25, z + 0.9375);
        }

        private Location center(World world) {
            return new Location(world, x + 0.5, y + 0.1, z + 0.5);
        }
    }

    private final List<Mine> mines = new ArrayList<>();

    boolean isTaken(int x, int y, int z) {
        for (Mine mine : mines) {
            if (mine.x == x && mine.y == y && mine.z == z) {
                return true;
            }
        }
        return false;
    }

    /** Puts a plate on the floor block below (x, y, z); it's armed from tick {@code armAt}. */
    void place(World world, int x, int y, int z, Material look, int armAt) {
        BlockDisplay display = world.spawn(new Location(world, x, y, z), BlockDisplay.class, d -> {
            d.setBlock(look.createBlockData());
            d.setPersistent(false);
            d.getPersistentDataContainer().set(TAG, PersistentDataType.BYTE, (byte) 1);
        });
        mines.add(new Mine(x, y, z, display, armAt));
    }

    /**
     * Arms the plates whose time has come (unless someone still stands on one) and takes away the armed ones a player
     * or one of {@code monsters} steps on; returns where those went off.
     */
    List<Location> tick(int tick, List<Player> players, List<Entity> monsters) {
        List<Location> boom = new ArrayList<>();
        for (Iterator<Mine> it = mines.iterator(); it.hasNext(); ) {
            Mine mine = it.next();
            BoundingBox box = mine.box();
            boolean stepped = false;
            for (Player player : players) {
                if (player.getWorld() == mine.display.getWorld() && box.overlaps(player.getBoundingBox())) {
                    stepped = true;
                    break;
                }
            }
            if (!mine.armed) {
                mine.armed = tick >= mine.armAt && !stepped;
                continue;
            }
            for (Entity monster : monsters) {
                if (!stepped && monster.getWorld() == mine.display.getWorld()
                        && box.overlaps(monster.getBoundingBox())) {
                    stepped = true;
                }
            }
            if (stepped) {
                boom.add(mine.center(mine.display.getWorld()));
                mine.display.remove();
                it.remove();
            }
        }
        return boom;
    }

    void clear() {
        for (Mine mine : mines) {
            mine.display.remove();
        }
        mines.clear();
    }
}
