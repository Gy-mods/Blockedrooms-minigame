package me.sirsz.blockedrooms.arena;

import me.sirsz.blockedrooms.BlockedRooms;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.entity.Player;

import java.io.File;
import java.io.IOException;
import java.util.Collection;
import java.util.HashMap;
import java.util.Map;
import java.util.TreeMap;
import java.util.UUID;
import java.util.logging.Level;

/** All arenas (one file each in arenas/) and which arena each player is in. */
public final class ArenaManager {

    private final BlockedRooms plugin;
    private final File folder;
    private final Map<String, Arena> arenas = new TreeMap<>(String.CASE_INSENSITIVE_ORDER);
    private final Map<UUID, Arena> players = new HashMap<>();

    public ArenaManager(BlockedRooms plugin) {
        this.plugin = plugin;
        this.folder = new File(plugin.getDataFolder(), "arenas");
    }

    public void load() {
        File[] files = folder.listFiles((dir, file) -> file.endsWith(".yml"));
        if (files == null) {
            return;
        }
        for (File file : files) {
            String name = file.getName().substring(0, file.getName().length() - 4);
            Arena arena = new Arena(plugin, name);
            arena.load(YamlConfiguration.loadConfiguration(file));
            if (arena.enabled() && !arena.missing().isEmpty()) {
                plugin.getLogger().warning("Arena " + name + " can't open: missing " + arena.missing());
            }
            arenas.put(name, arena);
        }
        plugin.getLogger().info("Loaded " + arenas.size() + " arena(s).");
    }

    public void save(Arena arena) {
        folder.mkdirs();
        try {
            arena.toYaml().save(new File(folder, arena.name() + ".yml"));
        } catch (IOException e) {
            plugin.getLogger().log(Level.SEVERE, "Couldn't save arena " + arena.name(), e);
        }
    }

    public Arena create(String name) {
        Arena arena = new Arena(plugin, name);
        arenas.put(name, arena);
        save(arena);
        return arena;
    }

    public void delete(Arena arena) {
        arenas.remove(arena.name());
        File file = new File(folder, arena.name() + ".yml");
        if (file.exists() && !file.delete()) {
            plugin.getLogger().warning("Couldn't delete " + file);
        }
    }

    public Arena get(String name) {
        return name == null ? null : arenas.get(name);
    }

    public Collection<Arena> all() {
        return arenas.values();
    }

    /** The arena whose lobby or game the player is in, or null. */
    public Arena arenaOf(Player player) {
        return players.get(player.getUniqueId());
    }

    public void track(Player player, Arena arena) {
        players.put(player.getUniqueId(), arena);
    }

    public void untrack(Player player) {
        players.remove(player.getUniqueId());
    }
}
