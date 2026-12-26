package dev.dyhomes.teleport;

import dev.dyhomes.DyHomes;
import dev.dyhomes.api.event.DyHomesTeleportEvent;
import dev.dyhomes.claim.ClaimAccess;
import dev.dyhomes.economy.EconomyService;
import dev.dyhomes.lang.MessageService;
import dev.dyhomes.rank.RankRules;
import dev.dyhomes.scheduler.Scheduler;
import org.bukkit.Location;
import org.bukkit.Particle;
import org.bukkit.command.CommandSender;
import org.bukkit.configuration.file.FileConfiguration;
import org.bukkit.entity.Player;

import java.util.HashMap;
import java.util.HashSet;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentHashMap;

/**
 * The teleport flow shared by homes, warps and spawn: blocked worlds, combat, cooldown, price, DyClaim access,
 * destination safety, the cancellable API event, warmup (with an optional countdown in the action bar or title),
 * payment, the teleport itself and the optional protection after arriving. A new request replaces a pending one.
 * Settings are cached by {@link #reload()}.
 */
public class TeleportService {
    private final DyHomes plugin;
    private final MessageService messages;
    private final EconomyService economy;
    private final ClaimAccess claims;
    private final Scheduler scheduler;
    private final RankRules ranks;
    private final Map<UUID, Pending> pending = new ConcurrentHashMap<>();
    /** When each kind of teleport is usable again per player, indexed by {@link TeleportKind#ordinal()}. */
    private final Map<UUID, long[]> cooldowns = new ConcurrentHashMap<>();
    /** When each player's combat tag ends (combat.block-seconds). */
    private final Map<UUID, Long> combat = new ConcurrentHashMap<>();
    /** When each player's protection after a teleport ends (teleport.invulnerable-seconds). */
    private final Map<UUID, Long> arrivals = new ConcurrentHashMap<>();
    private volatile Settings settings;

    /** Settings read on every teleport and every countdown second, cached instead of read from config.yml each time. */
    record Settings(int warmupSeconds, boolean safety, int maxFall, boolean sounds, Map<String, String> soundNames, float volume,
                    float pitch, boolean actionBar, boolean title, boolean particles, Particle warmupParticle, Particle arrivalParticle,
                    int combatSeconds, Set<String> blockedWorlds, int[] cooldowns, int invulnerableSeconds) {
        /** True when the warmup shows something every second, so it runs as a one-second countdown. */
        boolean countdown() {
            return actionBar || title || warmupParticle != null || sounds && !soundNames.getOrDefault("countdown", "").isEmpty();
        }
    }

    public TeleportService(DyHomes plugin, MessageService messages, EconomyService economy, ClaimAccess claims,
                           Scheduler scheduler, RankRules ranks) {
        this.plugin = plugin;
        this.messages = messages;
        this.economy = economy;
        this.claims = claims;
        this.scheduler = scheduler;
        this.ranks = ranks;
        reload();
    }

    /** Reads the teleport settings again; called on start and on /dyhomes reload. */
    public void reload() {
        FileConfiguration config = plugin.getConfig();
        Map<String, String> sounds = new HashMap<>();
        for (String event : new String[]{"warmup", "countdown", "success", "failed", "cancel"}) {
            String name = config.getString("feedback.sounds." + event, "");
            sounds.put(event, name == null ? "" : name.trim().toLowerCase(Locale.ROOT));
        }
        boolean particles = config.getBoolean("feedback.particles.enabled", false);
        Set<String> blocked = new HashSet<>();
        for (String world : config.getStringList("teleport.blocked-worlds")) blocked.add(world.toLowerCase(Locale.ROOT));
        int[] cooldownSeconds = new int[TeleportKind.values().length];
        for (TeleportKind kind : TeleportKind.values()) cooldownSeconds[kind.ordinal()] = Math.max(0, config.getInt("cooldown." + kind.key(), 0));
        settings = new Settings(Math.max(0, config.getInt("warmup.seconds", 3)), config.getBoolean("safety.enabled", true),
                Math.max(0, config.getInt("safety.max-fall", 3)), config.getBoolean("feedback.sounds.enabled", true), Map.copyOf(sounds),
                (float) config.getDouble("feedback.sounds.volume", 1.0), (float) config.getDouble("feedback.sounds.pitch", 1.0),
                config.getBoolean("feedback.warmup-action-bar", false), config.getBoolean("feedback.warmup-title", false), particles,
                particles ? configuredParticle(config, "feedback.particles.warmup") : null,
                particles ? configuredParticle(config, "feedback.particles.arrival") : null,
                Math.max(0, config.getInt("combat.block-seconds", 0)), Set.copyOf(blocked), cooldownSeconds,
                Math.max(0, config.getInt("teleport.invulnerable-seconds", 0)));
        if (settings.invulnerableSeconds() == 0) arrivals.clear();
    }

