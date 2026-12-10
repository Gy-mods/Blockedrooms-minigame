package me.sirsz.blockedrooms.game;

import com.destroystokyo.paper.event.player.PlayerStopSpectatingEntityEvent;
import me.sirsz.blockedrooms.BlockedRooms;
import me.sirsz.blockedrooms.arena.Arena;
import org.bukkit.GameMode;
import org.bukkit.Location;
import org.bukkit.NamespacedKey;
import org.bukkit.attribute.Attribute;
import org.bukkit.attribute.AttributeInstance;
import org.bukkit.attribute.AttributeModifier;
import org.bukkit.entity.Entity;
import org.bukkit.entity.Player;
import org.bukkit.entity.Projectile;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.entity.CreatureSpawnEvent;
import org.bukkit.event.entity.EntityDamageByEntityEvent;
import org.bukkit.event.entity.EntityDamageEvent;
import org.bukkit.event.entity.EntityPickupItemEvent;
import org.bukkit.event.entity.FoodLevelChangeEvent;
import org.bukkit.event.entity.PlayerDeathEvent;
import org.bukkit.event.inventory.InventoryClickEvent;
import org.bukkit.event.inventory.InventoryDragEvent;
import org.bukkit.event.player.PlayerDropItemEvent;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.event.player.PlayerRespawnEvent;
import org.bukkit.event.player.PlayerSwapHandItemsEvent;
import org.bukkit.event.player.PlayerTeleportEvent;
import org.bukkit.inventory.EquipmentSlotGroup;
import org.bukkit.potion.PotionEffect;

import java.util.EnumSet;
import java.util.Set;

/**
 * Rules for players in a lobby or game: adventure mode, no hunger, no fall damage, no jumping, game health (half a
 * heart by default); the lobby has no damage at all, and in the game anything that would kill you takes you out
 * instead. The inventory is locked: items stay in their hotbar slots, nothing goes to the off hand, no dropping or
 * picking up. Also: no natural mob spawns inside maze areas.
 */
public final class PlayerRules implements Listener {

    private static final NamespacedKey NO_JUMP = new NamespacedKey("brooms", "no_jump");
    private static final NamespacedKey HEALTH = new NamespacedKey("brooms", "health");
    private static final Set<CreatureSpawnEvent.SpawnReason> BLOCKED_SPAWNS = EnumSet.of(
            CreatureSpawnEvent.SpawnReason.NATURAL, CreatureSpawnEvent.SpawnReason.JOCKEY,
            CreatureSpawnEvent.SpawnReason.MOUNT, CreatureSpawnEvent.SpawnReason.PATROL,
            CreatureSpawnEvent.SpawnReason.RAID, CreatureSpawnEvent.SpawnReason.REINFORCEMENTS,
            CreatureSpawnEvent.SpawnReason.TRAP, CreatureSpawnEvent.SpawnReason.VILLAGE_INVASION);

    private final BlockedRooms plugin;

    public PlayerRules(BlockedRooms plugin) {
        this.plugin = plugin;
    }

    /** Fresh start for joining: everything they had is in the snapshot by now. */
    public static void prepare(Player player, double health) {
        player.setGameMode(GameMode.ADVENTURE);
        player.getInventory().clear();
        for (PotionEffect effect : player.getActivePotionEffects()) {
            player.removePotionEffect(effect.getType());
        }
        player.setFoodLevel(20);
        player.setSaturation(20);
        player.setExhaustion(0);
        player.setFireTicks(0);
        player.setFallDistance(0);
        player.setLevel(0);
        player.setExp(0);
        player.setFlying(false);
        player.setAllowFlight(false);
        blockJumping(player);
        AttributeInstance maxHealth = player.getAttribute(Attribute.MAX_HEALTH);
        if (maxHealth != null) {
            maxHealth.removeModifier(HEALTH);
            double change = health - maxHealth.getValue();
            if (change < 0) {
                // Transient like the jump one: never saved with the player
                maxHealth.addTransientModifier(new AttributeModifier(HEALTH, change,
                        AttributeModifier.Operation.ADD_NUMBER, EquipmentSlotGroup.ANY));
            }
            player.setHealth(maxHealth.getValue());
        }
    }

