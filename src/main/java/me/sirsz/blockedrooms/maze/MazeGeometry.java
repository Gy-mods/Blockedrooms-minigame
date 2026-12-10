package me.sirsz.blockedrooms.maze;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/**
 * Where a maze's blocks go. The area from (minX, minZ) to (maxX, maxZ) is a grid of cells {@code floorWidth} blocks
 * wide with 1-block walls between them and around the edge; blocks left over at the +x/+z side are wall too.
 * The floor is the layer at {@code floorY}, walls stand on it {@code wallHeight} blocks high, and the roof (when
 * closed) is the layer right above them.
 */
public final class MazeGeometry {

    public static final int WALL_WIDTH = 1;

    private final int minX;
    private final int floorY;
    private final int minZ;
    private final int sizeX;
    private final int sizeZ;
    private final int floorWidth;
    private final int wallHeight;
    private final boolean closed;
    private final int cellsX;
    private final int cellsZ;

    public MazeGeometry(int minX, int floorY, int minZ, int maxX, int maxZ, int floorWidth, int wallHeight,
                        boolean closed) {
        if (floorWidth < 1 || wallHeight < 1) {
            throw new IllegalArgumentException("floor width and wall height must be at least 1");
        }
        this.minX = Math.min(minX, maxX);
        this.minZ = Math.min(minZ, maxZ);
        this.floorY = floorY;
        this.sizeX = Math.abs(maxX - minX) + 1;
        this.sizeZ = Math.abs(maxZ - minZ) + 1;
        this.floorWidth = floorWidth;
        this.wallHeight = wallHeight;
        this.closed = closed;
        this.cellsX = cellsFor(sizeX, floorWidth);
        this.cellsZ = cellsFor(sizeZ, floorWidth);
    }

    /** How many cells fit along a side of {@code size} blocks: n cells need n * (width + 1) + 1 blocks. */
    public static int cellsFor(int size, int floorWidth) {
        return Math.max(0, (size - WALL_WIDTH) / (floorWidth + WALL_WIDTH));
    }

    public int pitch() {
        return floorWidth + WALL_WIDTH;
    }

    /**
     * Is the column at (lx, lz), counted from the area's corner, a wall in this maze? Wall lines run every
     * {@link #pitch()} blocks; a wall segment between two cells is missing where the maze has a passage.
     */
    public boolean isWall(MazeLayout maze, int lx, int lz) {
        int pitch = pitch();
        int cx = lx / pitch;
        int cz = lz / pitch;
        boolean onLineX = lx % pitch == 0;
        boolean onLineZ = lz % pitch == 0;
        if (onLineX && onLineZ) {
            return true;
        }
        if (onLineX) {
            // Between cell (cx - 1, cz) and (cx, cz)
            return cz >= cellsZ || !maze.isOpenEast(cx - 1, cz);
        }
        if (onLineZ) {
            return cx >= cellsX || !maze.isOpenSouth(cx, cz - 1);
        }
        return cx >= cellsX || cz >= cellsZ;
    }

    /** Is (lx, lz) the middle block of a cell (one of the two middles when the floor width is even)? */
    public boolean isCellCenter(int lx, int lz) {
        int pitch = pitch();
        int middle = 1 + (floorWidth - 1) / 2;
        return lx % pitch == middle && lz % pitch == middle && lx / pitch < cellsX && lz / pitch < cellsZ;
    }

    /** Block x of the west edge of cell column {@code cx}'s floor. */
    public int cellMinX(int cx) {
        return minX + cx * pitch() + WALL_WIDTH;
    }

    public int cellMinZ(int cz) {
        return minZ + cz * pitch() + WALL_WIDTH;
    }

    /** Exact middle of cell column {@code cx}, as a coordinate a player can stand on. */
    public double cellCenterX(int cx) {
        return cellMinX(cx) + floorWidth / 2.0;
    }

    public double cellCenterZ(int cz) {
        return cellMinZ(cz) + floorWidth / 2.0;
    }

