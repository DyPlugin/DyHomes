package dev.dyhomes.lang;

import dev.dyhomes.DyHomes;
import dev.dyhomes.storage.PlayerDataStore;
import dev.dyhomes.util.Colors;
import org.bukkit.command.CommandSender;
import org.bukkit.configuration.file.FileConfiguration;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.entity.Player;

import java.io.File;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

public class MessageService {

    private final DyHomes plugin;
    private final PlayerDataStore playerDataStore;
    // Replaced as a whole on reload: on Folia, messages are read on many threads while a reload runs on another.
    private volatile Map<Language, FileConfiguration> messages = Map.of();
    private volatile Map<Language, FileConfiguration> bundledMessages = Map.of();
    // Settings read on every message, cached on reload instead of being looked up in config.yml each time.
    private volatile String defaultSetting = "auto";
    private volatile boolean savePlayerChoice = true;
    private volatile boolean usePlayerLocale = true;
    private volatile String prefix = "&7[&6DyHomes&7]";
    /**
     * Message texts by language and path after the fallbacks below, filled on first use and cleared on reload, so a
     * message needs one map lookup instead of up to four YAML lookups.
     */
    private volatile Map<Language, Map<String, String>> texts = new java.util.concurrent.ConcurrentHashMap<>();

    public MessageService(DyHomes plugin, PlayerDataStore playerDataStore) {
        this.plugin = plugin;
        this.playerDataStore = playerDataStore;
        reload();
    }

    public void reload() {
        defaultSetting = plugin.getConfig().getString("language.default", "auto");
        savePlayerChoice = plugin.getConfig().getBoolean("language.save-player-choice", true);
        usePlayerLocale = plugin.getConfig().getBoolean("language.use-player-locale", true);
        prefix = plugin.getConfig().getString("prefix", "&7[&6DyHomes&7]");
        Map<Language, FileConfiguration> loaded = new HashMap<>();
        Map<Language, FileConfiguration> bundled = new HashMap<>();
        for (Language language : Language.values()) {
            loaded.put(language, YamlConfiguration.loadConfiguration(new File(plugin.getDataFolder(), language.fileName())));
            bundled.put(language, bundled(language.fileName()));
        }
        messages = Map.copyOf(loaded);
        bundledMessages = Map.copyOf(bundled);
        // Set last: a thread that sees the new cache also sees the new files.
        texts = new java.util.concurrent.ConcurrentHashMap<>();
    }

    public Language language(CommandSender sender) {
        String defaultSetting = this.defaultSetting;
        Language fallback = Language.fromCode(defaultSetting, Language.EN);
        if (!"auto".equalsIgnoreCase(defaultSetting)) {
            return fallback;
        }
        if (sender instanceof Player player) {
            String saved = playerDataStore.getLanguage(player.getUniqueId());
            if (savePlayerChoice
                    && saved != null && !"auto".equalsIgnoreCase(saved)) {
                return Language.fromCode(saved, fallback);
            }
            if (usePlayerLocale) {
                // The client locale (for example de_de) picks a bundled language; others fall back to English.
                String locale = player.getLocale();
                if (locale != null && locale.length() >= 2) {
                    return Language.fromCode(locale.substring(0, 2).toLowerCase(Locale.ROOT), Language.EN);
                }
                return Language.EN;
            }
        }
        return fallback;
    }

    public String get(CommandSender sender, String path) {
        return get(sender, path, Map.of());
    }

    public String get(CommandSender sender, String path, Map<String, String> placeholders) {
        Language language = language(sender);
        String text = texts.computeIfAbsent(language, key -> new java.util.concurrent.ConcurrentHashMap<>())
                .computeIfAbsent(path, key -> text(language, key));
        return Colors.color(apply(text, escaped(placeholders)));
    }

    /** The text of a message: the server's file, then the bundled file, then English; the path itself if none has it. */
    private String text(Language language, String path) {
        Map<Language, FileConfiguration> messages = this.messages, bundledMessages = this.bundledMessages;
        FileConfiguration file = messages.getOrDefault(language, messages.get(Language.EN));
        String text = file.getString(path);
        if (text == null) {
            FileConfiguration bundled = bundledMessages.getOrDefault(language, bundledMessages.get(Language.EN));
            text = bundled.getString(path);
        }
        if (text == null) {
            text = messages.get(Language.EN).getString(path, path);
        }
        if (text == null || text.equals(path)) {
            text = bundledMessages.get(Language.EN).getString(path, path);
        }
        return text == null ? path : text;
    }

    /** Placeholder values are data (names, numbers, typed input); their MiniMessage tags are never applied. */
    private static Map<String, String> escaped(Map<String, String> placeholders) {
        if (placeholders.isEmpty()) return placeholders;
        Map<String, String> out = new HashMap<>();
        placeholders.forEach((key, value) -> out.put(key, Colors.escapeTags(value)));
        return out;
    }

    public List<String> getList(CommandSender sender, String path) {
        Language language = language(sender);
        Map<Language, FileConfiguration> messages = this.messages, bundledMessages = this.bundledMessages;
        FileConfiguration file = messages.getOrDefault(language, messages.get(Language.EN));
        List<String> list = file.getStringList(path);
        if (list.isEmpty()) {
            FileConfiguration bundled = bundledMessages.getOrDefault(language, bundledMessages.get(Language.EN));
            list = bundled.getStringList(path);
        }
        if (list.isEmpty()) {
            list = messages.get(Language.EN).getStringList(path);
        }
        if (list.isEmpty()) {
            list = bundledMessages.get(Language.EN).getStringList(path);
        }
        return list.stream()
                .map(line -> Colors.color(apply(line, Map.of())))
                .toList();
    }

    public void send(CommandSender sender, String path) {
        send(sender, path, Map.of());
    }

    public void send(CommandSender sender, String path, Map<String, String> placeholders) {
        sender.sendMessage(get(sender, path, placeholders));
    }

    public Map<String, String> basePlaceholders() {
        return Map.of("{prefix}", prefix);
    }

    /** Replaces {prefix} and the given placeholders; a given {prefix} wins over the configured one. */
    public String apply(String text, Map<String, String> placeholders) {
        String result = text;
        if (!placeholders.containsKey("{prefix}") && result.contains("{prefix}")) result = result.replace("{prefix}", prefix);
        for (Map.Entry<String, String> entry : placeholders.entrySet()) {
            result = result.replace(entry.getKey(), entry.getValue());
        }
        return result;
    }

    private FileConfiguration bundled(String fileName) {
        InputStream inputStream = plugin.getResource(fileName);
        if (inputStream == null) {
            return new YamlConfiguration();
        }
        return YamlConfiguration.loadConfiguration(new InputStreamReader(inputStream, StandardCharsets.UTF_8));
    }
}
