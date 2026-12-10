package me.sirsz.blockedrooms.maze;

import org.bukkit.World;
import org.bukkit.plugin.Plugin;

import java.util.HashMap;
import java.util.Map;

/**
 * Keeps a maze area's chunks loaded (and ticking, so skeletons keep walking far from players). Counted: Bukkit's
 * plugin tickets aren't, so without this a maze build finishing would drop the tickets a running game holds.
 */
public final class ChunkTickets {

    private final Plugin plugin;
    /** "world:chunkKey" -> how many leases hold it. */
    private final Map<String, Integer> holders = new HashMap<>();

    public ChunkTickets(Plugin plugin) {
        this.plugin = plugin;
    }

    /** Holds the chunks under {@code area}'s x/z until {@link Lease#release()}. */
    public Lease acquire(World world, MazeGeometry area) {
        Lease lease = new Lease(world, area.minX() >> 4, (area.minX() + area.sizeX() - 1) >> 4, area.minZ() >> 4,
                (area.minZ() + area.sizeZ() - 1) >> 4);
        lease.forEachChunk((cx, cz) -> {
            if (holders.merge(key(world, cx, cz), 1, Integer::sum) == 1) {
                world.addPluginChunkTicket(cx, cz, plugin);
            }
        });
        return lease;
    }

    private static String key(World world, int cx, int cz) {
        return world.getName() + ":" + cx + ":" + cz;
    }

    public final class Lease {

        private final World world;
        private final int minCx;
        private final int maxCx;
        private final int minCz;
        private final int maxCz;
        private boolean released;

        private Lease(World world, int minCx, int maxCx, int minCz, int maxCz) {
            this.world = world;
            this.minCx = minCx;
            this.maxCx = maxCx;
            this.minCz = minCz;
            this.maxCz = maxCz;
        }

        public void release() {
            if (released) {
                return;
            }
            released = true;
            forEachChunk((cx, cz) -> {
                String key = key(world, cx, cz);
                Integer left = holders.computeIfPresent(key, (k, count) -> count > 1 ? count - 1 : null);
                if (left == null) {
                    world.removePluginChunkTicket(cx, cz, plugin);
                }
            });
        }

        private void forEachChunk(ChunkAction action) {
            for (int cx = minCx; cx <= maxCx; cx++) {
                for (int cz = minCz; cz <= maxCz; cz++) {
                    action.run(cx, cz);
                }
            }
        }
    }

    private interface ChunkAction {
        void run(int cx, int cz);
    }
}
