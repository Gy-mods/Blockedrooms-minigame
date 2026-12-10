package me.sirsz.blockedrooms.maze;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Random;

/**
 * Which cells of a maze grid are connected: a grid of {@code width} x {@code depth} cells (x and z) where each cell
 * may have a passage to its east (+x) and south (+z) neighbour. Knows nothing about blocks; see {@link MazeGeometry}.
 */
public final class MazeLayout {

    private final int width;
    private final int depth;
    private final boolean[] openEast;
    private final boolean[] openSouth;

    private MazeLayout(int width, int depth) {
        this.width = width;
        this.depth = depth;
        this.openEast = new boolean[width * depth];
        this.openSouth = new boolean[width * depth];
    }

    /**
     * A random maze: a depth-first "recursive backtracker" (long winding hallways, every cell reachable), then
     * {@code loops} x cell count extra walls knocked out so there's more than one way around.
     */
    public static MazeLayout generate(int width, int depth, double loops, Random random) {
        return generate(width, depth, loops, 1, random);
    }

    /**
     * Like {@link #generate(int, int, double, Random)}, then every dead end (a cell with one way in) except about
     * {@code deadEndsKept} of them gets one more opening, preferably into a neighbouring dead end.
     */
    public static MazeLayout generate(int width, int depth, double loops, double deadEndsKept, Random random) {
        MazeLayout maze = generatePerfect(width, depth, random);
        maze.addLoops(loops, random);
        maze.removeDeadEnds(deadEndsKept, random);
        return maze;
    }

    private static MazeLayout generatePerfect(int width, int depth, Random random) {
        if (width < 1 || depth < 1) {
            throw new IllegalArgumentException("A maze needs at least one cell: " + width + " x " + depth);
        }
        MazeLayout maze = new MazeLayout(width, depth);
        boolean[] visited = new boolean[width * depth];
        int[] stack = new int[width * depth];
        int top = 0;
        int start = random.nextInt(width * depth);
        stack[top++] = start;
        visited[start] = true;
        int[] options = new int[4];
        while (top > 0) {
            int cell = stack[top - 1];
            int cx = cell % width;
            int cz = cell / width;
            int count = 0;
            if (cx > 0 && !visited[cell - 1]) options[count++] = cell - 1;
            if (cx < width - 1 && !visited[cell + 1]) options[count++] = cell + 1;
            if (cz > 0 && !visited[cell - width]) options[count++] = cell - width;
            if (cz < depth - 1 && !visited[cell + width]) options[count++] = cell + width;
            if (count == 0) {
                top--;
                continue;
            }
            int next = options[random.nextInt(count)];
            maze.open(cell, next);
            visited[next] = true;
            stack[top++] = next;
        }
        return maze;
    }

    private void addLoops(double loops, Random random) {
        int extra = (int) Math.round(Math.max(0, loops) * width * depth);
        if (extra == 0) {
            return;
        }
        // Closed inner walls, as cell * 2 (east wall) or cell * 2 + 1 (south wall)
        List<Integer> closed = new ArrayList<>();
        for (int cz = 0; cz < depth; cz++) {
            for (int cx = 0; cx < width; cx++) {
                int cell = cx + cz * width;
                if (cx < width - 1 && !openEast[cell]) closed.add(cell * 2);
                if (cz < depth - 1 && !openSouth[cell]) closed.add(cell * 2 + 1);
            }
        }
        Collections.shuffle(closed, random);
        for (int i = 0; i < Math.min(extra, closed.size()); i++) {
            int wall = closed.get(i);
            if (wall % 2 == 0) {
                openEast[wall / 2] = true;
            } else {
                openSouth[wall / 2] = true;
            }
        }
    }

    private void removeDeadEnds(double kept, Random random) {
        if (kept >= 1) {
            return;
        }
        List<Integer> deadEnds = new ArrayList<>();
        for (int cell = 0; cell < width * depth; cell++) {
            if (openings(cell) == 1) {
                deadEnds.add(cell);
            }
        }
        Collections.shuffle(deadEnds, random);
        for (int cell : deadEnds) {
            // Opening a neighbour's wall may already have fixed this one
            if (openings(cell) != 1 || random.nextDouble() < kept) {
                continue;
            }
            List<Integer> closed = new ArrayList<>();
            List<Integer> closedDeadEnds = new ArrayList<>();
            for (int neighbour : neighbours(cell)) {
                if (!isOpen(cell, neighbour)) {
                    closed.add(neighbour);
                    if (openings(neighbour) == 1) {
                        closedDeadEnds.add(neighbour);
                    }
                }
            }
            List<Integer> options = closedDeadEnds.isEmpty() ? closed : closedDeadEnds;
            if (!options.isEmpty()) {
                open(cell, options.get(random.nextInt(options.size())));
            }
        }
    }

    private List<Integer> neighbours(int cell) {
        int cx = cell % width;
        int cz = cell / width;
        List<Integer> neighbours = new ArrayList<>(4);
        if (cx > 0) neighbours.add(cell - 1);
        if (cx < width - 1) neighbours.add(cell + 1);
        if (cz > 0) neighbours.add(cell - width);
        if (cz < depth - 1) neighbours.add(cell + width);
        return neighbours;
    }

    private boolean isOpen(int a, int b) {
        int low = Math.min(a, b);
        return Math.max(a, b) - low == 1 ? openEast[low] : openSouth[low];
    }

    /** How many passages lead out of a cell. */
    int openings(int cell) {
        int cx = cell % width;
        int cz = cell / width;
        int count = 0;
        if (isOpenEast(cx, cz)) count++;
        if (isOpenWest(cx, cz)) count++;
        if (isOpenSouth(cx, cz)) count++;
        if (isOpenNorth(cx, cz)) count++;
        return count;
    }

    private void open(int a, int b) {
        int low = Math.min(a, b);
        int high = Math.max(a, b);
        if (high - low == 1) {
            openEast[low] = true;
        } else {
            openSouth[low] = true;
        }
    }

    public int width() {
        return width;
    }

    public int depth() {
        return depth;
    }

    /** Is there a passage from (cx, cz) to (cx + 1, cz)? False at the maze edge. */
    public boolean isOpenEast(int cx, int cz) {
        return cx >= 0 && cx < width - 1 && cz >= 0 && cz < depth && openEast[cx + cz * width];
    }

    /** Is there a passage from (cx, cz) to (cx, cz + 1)? False at the maze edge. */
    public boolean isOpenSouth(int cx, int cz) {
        return cz >= 0 && cz < depth - 1 && cx >= 0 && cx < width && openSouth[cx + cz * width];
    }

    public boolean isOpenWest(int cx, int cz) {
        return isOpenEast(cx - 1, cz);
    }

    public boolean isOpenNorth(int cx, int cz) {
        return isOpenSouth(cx, cz - 1);
    }
}
