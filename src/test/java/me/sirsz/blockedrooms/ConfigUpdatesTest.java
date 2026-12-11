package me.sirsz.blockedrooms;

import org.bukkit.configuration.InvalidConfigurationException;
import org.bukkit.configuration.file.YamlConfiguration;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class ConfigUpdatesTest {

    private static YamlConfiguration load(String resource) throws IOException, InvalidConfigurationException {
        try (InputStream in = ConfigUpdatesTest.class.getResourceAsStream(resource)) {
            YamlConfiguration yaml = new YamlConfiguration();
            yaml.loadFromString(new String(in.readAllBytes(), StandardCharsets.UTF_8));
            return yaml;
        }
    }

    @Test
    void oldConfigGetsTheNewItemsAndDefaults() throws Exception {
        YamlConfiguration config = load("/config-0.5.0.yml");
        config.set("barrels.items.totem.price", 45);
        assertTrue(ConfigUpdates.apply(config, load("/config.yml")));

        assertEquals(0.02, config.getDouble("millet-puffs.big-chance"));
        assertFalse(config.contains("barrels.items.swiftness", true));
        assertEquals(20, config.getInt("barrels.items.crystal.price"));
        assertEquals(2, config.getInt("barrels.items.crystal.level"));
        assertEquals(10, config.getInt("barrels.items.crystal.seconds"));
        assertEquals(50, config.getInt("barrels.items.backshroom.price"));
        assertEquals(6, config.getInt("barrels.items.backshroom.darkness-seconds"));
        assertEquals(45, config.getInt("barrels.items.totem.price"), "own changes stay");
        assertEquals(ConfigUpdates.CURRENT, config.getInt("config-version"));
        assertFalse(config.getComments("barrels.items.backshroom").isEmpty(), "new settings come with comments");
        assertTrue(config.saveToString().contains("Only while you hold it in your hand"), "updated comments");

        assertEquals(20, config.getInt("barrels.items.wooden-pickaxe.price"));
        assertEquals(3, config.getDouble("barrels.items.sus-pressure-plate.radius"));
        assertEquals(3, config.getInt("machines.first-round"));
        assertEquals(6, config.getStringList("machines.vending.blocks").size());
        assertEquals(4, config.getDouble("machines.gambling.outcomes.tnt.radius"));
        assertFalse(config.getComments("machines.gambling.outcomes").isEmpty(), "comments inside new sections too");

        // Once is enough
        assertFalse(ConfigUpdates.apply(config, load("/config.yml")));
    }

    @Test
    void configFrom060GetsTheMachines() throws Exception {
        YamlConfiguration config = load("/config-0.6.0.yml");
        config.set("millet-puffs.big-chance", 0.05);
        assertTrue(ConfigUpdates.apply(config, load("/config.yml")));
        assertEquals(0.05, config.getDouble("millet-puffs.big-chance"), "own changes stay");
        assertEquals(50, config.getInt("barrels.items.backshroom.price"));
        assertEquals(30, config.getInt("barrels.items.sus-pressure-plate.price"));
        assertEquals(10, config.getInt("machines.gambling.price"));
        assertEquals(3, config.getMapList("machines.vending.columns").size());
        assertEquals(ConfigUpdates.CURRENT, config.getInt("config-version"));
    }

    @Test
    void ownBigPuffChanceStays() throws Exception {
        YamlConfiguration config = load("/config-0.5.0.yml");
        config.set("millet-puffs.big-chance", 0.1);
        ConfigUpdates.apply(config, load("/config.yml"));
        assertEquals(0.1, config.getDouble("millet-puffs.big-chance"));
    }

    @Test
    void newConfigNeedsNothing() throws Exception {
        assertFalse(ConfigUpdates.apply(load("/config.yml"), load("/config.yml")));
    }
}
