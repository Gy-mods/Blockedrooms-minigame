package me.sirsz.blockedrooms.game;

import org.bukkit.Bukkit;
import org.bukkit.GameMode;
import org.bukkit.Location;
import org.bukkit.World;
import org.bukkit.attribute.Attribute;
import org.bukkit.attribute.AttributeInstance;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;
import org.bukkit.plugin.java.JavaPlugin;
import org.bukkit.potion.PotionEffect;

import java.io.File;
import java.io.IOException;
import java.util.ArrayList;
import java.util.Base64;
import java.util.List;
import java.util.logging.Level;

/**
 * What a player had before joining (place, game mode, inventory, health, XP, effects), saved to
 * snapshots/&lt;uuid&gt;.yml so it comes back on quit, and also after a crash or restart (on their next join).
 */
public final class PlayerSnapshots {

    private final JavaPlugin plugin;
    private final File folder;

    public PlayerSnapshots(JavaPlugin plugin) {
        this.plugin = plugin;
        this.folder = new File(plugin.getDataFolder(), "snapshots");
    }

    public void capture(Player player) {
        YamlConfiguration yaml = new YamlConfiguration();
        Location location = player.getLocation();
        yaml.set("world", location.getWorld().getName());
        yaml.set("x", location.getX());
        yaml.set("y", location.getY());
        yaml.set("z", location.getZ());
        yaml.set("yaw", (double) location.getYaw());
        yaml.set("pitch", (double) location.getPitch());
        yaml.set("game-mode", player.getGameMode().name());
        List<String> items = new ArrayList<>();
        for (ItemStack item : player.getInventory().getContents()) {
            items.add(item == null || item.isEmpty() ? "" : Base64.getEncoder().encodeToString(item.serializeAsBytes()));
        }
        yaml.set("inventory", items);
        yaml.set("health", player.getHealth());
        yaml.set("food", player.getFoodLevel());
        yaml.set("saturation", (double) player.getSaturation());
        yaml.set("level", player.getLevel());
        yaml.set("exp", (double) player.getExp());
        yaml.set("effects", new ArrayList<>(player.getActivePotionEffects()));
        yaml.set("allow-flight", player.getAllowFlight());
        yaml.set("flying", player.isFlying());
        folder.mkdirs();
        try {
            yaml.save(file(player));
        } catch (IOException e) {
            plugin.getLogger().log(Level.SEVERE, "Couldn't save " + player.getName() + "'s inventory backup", e);
        }
    }

    public boolean has(Player player) {
        return file(player).exists();
    }

    /** Gives the player back what they had; false if there was nothing saved. */
    public boolean restore(Player player) {
        File file = file(player);
        if (!file.exists()) {
            return false;
        }
        YamlConfiguration yaml = YamlConfiguration.loadConfiguration(file);
        player.setGameMode(parseGameMode(yaml.getString("game-mode")));
        World world = Bukkit.getWorld(yaml.getString("world", ""));
        Location location = world == null
                ? Bukkit.getWorlds().getFirst().getSpawnLocation()
                : new Location(world, yaml.getDouble("x"), yaml.getDouble("y"), yaml.getDouble("z"),
                        (float) yaml.getDouble("yaw"), (float) yaml.getDouble("pitch"));
        player.teleport(location);

        List<String> items = yaml.getStringList("inventory");
        ItemStack[] contents = new ItemStack[player.getInventory().getSize()];
        for (int i = 0; i < Math.min(items.size(), contents.length); i++) {
            String item = items.get(i);
            if (!item.isEmpty()) {
                try {
                    contents[i] = ItemStack.deserializeBytes(Base64.getDecoder().decode(item));
                } catch (RuntimeException e) {
                    plugin.getLogger().warning("Couldn't restore an item of " + player.getName() + ": " + e);
                }
            }
        }
        player.getInventory().setContents(contents);

        for (PotionEffect effect : player.getActivePotionEffects()) {
            player.removePotionEffect(effect.getType());
        }
        List<?> effects = yaml.getList("effects", List.of());
        for (Object effect : effects) {
            if (effect instanceof PotionEffect potion) {
                player.addPotionEffect(potion);
            }
        }
        AttributeInstance maxHealth = player.getAttribute(Attribute.MAX_HEALTH);
        double max = maxHealth == null ? 20 : maxHealth.getValue();
        player.setHealth(Math.max(0.5, Math.min(max, yaml.getDouble("health", max))));
        player.setFoodLevel(yaml.getInt("food", 20));
        player.setSaturation((float) yaml.getDouble("saturation", 5));
        player.setLevel(yaml.getInt("level"));
        player.setExp((float) yaml.getDouble("exp"));
        player.setAllowFlight(yaml.getBoolean("allow-flight"));
        if (player.getAllowFlight()) {
            player.setFlying(yaml.getBoolean("flying"));
        }
        player.setFallDistance(0);
        if (!file.delete()) {
            plugin.getLogger().warning("Couldn't delete " + file);
        }
        return true;
    }

    private static GameMode parseGameMode(String name) {
        try {
            return GameMode.valueOf(name);
        } catch (RuntimeException e) {
            return GameMode.SURVIVAL;
        }
    }

    private File file(Player player) {
        return new File(folder, player.getUniqueId() + ".yml");
    }
}
