package me.sirsz.blockedrooms.game;

import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.inventory.ItemStack;
import org.bukkit.persistence.PersistentDataType;

/** What a barrel can hold. The id is the key in config.yml (barrels.items) and messages.yml (items). */
public enum ShopItem {
    CRYSTAL("crystal", Material.SUGAR, 20, 3),
    ENERGY_SHOT("energy-shot", Material.BREAD, 20, 3),
    TELEPORTER("teleporter", Material.ENDER_PEARL, 30, 2),
    REVIVE("revive", Material.GHAST_TEAR, 30, 2),
    TOTEM("totem", Material.TOTEM_OF_UNDYING, 40, 1),
    WOODEN_SWORD("wooden-sword", Material.WOODEN_SWORD, 40, 1),
    BACKSHROOM("backshroom", Material.BROWN_MUSHROOM, 50, 1);

    /** Marks the game's items (value: the id), so a plain bread or totem never counts. */
    static final NamespacedKey TAG = new NamespacedKey("brooms", "item");

    private final String id;
    private final Material material;
    private final int defaultPrice;
    private final int defaultWeight;

    ShopItem(String id, Material material, int defaultPrice, int defaultWeight) {
        this.id = id;
        this.material = material;
        this.defaultPrice = defaultPrice;
        this.defaultWeight = defaultWeight;
    }

    public String id() {
        return id;
    }

    public Material material() {
        return material;
    }

    public int defaultPrice() {
        return defaultPrice;
    }

    public int defaultWeight() {
        return defaultWeight;
    }

    /** The game item this stack is, or null. */
    static ShopItem of(ItemStack stack) {
        if (stack == null || stack.isEmpty() || !stack.hasItemMeta()) {
            return null;
        }
        String id = stack.getItemMeta().getPersistentDataContainer().get(TAG, PersistentDataType.STRING);
        for (ShopItem item : values()) {
            if (item.id.equals(id)) {
                return item;
            }
        }
        return null;
    }
}
