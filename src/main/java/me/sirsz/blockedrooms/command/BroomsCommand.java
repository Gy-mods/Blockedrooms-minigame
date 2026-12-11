package me.sirsz.blockedrooms.command;

import me.sirsz.blockedrooms.BlockedRooms;
import me.sirsz.blockedrooms.Messages;
import me.sirsz.blockedrooms.arena.Arena;
import me.sirsz.blockedrooms.arena.BlockPos;
import me.sirsz.blockedrooms.game.Game;
import me.sirsz.blockedrooms.game.GameState;
import me.sirsz.blockedrooms.game.JoinResult;
import me.sirsz.blockedrooms.game.Machines;
import me.sirsz.blockedrooms.game.QuitReason;
import me.sirsz.blockedrooms.game.ShopItem;
import me.sirsz.blockedrooms.game.ShopItems;
import me.sirsz.blockedrooms.maze.MazeGeometry;
import me.sirsz.blockedrooms.proxy.ProxyMode;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.World;
import org.bukkit.block.Block;
import org.bukkit.block.BlockFace;
import org.bukkit.block.data.Directional;
import org.bukkit.command.Command;
import org.bukkit.command.CommandSender;
import org.bukkit.command.TabExecutor;
import org.bukkit.entity.Player;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.regex.Pattern;

import static me.sirsz.blockedrooms.Messages.ph;

/**
 * /brooms. Setup commands take the arena first ({@code /brooms <arena> floorwidth 3}) or, after
 * {@code /brooms create|edit <arena>}, work without it ({@code /brooms floorwidth 3}).
 */
public final class BroomsCommand implements TabExecutor {

    private static final String PLAY_PERMISSION = "brooms.play";
    private static final Pattern NAME = Pattern.compile("[A-Za-z0-9_-]{1,32}");
    private static final List<String> TOP = List.of("help", "create", "delete", "edit", "save", "list", "join", "quit",
            "proxy", "give", "machine");
    private static final List<String> SETTINGS = List.of("setpos", "floorwidth", "wallheight", "clonemaze",
            "minplayers", "maxplayers", "setlobby", "preview", "info");
    private static final Map<String, String> ALIASES = Map.of("leave", "quit");

    private final BlockedRooms plugin;
    private final Messages messages;
    /** Sender name -> the arena they last created or started editing, for setup commands without an arena. */
    private final Map<String, String> editing = new HashMap<>();

    public BroomsCommand(BlockedRooms plugin) {
        this.plugin = plugin;
        this.messages = plugin.messages();
    }

    @Override
    public boolean onCommand(CommandSender sender, Command command, String label, String[] args) {
        if (args.length == 0) {
            help(sender);
            return true;
        }
        String first = word(args[0]);
        switch (first) {
            case "help" -> help(sender);
            case "create" -> {
                if (admin(sender) && usage(sender, args.length >= 2, "/brooms create <arena>")) create(sender, args[1]);
            }
            case "delete" -> {
                if (admin(sender) && usage(sender, args.length >= 2, "/brooms delete <arena>")) delete(sender, args[1]);
            }
            case "edit" -> {
                if (admin(sender) && usage(sender, args.length >= 2, "/brooms edit <arena>")) edit(sender, args[1]);
            }
            case "save" -> {
                if (admin(sender) && usage(sender, args.length >= 2, "/brooms save <arena>")) save(sender, args[1]);
            }
            case "list" -> list(sender);
            case "join" -> join(sender, args.length >= 2 ? args[1] : null);
            case "quit" -> quit(sender);
            case "proxy" -> {
                if (admin(sender) && usage(sender, args.length >= 3, "/brooms proxy <arena> <enable|disable>")) {
                    proxy(sender, args[1], word(args[2]));
                }
            }
            case "give" -> {
                if (admin(sender) && usage(sender, args.length >= 2, "/brooms give <item> [player]")) {
                    give(sender, word(args[1]), args.length >= 3 ? args[2] : null);
                }
            }
            case "machine" -> {
                if (admin(sender) && usage(sender, args.length >= 3, "/brooms machine <capture|place> "
                        + "<vending|gambling>")) {
                    machine(sender, word(args[1]), word(args[2]));
                }
            }
            default -> {
                if (SETTINGS.contains(first)) {
                    if (!admin(sender)) {
                        return true;
                    }
                    Arena arena = plugin.arenas().get(editing.get(key(sender)));
                    if (arena == null) {
                        messages.send(sender, "no-edit-arena");
                    } else {
                        setting(sender, arena, args, 0);
                    }
                    return true;
                }
                Arena arena = plugin.arenas().get(args[0]);
                if (arena == null) {
                    messages.send(sender, "unknown-command");
                    return true;
                }
                String action = args.length >= 2 ? word(args[1]) : (sender.hasPermission(ProxyMode.ADMIN_PERMISSION)
                        ? "info" : "join");
                if (action.equals("join")) {
                    join(sender, arena.name());
                } else if (action.equals("quit")) {
                    quit(sender);
                } else if (SETTINGS.contains(action)) {
                    if (admin(sender)) {
                        setting(sender, arena, args, args.length >= 2 ? 1 : -1);
                    }
                } else {
                    messages.send(sender, "unknown-command");
                }
            }
        }
        return true;
    }

