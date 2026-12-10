package me.sirsz.blockedrooms.game;

import me.sirsz.blockedrooms.BlockedRooms;
import me.sirsz.blockedrooms.arena.Arena;
import me.sirsz.blockedrooms.maze.MazeBuilder;
import me.sirsz.blockedrooms.maze.MazeGeometry;
import me.sirsz.blockedrooms.maze.MazeLayout;
import org.bukkit.World;

import java.util.List;
import java.util.Locale;
import java.util.Random;

/**
 * An arena's two mazes: the original and the clone. Both are built together for a new game; during a game the one
 * nobody is in gets a new layout after each mazeshift.
 */
public final class Mazes {

    public static final int ORIGINAL = 0;
    public static final int CLONE = 1;
    private static final int BOTH = -1;
    private static final String[] NAMES = {"original", "clone"};

    private final BlockedRooms plugin;
    private final Arena arena;
    private final Random random = new Random();
    private final MazeGeometry[] geometry = new MazeGeometry[2];
    private final MazeLayout[] layout = new MazeLayout[2];
    /** Complete, and nobody has played in it yet. */
    private final boolean[] fresh = new boolean[2];
    private MazeBuilder.Job job;
    private int jobSlot;

    public Mazes(BlockedRooms plugin, Arena arena) {
        this.plugin = plugin;
        this.arena = arena;
    }

    /** New layouts for both mazes, built where the arena's setup puts them now (clearing an older setup's blocks). */
    public void buildBoth(Runnable whenBuilt) {
        cancel();
        MazeGeometry original = arena.geometry();
        MazeGeometry clone = arena.cloneGeometry();
        World world = arena.world();
        if (original == null || world == null || original.cellsX() < 1 || original.cellsZ() < 1) {
            plugin.getLogger().warning("Can't build mazes in arena " + arena.name() + ": no maze area set up.");
            return;
        }
        MazeLayout originalLayout = generate(original);
        MazeLayout cloneLayout = generate(clone);
        fresh[ORIGINAL] = false;
        fresh[CLONE] = false;
        int minY = Math.min(original.floorY(), clone.floorY());
        int maxY = Math.max(original.roofY(), clone.roofY());
        int clearMin = arena.hasBuiltRange() ? Math.min(minY, arena.builtMinY()) : minY;
        int clearMax = arena.hasBuiltRange() ? Math.max(maxY, arena.builtMaxY()) : maxY;
        // Until this build is done, anything in the old and the new range may be standing
        arena.setBuiltRange(clearMin, clearMax);
        plugin.arenas().save(arena);
        plugin.getLogger().info("Building new mazes in arena " + arena.name() + " (" + original.cellsX() + " x "
                + original.cellsZ() + " cells, original + clone).");
        long started = System.currentTimeMillis();
        jobSlot = BOTH;
        job = plugin.mazeBuilder().build(world, List.of(new MazeBuilder.Part(original, originalLayout),
                new MazeBuilder.Part(clone, cloneLayout)), clearMin, clearMax, plugin.settings().theme(), () -> {
            job = null;
            geometry[ORIGINAL] = original;
            geometry[CLONE] = clone;
            layout[ORIGINAL] = originalLayout;
            layout[CLONE] = cloneLayout;
            fresh[ORIGINAL] = true;
            fresh[CLONE] = true;
            arena.setBuiltRange(minY, maxY);
            plugin.arenas().save(arena);
            logBuilt("Mazes", started);
            if (whenBuilt != null) {
                whenBuilt.run();
            }
        });
    }

    /** A new layout for one maze, in place (during a game, for the maze nobody is in). */
    public void rebuild(int slot) {
        MazeGeometry at = geometry[slot];
        World world = arena.world();
        if (at == null || world == null) {
            return;
        }
        cancel();
        MazeLayout next = generate(at);
        fresh[slot] = false;
        long started = System.currentTimeMillis();
        jobSlot = slot;
        job = plugin.mazeBuilder().build(world, List.of(new MazeBuilder.Part(at, next)), at.floorY(), at.roofY(),
                plugin.settings().theme(), () -> {
                    job = null;
                    layout[slot] = next;
                    fresh[slot] = true;
                    logBuilt("The " + NAMES[slot] + " maze", started);
                });
    }

    private MazeLayout generate(MazeGeometry at) {
        return MazeLayout.generate(at.cellsX(), at.cellsZ(), plugin.settings().loops(), plugin.settings().deadEnds(),
                random);
    }

    private void logBuilt(String what, long started) {
        plugin.getLogger().info(String.format(Locale.ROOT, "%s in arena %s built in %.1f s.", what, arena.name(),
                (System.currentTimeMillis() - started) / 1000.0));
    }

    public void cancel() {
        if (job != null) {
            job.cancel();
            job = null;
        }
    }

    public boolean building() {
        return job != null;
    }

    public boolean building(int slot) {
        return job != null && (jobSlot == slot || jobSlot == BOTH);
    }

    /** Built, with a layout nobody has played in. */
    public boolean ready(int slot) {
        return fresh[slot] && !building(slot);
    }

    public boolean bothReady() {
        return ready(ORIGINAL) && ready(CLONE);
    }

    /** Players are in it now (or were): it needs a new layout before anyone plays it again. */
    public void markUsed(int slot) {
        fresh[slot] = false;
    }

    public void markAllUsed() {
        fresh[ORIGINAL] = false;
        fresh[CLONE] = false;
    }

    /** 0..1 while building, else -1. */
    public double progress() {
        return job == null ? -1 : job.progress();
    }

    public MazeGeometry geometry(int slot) {
        return geometry[slot];
    }

    public MazeLayout layout(int slot) {
        return layout[slot];
    }
}