    private Particle configuredParticle(FileConfiguration config, String path) {
        String name = config.getString(path, "");
        Particle particle = particle(name);
        if (particle == null && name != null && !name.isBlank())
            plugin.getLogger().warning(path + ": no particle named '" + name + "' on this server; none is shown.");
        if (particle != null && particle.getDataType() != Void.class) {
            plugin.getLogger().warning(path + ": the particle '" + name + "' needs a colour, block or other data on this server; none is shown.");
            return null;
        }
        return particle;
    }

    /**
     * Names Minecraft 1.20.5 gave to particles that Bukkit called differently before, and the old names. Either one
     * works on every server, so a config.yml keeps working after a Minecraft update.
     */
    private static final Map<String, String> RENAMED_PARTICLES = renamedParticles("POOF", "EXPLOSION_NORMAL", "EXPLOSION", "EXPLOSION_LARGE",
            "EXPLOSION_EMITTER", "EXPLOSION_HUGE", "FIREWORK", "FIREWORKS_SPARK", "BUBBLE", "WATER_BUBBLE", "SPLASH", "WATER_SPLASH",
            "FISHING", "WATER_WAKE", "UNDERWATER", "SUSPENDED", "ENCHANTED_HIT", "CRIT_MAGIC", "SMOKE", "SMOKE_NORMAL",
            "LARGE_SMOKE", "SMOKE_LARGE", "WITCH", "SPELL_WITCH", "DRIPPING_WATER", "DRIP_WATER", "DRIPPING_LAVA", "DRIP_LAVA",
            "ANGRY_VILLAGER", "VILLAGER_ANGRY", "HAPPY_VILLAGER", "VILLAGER_HAPPY", "MYCELIUM", "TOWN_AURA",
            "ENCHANT", "ENCHANTMENT_TABLE", "ITEM_SLIME", "SLIME", "RAIN", "WATER_DROP", "ELDER_GUARDIAN", "MOB_APPEARANCE",
            "TOTEM_OF_UNDYING", "TOTEM");

    private static Map<String, String> renamedParticles(String... pairs) {
        Map<String, String> names = new HashMap<>();
        for (int i = 0; i < pairs.length; i += 2) {
            names.put(pairs[i], pairs[i + 1]);
            names.put(pairs[i + 1], pairs[i]);
        }
        return Map.copyOf(names);
    }

    /** A particle by name (portal, reverse_portal...), or null for none or an unknown name. */
    static Particle particle(String name) {
        if (name == null || name.isBlank()) return null;
        String constant = name.trim().toUpperCase(Locale.ROOT);
        if (constant.startsWith("MINECRAFT:")) constant = constant.substring("MINECRAFT:".length());
        Particle particle = constant(constant);
        String other = RENAMED_PARTICLES.get(constant);
        return particle == null && other != null ? constant(other) : particle;
    }

    private static Particle constant(String name) {
        try {
            return Particle.valueOf(name);
        } catch (RuntimeException | LinkageError unknown) {
            return null;
        }
    }

    Settings settings() {
        return settings;
    }

    /**
     * Starts a teleport. {@code name} is the home or warp name shown in messages (null for spawn);
     * {@code forceCommand} is the command that skips the safety check, shown when the destination is unsafe.
     */
    public void request(Player player, TeleportKind kind, String name, Location destination, String forceCommand, boolean force) {
        request(player, kind, name, destination, forceCommand, force, kind == TeleportKind.HOME ? player.getUniqueId() : null);
    }