    // ---- arenas ----

    private void create(CommandSender sender, String name) {
        if (!NAME.matcher(name).matches() || isCommandWord(name)) {
            messages.send(sender, "invalid-name", ph("arena", name));
            return;
        }
        if (plugin.arenas().get(name) != null) {
            messages.send(sender, "arena-exists", ph("arena", name));
            return;
        }
        Arena arena = plugin.arenas().create(name);
        editing.put(key(sender), arena.name());
        messages.send(sender, "arena-created", ph("arena", arena.name()));
    }

    private void delete(CommandSender sender, String name) {
        Arena arena = arena(sender, name);
        if (arena == null) {
            return;
        }
        if (arena.game().playerCount() > 0) {
            messages.send(sender, "arena-busy", ph("arena", arena.name()));
            return;
        }
        arena.game().stop(QuitReason.COMMAND);
        if (plugin.proxy().isProxyArena(arena)) {
            plugin.proxy().setArena(null);
        }
        plugin.arenas().delete(arena);
        editing.values().removeIf(arena.name()::equalsIgnoreCase);
        messages.send(sender, "arena-deleted", ph("arena", arena.name()));
    }

    private void edit(CommandSender sender, String name) {
        Arena arena = arena(sender, name);
        if (arena == null) {
            return;
        }
        if (!arena.enabled()) {
            editing.put(key(sender), arena.name());
            messages.send(sender, "already-editing", ph("arena", arena.name()));
            return;
        }
        if (arena.game().playerCount() > 0) {
            messages.send(sender, "arena-busy", ph("arena", arena.name()));
            return;
        }
        arena.game().stop(QuitReason.COMMAND);
        arena.setEnabled(false);
        plugin.arenas().save(arena);
        editing.put(key(sender), arena.name());
        messages.send(sender, "edit-started", ph("arena", arena.name()));
    }

    private void save(CommandSender sender, String name) {
        Arena arena = arena(sender, name);
        if (arena == null) {
            return;
        }
        List<String> missing = arena.missing();
        if (!missing.isEmpty()) {
            messages.send(sender, "save-missing", ph("arena", arena.name()), ph("missing", String.join(", ", missing)));
            return;
        }
        arena.setEnabled(true);
        plugin.arenas().save(arena);
        editing.remove(key(sender));
        messages.send(sender, "saved", ph("arena", arena.name()));
    }

    private void list(CommandSender sender) {
        if (plugin.arenas().all().isEmpty()) {
            messages.send(sender, "list-empty");
            return;
        }
        messages.send(sender, "list-header");
        for (Arena arena : plugin.arenas().all()) {
            messages.send(sender, "list-entry", ph("arena", arena.name()), ph("state", stateName(arena)),
                    ph("players", arena.game().playerCount()), ph("max", arena.maxPlayers()));
        }
    }

    private void proxy(CommandSender sender, String name, String mode) {
        String current = plugin.proxy().arenaName();
        if (mode.equals("disable") || mode.equals("off")) {
            // Works for a deleted arena too, by name
            if (!name.equalsIgnoreCase(current)) {
                messages.send(sender, "proxy-not-on", ph("arena", name));
                return;
            }
            plugin.proxy().setArena(null);
            messages.send(sender, "proxy-disabled");
            return;
        }
        if (!mode.equals("enable") && !mode.equals("on")) {
            messages.send(sender, "usage", ph("usage", "/brooms proxy <arena> <enable|disable>"));
            return;
        }
        Arena arena = arena(sender, name);
        if (arena == null) {
            return;
        }
        if (!current.isEmpty() && !current.equalsIgnoreCase(arena.name())) {
            messages.send(sender, "proxy-taken", ph("other", current));
            return;
        }
        plugin.proxy().setArena(arena);
        messages.send(sender, "proxy-enabled", ph("arena", arena.name()));
    }

