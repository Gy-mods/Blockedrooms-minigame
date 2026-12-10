package me.sirsz.blockedrooms.maze;

import org.bukkit.Bukkit;
import org.bukkit.Material;
import org.bukkit.World;
import org.bukkit.block.Block;
import org.bukkit.plugin.Plugin;
import org.bukkit.scheduler.BukkitTask;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CompletableFuture;

/**
 * Places maze blocks a little every tick so the server doesn't freeze: one job at a time, server wide, using at
 * most the configured milliseconds per tick. Blocks that are already right are skipped, so rebuilding a maze on the
 * same spot only touches the walls that moved. The area's chunks are loaded first (asynchronously) and kept loaded
 * while building.
 */
public final class MazeBuilder {

    /** One maze to place. All parts of a job share the same x/z area (stacked mazes). */
    public record Part(MazeGeometry geometry, MazeLayout layout) {
    }

    private final Plugin plugin;
    private final ChunkTickets tickets;
    private final ArrayDeque<Job> queue = new ArrayDeque<>();
    private long nanosPerTick;
    private Job current;
    private BukkitTask task;

    public MazeBuilder(Plugin plugin, ChunkTickets tickets, double millisPerTick) {
        this.plugin = plugin;
        this.tickets = tickets;
        this.nanosPerTick = (long) (Math.max(0.5, millisPerTick) * 1_000_000);
    }

    /**
     * Starts building {@code parts} into {@code world}. Every layer from {@code clearMinY} to {@code clearMaxY} that
     * isn't part of a maze becomes air (what's left of an older, differently placed maze). {@code onDone} runs on the
     * main thread when the last block is placed.
     */
    public Job build(World world, List<Part> parts, int clearMinY, int clearMaxY, MazeTheme theme, Runnable onDone) {
        Job job = new Job(world, parts, clearMinY, clearMaxY, theme, onDone);
        MazeGeometry area = parts.getFirst().geometry();
        List<CompletableFuture<?>> loads = new ArrayList<>();
        for (int cx = area.minX() >> 4; cx <= (area.minX() + area.sizeX() - 1) >> 4; cx++) {
            for (int cz = area.minZ() >> 4; cz <= (area.minZ() + area.sizeZ() - 1) >> 4; cz++) {
                loads.add(world.getChunkAtAsync(cx, cz, true));
            }
        }
        CompletableFuture.allOf(loads.toArray(CompletableFuture[]::new)).whenComplete((ignored, error) -> {
            if (Bukkit.isPrimaryThread()) {
                job.chunksLoaded();
            } else if (plugin.isEnabled()) {
                Bukkit.getScheduler().runTask(plugin, job::chunksLoaded);
            }
        });
        return job;
    }

    /** Stops every job (plugin disable). */
    public void shutdown() {
        if (current != null) {
            current.cancel();
        }
        for (Job job : new ArrayList<>(queue)) {
            job.cancel();
        }
        queue.clear();
        if (task != null) {
            task.cancel();
            task = null;
        }
    }

    private void tick() {
        long deadline = System.nanoTime() + nanosPerTick;
        while (true) {
            if (current == null) {
                current = queue.poll();
                if (current == null) {
                    task.cancel();
                    task = null;
                    return;
                }
            }
            if (!current.step(deadline)) {
                return;
            }
            Job finished = current;
            current = null;
            finished.finish();
        }
    }

    public final class Job {

        private final World world;
        private final List<Part> parts;
        private final MazeGeometry area;
        private final int clearMinY;
        private final int clearMaxY;
        private final MazeTheme theme;
        private final Runnable onDone;
        private final boolean[] wall;
        private final boolean[] center;
        private int lx;
        private int lz;
        private ChunkTickets.Lease chunks;
        private boolean cancelled;
        private boolean done;

        private Job(World world, List<Part> parts, int clearMinY, int clearMaxY, MazeTheme theme, Runnable onDone) {
            this.world = world;
            this.parts = parts;
            this.area = parts.getFirst().geometry();
            int min = clearMinY;
            int max = clearMaxY;
            for (Part part : parts) {
                min = Math.min(min, part.geometry().floorY());
                max = Math.max(max, part.geometry().roofY());
            }
            this.clearMinY = Math.max(min, world.getMinHeight());
            this.clearMaxY = Math.min(max, world.getMaxHeight() - 1);
            this.theme = theme;
            this.onDone = onDone;
            this.wall = new boolean[parts.size()];
            this.center = new boolean[parts.size()];
        }

        private void chunksLoaded() {
            if (cancelled || !plugin.isEnabled()) {
                return;
            }
            chunks = tickets.acquire(world, area);
            queue.add(this);
            if (task == null) {
                task = Bukkit.getScheduler().runTaskTimer(plugin, MazeBuilder.this::tick, 1, 1);
            }
        }

        /** Builds columns until the deadline; true once everything is done. */
        private boolean step(long deadline) {
            int columns = 0;
            while (lz < area.sizeZ()) {
                buildColumn(lx, lz);
                if (++lx == area.sizeX()) {
                    lx = 0;
                    lz++;
                }
                if ((++columns & 7) == 0 && System.nanoTime() > deadline) {
                    return lz >= area.sizeZ();
                }
            }
            return true;
        }

        private void buildColumn(int lx, int lz) {
            for (int i = 0; i < parts.size(); i++) {
                Part part = parts.get(i);
                wall[i] = part.geometry().isWall(part.layout(), lx, lz);
                center[i] = !wall[i] && part.geometry().isCellCenter(lx, lz);
            }
            int x = area.minX() + lx;
            int z = area.minZ() + lz;
            for (int y = clearMinY; y <= clearMaxY; y++) {
                Material block = Material.AIR;
                for (int i = 0; i < parts.size(); i++) {
                    MazeGeometry geometry = parts.get(i).geometry();
                    if (y >= geometry.floorY() && y <= geometry.roofY()) {
                        block = blockAt(geometry, wall[i], center[i], y);
                        break;
                    }
                }
                Block at = world.getBlockAt(x, y, z);
                if (at.getType() != block) {
                    at.setType(block, false);
                }
            }
        }

        private Material blockAt(MazeGeometry geometry, boolean wall, boolean center, int y) {
            if (y == geometry.floorY()) {
                return theme.floor();
            }
            if (y == geometry.roofY()) {
                if (!geometry.closed()) {
                    return Material.AIR;
                }
                return center ? theme.roofLight() : theme.roof();
            }
            if (wall) {
                return theme.wall();
            }
            if (center && y == geometry.topY() && !geometry.closed() && theme.openLights()) {
                return Material.LIGHT;
            }
            return Material.AIR;
        }

        private void finish() {
            done = true;
            releaseChunks();
            onDone.run();
        }

        /** Stops building; blocks placed so far stay. */
        public void cancel() {
            if (done || cancelled) {
                return;
            }
            cancelled = true;
            queue.remove(this);
            if (current == this) {
                current = null;
            }
            releaseChunks();
        }

        private void releaseChunks() {
            if (chunks != null) {
                chunks.release();
                chunks = null;
            }
        }

        /** 0..1 */
        public double progress() {
            return (lz * (double) area.sizeX() + lx) / ((double) area.sizeX() * area.sizeZ());
        }
    }
}
