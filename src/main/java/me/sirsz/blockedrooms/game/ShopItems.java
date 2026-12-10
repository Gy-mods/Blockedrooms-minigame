package me.sirsz.blockedrooms.game;

import me.sirsz.blockedrooms.BlockedRooms;
import me.sirsz.blockedrooms.Settings;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.TextDecoration;
import net.kyori.adventure.text.minimessage.tag.resolver.TagResolver;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.PlayerInventory;
import org.bukkit.persistence.PersistentDataType;

import java.util.ArrayList;
import java.util.List;
import java.util.Random;

import static me.sirsz.blockedrooms.Messages.ph;

/**
 * Makes the barrel items (names and descriptions from messages.yml items.*), picks what barrels hold, and puts items
 * into a player's hotbar (the only part of the inventory players use in a game).
 */
public final class ShopItems {

    private final BlockedRooms plugin;
    private final Random random = new Random();

    public ShopItems(BlockedRooms plugin) {
        this.plugin = plugin;
    }

    /** One of {@code item}; it never stacks, so every item takes its own hotbar slot. */
    public ItemStack create(ShopItem item) {
        Settings.PickupSettings settings = plugin.settings().pickups();
        int seconds = switch (item) {
            case CRYSTAL -> settings.crystalSeconds();
            case BACKSHROOM -> settings.backshroomSeconds();
            default -> settings.energySeconds();
        };
        TagResolver[] placeholders = {ph("seconds", seconds), ph("level", roman(settings.crystalLevel())),
                ph("darkness", settings.backshroomDarknessSeconds())};
        ItemStack stack = new ItemStack(item.material());
        stack.editMeta(meta -> {
            meta.itemName(name(item));
            List<Component> lore = new ArrayList<>();
            for (Component line : plugin.messages().lines("items." + item.id() + ".lore", placeholders)) {
                lore.add(line.decorationIfAbsent(TextDecoration.ITALIC, TextDecoration.State.FALSE));
            }
            meta.lore(lore);
            meta.setMaxStackSize(1);
            meta.getPersistentDataContainer().set(ShopItem.TAG, PersistentDataType.STRING, item.id());
        });
        return stack;
    }

    public Component name(ShopItem item) {
        return plugin.messages().get("items." + item.id() + ".name",
                ph("level", roman(plugin.settings().pickups().crystalLevel())));
    }

    /** Puts {@code stack} into the first empty hotbar slot; false if the hotbar is full. */
    public static boolean giveToHotbar(Player player, ItemStack stack) {
        PlayerInventory inventory = player.getInventory();
        for (int slot = 0; slot < 9; slot++) {
            ItemStack there = inventory.getItem(slot);
            if (there == null || there.isEmpty()) {
                inventory.setItem(slot, stack);
                return true;
            }
        }
        return false;
    }

    /** What {@code count} barrels hold: random items, each as often as its weight says. */
    List<ShopItem> pick(int count) {
        Settings.PickupSettings settings = plugin.settings().pickups();
        int total = 0;
        for (ShopItem item : ShopItem.values()) {
            total += settings.offer(item).weight();
        }
        List<ShopItem> picked = new ArrayList<>();
        for (int i = 0; i < count && total > 0; i++) {
            int roll = random.nextInt(total);
            for (ShopItem item : ShopItem.values()) {
                roll -= settings.offer(item).weight();
                if (roll < 0) {
                    picked.add(item);
                    break;
                }
            }
        }
        return picked;
    }

    static String roman(int level) {
        String[] numerals = {"I", "II", "III", "IV", "V", "VI", "VII", "VIII", "IX", "X"};
        return level >= 1 && level <= numerals.length ? numerals[level - 1] : String.valueOf(level);
    }
}