    /**
     * Like {@link #request(Player, TeleportKind, String, Location, String, boolean)}, with DyClaim access checked for
     * {@code claimOwner}: the player for their own homes, the owner for a public home, null for no check.
     */
    public void request(Player player, TeleportKind kind, String name, Location destination, String forceCommand, boolean force,
                        UUID claimOwner) {
        request(player, kind, name, destination, forceCommand, force, claimOwner, null);
    }

    /**
     * Like {@link #request(Player, TeleportKind, String, Location, String, boolean, UUID)}; {@code price}, when not
     * null, replaces the configured price of the kind (a warp with its own price).
     */
    public void request(Player player, TeleportKind kind, String name, Location destination, String forceCommand, boolean force,
                        UUID claimOwner, Double price) {
        cancelSilently(player);
        Settings settings = this.settings;
        Map<String, String> values = values(name);
        if (destination == null || destination.getWorld() == null) {
            messages.send(player, "teleport.world-missing", values);
            return;
        }
        if (heldBack(player, values)) return;
        long remaining = cooldownRemaining(player, kind);
        if (remaining > 0) {
            values.put("{time}", formatTime(player, remaining));
            messages.send(player, "teleport.cooldown", values);
            return;
        }
        double cost = price == null ? economy.price(player, kind.action()) : economy.price(player, price.doubleValue());
        if (cost > 0 && !economy.has(player, cost)) {
            values.put("{cost}", economy.format(cost));
            messages.send(player, "teleport.not-enough-money", values);
            return;
        }
        if (claimOwner != null) {
            ClaimAccess.Result access = claimOwner.equals(player.getUniqueId()) ? claims.canUse(player, destination)
                    : claims.canUseAs(claimOwner, player, destination);
            if (access == ClaimAccess.Result.DENIED) {
                messages.send(player, "teleport.claim-denied", values);
                return;
            }
            if (access == ClaimAccess.Result.UNAVAILABLE) {
                messages.send(player, "teleport.claim-unavailable", values);
                return;
            }
        }
        Pending request = new Pending(kind, name, destination.clone(), cost);
        pending.put(player.getUniqueId(), request);
        if (force || !settings.safety()) {
            begin(player, request);
            return;
        }
        int maxFall = settings.maxFall();
        scheduler.loadChunk(destination)
                .thenCompose(loaded -> scheduler.supplyAt(destination, () -> SafetyCheck.check(destination, maxFall)))
                .whenComplete((result, failure) -> scheduler.run(player, () -> {
                    if (pending.get(player.getUniqueId()) != request) return;
                    if (failure != null) {
                        plugin.getLogger().warning("Destination check failed: " + failure);
                        pending.remove(player.getUniqueId(), request);
                        messages.send(player, "teleport.failed", values);
                        return;
                    }
                    if (result != SafetyCheck.Result.SAFE) {
                        pending.remove(player.getUniqueId(), request);
                        messages.send(player, "teleport.unsafe-" + result.name().toLowerCase(Locale.ROOT), values);
                        if (forceCommand != null) {
                            values.put("{command}", forceCommand);
                            messages.send(player, "teleport.unsafe-hint", values);
                        }
                        return;
                    }
                    begin(player, request);
                }));
    }

    /** True (and tells the player) while they stand in a blocked world or are in combat. */
    private boolean heldBack(Player player, Map<String, String> values) {
        Settings settings = this.settings;
        if (!settings.blockedWorlds().isEmpty() && player.getWorld() != null
                && settings.blockedWorlds().contains(player.getWorld().getName().toLowerCase(Locale.ROOT))
                && !player.hasPermission("dyhomes.bypass.worlds")) {
            messages.send(player, "teleport.world-blocked", values);
            return true;
        }
        long fighting = combatRemaining(player);
        if (fighting <= 0) return false;
        values.put("{time}", formatTime(player, fighting));
        messages.send(player, "teleport.combat", values);
        return true;
    }

