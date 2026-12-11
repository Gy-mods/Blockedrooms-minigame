package me.sirsz.blockedrooms.game;

import me.sirsz.blockedrooms.BlockedRooms;
import me.sirsz.blockedrooms.arena.Arena;
import net.kyori.adventure.text.minimessage.tag.resolver.TagResolver;
import net.kyori.adventure.title.Title;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.Sound;
import org.bukkit.block.Block;
import org.bukkit.block.BlockFace;
import org.bukkit.entity.Entity;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;
import org.bukkit.scheduler.BukkitTask;
import org.bukkit.util.Vector;

import java.time.Duration;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.UUID;

import static me.sirsz.blockedrooms.Messages.ph;

/**
 * One arena's game: players wait in the lobby, a countdown starts once there are enough of them, then the
 * {@link Match} runs. Nobody can join a running game; when the last player is out, the arena resets. New mazes are
 * built whenever someone joins the empty lobby, at most once per cooldown.
 */
public final class Game {

    private static final Title.Times TITLE_TIMES = Title.Times.times(Duration.ofMillis(250), Duration.ofSeconds(3),
            Duration.ofSeconds(1));

    private final BlockedRooms plugin;
    private final Arena arena;
    private final Mazes mazes;
    private final Set<UUID> players = new LinkedHashSet<>();
    private GameState state = GameState.WAITING;
    private int countdown;
    private boolean waitingForMazeAnnounced;
    private Match match;
    /** Everyone is being sent out because all are down. */
    private boolean endingGame;
    private BukkitTask pendingBuild;
    private long lastBuildStart;

    public Game(BlockedRooms plugin, Arena arena) {
        this.plugin = plugin;
        this.arena = arena;
        this.mazes = new Mazes(plugin, arena);
    }

    public JoinResult join(Player player) {
        if (plugin.arenas().arenaOf(player) != null) {
            return JoinResult.ALREADY_PLAYING;
        }
        Location lobby = arena.lobby();
        if (!arena.enabled() || lobby == null) {
            return JoinResult.DISABLED;
        }
        if (state == GameState.PLAYING) {
            return JoinResult.RUNNING;
        }
        if (players.size() >= arena.maxPlayers()) {
            return JoinResult.FULL;
        }
        boolean wasEmpty = players.isEmpty();
        plugin.snapshots().capture(player);
        players.add(player.getUniqueId());
        plugin.arenas().track(player, arena);
        PlayerRules.prepare(player, plugin.settings().health());
        player.teleportAsync(lobby);
        broadcast("joined", ph("player", player.getName()), ph("players", players.size()),
                ph("max", arena.maxPlayers()));
        if (wasEmpty) {
            requestMazes();
        }
        updateCountdown();
        plugin.sidebars().refresh(player);
        return JoinResult.JOINED;
    }

    public void quit(Player player, QuitReason reason) {
        if (!players.remove(player.getUniqueId())) {
            return;
        }
        plugin.arenas().untrack(player);
        if (match != null) {
            match.forget(player);
        }
        PlayerRules.release(player);
        plugin.snapshots().restore(player);
        if (reason == QuitReason.COMMAND || reason == QuitReason.DISCONNECT) {
            broadcast("left", ph("player", player.getName()), ph("players", players.size()),
                    ph("max", arena.maxPlayers()));
        }
        if (state == GameState.PLAYING) {
            if (players.isEmpty()) {
                reset();
            } else if (match != null && !match.over() && match.standing().isEmpty()) {
                // The last one standing left: the ones still here are all down
                gameOver();
            }
        } else {
            updateCountdown();
        }
        if (reason != QuitReason.DISCONNECT) {
            plugin.sidebars().refresh(player);
        }
        if (reason.sendsBack()) {
            plugin.proxy().afterQuit(player, arena);
        }
    }

    /**
     * Caught by a monster ({@code by}), or died some other way (null): the player is down. Once everyone is down the
     * game is over and they all leave.
     */
    public void down(Player player, MonsterKind by) {
        downBy(player, by == null ? "died" : "caught-by-" + by.name().toLowerCase(Locale.ROOT).replace('_', '-'));
    }

    /** Down, announced with the message {@code message} (messages.yml). */
    void downBy(Player player, String message) {
        if (state != GameState.PLAYING || match == null || match.over() || !players.contains(player.getUniqueId())
                || match.isDown(player)) {
            return;
        }
        match.down(player);
        int standing = match.standing().size();
        broadcast(message, ph("player", player.getName()), ph("players", standing));
        player.showTitle(Title.title(plugin.messages().get("down-title"),
                plugin.messages().get("down-subtitle", ph("round", match.round()),
                        ph("rounds", plugin.settings().rounds())), TITLE_TIMES));
        player.playSound(player, Sound.ENTITY_SKELETON_DEATH, 1, 0.6f);
        if (standing == 0) {
            gameOver();
        }
    }

