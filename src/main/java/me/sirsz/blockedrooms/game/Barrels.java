package me.sirsz.blockedrooms.game;

import me.sirsz.blockedrooms.maze.MazeGeometry;
import me.sirsz.blockedrooms.maze.MazeLayout;
import net.kyori.adventure.text.Component;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.World;
import org.bukkit.entity.Display;
import org.bukkit.entity.Entity;
import org.bukkit.entity.Interaction;
import org.bukkit.entity.ItemDisplay;
import org.bukkit.entity.Player;
import org.bukkit.entity.TextDisplay;
import org.bukkit.inventory.ItemStack;
import org.bukkit.persistence.PersistentDataType;
import org.bukkit.util.Transformation;
import org.joml.AxisAngle4f;
import org.joml.Vector3f;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.Set;
import java.util.UUID;
import java.util.function.Function;

/**
 * The round's barrels: a barrel item display (a bit smaller than a block) on a random spot of the floor, a 1-block
 * interaction hitbox around it and a label with what's inside and the price. Buying is up to {@link Match}.
 */
final class Barrels {

    static final NamespacedKey TAG = new NamespacedKey("brooms", "barrel");
    /** Two thirds of the first version's 0.8 blocks. */
    private static final float SCALE = 0.8f * 2 / 3;

    private record Barrel(Interaction hitbox, ItemDisplay display, TextDisplay label, ShopItem content) {
        void remove() {
            hitbox.remove();
            display.remove();
            label.remove();
        }
    }

    private final Random random = new Random();
    private final Map<UUID, Barrel> byHitbox = new HashMap<>();

    static boolean isBarrel(Entity entity) {
        return entity.getPersistentDataContainer().has(TAG);
    }

    /**
     * Puts a barrel for each of {@code contents} on random open floor spots, not on puffs ({@code taken}) and not
     * next to players, labelled by {@code label}.
     */
    void spawn(List<ShopItem> contents, World world, MazeGeometry geometry, MazeLayout maze, Set<Long> taken,
               List<Player> players, Function<ShopItem, Component> label) {
        clear();
        List<int[]> spots = new ArrayList<>();
        for (int lx = 0; lx < geometry.sizeX(); lx++) {
            for (int lz = 0; lz < geometry.sizeZ(); lz++) {
                int x = geometry.minX() + lx;
                int z = geometry.minZ() + lz;
                if (!geometry.isWall(maze, lx, lz) && !taken.contains(Puffs.key(x, z)) && !nearPlayer(x, z, players)) {
                    spots.add(new int[]{x, z});
                }
            }
        }
        Collections.shuffle(spots, random);
        ItemStack barrel = new ItemStack(Material.BARREL);
        Transformation smaller = new Transformation(new Vector3f(), new AxisAngle4f(),
                new Vector3f(SCALE, SCALE, SCALE), new AxisAngle4f());
        for (int i = 0; i < Math.min(contents.size(), spots.size()); i++) {
            ShopItem content = contents.get(i);
            double x = spots.get(i)[0] + 0.5;
            double z = spots.get(i)[1] + 0.5;
            double floor = geometry.floorY() + 1;
            ItemDisplay display = world.spawn(new Location(world, x, floor + SCALE / 2, z), ItemDisplay.class, d -> {
                d.setItemStack(barrel);
                d.setTransformation(smaller);
                d.setRotation(90f * random.nextInt(4), 0);
                mark(d);
            });
            Interaction hitbox = world.spawn(new Location(world, x, floor, z), Interaction.class, box -> {
                box.setInteractionWidth(1);
                box.setInteractionHeight(1);
                box.setResponsive(true);
                mark(box);
            });
            TextDisplay text = world.spawn(new Location(world, x, floor + 1.0, z), TextDisplay.class, t -> {
                t.text(label.apply(content));
                t.setBillboard(Display.Billboard.CENTER);
                t.setViewRange(0.5f);
                mark(t);
            });
            byHitbox.put(hitbox.getUniqueId(), new Barrel(hitbox, display, text, content));
        }
    }

    private static boolean nearPlayer(int x, int z, List<Player> players) {
        for (Player player : players) {
            double dx = player.getX() - (x + 0.5);
            double dz = player.getZ() - (z + 0.5);
            if (dx * dx + dz * dz < 2.25) {
                return true;
            }
        }
        return false;
    }

    private static void mark(Entity entity) {
        entity.setPersistent(false);
        entity.getPersistentDataContainer().set(TAG, PersistentDataType.BYTE, (byte) 1);
    }

    /** What this barrel hitbox's barrel holds; null if it isn't one of this round's. */
    ShopItem contentOf(Entity hitbox) {
        Barrel barrel = byHitbox.get(hitbox.getUniqueId());
        return barrel == null ? null : barrel.content();
    }

    /** Takes a barrel away (bought). */
    void remove(Entity hitbox) {
        Barrel barrel = byHitbox.remove(hitbox.getUniqueId());
        if (barrel != null) {
            barrel.remove();
        }
    }

    void clear() {
        for (Barrel barrel : byHitbox.values()) {
            barrel.remove();
        }
        byHitbox.clear();
    }
}
