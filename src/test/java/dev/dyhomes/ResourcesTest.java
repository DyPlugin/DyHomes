package dev.dyhomes;

import dev.dyhomes.lang.Language;
import org.bukkit.configuration.file.YamlConfiguration;
import org.junit.jupiter.api.Test;

import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.*;

/** Message files, plugin.yml and the default config agree with the code. */
class ResourcesTest {
    private static YamlConfiguration resource(String name) {
        var stream = ResourcesTest.class.getClassLoader().getResourceAsStream(name);
        assertNotNull(stream, name);
        return YamlConfiguration.loadConfiguration(new InputStreamReader(stream, StandardCharsets.UTF_8));
    }

    @Test void everyLanguageHasExactlyTheEnglishKeys() {
        Set<String> english = new TreeSet<>(resource("messages_en.yml").getKeys(true));
        for (Language language : Language.values()) {
            Set<String> keys = new TreeSet<>(resource(language.fileName()).getKeys(true));
            assertEquals(english, keys, language.fileName());
        }
    }

    @Test void everyMessageTheCodeSendsExists() throws Exception {
        YamlConfiguration english = resource("messages_en.yml");
        YamlConfiguration config = resource("config.yml");
        Pattern used = Pattern.compile("\"((?:general|homes|warps|spawn|teleport|import|list|help|time|words|commands|value|updates)\\.[a-z.-]+)\"");
        Set<String> missing = new TreeSet<>();
        try (Stream<Path> files = Files.walk(Path.of("src/main/java"))) {
            for (Path file : files.filter(path -> path.toString().endsWith(".java")).toList()) {
                Matcher matcher = used.matcher(Files.readString(file));
                while (matcher.find()) {
                    String key = matcher.group(1);
                    if (key.endsWith("-") || key.endsWith(".")) continue; // Built from a prefix, checked below.
                    if (key.endsWith(".yml") || config.contains(key)) continue; // A file name or a setting.
                    if (!english.contains(key)) missing.add(key + " in " + file.getFileName());
                }
            }
        }
        for (String suffix : Set.of("home", "warp", "spawn")) assertTrue(english.contains("teleport.success-" + suffix));
        for (String reason : Set.of("suffocation", "hazard", "fall", "void")) assertTrue(english.contains("teleport.unsafe-" + reason));
        for (String reason : Set.of("move", "damage")) assertTrue(english.contains("teleport.cancel-" + reason));
        for (String code : Set.of("auto", "en", "tr", "de", "es", "ru")) assertTrue(english.contains("value.language-" + code));
        assertTrue(missing.isEmpty(), "missing messages: " + missing);
    }

    @Test void theDefaultConfigIsValidAndBadValuesAreRejected() {
        YamlConfiguration config = resource("config.yml");
        ConfigValidator.validate(config);
        config.set("homes.default-limit", -1);
        assertThrows(IllegalArgumentException.class, () -> ConfigValidator.validate(config));
        config.set("homes.default-limit", 3);
        config.set("economy.prices.home", -5);
        assertThrows(IllegalArgumentException.class, () -> ConfigValidator.validate(config));
        config.set("economy.prices.home", 0);
        config.set("dyclaim.use-right", "fly");
        assertThrows(IllegalArgumentException.class, () -> ConfigValidator.validate(config));
        config.set("dyclaim.use-right", "teleport");
        config.set("spawn.on-respawn", "yes");
        assertThrows(IllegalArgumentException.class, () -> ConfigValidator.validate(config));
        config.set("spawn.on-respawn", true);
        config.set("language.default", "fr");
        assertThrows(IllegalArgumentException.class, () -> ConfigValidator.validate(config));
    }

    @Test void newSettingsDefaultToTheOldBehaviourAndAreValidated() {
        YamlConfiguration config = resource("config.yml");
        assertFalse(config.getBoolean("spawn.per-world"), "per-world spawns are off");
        assertEquals(0, config.getInt("tpa.request-cooldown"), "no request cooldown");
        for (String[] bad : new String[][]{{"tpa.request-cooldown", "-1"}, {"homes.descriptions.max-length", "0"},
                {"home-sharing.max-per-home", "0"}}) {
            YamlConfiguration staged = resource("config.yml");
            staged.set(bad[0], Integer.parseInt(bad[1]));
            assertThrows(IllegalArgumentException.class, () -> ConfigValidator.validate(staged), bad[0]);
        }
        for (String path : Set.of("homes.rename", "warps.categories", "warps.custom-settings", "tpa.all", "spawn.per-world",
                "home-sharing.enabled", "homes.descriptions.enabled")) {
            YamlConfiguration staged = resource("config.yml");
            assertTrue(staged.isBoolean(path), path);
            staged.set(path, "yes");
            assertThrows(IllegalArgumentException.class, () -> ConfigValidator.validate(staged), path);
        }
    }