    private static void blockJumping(Player player) {
        AttributeInstance jump = player.getAttribute(Attribute.JUMP_STRENGTH);
        if (jump != null && jump.getModifier(NO_JUMP) == null) {
            // x (1 - 1) = 0
            jump.addTransientModifier(new AttributeModifier(NO_JUMP, -1, AttributeModifier.Operation.MULTIPLY_SCALAR_1,
                    EquipmentSlotGroup.ANY));
        }
    }

    /** Undo what {@link #prepare} added that the snapshot doesn't cover. */
    public static void release(Player player) {
        AttributeInstance jump = player.getAttribute(Attribute.JUMP_STRENGTH);
        if (jump != null && jump.getModifier(NO_JUMP) != null) {
            jump.removeModifier(NO_JUMP);
        }
        AttributeInstance maxHealth = player.getAttribute(Attribute.MAX_HEALTH);
        if (maxHealth != null && maxHealth.getModifier(HEALTH) != null) {
            maxHealth.removeModifier(HEALTH);
        }
    }

    @EventHandler(priority = EventPriority.LOWEST)
    public void onJoin(PlayerJoinEvent event) {
        Player player = event.getPlayer();
        // Left during a game that never got to give their things back (crash, restart)
        release(player);
        plugin.snapshots().restore(player);
        plugin.sidebars().refresh(player);
    }

    @EventHandler
    public void onQuit(PlayerQuitEvent event) {
        Player player = event.getPlayer();
        Arena arena = plugin.arenas().arenaOf(player);
        if (arena != null) {
            arena.game().quit(player, QuitReason.DISCONNECT);
        }
        plugin.sidebars().remove(player);
    }

    @EventHandler(ignoreCancelled = true)
    public void onFood(FoodLevelChangeEvent event) {
        if (event.getEntity() instanceof Player player && plugin.arenas().arenaOf(player) != null
                && event.getFoodLevel() < player.getFoodLevel()) {
            event.setCancelled(true);
        }
    }

    @EventHandler(ignoreCancelled = true)
    public void onDamage(EntityDamageEvent event) {
        if (!(event.getEntity() instanceof Player player)) {
            return;
        }
        Arena arena = plugin.arenas().arenaOf(player);
        if (arena == null) {
            return;
        }
        if (arena.game().state() != GameState.PLAYING) {
            event.setCancelled(true);
            if (event.getCause() == EntityDamageEvent.DamageCause.VOID) {
                Location lobby = arena.lobby();
                if (lobby != null) {
                    player.teleport(lobby);
                }
            }
            return;
        }
        if (event.getCause() == EntityDamageEvent.DamageCause.FALL) {
            event.setCancelled(true);
        } else if (!plugin.settings().pvp() && event instanceof EntityDamageByEntityEvent byEntity
                && isPlayerAttack(byEntity)) {
            event.setCancelled(true);
        }
    }

    /** Damage that would kill a player in the game puts them down instead (no death screen). */
    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void onLethalDamage(EntityDamageEvent event) {
        if (!(event.getEntity() instanceof Player player) || event.getFinalDamage() < player.getHealth()) {
            return;
        }
        Arena arena = plugin.arenas().arenaOf(player);
        if (arena != null && arena.game().state() == GameState.PLAYING) {
            event.setCancelled(true);
            Entity damager = event instanceof EntityDamageByEntityEvent byEntity ? byEntity.getDamager() : null;
            MonsterKind by = damager == null ? null : Monsters.kindOf(damager);
            arena.game().catchPlayer(player, by, by == null ? null : damager);
        }
    }

