package me.sirsz.blockedrooms.velocity;

import com.google.inject.Inject;
import com.velocitypowered.api.event.PostOrder;
import com.velocitypowered.api.event.Subscribe;
import com.velocitypowered.api.event.connection.DisconnectEvent;
import com.velocitypowered.api.event.connection.PluginMessageEvent;
import com.velocitypowered.api.event.player.ServerConnectedEvent;
import com.velocitypowered.api.event.player.ServerPostConnectEvent;
import com.velocitypowered.api.event.proxy.ProxyInitializeEvent;
import com.velocitypowered.api.proxy.Player;
import com.velocitypowered.api.proxy.ProxyServer;
import com.velocitypowered.api.proxy.ServerConnection;
import com.velocitypowered.api.proxy.messages.MinecraftChannelIdentifier;
import com.velocitypowered.api.proxy.server.RegisteredServer;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import org.slf4j.Logger;

import java.io.ByteArrayInputStream;
import java.io.DataInputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Velocity part of Blocked Rooms (same jar, put it in Velocity's plugins folder too). Remembers which server each
 * player came from, and when a Blocked Rooms game server says a player left a game ("return" on brooms:proxy), sends
 * them back there.
 */
public final class BlockedRoomsVelocity {

    private static final MinecraftChannelIdentifier CHANNEL = MinecraftChannelIdentifier.create("brooms", "proxy");
    private static final MinecraftChannelIdentifier REGISTER = MinecraftChannelIdentifier.from("minecraft:register");

    private final ProxyServer proxy;
    private final Logger logger;
    /** Player -> name of the server they were on before the current one. */
    private final Map<UUID, String> cameFrom = new ConcurrentHashMap<>();

    @Inject
    public BlockedRoomsVelocity(ProxyServer proxy, Logger logger) {
        this.proxy = proxy;
        this.logger = logger;
    }

    @Subscribe
    public void onInitialize(ProxyInitializeEvent event) {
        proxy.getChannelRegistrar().register(CHANNEL);
        logger.info("Blocked Rooms: players who leave a game go back to the server they came from.");
    }

    @Subscribe(order = PostOrder.LAST)
    public void onConnected(ServerConnectedEvent event) {
        UUID id = event.getPlayer().getUniqueId();
        Optional<RegisteredServer> previous = event.getPreviousServer();
        if (previous.isPresent()) {
            cameFrom.put(id, previous.get().getServerInfo().getName());
        } else {
            cameFrom.remove(id);
        }
    }

    @Subscribe
    public void onPostConnect(ServerPostConnectEvent event) {
        // Tell the game server the channel exists: Paper only sends plugin messages on channels the other side
        // registered, and this also lets it know Brooms is on the proxy.
        event.getPlayer().getCurrentServer().ifPresent(server ->
                server.sendPluginMessage(REGISTER, CHANNEL.getId().getBytes(StandardCharsets.UTF_8)));
    }

    @Subscribe
    public void onDisconnect(DisconnectEvent event) {
        cameFrom.remove(event.getPlayer().getUniqueId());
    }

    @Subscribe
    public void onPluginMessage(PluginMessageEvent event) {
        if (!CHANNEL.equals(event.getIdentifier())) {
            return;
        }
        // Never pass these on to the player's client
        event.setResult(PluginMessageEvent.ForwardResult.handled());
        if (!(event.getSource() instanceof ServerConnection connection)) {
            return;
        }
        String command;
        try (DataInputStream in = new DataInputStream(new ByteArrayInputStream(event.getData()))) {
            command = in.readUTF();
        } catch (IOException e) {
            return;
        }
        if ("return".equals(command)) {
            sendBack(connection.getPlayer(), connection.getServerInfo().getName());
        }
    }

    /** To the server the player came from, else the first server of Velocity's "try" list that isn't this one. */
    private void sendBack(Player player, String currentServer) {
        Optional<RegisteredServer> target = Optional.ofNullable(cameFrom.get(player.getUniqueId()))
                .filter(name -> !name.equals(currentServer))
                .flatMap(proxy::getServer);
        if (target.isEmpty()) {
            for (String name : proxy.getConfiguration().getAttemptConnectionOrder()) {
                if (!name.equals(currentServer) && proxy.getServer(name).isPresent()) {
                    target = proxy.getServer(name);
                    break;
                }
            }
        }
        if (target.isPresent()) {
            player.createConnectionRequest(target.get()).fireAndForget();
        } else {
            player.disconnect(Component.text("Thanks for playing!", NamedTextColor.GOLD));
        }
    }
}