    /**
     * Whether a player can arrive at the location, or true when safety.enabled is off. Reads blocks, so it must run on
     * the thread that owns the location.
     */
    public boolean safe(Location destination) {
        Settings settings = this.settings;
        return !settings.safety() || SafetyCheck.check(destination, settings.maxFall()) == SafetyCheck.Result.SAFE;
    }

    /** {@link #safe(Location)} from any thread: loads the chunk and reads the blocks where the server allows it. */
    public CompletableFuture<Boolean> checkSafe(Location destination) {
        if (!settings.safety()) return CompletableFuture.completedFuture(true);
        return scheduler.loadChunk(destination).thenCompose(loaded -> scheduler.supplyAt(destination, () -> safe(destination)));
    }

    /** Teleports without warmup, cooldown, price or checks; used for the spawn on joining and respawning. */
    public CompletableFuture<Boolean> teleportNow(Player player, Location destination) {
        return scheduler.teleport(player, destination);
    }

    private void begin(Player player, Pending request) {
        if (!player.isOnline()) {
            pending.remove(player.getUniqueId(), request);
            return;
        }
        DyHomesTeleportEvent event = new DyHomesTeleportEvent(player, request.kind, request.name, request.destination);
        plugin.getServer().getPluginManager().callEvent(event);
        if (event.isCancelled()) {
            pending.remove(player.getUniqueId(), request);
            return;
        }
        Settings settings = this.settings;
        int seconds = settings.warmupSeconds() == 0 || player.hasPermission("dyhomes.bypass.warmup") ? 0 : settings.warmupSeconds();
        if (seconds == 0) {
            execute(player, request);
            return;
        }
        request.start = player.getLocation().clone();
        Map<String, String> values = values(request.name);
        values.put("{seconds}", String.valueOf(seconds));
        messages.send(player, "teleport.warmup", values);
        sound(player, "warmup");
        if (settings.countdown()) {
            countdown(player, request, seconds, true);
            return;
        }
        request.task = scheduler.runLater(player, () -> {
            if (pending.get(player.getUniqueId()) == request) execute(player, request);
        }, seconds * 20L);
    }

    /** One second of the warmup: shows the seconds left, then waits a second on the player's own thread. */
    private void countdown(Player player, Pending request, int remaining, boolean first) {
        Settings settings = this.settings;
        Map<String, String> values = values(request.name);
        values.put("{seconds}", String.valueOf(remaining));
        if (settings.actionBar()) actionBar(player, messages.get(player, "teleport.warmup-action-bar", values));
        if (settings.title()) {
            try {
                player.sendTitle(messages.get(player, "teleport.warmup-title", values), messages.get(player, "teleport.warmup-subtitle", values),
                        first ? 5 : 0, 25, 5);
            } catch (RuntimeException | LinkageError ignored) {
                // Titles are decoration only.
            }
        }
        if (!first) sound(player, "countdown");
        particles(player, settings.warmupParticle(), 12);
        request.task = scheduler.runLater(player, () -> {
            if (pending.get(player.getUniqueId()) != request) return;
            if (remaining <= 1) execute(player, request);
            else countdown(player, request, remaining - 1, false);
        }, 20L);
    }

    /** Clears the countdown in the action bar and title after the warmup ends. */
    private void clearCountdown(Player player) {
        Settings settings = this.settings;
        if (settings.actionBar()) actionBar(player, "");
        if (settings.title()) {
            try {
                player.resetTitle();
            } catch (RuntimeException | LinkageError ignored) {
                // Titles are decoration only.
            }
        }
    }

    private static void actionBar(Player player, String text) {
        try {
            player.spigot().sendMessage(net.md_5.bungee.api.ChatMessageType.ACTION_BAR,
                    net.md_5.bungee.api.chat.TextComponent.fromLegacyText(text));
        } catch (RuntimeException | LinkageError noActionBar) {
            // CraftBukkit without Spigot has no action bar; the chat messages still tell the player.
        }
    }