    /** A barrel item for testing (it only does something inside a game). */
    private void give(CommandSender sender, String id, String playerName) {
        ShopItem item = null;
        for (ShopItem candidate : ShopItem.values()) {
            if (candidate.id().equals(id)) {
                item = candidate;
            }
        }
        if (item == null) {
            messages.send(sender, "usage", ph("usage", "/brooms give <" + String.join("|", itemIds()) + "> [player]"));
            return;
        }
        Player target = playerName != null ? Bukkit.getPlayerExact(playerName)
                : sender instanceof Player player ? player : null;
        if (target == null) {
            messages.send(sender, playerName == null ? "player-only" : "usage",
                    ph("usage", "/brooms give <item> <online player>"));
            return;
        }
        if (!ShopItems.giveToHotbar(target, plugin.shopItems().create(item))) {
            messages.send(sender, "item-hotbar-full", ph("player", target.getName()));
            return;
        }
        messages.send(sender, "item-given", ph("name", plugin.shopItems().name(item)), ph("player", target.getName()));
    }

    /**
     * capture: copies a machine someone built (look at its bottom block) into config.yml; place: puts one down on the
     * block you look at, facing you.
     */
    private void machine(CommandSender sender, String action, String kindName) {
        if (!(sender instanceof Player player)) {
            messages.send(sender, "player-only");
            return;
        }
        Machines.Kind kind = kindName.equals("vending") ? Machines.Kind.VENDING
                : kindName.equals("gambling") ? Machines.Kind.GAMBLING : null;
        Block target = player.getTargetBlockExact(8);
        if (kind == null || !Set.of("capture", "place").contains(action)) {
            messages.send(sender, "usage", ph("usage", "/brooms machine <capture|place> <vending|gambling>"));
            return;
        }
        if (target == null) {
            messages.send(sender, "machine-look-at-block");
            return;
        }
        // The machine's front faces the player
        BlockFace front = player.getFacing().getOppositeFace();
        if (action.equals("place")) {
            Machines.place(plugin, target.getRelative(BlockFace.UP), front, kind);
            messages.send(sender, "machine-placed", ph("kind", kindName));
            return;
        }
        // The bottom block: looking at the top block works too
        if (Machines.isDisplay(target, kind)) {
            target = target.getRelative(BlockFace.DOWN);
        }
        Block top = target.getRelative(BlockFace.UP);
        if (!Machines.isDisplay(top, kind) || !(top.getBlockData() instanceof Directional directional)) {
            messages.send(sender, "machine-not-found", ph("kind", kindName));
            return;
        }
        front = directional.getFacing();
        List<String> lines = Machines.capture(target, front);
        plugin.getConfig().set("machines." + kindName + ".blocks", lines);
        plugin.saveConfig();
        plugin.reloadSettings();
        messages.send(sender, "machine-captured", ph("kind", kindName), ph("blocks", lines.size()),
                ph("front", front.name().toLowerCase(Locale.ROOT)));
        for (String line : lines) {
            messages.sendRaw(sender, "<gray>" + line);
        }
    }

    private static List<String> itemIds() {
        return Arrays.stream(ShopItem.values()).map(ShopItem::id).toList();
    }

    // ---- playing ----

    private void join(CommandSender sender, String name) {
        if (!(sender instanceof Player player)) {
            messages.send(sender, "player-only");
            return;
        }
        if (!player.hasPermission(PLAY_PERMISSION)) {
            messages.send(sender, "no-permission");
            return;
        }
        Arena arena = name != null ? arena(sender, name) : onlyOpenArena();
        if (arena == null) {
            if (name == null) {
                messages.send(sender, "usage", ph("usage", "/brooms join <arena>"));
            }
            return;
        }
        JoinResult result = arena.game().join(player);
        switch (result) {
            case JOINED -> {
            }
            case DISABLED -> messages.send(sender, "join-disabled", ph("arena", arena.name()));
            case RUNNING -> messages.send(sender, "join-running", ph("arena", arena.name()));
            case FULL -> messages.send(sender, "join-full", ph("arena", arena.name()));
            case ALREADY_PLAYING -> messages.send(sender, "already-playing");
        }
    }

