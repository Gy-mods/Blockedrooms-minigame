package me.sirsz.blockedrooms;

import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.minimessage.MiniMessage;
import net.kyori.adventure.text.minimessage.tag.resolver.Placeholder;
import net.kyori.adventure.text.minimessage.tag.resolver.TagResolver;
import org.bukkit.command.CommandSender;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.plugin.java.JavaPlugin;

import java.io.File;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;

/** messages.yml: MiniMessage texts with placeholders. Keys missing from the file fall back to the built-in ones. */
public final class Messages {

    private static final MiniMessage MINI = MiniMessage.miniMessage();

    private final YamlConfiguration yaml;
    private final Component prefix;

    public Messages(JavaPlugin plugin) {
        File file = new File(plugin.getDataFolder(), "messages.yml");
        if (!file.exists()) {
            plugin.saveResource("messages.yml", false);
        }
        yaml = YamlConfiguration.loadConfiguration(file);
        InputStream builtIn = plugin.getResource("messages.yml");
        if (builtIn != null) {
            yaml.setDefaults(YamlConfiguration.loadConfiguration(new InputStreamReader(builtIn, StandardCharsets.UTF_8)));
        }
        prefix = MINI.deserialize(yaml.getString("prefix", ""));
    }

    /** A text placeholder: {@code <name>} in a message becomes {@code value}, taken literally. */
    public static TagResolver ph(String name, Object value) {
        return Placeholder.unparsed(name, String.valueOf(value));
    }

    public static TagResolver ph(String name, Component value) {
        return Placeholder.component(name, value);
    }

    public Component get(String key, TagResolver... placeholders) {
        return MINI.deserialize(yaml.getString(key, key), placeholders);
    }

    public List<Component> lines(String key, TagResolver... placeholders) {
        List<Component> lines = new ArrayList<>();
        for (String line : yaml.getStringList(key)) {
            lines.add(MINI.deserialize(line, placeholders));
        }
        return lines;
    }

    public void send(CommandSender to, String key, TagResolver... placeholders) {
        to.sendMessage(prefix.append(get(key, placeholders)));
    }

    /** For admin output that isn't in messages.yml. */
    public void sendRaw(CommandSender to, String miniMessage, TagResolver... placeholders) {
        to.sendMessage(MINI.deserialize(miniMessage, placeholders));
    }
}