    /** Everyone is down: the game ends and they all leave. */
    private void gameOver() {
        if (endingGame) {
            return;
        }
        endingGame = true;
        try {
            broadcast("everyone-down");
            for (Player player : onlinePlayers()) {
                quit(player, QuitReason.ELIMINATED);
            }
        } finally {
            endingGame = false;
        }
    }

    /** Everyone out, builds stopped (edit, delete, plugin stop). */
    public void stop(QuitReason reason) {
        for (UUID id : new ArrayList<>(players)) {
            Player player = Bukkit.getPlayer(id);
            if (player != null) {
                quit(player, reason);
            }
        }
        players.clear();
        cancelPendingBuild();
        reset();
    }

    /** Once a second: lobby countdown, or the match's timers. */
    public void tickSecond() {
        if (state == GameState.PLAYING) {
            if (match != null) {
                match.tickSecond();
            }
            return;
        }
        if (state != GameState.STARTING) {
            return;
        }
        if (countdown > 0) {
            countdown--;
            if (countdown > 0 && (countdown % 10 == 0 || countdown <= 5)) {
                broadcast("countdown", ph("seconds", countdown));
                for (Player player : onlinePlayers()) {
                    player.playSound(player, Sound.BLOCK_NOTE_BLOCK_HAT, 1, 1);
                }
            }
        }
        for (Player player : onlinePlayers()) {
            player.setLevel(countdown);
        }
        if (countdown == 0) {
            if (mazes.bothReady()) {
                start();
            } else if (!waitingForMazeAnnounced) {
                waitingForMazeAnnounced = true;
                broadcast("waiting-for-maze");
            }
        }
    }

    private void updateCountdown() {
        if (state == GameState.WAITING && players.size() >= arena.minPlayers()) {
            state = GameState.STARTING;
            countdown = plugin.settings().countdownSeconds();
            waitingForMazeAnnounced = false;
            broadcast("countdown-started", ph("seconds", countdown));
        } else if (state == GameState.STARTING && players.size() < arena.minPlayers()) {
            state = GameState.WAITING;
            countdown = 0;
            broadcast("countdown-stopped");
            for (Player player : onlinePlayers()) {
                player.setLevel(0);
            }
        }
    }

    private void start() {
        state = GameState.PLAYING;
        match = new Match(plugin, this, arena, mazes);
        match.start(onlinePlayers());
    }

    /** Back to an empty lobby; the next player who joins gets new mazes. */
    private void reset() {
        if (match != null) {
            match.stop();
            match = null;
        }
        mazes.cancel();
        mazes.markAllUsed();
        state = GameState.WAITING;
        countdown = 0;
    }

    /** Someone joined the empty lobby: build new mazes now, or as soon as the cooldown allows. */
    private void requestMazes() {
        mazes.markAllUsed();
        if (mazes.building() || pendingBuild != null) {
            // New mazes are already on their way and nobody has played in them
            return;
        }
        long wait = cooldownLeftMillis();
        if (wait <= 0) {
            buildMazes(null);
            return;
        }
        pendingBuild = Bukkit.getScheduler().runTaskLater(plugin, () -> {
            pendingBuild = null;
            if (!players.isEmpty() && state != GameState.PLAYING) {
                buildMazes(null);
            }
        }, Math.max(1, (wait + 49) / 50));
    }

    /**
     * Builds both mazes now, for looking at them while editing. Returns 0, or the seconds left of the cooldown
     * (nothing built then).
     */
    public int buildNow(Runnable whenBuilt) {
        long wait = cooldownLeftMillis();
        if (wait > 0) {
            return (int) Math.ceil(wait / 1000.0);
        }
        cancelPendingBuild();
        buildMazes(whenBuilt);
        return 0;
    }

    private void buildMazes(Runnable whenBuilt) {
        lastBuildStart = System.currentTimeMillis();
        mazes.buildBoth(whenBuilt);
    }

    private void cancelPendingBuild() {
        if (pendingBuild != null) {
            pendingBuild.cancel();
            pendingBuild = null;
        }
        mazes.cancel();
    }

    private long cooldownLeftMillis() {
        if (lastBuildStart == 0) {
            return 0;
        }
        return lastBuildStart + plugin.settings().mazeCooldownSeconds() * 1000L - System.currentTimeMillis();
    }

    private void broadcast(String key, TagResolver... placeholders) {
        for (Player player : onlinePlayers()) {
            plugin.messages().send(player, key, placeholders);
        }
    }

    public List<Player> onlinePlayers() {
        List<Player> online = new ArrayList<>();
        for (UUID id : players) {
            Player player = Bukkit.getPlayer(id);
            if (player != null) {
                online.add(player);
            }
        }
        return online;
    }

