package me.sirsz.blockedrooms.arena;

import me.sirsz.blockedrooms.BlockedRooms;
import me.sirsz.blockedrooms.game.Game;
import me.sirsz.blockedrooms.maze.MazeGeometry;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.World;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.file.YamlConfiguration;

import java.util.ArrayList;
import java.util.List;

/**
 * An arena's saved setup (arenas/&lt;name&gt;.yml) and its {@link Game}. The arena has two mazes on the same x/z
 * area: the original one at the setpos height, and the clone maze a few blocks above or below it that players are
 * moved into at every mazeshift.
 */
public final class Arena {

    public static final int DEFAULT_FLOOR_WIDTH = 3;
    public static final int DEFAULT_WALL_HEIGHT = 4;
    public static final int DEFAULT_CLONE_GAP = 4;

    private final String name;
    private final Game game;
    /** False while being edited; players can join only enabled arenas. */
    private boolean enabled;
    private String worldName;
    private BlockPos pos1;
    private BlockPos pos2;
    private int floorWidth = DEFAULT_FLOOR_WIDTH;
    private int wallHeight = DEFAULT_WALL_HEIGHT;
    private boolean closed = true;
    /** Clone maze above (true) or below the original. */
    private boolean cloneUp = true;
    /** Empty layers between the original maze and the clone. */
    private int cloneGap = DEFAULT_CLONE_GAP;
    private int minPlayers = 2;
    private int maxPlayers = 8;
    private String lobbyWorld;
    private double lobbyX;
    private double lobbyY;
    private double lobbyZ;
    private float lobbyYaw;
    private float lobbyPitch;
    /** Layers the last mazes here took up, so a changed setup clears what's left of the old one. */
    private int builtMinY = Integer.MIN_VALUE;
    private int builtMaxY = Integer.MIN_VALUE;

    public Arena(BlockedRooms plugin, String name) {
        this.name = name;
        this.game = new Game(plugin, this);
    }

    public void load(ConfigurationSection yaml) {
        enabled = yaml.getBoolean("enabled", false);
        worldName = yaml.getString("world");
        pos1 = BlockPos.load(yaml, "pos1");
        pos2 = BlockPos.load(yaml, "pos2");
        floorWidth = yaml.getInt("floor-width", DEFAULT_FLOOR_WIDTH);
        wallHeight = yaml.getInt("wall-height", DEFAULT_WALL_HEIGHT);
        closed = !"open".equalsIgnoreCase(yaml.getString("top", "closed"));
        cloneUp = !"down".equalsIgnoreCase(yaml.getString("clone-maze.direction", "up"));
        cloneGap = yaml.getInt("clone-maze.gap", DEFAULT_CLONE_GAP);
        minPlayers = yaml.getInt("min-players", 2);
        maxPlayers = yaml.getInt("max-players", 8);
        ConfigurationSection lobby = yaml.getConfigurationSection("lobby");
        if (lobby != null) {
            lobbyWorld = lobby.getString("world");
            lobbyX = lobby.getDouble("x");
            lobbyY = lobby.getDouble("y");
            lobbyZ = lobby.getDouble("z");
            lobbyYaw = (float) lobby.getDouble("yaw");
            lobbyPitch = (float) lobby.getDouble("pitch");
        }
        if (yaml.contains("built-min-y")) {
            builtMinY = yaml.getInt("built-min-y");
            builtMaxY = yaml.getInt("built-max-y");
        }
    }

    public YamlConfiguration toYaml() {
        YamlConfiguration yaml = new YamlConfiguration();
        yaml.set("enabled", enabled);
        yaml.set("world", worldName);
        if (pos1 != null) pos1.save(yaml, "pos1");
        if (pos2 != null) pos2.save(yaml, "pos2");
        yaml.set("floor-width", floorWidth);
        yaml.set("wall-height", wallHeight);
        yaml.set("top", closed ? "closed" : "open");
        yaml.set("clone-maze.direction", cloneUp ? "up" : "down");
        yaml.set("clone-maze.gap", cloneGap);
        yaml.set("min-players", minPlayers);
        yaml.set("max-players", maxPlayers);
        if (lobbyWorld != null) {
            ConfigurationSection lobby = yaml.createSection("lobby");
            lobby.set("world", lobbyWorld);
            lobby.set("x", lobbyX);
            lobby.set("y", lobbyY);
            lobby.set("z", lobbyZ);
            lobby.set("yaw", (double) lobbyYaw);
            lobby.set("pitch", (double) lobbyPitch);
        }
        if (hasBuiltRange()) {
            yaml.set("built-min-y", builtMinY);
            yaml.set("built-max-y", builtMaxY);
        }
        return yaml;
    }