    /** Died anyway (/kill and such): respawn right away, then down where they died (in the lobby: out). */
    @EventHandler
    public void onDeath(PlayerDeathEvent event) {
        Player player = event.getPlayer();
        Arena arena = plugin.arenas().arenaOf(player);
        if (arena == null) {
            return;
        }
        event.getDrops().clear();
        event.setDroppedExp(0);
        Location diedAt = player.getLocation();
        plugin.getServer().getScheduler().runTask(plugin, () -> {
            if (!player.isOnline()) {
                return;
            }
            if (player.isDead()) {
                player.spigot().respawn();
            }
            if (plugin.arenas().arenaOf(player) == arena) {
                if (arena.game().state() == GameState.PLAYING) {
                    player.teleport(diedAt);
                    arena.game().down(player, null);
                } else {
                    arena.game().quit(player, QuitReason.COMMAND);
                }
            }
        });
    }

    /** Down players watch their own body: no leaving it (sneak) or teleporting away (spectator menu). */
    @EventHandler(ignoreCancelled = true)
    public void onStopSpectating(PlayerStopSpectatingEntityEvent event) {
        if (isDown(event.getPlayer())) {
            event.setCancelled(true);
        }
    }

    @EventHandler(ignoreCancelled = true)
    public void onSpectatorTeleport(PlayerTeleportEvent event) {
        if (event.getCause() == PlayerTeleportEvent.TeleportCause.SPECTATE && isDown(event.getPlayer())) {
            event.setCancelled(true);
        }
    }

    private boolean isDown(Player player) {
        Arena arena = plugin.arenas().arenaOf(player);
        return arena != null && arena.game().isDown(player);
    }

    @EventHandler
    public void onRespawn(PlayerRespawnEvent event) {
        Player player = event.getPlayer();
        if (plugin.arenas().arenaOf(player) != null) {
            // A respawned player has fresh attributes
            plugin.getServer().getScheduler().runTask(plugin, () -> {
                if (player.isOnline() && plugin.arenas().arenaOf(player) != null) {
                    blockJumping(player);
                }
            });
        }
    }

    // ---- the inventory is locked: items live in the hotbar, nothing moves, nothing goes to the off hand ----

    @EventHandler(ignoreCancelled = true)
    public void onInventoryClick(InventoryClickEvent event) {
        if (event.getWhoClicked() instanceof Player player && plugin.arenas().arenaOf(player) != null) {
            event.setCancelled(true);
        }
    }

    @EventHandler(ignoreCancelled = true)
    public void onInventoryDrag(InventoryDragEvent event) {
        if (event.getWhoClicked() instanceof Player player && plugin.arenas().arenaOf(player) != null) {
            event.setCancelled(true);
        }
    }

    @EventHandler(ignoreCancelled = true)
    public void onSwapHands(PlayerSwapHandItemsEvent event) {
        if (plugin.arenas().arenaOf(event.getPlayer()) != null) {
            event.setCancelled(true);
        }
    }

    @EventHandler(ignoreCancelled = true)
    public void onDrop(PlayerDropItemEvent event) {
        if (plugin.arenas().arenaOf(event.getPlayer()) != null) {
            event.setCancelled(true);
        }
    }

    @EventHandler(ignoreCancelled = true)
    public void onPickup(EntityPickupItemEvent event) {
        if (event.getEntity() instanceof Player player && plugin.arenas().arenaOf(player) != null) {
            event.setCancelled(true);
        }
    }

    private static boolean isPlayerAttack(EntityDamageByEntityEvent event) {
        if (event.getDamager() instanceof Player) {
            return true;
        }
        return event.getDamager() instanceof Projectile projectile && projectile.getShooter() instanceof Player;
    }

    @EventHandler(ignoreCancelled = true)
    public void onSpawn(CreatureSpawnEvent event) {
        if (!BLOCKED_SPAWNS.contains(event.getSpawnReason())) {
            return;
        }
        Location at = event.getLocation();
        for (Arena arena : plugin.arenas().all()) {
            if (arena.inMazeArea(at.getWorld(), at.getBlockX(), at.getBlockY(), at.getBlockZ())) {
                event.setCancelled(true);
                return;
            }
        }
    }
}
