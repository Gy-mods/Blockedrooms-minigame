package me.sirsz.blockedrooms.sidebar;

import io.papermc.paper.scoreboard.numbers.NumberFormat;
import me.sirsz.blockedrooms.BlockedRooms;
import me.sirsz.blockedrooms.Messages;
import me.sirsz.blockedrooms.arena.Arena;
import me.sirsz.blockedrooms.game.Game;
import me.sirsz.blockedrooms.game.GameState;
import net.kyori.adventure.text.Component;
import org.bukkit.Bukkit;
import org.bukkit.entity.Player;
import org.bukkit.scoreboard.Criteria;
import org.bukkit.scoreboard.DisplaySlot;
import org.bukkit.scoreboard.Objective;
import org.bukkit.scoreboard.Scoreboard;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static me.sirsz.blockedrooms.Messages.ph;

/**
 * The sidebar: the minigame's name with the join/quit commands for players outside a game, the arena, players and
 * countdown in the lobby, and the round and mazeshift countdown in the game. Texts come from messages.yml
 * (sidebar.*).
 */
public final class SidebarManager {

    private final BlockedRooms plugin;
    private final Map<UUID, Board> boards = new HashMap<>();

    public SidebarManager(BlockedRooms plugin) {
        this.plugin = plugin;
    }

    public void refreshAll() {
        for (Player player : Bukkit.getOnlinePlayers()) {
            refresh(player);
        }
    }

    public void refresh(Player player) {
        Messages messages = plugin.messages();
        Arena arena = plugin.arenas().arenaOf(player);
        List<Component> lines;
        if (arena != null) {
            Game game = arena.game();
            if (game.state() == GameState.PLAYING) {
                int shift = game.secondsToShift();
                lines = messages.lines("sidebar.game", ph("arena", arena.name()),
                        ph("players", game.standingCount()), ph("down", game.downCount()),
                        ph("points", game.points(player)),
                        ph("round", game.round()),
                        ph("rounds", plugin.settings().rounds()),
                        ph("shift", String.format("%d:%02d", shift / 60, shift % 60)));
            } else {
                lines = messages.lines("sidebar.lobby", ph("arena", arena.name()),
                        ph("players", game.playerCount()), ph("max", arena.maxPlayers()),
                        ph("min", arena.minPlayers()), ph("status", status(arena)));
            }
        } else if (plugin.settings().sidebarOutsideGames()) {
            lines = messages.lines("sidebar.outside", ph("join", joinCommand()));
        } else {
            remove(player);
            return;
        }
        boards.computeIfAbsent(player.getUniqueId(), id -> new Board())
                .show(player, messages.get("sidebar.title"), lines);
    }

    private Component status(Arena arena) {
        Game game = arena.game();
        if (game.waitingForMaze()) {
            double progress = game.buildProgress();
            return plugin.messages().get("sidebar.status-building",
                    ph("percent", progress < 0 ? 100 : (int) (progress * 100)));
        }
        if (game.state() == GameState.STARTING) {
            return plugin.messages().get("sidebar.status-starting", ph("seconds", game.countdown()));
        }
        return plugin.messages().get("sidebar.status-waiting",
                ph("needed", Math.max(0, arena.minPlayers() - game.playerCount())));
    }

    /** "/brooms join <name>" with the arena's name when exactly one is open. */
    private String joinCommand() {
        Arena only = null;
        int open = 0;
        for (Arena arena : plugin.arenas().all()) {
            if (arena.enabled()) {
                only = arena;
                open++;
            }
        }
        return "/brooms join " + (open == 1 ? only.name() : "<arena>");
    }

    public void remove(Player player) {
        Board board = boards.remove(player.getUniqueId());
        if (board != null && player.isOnline() && player.getScoreboard() == board.scoreboard) {
            player.setScoreboard(Bukkit.getScoreboardManager().getMainScoreboard());
        }
    }

    public void clearAll() {
        for (Player player : Bukkit.getOnlinePlayers()) {
            remove(player);
        }
        boards.clear();
    }

    private static final class Board {

        private final Scoreboard scoreboard;
        private final Objective objective;
        private int shown;

        private Board() {
            scoreboard = Bukkit.getScoreboardManager().getNewScoreboard();
            objective = scoreboard.registerNewObjective("brooms", Criteria.DUMMY, Component.empty());
            objective.setDisplaySlot(DisplaySlot.SIDEBAR);
            objective.numberFormat(NumberFormat.blank());
        }

        private void show(Player player, Component title, List<Component> lines) {
            objective.displayName(title);
            int count = Math.min(lines.size(), 15);
            for (int i = 0; i < count; i++) {
                var score = objective.getScore(entry(i));
                score.setScore(count - i);
                score.customName(lines.get(i));
            }
            for (int i = count; i < shown; i++) {
                scoreboard.resetScores(entry(i));
            }
            shown = count;
            if (player.getScoreboard() != scoreboard) {
                player.setScoreboard(scoreboard);
            }
        }

        /** Entry names never show: each line's text is its custom name. */
        private static String entry(int line) {
            return "line" + line;
        }
    }
}