    public int playerCount() {
        return players.size();
    }

    public GameState state() {
        return state;
    }

    public int countdown() {
        return countdown;
    }

    /** Whether the countdown is over but the mazes aren't built yet. */
    public boolean waitingForMaze() {
        return state == GameState.STARTING && countdown == 0 && !mazes.bothReady();
    }

    /** 0..1 while mazes are being built, else -1. */
    public double buildProgress() {
        return mazes.progress();
    }

    /** Current round (1-based) while playing, else 0. */
    public int round() {
        return match == null ? 0 : match.round();
    }

    /** Seconds to the next mazeshift (or the end, in the last round) while playing. */
    public int secondsToShift() {
        return match == null ? 0 : match.secondsLeft();
    }

    /** Players in the game who aren't down. */
    public int standingCount() {
        return match == null ? players.size() : match.standing().size();
    }

    public int downCount() {
        return match == null ? 0 : match.downCount();
    }

    public boolean isDown(Player player) {
        return match != null && match.isDown(player);
    }

    String arenaName() {
        return arena.name();
    }

    /** Millet puff points the player has in this game. */
    public int points(Player player) {
        return match == null ? 0 : match.points(player);
    }

    /** The player clicked a barrel. */
    public void clickBarrel(Player player, Entity barrel) {
        if (standingInGame(player)) {
            match.clickBarrel(player, barrel);
        }
    }

    /**
     * Something other than a monster's touch would take the player out (PlayerRules): nothing happens while they're
     * protected (backshroom, just saved or revived), a totem in their hand may save them ({@code monster}, if one did
     * it, is knocked out then); otherwise they're down.
     */
    public void catchPlayer(Player player, MonsterKind by, Entity monster) {
        if (standingInGame(player) && (match.isProtected(player) || match.saveWithTotem(player, monster))) {
            return;
        }
        down(player, by);
    }

    /**
     * A click with a game item ({@code block}: the block clicked, null in the air; {@code face}: its side); returns
     * whether it was used up.
     */
    public boolean useItem(Player player, ShopItem item, Block block, BlockFace face) {
        if (!standingInGame(player)) {
            return false;
        }
        switch (item) {
            case CRYSTAL -> match.crystal(player);
            case ENERGY_SHOT -> match.energize(player);
            case TELEPORTER -> match.teleportRandomly(player);
            case BACKSHROOM -> match.backshroom(player);
            case WOODEN_PICKAXE -> {
                return match.smashWall(player, block);
            }
            case SUS_PRESSURE_PLATE -> {
                return match.placeMine(player, block, face);
            }
            default -> {
                return false;
            }
        }
        return true;
    }

    /** Is this block part of this game's machine (then vanilla doesn't get to use it)? */
    public boolean isMachineBlock(Block block) {
        return match != null && match.isMachineBlock(block);
    }

    public boolean isMachineHitbox(Entity entity) {
        return match != null && match.isMachineHitbox(entity);
    }

    /** A right-click on the machine's block {@code block} ({@code at}: where on it, {@code face}: which side). */
    public void clickMachineBlock(Player player, Block block, Vector at, BlockFace face) {
        if (standingInGame(player)) {
            match.clickMachineBlock(player, block, at, face);
        }
    }

    public void clickMachineHitbox(Player player) {
        if (standingInGame(player)) {
            match.clickMachineHitbox(player);
        }
    }

    /** {@code reviver} clicked a down player's body holding a revive potion. */
    public void revive(Player reviver, Entity bodyPart) {
        if (!standingInGame(reviver)) {
            return;
        }
        ItemStack held = reviver.getInventory().getItemInMainHand();
        if (ShopItem.of(held) != ShopItem.REVIVE) {
            plugin.messages().send(reviver, "revive-needs-potion");
            return;
        }
        Player revived = match.revive(reviver, bodyPart);
        if (revived == null) {
            return;
        }
        reviver.getInventory().setItemInMainHand(held.subtract());
        broadcast("revived", ph("player", revived.getName()), ph("reviver", reviver.getName()));
        revived.showTitle(Title.title(plugin.messages().get("revived-title"),
                plugin.messages().get("revived-subtitle", ph("reviver", reviver.getName())), TITLE_TIMES));
    }

    /** A hit on a monster: with the wooden sword it's knocked out (and the sword breaks). */
    public boolean slay(Player player, Entity monster) {
        return standingInGame(player)
                && ShopItem.of(player.getInventory().getItemInMainHand()) == ShopItem.WOODEN_SWORD
                && match.slay(player, monster);
    }

    private boolean standingInGame(Player player) {
        return state == GameState.PLAYING && match != null && !match.over()
                && players.contains(player.getUniqueId()) && !match.isDown(player);
    }
}