    /** What's still missing before the arena can be saved and played; empty when it's ready. */
    public List<String> missing() {
        List<String> missing = new ArrayList<>();
        if (pos1 == null || pos2 == null) {
            missing.add("the maze area (/brooms " + name + " setpos)");
        } else {
            World world = world();
            MazeGeometry geometry = geometry();
            if (world == null) {
                missing.add("the world '" + worldName + "' (not loaded)");
            } else {
                int minY = Math.min(geometry.floorY(), cloneGeometry().floorY());
                int maxY = Math.max(geometry.roofY(), cloneGeometry().roofY());
                if (minY < world.getMinHeight() || maxY >= world.getMaxHeight()) {
                    missing.add("room for both mazes (y " + minY + " to " + maxY + ") inside the world's height ("
                            + world.getMinHeight() + " to " + (world.getMaxHeight() - 1)
                            + "): move the area or the clone maze");
                }
            }
            if (geometry.cellsX() < 2 || geometry.cellsZ() < 2) {
                missing.add("a bigger maze area (at least 2 x 2 cells)");
            }
        }
        if (lobbyWorld == null) {
            missing.add("the lobby (/brooms " + name + " setlobby)");
        } else if (lobby() == null) {
            missing.add("the lobby world '" + lobbyWorld + "' (not loaded)");
        }
        if (minPlayers > maxPlayers) {
            missing.add("min players at most max players");
        }
        return missing;
    }

    /** The original maze's block layout, or null before setpos. */
    public MazeGeometry geometry() {
        if (pos1 == null || pos2 == null) {
            return null;
        }
        return new MazeGeometry(pos1.x(), Math.min(pos1.y(), pos2.y()), pos1.z(), pos2.x(), pos2.z(), floorWidth,
                wallHeight, closed);
    }

    /** The clone maze: same area and size, {@link #cloneGap()} empty layers above or below the original. */
    public MazeGeometry cloneGeometry() {
        MazeGeometry original = geometry();
        if (original == null) {
            return null;
        }
        int height = wallHeight + 2;
        int floorY = cloneUp ? original.roofY() + cloneGap + 1 : original.floorY() - cloneGap - height;
        return new MazeGeometry(pos1.x(), floorY, pos1.z(), pos2.x(), pos2.z(), floorWidth, wallHeight, closed);
    }

    /** Is the block inside either maze, or between them? */
    public boolean inMazeArea(World world, int x, int y, int z) {
        MazeGeometry original = geometry();
        if (original == null || !world.getName().equals(worldName)) {
            return false;
        }
        MazeGeometry clone = cloneGeometry();
        int minY = Math.min(original.floorY(), clone.floorY());
        int maxY = Math.max(original.roofY(), clone.roofY());
        return y >= minY && y <= maxY && original.contains(x, original.floorY(), z);
    }

    public World world() {
        return worldName == null ? null : Bukkit.getWorld(worldName);
    }

    public Location lobby() {
        World world = lobbyWorld == null ? null : Bukkit.getWorld(lobbyWorld);
        return world == null ? null : new Location(world, lobbyX, lobbyY, lobbyZ, lobbyYaw, lobbyPitch);
    }

    public void setLobby(Location location) {
        lobbyWorld = location.getWorld().getName();
        lobbyX = location.getX();
        lobbyY = location.getY();
        lobbyZ = location.getZ();
        lobbyYaw = location.getYaw();
        lobbyPitch = location.getPitch();
    }

    public void setArea(String worldName, BlockPos pos1, BlockPos pos2) {
        this.worldName = worldName;
        this.pos1 = pos1;
        this.pos2 = pos2;
    }

    public void setPos(int which, String worldName, BlockPos pos) {
        if (this.worldName != null && !this.worldName.equals(worldName)) {
            // Moving to another world: the other corner from the old world means nothing there
            pos1 = null;
            pos2 = null;
        }
        this.worldName = worldName;
        if (which == 1) {
            pos1 = pos;
        } else {
            pos2 = pos;
        }
    }

    public String name() {
        return name;
    }

    public Game game() {
        return game;
    }

    public boolean enabled() {
        return enabled;
    }

    public void setEnabled(boolean enabled) {
        this.enabled = enabled;
    }

    public String worldName() {
        return worldName;
    }

    public BlockPos pos1() {
        return pos1;
    }

    public BlockPos pos2() {
        return pos2;
    }

    public int floorWidth() {
        return floorWidth;
    }

    public void setFloorWidth(int floorWidth) {
        this.floorWidth = floorWidth;
    }

    public int wallHeight() {
        return wallHeight;
    }

    public void setWallHeight(int wallHeight) {
        this.wallHeight = wallHeight;
    }

    public boolean closed() {
        return closed;
    }

    public void setClosed(boolean closed) {
        this.closed = closed;
    }

    public boolean cloneUp() {
        return cloneUp;
    }

    public int cloneGap() {
        return cloneGap;
    }

    public void setClone(boolean up, int gap) {
        this.cloneUp = up;
        this.cloneGap = gap;
    }

    public int minPlayers() {
        return minPlayers;
    }

    public void setMinPlayers(int minPlayers) {
        this.minPlayers = minPlayers;
    }

    public int maxPlayers() {
        return maxPlayers;
    }

    public void setMaxPlayers(int maxPlayers) {
        this.maxPlayers = maxPlayers;
    }

    public boolean hasBuiltRange() {
        return builtMinY != Integer.MIN_VALUE;
    }

    public int builtMinY() {
        return builtMinY;
    }

    public int builtMaxY() {
        return builtMaxY;
    }

    public void setBuiltRange(int minY, int maxY) {
        this.builtMinY = minY;
        this.builtMaxY = maxY;
    }
}