    /** A small cloud of particles around the player, seen by everyone nearby; on the player's own thread. */
    private static void particles(Player player, Particle particle, int count) {
        if (particle == null) return;
        try {
            player.getWorld().spawnParticle(particle, player.getLocation().add(0, 1, 0), count, 0.4, 0.7, 0.4, 0.02);
        } catch (RuntimeException | LinkageError ignored) {
            // A particle that needs extra data, or an unknown one, is skipped.
        }
    }

    private void execute(Player player, Pending request) {
        if (!pending.remove(player.getUniqueId(), request) || !player.isOnline()) return;
        Map<String, String> values = values(request.name);
        if (request.start != null) {
            clearCountdown(player);
            // A fight may have started during the warmup, for example when the waiting player hit someone.
            if (heldBack(player, values)) return;
        }
        EconomyService.Withdrawal payment = economy.withdraw(player, request.price);
        if (payment == null) {
            values.put("{cost}", economy.format(request.price));
            messages.send(player, "teleport.not-enough-money", values);
            return;
        }
        Location from = player.getLocation().clone();
        scheduler.teleport(player, request.destination).whenComplete((success, failure) -> scheduler.run(player, () -> {
            if (failure != null || !Boolean.TRUE.equals(success)) {
                payment.refund();
                messages.send(player, "teleport.failed", values);
                sound(player, "failed");
                return;
            }
            // Folia fires no PlayerTeleportEvent for asynchronous teleports, so /back learns about our own here too.
            if (plugin.back() != null) plugin.back().teleported(player, from, request.destination);
            startCooldown(player, request.kind);
            messages.send(player, "teleport.success-" + request.kind.key(), values);
            if (payment.amount() > 0) {
                values.put("{cost}", economy.format(payment.amount()));
                messages.send(player, "teleport.charged", values);
            }
            sound(player, "success");
            particles(player, settings.arrivalParticle(), 30);
            protect(player);
        }, () -> {
            // The player left before the result could be handled; money for a teleport that failed still goes back.
            if (failure != null || !Boolean.TRUE.equals(success)) payment.refund();
        }));
    }

    /** teleport.invulnerable-seconds: the player takes no damage for a while after arriving, until they attack. */
    private void protect(Player player) {
        int seconds = settings.invulnerableSeconds();
        if (seconds <= 0) return;
        arrivals.put(player.getUniqueId(), System.currentTimeMillis() + seconds * 1000L);
        messages.send(player, "teleport.protected", Map.of("{seconds}", String.valueOf(seconds)));
    }

    /** True while any player is protected after a teleport; lets the damage listener return at once otherwise. */
    public boolean anyProtected() {
        return !arrivals.isEmpty();
    }

    /** True while the player takes no damage after a teleport. */
    public boolean isProtected(Player player) {
        Long until = arrivals.get(player.getUniqueId());
        if (until == null) return false;
        if (until > System.currentTimeMillis()) return true;
        arrivals.remove(player.getUniqueId(), until);
        return false;
    }

    /** Ends the protection of a player who attacks, and tells them. */
    public void endProtection(Player player) {
        if (!isProtected(player)) return;
        arrivals.remove(player.getUniqueId());
        messages.send(player, "teleport.protection-ended");
    }

    /** Forgets a player who left. */
    public void forget(Player player) {
        cancelSilently(player);
        arrivals.remove(player.getUniqueId());
    }

    public boolean hasPending(Player player) {
        return pendingStart(player) != null;
    }

    /** Where the player stood when their warmup began, or null when no warmup is running. One map lookup. */
    public Location pendingStart(Player player) {
        if (pending.isEmpty()) return null;
        Pending request = pending.get(player.getUniqueId());
        return request == null ? null : request.start;
    }

    /** True while any player has a teleport in progress; lets the move listener return at once otherwise. */
    public boolean anyPending() {
        return !pending.isEmpty();
    }

    /** Cancels a warmup and tells the player why ("move" or "damage"). */
    public void cancel(Player player, String reason) {
        Pending request = pending.remove(player.getUniqueId());
        if (request == null) return;
        if (request.task != null) request.task.cancel();
        if (request.start != null) clearCountdown(player);
        messages.send(player, "teleport.cancel-" + reason, values(request.name));
        sound(player, "cancel");
    }