    @Test void newCommandsHaveTurkishAliasesAndPermissions() throws Exception {
        YamlConfiguration plugin = resource("plugin.yml");
        Map<String, String> turkish = Map.of("renamehome", "evadidegistir", "homedesc", "evaciklama", "homeinvite", "evdavet",
                "homeuninvite", "evdavetsil", "tpaall", "tpaherkes");
        turkish.forEach((command, alias) -> assertTrue(plugin.getStringList("commands." + command + ".aliases").contains(alias), command));
        // Permission names contain dots, which YamlConfiguration reads as nesting; check the file text instead.
        String text = new String(java.util.Objects.requireNonNull(getClass().getClassLoader().getResourceAsStream("plugin.yml"))
                .readAllBytes(), StandardCharsets.UTF_8);
        for (String permission : Set.of("dyhomes.homeinvite", "dyhomes.tpaall", "dyhomes.spawn.world"))
            assertTrue(text.contains("\n  " + permission + ":"), permission);
        assertEquals("/warplar", resource("messages_tr.yml").getString("commands.warps"));
    }

    @Test void pluginYmlDeclaresEveryCommandAndFolia() {
        YamlConfiguration plugin = resource("plugin.yml");
        assertTrue(plugin.getBoolean("folia-supported"));
        for (String command : Set.of("home", "homes", "sethome", "delhome", "warp", "warps", "setwarp", "delwarp",
                "spawn", "setspawn", "dyhomes")) {
            assertTrue(plugin.isConfigurationSection("commands." + command), command);
        }
        assertTrue(resource("messages_tr.yml").getString("commands.home").equals("/ev")
                && plugin.getStringList("commands.home.aliases").contains("ev"), "the Turkish hint command exists");
    }

    @Test void settingsNewIn130KeepTheOldBehaviourAndAreValidated() {
        YamlConfiguration config = resource("config.yml");
        assertFalse(config.getBoolean("spawn.on-join"), "players stay where they logged out");
        assertFalse(config.getBoolean("spawn.respawn-at-home"), "respawning at the spawn as before");
        assertFalse(config.getBoolean("homes.delete-confirm"), "/delhome deletes at once as before");
        assertEquals(0, config.getInt("combat.block-seconds"), "no combat block");
        assertTrue(config.getStringList("teleport.blocked-worlds").isEmpty());
        assertEquals("auto", config.getString("tpa.enabled"), "EssentialsX keeps its /tpa");
        assertEquals("", config.getString("feedback.sounds.countdown"), "no new sound by default");
        for (String[] bad : new String[][]{{"combat.block-seconds", "-1"}, {"combat.block-seconds", "99999"}}) {
            YamlConfiguration staged = resource("config.yml");
            staged.set(bad[0], Integer.parseInt(bad[1]));
            assertThrows(IllegalArgumentException.class, () -> ConfigValidator.validate(staged), bad[0]);
        }
        for (String path : Set.of("spawn.on-join", "spawn.respawn-at-home", "homes.delete-confirm", "combat.players-only",
                "tpa.auto-accept", "feedback.warmup-action-bar", "feedback.warmup-title", "feedback.particles.enabled")) {
            YamlConfiguration staged = resource("config.yml");
            assertTrue(staged.isBoolean(path), path);
            staged.set(path, "yes");
            assertThrows(IllegalArgumentException.class, () -> ConfigValidator.validate(staged), path);
        }
        YamlConfiguration staged = resource("config.yml");
        staged.set("teleport.blocked-worlds", "arena");
        assertThrows(IllegalArgumentException.class, () -> ConfigValidator.validate(staged));
        staged.set("teleport.blocked-worlds", java.util.List.of("arena"));
        staged.set("feedback.particles.warmup", 5);
        assertThrows(IllegalArgumentException.class, () -> ConfigValidator.validate(staged));
    }

    @Test void tpautoHasATurkishAliasAndNewPermissionsExist() throws Exception {
        YamlConfiguration plugin = resource("plugin.yml");
        assertTrue(plugin.getStringList("commands.tpauto.aliases").contains("tpotomatik"));
        String text = new String(java.util.Objects.requireNonNull(getClass().getClassLoader().getResourceAsStream("plugin.yml"))
                .readAllBytes(), StandardCharsets.UTF_8);
        for (String permission : Set.of("dyhomes.tpauto", "dyhomes.bypass.combat", "dyhomes.bypass.spawn-on-join"))
            assertTrue(text.contains("\n  " + permission + ":"), permission);
        assertEquals("/evsil", resource("messages_tr.yml").getString("commands.delhome"));
        assertEquals("onayla", resource("messages_tr.yml").getString("words.confirm"));
        for (Language language : Language.values()) {
            java.util.List<String> help = resource(language.fileName()).getStringList("help.player");
            assertTrue(help.stream().anyMatch(line -> line.contains("/tpauto") || line.contains("/tpotomatik")), language + " help");
        }
    }
}