    private Arena onlyOpenArena() {
        Arena only = null;
        for (Arena arena : plugin.arenas().all()) {
            if (arena.enabled()) {
                if (only != null) {
                    return null;
                }
                only = arena;
            }
        }
        return only;
    }

    private void quit(CommandSender sender) {
        if (!(sender instanceof Player player)) {
            messages.send(sender, "player-only");
            return;
        }
        Arena arena = plugin.arenas().arenaOf(player);
        if (arena == null) {
            messages.send(sender, "not-playing");
            return;
        }
        arena.game().quit(player, QuitReason.COMMAND);
    }

    // ---- setup ----

    /** {@code args[at]} is the setting's name (-1: none given, show info). */
    private void setting(CommandSender sender, Arena arena, String[] args, int at) {
        String setting = at < 0 ? "info" : word(args[at]);
        String[] rest = at < 0 ? new String[0] : Arrays.copyOfRange(args, at + 1, args.length);
        if (setting.equals("info")) {
            info(sender, arena);
            return;
        }
        if (arena.enabled()) {
            messages.send(sender, "not-editing", ph("arena", arena.name()));
            return;
        }
        editing.put(key(sender), arena.name());
        boolean changed = switch (setting) {
            case "setpos" -> setPos(sender, arena, rest);
            case "floorwidth" -> floorWidth(sender, arena, rest);
            case "wallheight" -> wallHeight(sender, arena, rest);
            case "clonemaze" -> cloneMaze(sender, arena, rest);
            case "minplayers" -> minPlayers(sender, arena, rest);
            case "maxplayers" -> maxPlayers(sender, arena, rest);
            case "setlobby" -> setLobby(sender, arena, rest);
            case "preview" -> preview(sender, arena);
            default -> false;
        };
        if (changed) {
            plugin.arenas().save(arena);
        }
    }

    private boolean setPos(CommandSender sender, Arena arena, String[] args) {
        String usage = "/brooms " + arena.name() + " setpos <x1> <y1> <z1> <x2> <y2> <z2>  or  setpos <pos1|pos2> [x y z]";
        List<String> list = new ArrayList<>(Arrays.asList(args));
        World world = takeWorld(sender, list);
        if (world == null) {
            messages.send(sender, "usage", ph("usage", usage + " [world]"));
            return false;
        }
        Location base = sender instanceof Player player ? player.getLocation() : null;
        try {
            if (list.size() == 6) {
                BlockPos pos1 = blockPos(list.subList(0, 3), base);
                BlockPos pos2 = blockPos(list.subList(3, 6), base);
                arena.setArea(world.getName(), pos1, pos2);
            } else if (!list.isEmpty() && (word(list.getFirst()).equals("pos1") || word(list.getFirst()).equals("pos2"))
                    && (list.size() == 1 || list.size() == 4)) {
                int which = word(list.getFirst()).equals("pos1") ? 1 : 2;
                BlockPos pos;
                if (list.size() == 4) {
                    pos = blockPos(list.subList(1, 4), base);
                } else if (base != null) {
                    pos = new BlockPos(base.getBlockX(), base.getBlockY(), base.getBlockZ());
                } else {
                    messages.send(sender, "player-only");
                    return false;
                }
                arena.setPos(which, world.getName(), pos);
                if (arena.geometry() == null) {
                    messages.sendRaw(sender, "<green>Corner <which> of <white><arena></white>'s maze area: <pos>. "
                                    + "Now set the other one.", ph("which", which), ph("arena", arena.name()),
                            ph("pos", pos.toString()));
                    return true;
                }
            } else {
                messages.send(sender, "usage", ph("usage", usage));
                return false;
            }
        } catch (NumberFormatException e) {
            messages.send(sender, "invalid-number", ph("value", e.getMessage()));
            return false;
        }
        MazeGeometry geometry = arena.geometry();
        messages.send(sender, "setpos-done", ph("arena", arena.name()),
                ph("size", geometry.sizeX() + " x " + geometry.sizeZ()),
                ph("cells", geometry.cellsX() + " x " + geometry.cellsZ()), ph("y", geometry.floorY()));
        warnIfSmall(sender, geometry);
        return true;
    }