    public void cancelSilently(Player player) {
        Pending request = pending.remove(player.getUniqueId());
        if (request != null && request.task != null) request.task.cancel();
    }

    public void cancelAll() {
        pending.values().forEach(request -> { if (request.task != null) request.task.cancel(); });
        pending.clear();
    }

    public long cooldownRemaining(Player player, TeleportKind kind) {
        if (cooldowns.isEmpty()) return 0L;
        long[] until = cooldowns.get(player.getUniqueId());
        if (until == null) return 0L;
        long remaining = Math.max(0L, (until[kind.ordinal()] - System.currentTimeMillis() + 999L) / 1000L);
        return remaining == 0 || player.hasPermission("dyhomes.bypass.cooldown") ? 0L : remaining;
    }

    private void startCooldown(Player player, TeleportKind kind) {
        int seconds = ranks.cooldownSeconds(player, settings.cooldowns()[kind.ordinal()]);
        if (seconds <= 0) return;
        long now = System.currentTimeMillis();
        if (cooldowns.size() > 512) cooldowns.values().removeIf(until -> expired(until, now)); // Players long gone.
        cooldowns.computeIfAbsent(player.getUniqueId(), id -> new long[TeleportKind.values().length])[kind.ordinal()] = now + seconds * 1000L;
    }

    private static boolean expired(long[] until, long now) {
        for (long time : until) if (time > now) return false;
        return true;
    }

    public void clearCooldowns() {
        cooldowns.clear();
    }

    /**
     * Marks a player as fighting for combat.block-seconds: until then their teleports are refused. Does nothing
     * when the setting is 0.
     */
    public void tagCombat(Player player) {
        int seconds = settings.combatSeconds();
        if (seconds <= 0) return;
        long now = System.currentTimeMillis();
        if (combat.size() > 256) combat.values().removeIf(until -> until <= now);
        combat.put(player.getUniqueId(), now + seconds * 1000L);
    }

    /** Seconds until the player's combat tag ends; 0 when they are not fighting or have dyhomes.bypass.combat. */
    public long combatRemaining(Player player) {
        if (combat.isEmpty()) return 0L;
        Long until = combat.get(player.getUniqueId());
        if (until == null) return 0L;
        long remaining = (until - System.currentTimeMillis() + 999L) / 1000L;
        if (remaining <= 0) {
            combat.remove(player.getUniqueId(), until);
            return 0L;
        }
        return player.hasPermission("dyhomes.bypass.combat") ? 0L : remaining;
    }

    /** True when combat.block-seconds is above 0, so damage between players needs to be recorded. */
    public boolean combatEnabled() {
        return settings.combatSeconds() > 0;
    }

    public String formatTime(CommandSender sender, long seconds) {
        long hours = seconds / 3600, minutes = seconds % 3600 / 60, rest = seconds % 60;
        Map<String, String> values = Map.of("{hours}", String.valueOf(hours), "{minutes}", String.valueOf(minutes),
                "{seconds}", String.valueOf(rest));
        if (hours > 0) return messages.get(sender, "time.hours", values);
        if (minutes > 0) return messages.get(sender, "time.minutes", values);
        return messages.get(sender, "time.seconds", values);
    }

    private void sound(Player player, String event) {
        Settings settings = this.settings;
        if (!settings.sounds()) return;
        String name = settings.soundNames().getOrDefault(event, "");
        if (name.isEmpty()) return;
        try {
            player.playSound(player.getLocation(), name, settings.volume(), settings.pitch());
        } catch (RuntimeException ignored) {
            // An unknown sound name only skips the sound.
        }
    }

    private static Map<String, String> values(String name) {
        Map<String, String> values = new HashMap<>();
        values.put("{name}", name == null ? "" : name);
        return values;
    }

    private static final class Pending {
        final TeleportKind kind;
        final String name;
        final Location destination;
        final double price;
        volatile Location start;
        volatile Scheduler.Task task;

        Pending(TeleportKind kind, String name, Location destination, double price) {
            this.kind = kind;
            this.name = name;
            this.destination = destination;
            this.price = price;
        }
    }
}
