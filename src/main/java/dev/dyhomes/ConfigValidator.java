package dev.dyhomes;

import dev.dyhomes.lang.Language;
import org.bukkit.configuration.file.FileConfiguration;

import java.util.Set;

/** Validates a staged configuration before it replaces the running settings. */
final class ConfigValidator {
    private ConfigValidator() {
    }

    static void validate(FileConfiguration config) {
        String language = config.getString("language.default", "auto");
        if (!"auto".equals(language) && !Language.codes().contains(language))
            invalid("language.default", "expected auto or one of " + Language.codes());
        bounded(config, "homes.default-limit", 0, 100000);
        bounded(config, "warmup.seconds", 0, 3600);
        bounded(config, "safety.max-fall", 0, 64);
        bounded(config, "public-homes.max-per-player", 0, 100000);
        for (String kind : Set.of("home", "warp", "spawn", "back", "tpa")) bounded(config, "cooldown." + kind, 0, Integer.MAX_VALUE);
        for (String action : Set.of("home", "warp", "spawn", "sethome", "back", "tpa")) price(config, "economy.prices." + action);
        bounded(config, "tpa.expire-seconds", 10, 3600);
        if (config.contains("tpa.enabled") && !(config.get("tpa.enabled") instanceof Boolean) && !"auto".equals(config.getString("tpa.enabled")))
            invalid("tpa.enabled", "expected auto, true or false");
        bounded(config, "tpa.request-cooldown", 0, 86400);
        bounded(config, "homes.descriptions.max-length", 1, 256);
        bounded(config, "home-sharing.max-per-home", 1, 1000);
        bounded(config, "combat.block-seconds", 0, 3600);
        bounded(config, "teleport.invulnerable-seconds", 0, 60);
        bounded(config, "lists.page-size", 0, 100);
        worldLimits(config);
        for (String path : Set.of("homes.rename", "warps.categories", "warps.custom-settings", "tpa.all", "tpa.auto-accept",
                "homes.delete-confirm", "homes.overwrite-confirm", "back.keep-after-quit", "warps.signs", "combat.players-only", "feedback.warmup-action-bar", "feedback.warmup-title"))
            if (config.contains(path) && !(config.get(path) instanceof Boolean)) invalid(path, "expected true or false");
        for (String path : Set.of("feedback.particles.warmup", "feedback.particles.arrival", "feedback.sounds.countdown"))
            if (config.contains(path) && !(config.get(path) instanceof String)) invalid(path, "expected a name, or '' for none");
        stringList(config, "homes.disabled-worlds");
        stringList(config, "back.disabled-worlds");
        stringList(config, "teleport.blocked-worlds");
        for (String path : Set.of("dyclaim.set-right", "dyclaim.use-right")) {
            if (config.contains(path) && !Set.of("build", "containers", "doors", "trapdoors", "redstone", "entities", "teleport")
                    .contains(config.getString(path, ""))) invalid(path, "expected a DyClaim right such as build or teleport");
        }
        for (String key : config.getKeys(true)) {
            if (key.equals("tpa.enabled")) continue;
            if ((key.endsWith(".enabled") || key.endsWith("-permission") || key.startsWith("spawn.") || key.startsWith("maps.")
                    || key.startsWith("back.on-")
                    || key.endsWith(".check") || key.endsWith("-overrides"))
                    && !config.isConfigurationSection(key) && !(config.get(key) instanceof Boolean)) {
                invalid(key, "expected true or false");
            }
        }
    }

    /** homes.world-limits: a whole number per world name. */
    private static void worldLimits(FileConfiguration config) {
        String path = "homes.world-limits";
        if (!config.contains(path)) return;
        org.bukkit.configuration.ConfigurationSection limits = config.getConfigurationSection(path);
        if (limits == null) invalid(path, "expected world names with a number, for example {world_nether: 1}");
        for (String world : limits.getKeys(true))
            if (!limits.isConfigurationSection(world)) bounded(config, path + "." + world, 0, 100000);
    }

    private static void price(FileConfiguration config, String path) {
        if (!config.contains(path)) return;
        Object value = config.get(path);
        if (!(value instanceof Number number) || !Double.isFinite(number.doubleValue()) || number.doubleValue() < 0)
            invalid(path, "expected a non-negative number");
    }

    private static void bounded(FileConfiguration config, String path, long min, long max) {
        if (!config.contains(path)) return;
        Object value = config.get(path);
        if (!(value instanceof Number number) || !Double.isFinite(number.doubleValue())
                || number.doubleValue() != number.longValue() || number.longValue() < min || number.longValue() > max)
            invalid(path, "expected a whole number between " + min + " and " + max);
    }

    private static void stringList(FileConfiguration config, String path) {
        if (!config.contains(path)) return;
        if (!(config.get(path) instanceof java.util.List<?> values) || values.stream().anyMatch(item -> !(item instanceof String)))
            invalid(path, "expected a list of names");
    }

    private static void invalid(String path, String reason) {
        throw new IllegalArgumentException(path + ": " + reason);
    }
}