    private boolean floorWidth(CommandSender sender, Arena arena, String[] args) {
        Integer width = number(sender, args, 0, 1, 15, "/brooms " + arena.name() + " floorwidth <1-15>");
        if (width == null) {
            return false;
        }
        arena.setFloorWidth(width);
        MazeGeometry geometry = arena.geometry();
        messages.send(sender, "floorwidth-done", ph("arena", arena.name()), ph("value", width),
                ph("cells", geometry == null ? "?" : geometry.cellsX() + " x " + geometry.cellsZ()));
        if (geometry != null) {
            warnIfSmall(sender, geometry);
        }
        return true;
    }

    private boolean wallHeight(CommandSender sender, Arena arena, String[] args) {
        String usage = "/brooms " + arena.name() + " wallheight <2-64> [closed|open]";
        Integer height = number(sender, args, 0, 2, 64, usage);
        if (height == null) {
            return false;
        }
        if (args.length >= 2) {
            String top = word(args[1]);
            if (!top.equals("closed") && !top.equals("open")) {
                messages.send(sender, "usage", ph("usage", usage));
                return false;
            }
            arena.setClosed(top.equals("closed"));
        }
        arena.setWallHeight(height);
        messages.send(sender, "wallheight-done", ph("arena", arena.name()), ph("value", height),
                ph("roof", arena.closed() ? "closed" : "open"));
        return true;
    }

    private boolean cloneMaze(CommandSender sender, Arena arena, String[] args) {
        String usage = "/brooms " + arena.name() + " clonemaze <up|down> <0-64>";
        String direction = args.length >= 1 ? word(args[0]) : "";
        if (!direction.equals("up") && !direction.equals("down")) {
            messages.send(sender, "usage", ph("usage", usage));
            return false;
        }
        Integer gap = number(sender, args, 1, 0, 64, usage);
        if (gap == null) {
            return false;
        }
        arena.setClone(direction.equals("up"), gap);
        messages.send(sender, "clonemaze-done", ph("arena", arena.name()), ph("gap", gap),
                ph("direction", arena.cloneUp() ? "above" : "below"), ph("y", cloneFloor(arena)));
        return true;
    }

    private static String cloneFloor(Arena arena) {
        MazeGeometry clone = arena.cloneGeometry();
        return clone == null ? "?" : String.valueOf(clone.floorY());
    }

    private boolean minPlayers(CommandSender sender, Arena arena, String[] args) {
        Integer min = number(sender, args, 0, 1, 100, "/brooms " + arena.name() + " minplayers <number>");
        if (min == null) {
            return false;
        }
        if (min > arena.maxPlayers()) {
            messages.send(sender, "min-over-max", ph("min", min), ph("max", arena.maxPlayers()));
            return false;
        }
        arena.setMinPlayers(min);
        messages.send(sender, "minplayers-done", ph("arena", arena.name()), ph("value", min));
        return true;
    }

    private boolean maxPlayers(CommandSender sender, Arena arena, String[] args) {
        Integer max = number(sender, args, 0, 1, 100, "/brooms " + arena.name() + " maxplayers <number>");
        if (max == null) {
            return false;
        }
        if (max < arena.minPlayers()) {
            messages.send(sender, "min-over-max", ph("min", arena.minPlayers()), ph("max", max));
            return false;
        }
        arena.setMaxPlayers(max);
        messages.send(sender, "maxplayers-done", ph("arena", arena.name()), ph("value", max));
        return true;
    }

