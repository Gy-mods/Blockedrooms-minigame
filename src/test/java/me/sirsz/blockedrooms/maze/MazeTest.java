package me.sirsz.blockedrooms.maze;

import org.junit.jupiter.api.Test;

import java.util.ArrayDeque;
import java.util.List;
import java.util.Random;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class MazeTest {

    @Test
    void perfectMazeIsATreeOverAllCells() {
        for (long seed = 0; seed < 20; seed++) {
            MazeLayout maze = MazeLayout.generate(13, 9, 0, new Random(seed));
            assertEquals(13 * 9 - 1, passages(maze), "a perfect maze has cells - 1 passages");
            assertEquals(13 * 9, reachableCells(maze));
        }
    }

    @Test
    void loopsKnockOutExtraWalls() {
        MazeLayout maze = MazeLayout.generate(20, 20, 0.1, new Random(7));
        assertEquals(400 - 1 + 40, passages(maze));
        assertEquals(400, reachableCells(maze));
    }

    @Test
    void fewDeadEndsWhenAsked() {
        int before = 0;
        int kept = 0;
        for (long seed = 0; seed < 40; seed++) {
            MazeLayout perfect = MazeLayout.generate(15, 15, 0.1, 1, new Random(seed));
            MazeLayout braided = MazeLayout.generate(15, 15, 0.1, 0.1, new Random(seed));
            MazeLayout none = MazeLayout.generate(15, 15, 0.1, 0, new Random(seed));
            before += deadEnds(perfect);
            kept += deadEnds(braided);
            assertEquals(0, deadEnds(none));
            assertEquals(225, reachableCells(braided));
            assertEquals(225, reachableCells(none));
        }
        assertTrue(before > 40 * 10, "the mazes had plenty: " + before);
        assertTrue(kept < before * 0.15, "about 10% kept: " + kept + " of " + before);
    }

    private static int deadEnds(MazeLayout maze) {
        int count = 0;
        for (int cell = 0; cell < maze.width() * maze.depth(); cell++) {
            if (maze.openings(cell) == 1) {
                count++;
            }
        }
        return count;
    }

    @Test
    void noPassagesThroughTheOuterEdge() {
        MazeLayout maze = MazeLayout.generate(5, 4, 1, new Random(3));
        for (int cz = 0; cz < 4; cz++) {
            assertFalse(maze.isOpenEast(4, cz));
            assertFalse(maze.isOpenWest(0, cz));
        }
        for (int cx = 0; cx < 5; cx++) {
            assertFalse(maze.isOpenSouth(cx, 3));
            assertFalse(maze.isOpenNorth(cx, 0));
        }
    }

    @Test
    void cellsFitWithOneBlockWalls() {
        // 3 wide hallways: n cells take 4n + 1 blocks
        assertEquals(10, MazeGeometry.cellsFor(41, 3));
        assertEquals(10, MazeGeometry.cellsFor(44, 3));
        assertEquals(11, MazeGeometry.cellsFor(45, 3));
        assertEquals(0, MazeGeometry.cellsFor(4, 3));
    }

    @Test
    void blocksMatchTheLayout() {
        for (int floorWidth = 1; floorWidth <= 4; floorWidth++) {
            // The most blocks that can be left over (one short of another cell), to check they become wall
            int leftover = floorWidth;
            int size = 7 * (floorWidth + 1) + 1 + leftover;
            MazeGeometry geometry = new MazeGeometry(100, 64, -50, 100 + size - 1, -50 + size - 1, floorWidth, 4,
                    true);
            MazeLayout maze = MazeLayout.generate(geometry.cellsX(), geometry.cellsZ(), 0.1, new Random(floorWidth));
            assertEquals(7, geometry.cellsX());
            boolean[][] wall = new boolean[size][size];
            for (int lx = 0; lx < size; lx++) {
                for (int lz = 0; lz < size; lz++) {
                    wall[lx][lz] = geometry.isWall(maze, lx, lz);
                }
            }
            for (int i = 0; i < size; i++) {
                assertTrue(wall[0][i] && wall[i][0], "outer wall");
                for (int k = 0; k <= leftover; k++) {
                    assertTrue(wall[size - 1 - k][i] && wall[i][size - 1 - k], "leftover is wall");
                }
            }
            // Every cell's floor is open, and walking block by block reaches every cell
            int centers = 0;
            for (int cx = 0; cx < 7; cx++) {
                for (int cz = 0; cz < 7; cz++) {
                    int lx = geometry.cellMinX(cx) - geometry.minX();
                    int lz = geometry.cellMinZ(cz) - geometry.minZ();
                    for (int dx = 0; dx < floorWidth; dx++) {
                        for (int dz = 0; dz < floorWidth; dz++) {
                            assertFalse(wall[lx + dx][lz + dz]);
                        }
                    }
                }
            }
            for (int lx = 0; lx < size; lx++) {
                for (int lz = 0; lz < size; lz++) {
                    if (geometry.isCellCenter(lx, lz)) {
                        centers++;
                        assertFalse(wall[lx][lz]);
                    }
                }
            }
            assertEquals(49, centers);
            int startX = geometry.cellMinX(0) - geometry.minX();
            int startZ = geometry.cellMinZ(0) - geometry.minZ();
            // Each cell's floor, plus the gap of every passage
            assertEquals(49 * floorWidth * floorWidth + passages(maze) * floorWidth,
                    reachableBlocks(wall, startX, startZ), "floor width " + floorWidth);
        }
    }

    @Test
    void centersAreInTheMiddleOfTheFloor() {
        MazeGeometry geometry = new MazeGeometry(0, 0, 0, 40, 40, 3, 4, false);
        assertEquals(2.5, geometry.cellCenterX(0));
        assertEquals(6.5, geometry.cellCenterX(1));
        assertTrue(geometry.isCellCenter(2, 6));
        assertFalse(geometry.isCellCenter(1, 6));
    }

    @Test
    void nearestOpenColumn() {
        MazeGeometry geometry = new MazeGeometry(0, 0, 0, 40, 40, 3, 4, true);
        MazeLayout maze = MazeLayout.generate(geometry.cellsX(), geometry.cellsZ(), 0, new Random(5));
        Random random = new Random(9);
        for (int i = 0; i < 2000; i++) {
            double x = random.nextDouble() * 41;
            double z = random.nextDouble() * 41;
            int[] open = geometry.nearestOpen(maze, x, z);
            assertFalse(geometry.isWall(maze, open[0], open[1]));
            // Brute force: nothing open is closer
            double found = Math.pow(open[0] + 0.5 - x, 2) + Math.pow(open[1] + 0.5 - z, 2);
            for (int lx = 0; lx < 41; lx++) {
                for (int lz = 0; lz < 41; lz++) {
                    if (!geometry.isWall(maze, lx, lz)) {
                        assertTrue(Math.pow(lx + 0.5 - x, 2) + Math.pow(lz + 0.5 - z, 2) >= found - 1e-9);
                    }
                }
            }
        }
        // Standing on an open spot keeps you there
        assertEquals(2, geometry.nearestOpen(maze, 2.5, 2.5)[0]);
        // Cell middles are at 2.5, 6.5, 10.5...
        assertEquals(1, geometry.cellX(5.0));
        assertEquals(0, geometry.cellX(4.4));
        assertEquals(2, geometry.cellX(8.6));
        assertEquals(9, geometry.cellX(500));
        assertEquals(0, geometry.cellX(-20));
    }

    @Test
    void puffsLineTheHallwayMiddles() {
        // Width 3: a puff on every cell middle and one in the middle of every passage
        MazeGeometry geometry = new MazeGeometry(0, 0, 0, 40, 40, 3, 4, true);
        MazeLayout maze = MazeLayout.generate(geometry.cellsX(), geometry.cellsZ(), 0.1, new Random(2));
        List<int[]> puffs = geometry.puffColumns(maze);
        assertEquals(100 + passages(maze), puffs.size());
        java.util.Set<Long> at = new java.util.HashSet<>();
        for (int[] puff : puffs) {
            assertFalse(geometry.isWall(maze, puff[0], puff[1]));
            assertTrue(puff[0] % 4 == 2 || puff[1] % 4 == 2, "on a middle line");
            at.add(((long) puff[0] << 32) | puff[1]);
        }
        // A one-block gap: no two puffs side by side
        for (int[] puff : puffs) {
            assertFalse(at.contains(((long) (puff[0] + 1) << 32) | puff[1]));
            assertFalse(at.contains(((long) puff[0] << 32) | (puff[1] + 1)));
        }
        // Other widths: still never in a wall, never side by side along a line
        for (int width = 1; width <= 5; width++) {
            MazeGeometry other = new MazeGeometry(0, 0, 0, 60, 60, width, 4, true);
            MazeLayout otherMaze = MazeLayout.generate(other.cellsX(), other.cellsZ(), 0.1, new Random(width));
            List<int[]> otherPuffs = other.puffColumns(otherMaze);
            assertTrue(otherPuffs.size() > other.cellsX() * other.cellsZ() / 2);
            for (int[] puff : otherPuffs) {
                assertFalse(other.isWall(otherMaze, puff[0], puff[1]));
            }
        }
    }

    private static int passages(MazeLayout maze) {
        int count = 0;
        for (int cx = 0; cx < maze.width(); cx++) {
            for (int cz = 0; cz < maze.depth(); cz++) {
                if (maze.isOpenEast(cx, cz)) count++;
                if (maze.isOpenSouth(cx, cz)) count++;
            }
        }
        return count;
    }

    private static int reachableCells(MazeLayout maze) {
        boolean[][] seen = new boolean[maze.width()][maze.depth()];
        ArrayDeque<int[]> queue = new ArrayDeque<>();
        queue.add(new int[]{0, 0});
        seen[0][0] = true;
        int count = 0;
        while (!queue.isEmpty()) {
            int[] c = queue.poll();
            count++;
            int x = c[0];
            int z = c[1];
            if (maze.isOpenEast(x, z) && !seen[x + 1][z]) { seen[x + 1][z] = true; queue.add(new int[]{x + 1, z}); }
            if (maze.isOpenWest(x, z) && !seen[x - 1][z]) { seen[x - 1][z] = true; queue.add(new int[]{x - 1, z}); }
            if (maze.isOpenSouth(x, z) && !seen[x][z + 1]) { seen[x][z + 1] = true; queue.add(new int[]{x, z + 1}); }
            if (maze.isOpenNorth(x, z) && !seen[x][z - 1]) { seen[x][z - 1] = true; queue.add(new int[]{x, z - 1}); }
        }
        return count;
    }

    private static int reachableBlocks(boolean[][] wall, int startX, int startZ) {
        int size = wall.length;
        boolean[][] seen = new boolean[size][size];
        ArrayDeque<int[]> queue = new ArrayDeque<>();
        queue.add(new int[]{startX, startZ});
        seen[startX][startZ] = true;
        int count = 0;
        int[][] steps = {{1, 0}, {-1, 0}, {0, 1}, {0, -1}};
        while (!queue.isEmpty()) {
            int[] c = queue.poll();
            count++;
            for (int[] s : steps) {
                int x = c[0] + s[0];
                int z = c[1] + s[1];
                if (x >= 0 && z >= 0 && x < size && z < size && !wall[x][z] && !seen[x][z]) {
                    seen[x][z] = true;
                    queue.add(new int[]{x, z});
                }
            }
        }
        return count;
    }
}
