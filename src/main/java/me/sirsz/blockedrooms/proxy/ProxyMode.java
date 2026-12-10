package me.sirsz.blockedrooms.proxy;

import me.sirsz.blockedrooms.BlockedRooms;
import me.sirsz.blockedrooms.arena.Arena;
import me.sirsz.blockedrooms.game.JoinResult;
import org.bukkit.Bukkit;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.player.PlayerJoinEvent;

import java.io.ByteArrayOutputStream;
import java.io.DataOutputStream;
import java.io.IOException;

import static me.sirsz.blockedrooms.Messages.ph;

/**
 * This server as a Velocity backend for one arena: players who connect go straight into its lobby (admins don't),
 * and players who quit go back to the server they came from. The way back needs Blocked Rooms on Velocity too, which
 * registers {@link #CHANNEL} with this server; without it players go to proxy.fallback-server, or are kicked.
 */
public final class ProxyMode implements Listener {

    public static final String ADMIN_PERMISSION = "brooms.admin";
    public static final String CHANNEL = "brooms:proxy";
    /** Velocity understands BungeeCord's plugin messages (bungee-plugin-message-channel in velocity.toml). */
    private static final String BUNGEE_CHANNEL = "BungeeCord";
    /** Velocity registers the channels a moment after the player arrives. */
    private static final long JOIN_DELAY_TICKS = 10;
    private static final int SEND_ATTEMPTS = 6;

    private final BlockedRooms plugin;

    public ProxyMode(BlockedRooms plugin) {
        this.plugin = plugin;
    }

    public void enable() {
        plugin.getServer().getMessenger().registerOutgoingPluginChannel(plugin, CHANNEL);
        plugin.getServer().getMessenger().registerOutgoingPluginChannel(plugin, BUNGEE_CHANNEL);
        plugin.getServer().getPluginManager().registerEvents(this, plugin);
        String arena = arenaName();
        if (!arena.isEmpty()) {
            plugin.getLogger().info("Proxy mode: players who connect go into arena '" + arena + "'.");
        }
    }

    /** The arena in proxy mode, or "" when proxy mode is off. */
    public String arenaName() {
        return plugin.getConfig().getString("proxy.arena", "");
    }

    public boolean isProxyArena(Arena arena) {
        return arena.name().equalsIgnoreCase(arenaName());
    }

    /** Turns proxy mode on for {@code arena}, or off with null. */
    public void setArena(Arena arena) {
        plugin.getConfig().set("proxy.arena", arena == null ? "" : arena.name());
        plugin.saveConfig();
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void onJoin(PlayerJoinEvent event) {
        Player player = event.getPlayer();
        if (arenaName().isEmpty() || isAdmin(player)) {
            return;
        }
        Bukkit.getScheduler().runTaskLater(plugin, () -> joinArena(player), JOIN_DELAY_TICKS);
    }

    private void joinArena(Player player) {
        if (!player.isOnline() || plugin.arenas().arenaOf(player) != null) {
            return;
        }
        Arena arena = plugin.arenas().get(arenaName());
        JoinResult result = arena == null ? JoinResult.DISABLED : arena.game().join(player);
        switch (result) {
            case JOINED, ALREADY_PLAYING -> {
            }
            case RUNNING -> sendBack(player, "proxy-game-running");
            case FULL -> sendBack(player, "join-full");
            case DISABLED -> sendBack(player, "proxy-unavailable");
        }
    }

    /** A player used /brooms quit: in proxy mode, back to where they came from. */
    public void afterQuit(Player player, Arena arena) {
        if (plugin.isEnabled() && isProxyArena(arena) && !isAdmin(player)) {
            sendBack(player, null);
        }
    }

    private void sendBack(Player player, String messageKey) {
        if (messageKey != null) {
            plugin.messages().send(player, messageKey, ph("arena", arenaName()));
        }
        attemptSendBack(player, 1);
    }

    private void attemptSendBack(Player player, int attempt) {
        if (!player.isOnline()) {
            return;
        }
        if (player.getListeningPluginChannels().contains(CHANNEL)) {
            player.sendPluginMessage(plugin, CHANNEL, message("return"));
            return;
        }
        if (attempt < SEND_ATTEMPTS) {
            // Velocity may not have registered the channel yet
            Bukkit.getScheduler().runTaskLater(plugin, () -> attemptSendBack(player, attempt + 1), 10);
            return;
        }
        String fallback = plugin.getConfig().getString("proxy.fallback-server", "");
        if (!fallback.isEmpty()) {
            player.sendPluginMessage(plugin, BUNGEE_CHANNEL, message("Connect", fallback));
        } else {
            player.kick(plugin.messages().get("proxy-kick"));
        }
    }

    private static byte[] message(String... parts) {
        ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        try (DataOutputStream out = new DataOutputStream(bytes)) {
            for (String part : parts) {
                out.writeUTF(part);
            }
        } catch (IOException e) {
            throw new IllegalStateException(e);
        }
        return bytes.toByteArray();
    }

    public static boolean isAdmin(Player player) {
        return player.hasPermission(ADMIN_PERMISSION);
    }
}