    private boolean setLobby(CommandSender sender, Arena arena, String[] args) {
        String usage = "/brooms " + arena.name() + " setlobby [x y z [yaw pitch]]";
        List<String> list = new ArrayList<>(Arrays.asList(args));
        World world = takeWorld(sender, list);
        Location base = sender instanceof Player player ? player.getLocation() : null;
        Location lobby;
        try {
            if (list.isEmpty()) {
                if (base == null) {
                    messages.send(sender, "player-only");
                    return false;
                }
                lobby = base.clone();
            } else if (world != null && (list.size() == 3 || list.size() == 5)) {
                double x = coordinate(list.get(0), base == null ? null : base.getX(), true);
                double y = coordinate(list.get(1), base == null ? null : base.getY(), false);
                double z = coordinate(list.get(2), base == null ? null : base.getZ(), true);
                float yaw = 0;
                float pitch = 0;
                if (list.size() == 5) {
                    yaw = (float) coordinate(list.get(3), base == null ? null : (double) base.getYaw(), false);
                    pitch = (float) coordinate(list.get(4), base == null ? null : (double) base.getPitch(), false);
                } else if (base != null) {
                    yaw = base.getYaw();
                    pitch = base.getPitch();
                }
                lobby = new Location(world, x, y, z, yaw, pitch);
            } else {
                messages.send(sender, "usage", ph("usage", usage));
                return false;
            }
        } catch (NumberFormatException e) {
            messages.send(sender, "invalid-number", ph("value", e.getMessage()));
            return false;
        }
        arena.setLobby(lobby);
        messages.send(sender, "lobby-set", ph("arena", arena.name()), ph("x", format(lobby.getX())),
                ph("y", format(lobby.getY())), ph("z", format(lobby.getZ())), ph("world", lobby.getWorld().getName()));
        return true;
    }

    private boolean preview(CommandSender sender, Arena arena) {
        MazeGeometry geometry = arena.geometry();
        if (geometry == null || arena.world() == null || geometry.cellsX() < 2 || geometry.cellsZ() < 2) {
            messages.send(sender, "preview-no-area", ph("arena", arena.name()));
            return false;
        }
        int wait = arena.game().buildNow(() -> {
            if (!(sender instanceof Player player) || player.isOnline()) {
                messages.send(sender, "preview-done", ph("arena", arena.name()));
            }
        });
        if (wait > 0) {
            messages.send(sender, "preview-cooldown", ph("seconds", wait));
        } else {
            messages.send(sender, "preview-started", ph("arena", arena.name()));
        }
        return false;
    }

    private void info(CommandSender sender, Arena arena) {
        MazeGeometry geometry = arena.geometry();
        Location lobby = arena.lobby();
        messages.sendRaw(sender, "<gold>Arena <white><arena></white> <gray>(<state>)", ph("arena", arena.name()),
                ph("state", stateName(arena)));
        messages.sendRaw(sender, "<gray>Maze area: <white><area>", ph("area", geometry == null ? "not set"
                : arena.pos1() + " to " + arena.pos2() + " in " + arena.worldName() + " (" + geometry.sizeX() + " x "
                + geometry.sizeZ() + " blocks, " + geometry.cellsX() + " x " + geometry.cellsZ() + " cells)"));
        messages.sendRaw(sender, "<gray>Hallways <white><width></white> wide, walls <white><height></white> high, "
                        + "top <white><top>", ph("width", arena.floorWidth()), ph("height", arena.wallHeight()),
                ph("top", arena.closed() ? "closed" : "open"));
        messages.sendRaw(sender, "<gray>Clone maze: <white><gap></white> blocks <direction> (floor at y=<y>)",
                ph("gap", arena.cloneGap()), ph("direction", arena.cloneUp() ? "above" : "below"),
                ph("y", cloneFloor(arena)));
        messages.sendRaw(sender, "<gray>Players: <white><min></white> to <white><max>", ph("min", arena.minPlayers()),
                ph("max", arena.maxPlayers()));
        messages.sendRaw(sender, "<gray>Lobby: <white><lobby>", ph("lobby", lobby == null ? "not set"
                : format(lobby.getX()) + " " + format(lobby.getY()) + " " + format(lobby.getZ()) + " in "
                + lobby.getWorld().getName()));
        messages.sendRaw(sender, "<gray>Proxy mode: <white><proxy>",
                ph("proxy", plugin.proxy().isProxyArena(arena) ? "on" : "off"));
    }

    private void warnIfSmall(CommandSender sender, MazeGeometry geometry) {
        if (geometry.cellsX() < 2 || geometry.cellsZ() < 2) {
            messages.send(sender, "setpos-small", ph("width", geometry.floorWidth()),
                    ph("cells", geometry.cellsX() + " x " + geometry.cellsZ()));
        }
    }