    /**
     * Where millet puffs go, as {lx, lz} columns: along the middle line of every hallway (cell middle to cell middle
     * through each passage), with a one-block gap between neighbours.
     */
    public List<int[]> puffColumns(MazeLayout maze) {
        int middle = 1 + (floorWidth - 1) / 2;
        Set<Long> taken = new HashSet<>();
        List<int[]> columns = new ArrayList<>();
        for (int cx = 0; cx < cellsX; cx++) {
            for (int cz = 0; cz < cellsZ; cz++) {
                int lx = cx * pitch() + middle;
                int lz = cz * pitch() + middle;
                if ((lx - middle) % 2 == 0 && (lz - middle) % 2 == 0) {
                    addColumn(columns, taken, lx, lz);
                }
                for (int step = 1; step < pitch(); step++) {
                    if (maze.isOpenEast(cx, cz) && (lx + step - middle) % 2 == 0) {
                        addColumn(columns, taken, lx + step, lz);
                    }
                    if (maze.isOpenSouth(cx, cz) && (lz + step - middle) % 2 == 0) {
                        addColumn(columns, taken, lx, lz + step);
                    }
                }
            }
        }
        return columns;
    }

    private static void addColumn(List<int[]> columns, Set<Long> taken, int lx, int lz) {
        if (taken.add(((long) lx << 32) | (lz & 0xffffffffL))) {
            columns.add(new int[]{lx, lz});
        }
    }

    /** The cell column whose middle is nearest to block x {@code x}. */
    public int cellX(double x) {
        return clamp((int) Math.round((x - cellCenterX(0)) / pitch()), cellsX - 1);
    }

    public int cellZ(double z) {
        return clamp((int) Math.round((z - cellCenterZ(0)) / pitch()), cellsZ - 1);
    }

    /**
     * The open (not wall) column nearest to the point (x, z), given in blocks from the area's corner, as
     * {lx, lz}; null if the maze has no open column at all.
     */
    public int[] nearestOpen(MazeLayout maze, double x, double z) {
        int bx = clamp((int) Math.floor(x), sizeX - 1);
        int bz = clamp((int) Math.floor(z), sizeZ - 1);
        int[] best = null;
        double bestDistance = Double.MAX_VALUE;
        for (int r = 0; r <= Math.max(sizeX, sizeZ); r++) {
            for (int lx = bx - r; lx <= bx + r; lx++) {
                for (int lz = bz - r; lz <= bz + r; lz++) {
                    boolean onRing = Math.max(Math.abs(lx - bx), Math.abs(lz - bz)) == r;
                    if (!onRing || lx < 0 || lz < 0 || lx >= sizeX || lz >= sizeZ || isWall(maze, lx, lz)) {
                        continue;
                    }
                    double dx = lx + 0.5 - x;
                    double dz = lz + 0.5 - z;
                    double distance = dx * dx + dz * dz;
                    if (distance < bestDistance) {
                        bestDistance = distance;
                        best = new int[]{lx, lz};
                    }
                }
            }
            // Every column further out is at least r + 0.5 away
            if (best != null && bestDistance <= (r + 0.5) * (r + 0.5)) {
                return best;
            }
        }
        return best;
    }

    private static int clamp(int value, int max) {
        return Math.max(0, Math.min(max, value));
    }

    public int minX() {
        return minX;
    }

    public int minZ() {
        return minZ;
    }

    public int floorY() {
        return floorY;
    }

    /** The highest air layer inside the maze. */
    public int topY() {
        return floorY + wallHeight;
    }

    /** The roof layer (solid when closed, cleared when open). */
    public int roofY() {
        return floorY + wallHeight + 1;
    }

    public int sizeX() {
        return sizeX;
    }

    public int sizeZ() {
        return sizeZ;
    }

    public int cellsX() {
        return cellsX;
    }

    public int cellsZ() {
        return cellsZ;
    }

    public int floorWidth() {
        return floorWidth;
    }

    public int wallHeight() {
        return wallHeight;
    }

    public boolean closed() {
        return closed;
    }

    public boolean contains(int x, int y, int z) {
        return x >= minX && x < minX + sizeX && z >= minZ && z < minZ + sizeZ && y >= floorY && y <= roofY();
    }
}
