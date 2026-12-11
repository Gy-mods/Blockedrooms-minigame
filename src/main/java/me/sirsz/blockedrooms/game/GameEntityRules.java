package me.sirsz.blockedrooms.game;

import io.papermc.paper.event.player.PrePlayerAttackEntityEvent;
import me.sirsz.blockedrooms.BlockedRooms;
import me.sirsz.blockedrooms.arena.Arena;
import org.bukkit.block.Block;
import org.bukkit.entity.Entity;
import org.bukkit.entity.Player;
import org.bukkit.event.Event;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.block.Action;
import org.bukkit.event.entity.EntityCombustEvent;
import org.bukkit.event.entity.EntityDamageEvent;
import org.bukkit.event.entity.EntityTargetEvent;
import org.bukkit.event.entity.EntityTransformEvent;
import org.bukkit.event.player.PlayerArmorStandManipulateEvent;
import org.bukkit.event.player.PlayerInteractEntityEvent;
import org.bukkit.event.player.PlayerInteractEvent;
import org.bukkit.inventory.EquipmentSlot;
import org.bukkit.inventory.ItemStack;

/**
 * The game's own entities and items: monsters can't be hurt (only knocked out by the wooden sword), set on fire,
 * changed or interacted with, and don't pick targets on their own; clicking a barrel (either button) buys what's in
 * it; a revive potion on a down player's body gets them up; the other items work on a right-click.
 */
public final class GameEntityRules implements Listener {

    private final BlockedRooms plugin;

    public GameEntityRules(BlockedRooms plugin) {
        this.plugin = plugin;
    }

    @EventHandler(ignoreCancelled = true)
    public void onDamage(EntityDamageEvent event) {
        if (Monsters.isOurs(event.getEntity()) || isBody(event.getEntity())) {
            event.setCancelled(true);
        }
    }

    /** A down player's body. */
    private static boolean isBody(Entity entity) {
        return entity.getPersistentDataContainer().has(Match.BODY_TAG);
    }

    @EventHandler(ignoreCancelled = true)
    public void onCombust(EntityCombustEvent event) {
        if (Monsters.isOurs(event.getEntity())) {
            event.setCancelled(true);
        }
    }

    @EventHandler(ignoreCancelled = true)
    public void onTarget(EntityTargetEvent event) {
        if (Monsters.isOurs(event.getEntity())) {
            event.setCancelled(true);
        }
    }

    @EventHandler(ignoreCancelled = true)
    public void onTransform(EntityTransformEvent event) {
        if (Monsters.isOurs(event.getEntity())) {
            event.setCancelled(true);
        }
    }

    @EventHandler(ignoreCancelled = true)
    public void onArmorStand(PlayerArmorStandManipulateEvent event) {
        if (Monsters.isOurs(event.getRightClicked())) {
            event.setCancelled(true);
        }
    }

    @EventHandler
    public void onRightClick(PlayerInteractEntityEvent event) {
        Entity entity = event.getRightClicked();
        Game game = gameOf(event.getPlayer());
        // The event comes once per hand
        boolean mainHand = event.getHand() == EquipmentSlot.HAND;
        if (Monsters.isOurs(entity)) {
            event.setCancelled(true);
        } else if (isBody(entity)) {
            event.setCancelled(true);
            if (mainHand && game != null) {
                game.revive(event.getPlayer(), entity);
            }
        } else if (Barrels.isBarrel(entity)) {
            event.setCancelled(true);
            if (mainHand && game != null) {
                game.clickBarrel(event.getPlayer(), entity);
            }
        } else if (isMachinePart(entity)) {
            event.setCancelled(true);
            if (mainHand && game != null && game.isMachineHitbox(entity)) {
                game.clickMachineHitbox(event.getPlayer());
            }
        }
    }

    private static boolean isMachinePart(Entity entity) {
        return entity.getPersistentDataContainer().has(Machines.TAG);
    }

    @EventHandler
    public void onLeftClick(PrePlayerAttackEntityEvent event) {
        Entity attacked = event.getAttacked();
        Game game = gameOf(event.getPlayer());
        if (Barrels.isBarrel(attacked)) {
            event.setCancelled(true);
            if (game != null) {
                game.clickBarrel(event.getPlayer(), attacked);
            }
        } else if (Monsters.isOurs(attacked)) {
            event.setCancelled(true);
            if (game != null) {
                game.slay(event.getPlayer(), attacked);
            }
        } else if (isMachinePart(attacked)) {
            event.setCancelled(true);
            if (game != null && game.isMachineHitbox(attacked)) {
                game.clickMachineHitbox(event.getPlayer());
            }
        }
    }

    /**
     * The machine's blocks only do the machine's thing. The game items work on a right-click (the wooden pickaxe on a
     * left-click too); none of them do their vanilla thing.
     */
    @EventHandler(priority = EventPriority.LOW)
    public void onUse(PlayerInteractEvent event) {
        Player player = event.getPlayer();
        Game game = gameOf(player);
        Block clicked = event.getClickedBlock();
        Action action = event.getAction();
        if (clicked != null && game != null && game.isMachineBlock(clicked)) {
            // No taking a book, swapping shelf items, opening the crafter or flipping a trapdoor
            event.setCancelled(true);
            if (action == Action.RIGHT_CLICK_BLOCK && event.getHand() == EquipmentSlot.HAND) {
                game.clickMachineBlock(player, clicked, event.getClickedPosition(), event.getBlockFace());
            }
            return;
        }
        ShopItem item = ShopItem.of(event.getItem());
        boolean rightClick = action == Action.RIGHT_CLICK_AIR || action == Action.RIGHT_CLICK_BLOCK;
        boolean hammer = action == Action.LEFT_CLICK_BLOCK && item == ShopItem.WOODEN_PICKAXE;
        if (item == null || event.getHand() == null || !rightClick && !hammer) {
            return;
        }
        // No eating the bread, no throwing the pearl, no planting the mushroom or the plate, no digging
        event.setUseItemInHand(Event.Result.DENY);
        if (hammer) {
            event.setCancelled(true);
        }
        if (game != null && game.useItem(player, item, clicked, event.getBlockFace())) {
            ItemStack stack = player.getInventory().getItem(event.getHand());
            player.getInventory().setItem(event.getHand(), stack.subtract());
        }
    }

    private Game gameOf(Player player) {
        Arena arena = plugin.arenas().arenaOf(player);
        return arena == null ? null : arena.game();
    }
}