    private void help(CommandSender sender) {
        messages.sendRaw(sender, "<gold><bold>Blocked Rooms</bold> <gray>commands");
        messages.sendRaw(sender, "<yellow>/brooms join [arena]</yellow> <gray>- join a game's lobby");
        messages.sendRaw(sender, "<yellow>/brooms quit</yellow> <gray>- leave the lobby or game");
        messages.sendRaw(sender, "<yellow>/brooms list</yellow> <gray>- arenas");
        if (!sender.hasPermission(ProxyMode.ADMIN_PERMISSION)) {
            return;
        }
        messages.sendRaw(sender, "<yellow>/brooms create|delete|edit|save <arena>");
        messages.sendRaw(sender, "<yellow>/brooms <arena> setpos <x1> <y1> <z1> <x2> <y2> <z2></yellow> <gray>- maze "
                + "area (floor at the lower y); or setpos pos1|pos2 [x y z]");
        messages.sendRaw(sender, "<yellow>/brooms <arena> floorwidth <n></yellow> <gray>- hallway width (3)");
        messages.sendRaw(sender, "<yellow>/brooms <arena> wallheight <n> [closed|open]</yellow> <gray>- wall height "
                + "(4) and roof");
        messages.sendRaw(sender, "<yellow>/brooms <arena> clonemaze <up|down> <n></yellow> <gray>- where the clone "
                + "maze goes: n empty blocks above or below the maze (up 4)");
        messages.sendRaw(sender, "<yellow>/brooms <arena> minplayers|maxplayers <n>");
        messages.sendRaw(sender, "<yellow>/brooms <arena> setlobby [x y z]</yellow> <gray>- lobby (your spot if no "
                + "coordinates)");
        messages.sendRaw(sender, "<yellow>/brooms <arena> preview</yellow> <gray>- build both mazes to look at them");
        messages.sendRaw(sender, "<yellow>/brooms <arena> info");
        messages.sendRaw(sender, "<yellow>/brooms proxy <arena> enable|disable");
        messages.sendRaw(sender, "<yellow>/brooms give <item> [player]</yellow> <gray>- a barrel item, for testing");
        messages.sendRaw(sender, "<yellow>/brooms machine capture <vending|gambling></yellow> <gray>- copy a machine "
                + "you built (look at its bottom block) into config.yml");
        messages.sendRaw(sender, "<yellow>/brooms machine place <vending|gambling></yellow> <gray>- put one down on "
                + "the block you look at");
        messages.sendRaw(sender, "<yellow>/brooms give <item> [player]</yellow> <gray>- a barrel item, for testing");
        messages.sendRaw(sender, "<gray>While editing an arena you can leave out its name: /brooms floorwidth 3");
    }

    // ---- helpers ----

    private boolean admin(CommandSender sender) {
        if (sender.hasPermission(ProxyMode.ADMIN_PERMISSION)) {
            return true;
        }
        messages.send(sender, "no-permission");
        return false;
    }

    private boolean usage(CommandSender sender, boolean ok, String usage) {
        if (!ok) {
            messages.send(sender, "usage", ph("usage", usage));
        }
        return ok;
    }

    private Arena arena(CommandSender sender, String name) {
        Arena arena = plugin.arenas().get(name);
        if (arena == null) {
            messages.send(sender, "unknown-arena", ph("arena", name));
        }
        return arena;
    }

    private Integer number(CommandSender sender, String[] args, int index, int min, int max, String usage) {
        if (args.length <= index) {
            messages.send(sender, "usage", ph("usage", usage));
            return null;
        }
        try {
            int value = Integer.parseInt(args[index]);
            if (value >= min && value <= max) {
                return value;
            }
        } catch (NumberFormatException ignored) {
            // falls through
        }
        messages.send(sender, "invalid-number", ph("value", args[index]));
        messages.send(sender, "usage", ph("usage", usage));
        return null;
    }

    /** Takes a world name off the end of {@code args} if there is one; else the sender's world (null: console). */
    private static World takeWorld(CommandSender sender, List<String> args) {
        if (!args.isEmpty()) {
            World named = Bukkit.getWorld(args.getLast());
            if (named != null) {
                args.removeLast();
                return named;
            }
        }
        return sender instanceof Player player ? player.getWorld() : null;
    }

