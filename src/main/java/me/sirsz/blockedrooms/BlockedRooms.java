package me.sirsz.blockedrooms;

import me.sirsz.blockedrooms.arena.Arena;
import me.sirsz.blockedrooms.arena.ArenaManager;
import me.sirsz.blockedrooms.command.BroomsCommand;
import me.sirsz.blockedrooms.game.PlayerRules;
import me.sirsz.blockedrooms.game.PlayerSnapshots;
import me.sirsz.blockedrooms.game.QuitReason;
import me.sirsz.blockedrooms.game.ShopItems;
import me.sirsz.blockedrooms.game.GameEntityRules;
import me.sirsz.blockedrooms.maze.ChunkTickets;
import me.sirsz.blockedrooms.maze.MazeBuilder;
import me.sirsz.blockedrooms.proxy.ProxyMode;
import me.sirsz.blockedrooms.sidebar.SidebarManager;
import org.bukkit.command.PluginCommand;
import org.bukkit.entity.Player;
import org.bukkit.plugin.java.JavaPlugin;

/** Blocked Rooms: a Backrooms-style maze minigame (Paper side). */
public final class BlockedRooms extends JavaPlugin {

    private Settings settings;
    private Messages messages;
    private ArenaManager arenas;
    private ChunkTickets chunkTickets;
    private MazeBuilder mazeBuilder;
    private PlayerSnapshots snapshots;
    private SidebarManager sidebars;
    private ProxyMode proxy;
    private ShopItems shopItems;

    @Override
    public void onEnable() {
        saveDefaultConfig();
        if (getConfig().getDefaults() != null && ConfigUpdates.apply(getConfig(), getConfig().getDefaults())) {
            saveConfig();
            getLogger().info("Updated config.yml to config-version " + ConfigUpdates.CURRENT + ".");
        }
        settings = Settings.from(getConfig(), getLogger());
        messages = new Messages(this);
        shopItems = new ShopItems(this);
        chunkTickets = new ChunkTickets(this);
        mazeBuilder = new MazeBuilder(this, chunkTickets, settings.millisPerTick());
        snapshots = new PlayerSnapshots(this);
        sidebars = new SidebarManager(this);
        arenas = new ArenaManager(this);
        arenas.load();
        proxy = new ProxyMode(this);
        proxy.enable();
        getServer().getPluginManager().registerEvents(new PlayerRules(this), this);
        getServer().getPluginManager().registerEvents(new GameEntityRules(this), this);

        BroomsCommand command = new BroomsCommand(this);
        PluginCommand brooms = getCommand("brooms");
        brooms.setExecutor(command);
        brooms.setTabCompleter(command);

        getServer().getScheduler().runTaskTimer(this, () -> {
            for (Arena arena : arenas.all()) {
                arena.game().tickSecond();
            }
            sidebars.refreshAll();
        }, 20, 20);

        // After a /reload: anyone still holding a backup gets it back
        for (Player player : getServer().getOnlinePlayers()) {
            PlayerRules.release(player);
            snapshots.restore(player);
            sidebars.refresh(player);
        }
    }

    @Override
    public void onDisable() {
        if (arenas != null) {
            for (Arena arena : arenas.all()) {
                arena.game().stop(QuitReason.SHUTDOWN);
            }
        }
        if (mazeBuilder != null) {
            mazeBuilder.shutdown();
        }
        if (sidebars != null) {
            sidebars.clearAll();
        }
    }

    /** Reads config.yml again (after an admin command changed it); games started from now on use it. */
    public void reloadSettings() {
        reloadConfig();
        settings = Settings.from(getConfig(), getLogger());
    }

    public Settings settings() {
        return settings;
    }

    public Messages messages() {
        return messages;
    }

    public ArenaManager arenas() {
        return arenas;
    }

    public ChunkTickets chunkTickets() {
        return chunkTickets;
    }

    public MazeBuilder mazeBuilder() {
        return mazeBuilder;
    }

    public PlayerSnapshots snapshots() {
        return snapshots;
    }

    public SidebarManager sidebars() {
        return sidebars;
    }

    public ProxyMode proxy() {
        return proxy;
    }

    public ShopItems shopItems() {
        return shopItems;
    }
}
