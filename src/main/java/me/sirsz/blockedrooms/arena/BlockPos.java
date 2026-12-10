package me.sirsz.blockedrooms.arena;

import org.bukkit.configuration.ConfigurationSection;

public record BlockPos(int x, int y, int z) {

    public void save(ConfigurationSection section, String key) {
        section.set(key, x + "," + y + "," + z);
    }

    public static BlockPos load(ConfigurationSection section, String key) {
        String value = section.getString(key);
        if (value == null) {
            return null;
        }
        String[] parts = value.split(",");
        try {
            return new BlockPos(Integer.parseInt(parts[0].trim()), Integer.parseInt(parts[1].trim()),
                    Integer.parseInt(parts[2].trim()));
        } catch (RuntimeException e) {
            return null;
        }
    }

    @Override
    public String toString() {
        return x + " " + y + " " + z;
    }
}