    private static BlockPos blockPos(List<String> xyz, Location base) {
        return new BlockPos(
                (int) Math.floor(coordinate(xyz.get(0), base == null ? null : (double) base.getBlockX(), false)),
                (int) Math.floor(coordinate(xyz.get(1), base == null ? null : (double) base.getBlockY(), false)),
                (int) Math.floor(coordinate(xyz.get(2), base == null ? null : (double) base.getBlockZ(), false)));
    }

    /**
     * A coordinate: a number, or ~ / ~5 relative to {@code base}. With {@code center}, whole numbers mean the middle
     * of that block.
     */
    private static double coordinate(String token, Double base, boolean center) {
        if (token.startsWith("~")) {
            if (base == null) {
                throw new NumberFormatException(token);
            }
            return token.length() == 1 ? base : base + Double.parseDouble(token.substring(1));
        }
        try {
            double value = Double.parseDouble(token);
            return center && !token.contains(".") ? value + 0.5 : value;
        } catch (NumberFormatException e) {
            throw new NumberFormatException(token);
        }
    }

    private static String format(double value) {
        return String.format(Locale.ROOT, "%.1f", value);
    }

    private static String stateName(Arena arena) {
        if (!arena.enabled()) {
            return "editing";
        }
        Game game = arena.game();
        return game.state() == GameState.PLAYING ? "playing" : game.state() == GameState.STARTING ? "starting"
                : "waiting";
    }

    private static String word(String arg) {
        String lower = arg.toLowerCase(Locale.ROOT);
        return ALIASES.getOrDefault(lower, lower);
    }

    private static boolean isCommandWord(String name) {
        String lower = name.toLowerCase(Locale.ROOT);
        return TOP.contains(lower) || SETTINGS.contains(lower) || ALIASES.containsKey(lower);
    }

    private static String key(CommandSender sender) {
        return sender.getName().toLowerCase(Locale.ROOT);
    }

    // ---- tab completion ----

    @Override
    public List<String> onTabComplete(CommandSender sender, Command command, String alias, String[] args) {
        boolean admin = sender.hasPermission(ProxyMode.ADMIN_PERMISSION);
        List<String> options = new ArrayList<>();
        List<String> arenaNames = plugin.arenas().all().stream().map(Arena::name).toList();
        String first = args.length > 1 ? word(args[0]) : "";
        boolean firstIsArena = args.length > 1 && plugin.arenas().get(args[0]) != null && !isCommandWord(args[0]);
        String setting = firstIsArena && args.length > 2 ? word(args[1]) : first;
        int settingArg = firstIsArena ? args.length - 2 : args.length - 1;
        if (args.length == 1) {
            options.addAll(admin ? TOP : List.of("help", "join", "quit", "list"));
            options.addAll(arenaNames);
            if (admin) {
                options.addAll(SETTINGS);
            }
        } else if (args.length == 2 && Set.of("delete", "edit", "save", "join", "proxy").contains(first)) {
            options.addAll(arenaNames);
        } else if (args.length == 2 && firstIsArena) {
            options.addAll(List.of("join", "quit"));
            if (admin) {
                options.addAll(SETTINGS);
            }
        } else if (args.length == 3 && first.equals("proxy")) {
            options.addAll(List.of("enable", "disable"));
        } else if (admin && args.length == 2 && first.equals("give")) {
            options.addAll(itemIds());
        } else if (admin && args.length == 3 && first.equals("give")) {
            Bukkit.getOnlinePlayers().forEach(player -> options.add(player.getName()));
        } else if (admin && args.length == 2 && first.equals("machine")) {
            options.addAll(List.of("capture", "place"));
        } else if (admin && args.length == 3 && first.equals("machine")) {
            options.addAll(List.of("vending", "gambling"));
        } else if (admin && setting.equals("setpos")) {
            options.add(settingArg == 1 ? "pos1" : "~");
            if (settingArg == 1) {
                options.addAll(List.of("pos2", "~"));
            }
        } else if (admin && setting.equals("setlobby")) {
            options.add("~");
        } else if (admin && setting.equals("wallheight") && settingArg == 2) {
            options.addAll(List.of("closed", "open"));
        } else if (admin && setting.equals("clonemaze") && settingArg == 1) {
            options.addAll(List.of("up", "down"));
        }
        String typed = args[args.length - 1].toLowerCase(Locale.ROOT);
        return options.stream().filter(option -> option.toLowerCase(Locale.ROOT).startsWith(typed)).distinct().toList();
    }
}
