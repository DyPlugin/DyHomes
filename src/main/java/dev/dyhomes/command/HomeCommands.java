package dev.dyhomes.command;

import dev.dyhomes.DyHomes;
import dev.dyhomes.api.event.HomeDeleteEvent;
import dev.dyhomes.api.event.HomeSetEvent;
import dev.dyhomes.claim.ClaimAccess;
import dev.dyhomes.economy.EconomyService;
import dev.dyhomes.lang.MessageService;
import dev.dyhomes.model.Home;
import dev.dyhomes.model.Names;
import dev.dyhomes.model.SavedLocation;
import dev.dyhomes.rank.RankRules;
import dev.dyhomes.storage.HomeStore;
import dev.dyhomes.storage.PublicHomeIndex;
import dev.dyhomes.storage.SharedHomeIndex;
import dev.dyhomes.teleport.TeleportKind;
import dev.dyhomes.teleport.TeleportService;
import org.bukkit.OfflinePlayer;
import org.bukkit.command.Command;
import org.bukkit.command.CommandExecutor;
import org.bukkit.command.CommandSender;
import org.bukkit.command.TabCompleter;
import org.bukkit.entity.Player;

import java.io.IOException;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * /home, /homes, /sethome, /delhome, /renamehome, /homedesc, the public homes (/publichome, /phome and /phomes) and
 * shared homes (/homeinvite and /homeuninvite). Administrators reach other players with "player:home"; invited
 * players reach a home shared with them the same way.
 */
public class HomeCommands implements CommandExecutor, TabCompleter {
    private final DyHomes plugin;
    private final MessageService messages;
    private final HomeStore homes;
    private final TeleportService teleports;
    private final ClaimAccess claims;
    private final EconomyService economy;
    private final RankRules ranks;
    private final PublicHomeIndex publicHomes;
    private final SharedHomeIndex sharedHomes;

    public HomeCommands(DyHomes plugin, MessageService messages, HomeStore homes, TeleportService teleports,
                        ClaimAccess claims, EconomyService economy, RankRules ranks, PublicHomeIndex publicHomes,
                        SharedHomeIndex sharedHomes) {
        this.plugin = plugin;
        this.messages = messages;
        this.homes = homes;
        this.teleports = teleports;
        this.claims = claims;
        this.economy = economy;
        this.ranks = ranks;
        this.publicHomes = publicHomes;
        this.sharedHomes = sharedHomes;
    }

    @Override
    public boolean onCommand(CommandSender sender, Command command, String label, String[] args) {
        switch (command.getName()) {
            case "home" -> home(sender, args);
            case "homes" -> list(sender, args);
            case "sethome" -> set(sender, args);
            case "delhome" -> delete(sender, args);
            case "publichome" -> togglePublic(sender, args);
            case "phome" -> visitPublic(sender, args);
            case "phomes" -> listPublic(sender, args);
            case "renamehome" -> rename(sender, args);
            case "homedesc" -> describe(sender, args);
            case "homeinvite" -> invite(sender, args, true);
            case "homeuninvite" -> invite(sender, args, false);
            default -> { return false; }
        }
        return true;
    }

    private void home(CommandSender sender, String[] args) {
        if (!(sender instanceof Player player)) {
            messages.send(sender, "general.player-only");
            return;
        }
        if (!sender.hasPermission("dyhomes.home")) {
            messages.send(sender, "general.no-permission");
            return;
        }
        Target target = target(sender, args.length == 0 ? null : args[0], true);
        if (target == null) return;
        if (target.guest) {
            visitShared(player, target, args);
            return;
        }
        Home home;
        if (target.name == null) {
            List<Home> owned = homes.homes(target.owner);
            home = homes.home(target.owner, Names.DEFAULT_HOME).orElse(owned.size() == 1 ? owned.get(0) : null);
            if (home == null) {
                release(target);
                if (owned.isEmpty()) messages.send(sender, target.other ? "homes.none-other" : "homes.none",
                        Map.of("{player}", target.ownerName));
                else list(sender, target.other ? new String[]{target.ownerName} : new String[0]);
                return;
            }
        } else {
            home = homes.home(target.owner, target.name).orElse(null);
            if (home == null) {
                release(target);
                messages.send(sender, "homes.not-found", Map.of("{name}", target.name));
                return;
            }
        }
        String shown = target.other ? target.ownerName + ":" + home.name() : home.name();
        release(target);
        teleports.request(player, TeleportKind.HOME, shown, home.location().toLocation(),
                messages.get(sender, "commands.home") + " " + shown + " " + messages.get(sender, "words.force"), Commands.force(args, 1));
    }

    /**
     * /home owner:home for a player the owner invited. The owner's file decides, read off the server thread when the
     * owner is offline; the owner's claim access applies.
     */
    private void visitShared(Player player, Target target, String[] args) {
        release(target);
        boolean force = Commands.force(args, 1);
        withHomes(player, target.owner, owned -> {
            Home home = find(owned, target.name);
            if (home == null || !home.invites(player.getUniqueId())) {
                // Deleted or no longer shared since the list was written: drop it from the list.
                if (home == null) sharedHomes.update(new Home(target.owner, target.name, null, 0L), target.ownerName, false, this::playerName);
                else sharedHomes.update(home, target.ownerName, true, this::playerName);
                messages.send(player, "homes.not-found", Map.of("{name}", target.ownerName + ":" + target.name));
                return;
            }
            String shown = target.ownerName + ":" + home.name();
            teleports.request(player, TeleportKind.HOME, shown, home.location().toLocation(),
                    messages.get(player, "commands.home") + " " + shown + " " + messages.get(player, "words.force"), force, target.owner);
        });
    }

    /**
     * Runs {@code then} with an owner's homes on the player's own thread. The homes of an offline owner are read off
     * the server thread first; homes in memory are used at once.
     */
    private void withHomes(Player player, UUID owner, java.util.function.Consumer<List<Home>> then) {
        java.util.concurrent.CompletableFuture<List<Home>> read = homes.peekAsync(owner);
        if (read.isDone()) {
            then.accept(read.join());
            return;
        }
        read.whenComplete((owned, failure) -> {
            if (failure != null) {
                plugin.getLogger().warning("Could not read the homes of " + owner + ": " + failure);
                return;
            }
            plugin.scheduler().run(player, () -> {
                if (player.isOnline()) then.accept(owned);
            });
        });
    }

    private static Home find(List<Home> owned, String name) {
        String key = Names.key(name);
        for (Home home : owned) if (home.key().equals(key)) return home;
        return null;
    }

    private void list(CommandSender sender, String[] args) {
        if (!sender.hasPermission("dyhomes.home")) {
            messages.send(sender, "general.no-permission");
            return;
        }
        UUID owner;
        String prefix = messages.get(sender, "commands.home") + " ";
        String pages = messages.get(sender, "commands.homes") + " ";
        String ownerName;
        // With lists.page-size, "/homes 2" is the second page of the sender's own homes.
        int pageSize = Commands.pageSize(plugin, sender);
        int wanted = Commands.pageNumber(pageSize, args, 0);
        if (wanted > 0) args = new String[0];
        else wanted = Commands.pageNumber(pageSize, args, 1);
        if (args.length > 0) {
            if (!sender.hasPermission("dyhomes.admin.others")) {
                messages.send(sender, "general.no-permission");
                return;
            }
            OfflinePlayer found = Commands.player(args[0]);
            if (found == null) {
                messages.send(sender, "general.player-not-found", Map.of("{player}", args[0]));
                return;
            }
            owner = found.getUniqueId();
            ownerName = found.getName() == null ? args[0] : found.getName();
            prefix = messages.get(sender, "commands.home") + " " + ownerName + ":";
            pages += ownerName + " ";
        } else if (sender instanceof Player player) {
            owner = player.getUniqueId();
            ownerName = player.getName();
        } else {
            messages.send(sender, "general.player-only");
            return;
        }
        List<Home> owned = args.length > 0 ? homes.peek(owner) : homes.homes(owner);
        if (owned.isEmpty()) {
            messages.send(sender, args.length > 0 ? "homes.none-other" : "homes.none", Map.of("{player}", ownerName));
            if (args.length == 0) listShared(sender, owner);
            return;
        }
        Map<String, String> values = new HashMap<>();
        values.put("{count}", String.valueOf(owned.size()));
        values.put("{player}", ownerName);
        values.put("{limit}", args.length == 0 && sender instanceof Player player ? limitText(sender, ranks.homeLimit(player)) : "?");
        Map<String, Home> byName = new HashMap<>();
        for (Home home : owned) byName.put(home.name(), home);
        Commands.Page<Home> page = Commands.Page.of(owned, pageSize, wanted);
        Commands.sendNames(sender, messages, args.length > 0 ? "homes.list-other" : "homes.list", values,
                page.items().stream().map(Home::name).toList(), prefix,
                page.items().stream().filter(Home::publicHome).map(Home::name).toList(), name -> details(sender, byName.get(name)));
        Commands.pageFooter(sender, messages, page, pages);
        if (args.length == 0 && page.number() == 1) listShared(sender, owner);
    }

    /** Hover lines for a home in /homes: its description, where it is, whether it is public and who it is shared with. */
    private String details(CommandSender sender, Home home) {
        if (home == null) return null;
        StringBuilder text = new StringBuilder();
        if (home.description() != null && descriptionsEnabled())
            text.append(messages.get(sender, "list.hover-description", Map.of("{description}", home.description())));
        if (!home.invited().isEmpty() && sharingEnabled()) {
            List<String> guests = sharedHomes.guestNames(home.owner(), home.name());
            if (!guests.isEmpty()) {
                if (text.length() > 0) text.append('\n');
                text.append(messages.get(sender, "list.hover-shared", Map.of("{players}", String.join(", ", guests))));
            }
        }
        if (home.publicHome() && plugin.getConfig().getBoolean("public-homes.enabled", true)) {
            if (text.length() > 0) text.append('\n');
            text.append(messages.get(sender, "list.hover-public"));
        }
        if (text.length() > 0) text.append('\n');
        text.append(Commands.location(sender, messages, home.location()));
        return text.toString();
    }

    /** The homes other players shared with this player, under their own homes in /homes. */
    private void listShared(CommandSender sender, UUID guest) {
        if (!sharingEnabled()) return;
        List<SharedHomeIndex.Entry> shared = sharedHomes.sharedWith(guest);
        if (shared.isEmpty()) return;
        Commands.sendNames(sender, messages, "homes.shared-list", Map.of("{count}", String.valueOf(shared.size())),
                shared.stream().map(SharedHomeIndex.Entry::shown).toList(), messages.get(sender, "commands.home") + " ");
    }

    /** /renamehome &lt;old&gt; &lt;new&gt;: public and shared homes stay public and shared under the new name. */
    private void rename(CommandSender sender, String[] args) {
        if (!(sender instanceof Player player)) {
            messages.send(sender, "general.player-only");
            return;
        }
        if (!sender.hasPermission("dyhomes.sethome")) {
            messages.send(sender, "general.no-permission");
            return;
        }
        if (!plugin.getConfig().getBoolean("homes.rename", true)) {
            messages.send(sender, "homes.rename-disabled");
            return;
        }
        if (args.length < 2) {
            messages.send(sender, "homes.rename-usage");
            return;
        }
        if (!Names.valid(args[1])) {
            messages.send(sender, "homes.invalid-name", Map.of("{name}", args[1]));
            return;
        }
        UUID owner = player.getUniqueId();
        Home home = homes.home(owner, args[0]).orElse(null);
        if (home == null) {
            messages.send(sender, "homes.not-found", Map.of("{name}", args[0]));
            return;
        }
        if (!Names.key(args[1]).equals(home.key()) && homes.home(owner, args[1]).isPresent()) {
            messages.send(sender, "homes.rename-exists", Map.of("{name}", args[1]));
            return;
        }
        if (homes.locked(owner)) {
            messages.send(sender, "homes.storage-locked");
            return;
        }
        Home renamed;
        try {
            renamed = homes.rename(owner, home.name(), args[1]);
        } catch (IOException | IllegalArgumentException failure) {
            plugin.getLogger().warning("Could not rename home " + home.name() + " for " + player.getName() + ": " + failure.getMessage());
            messages.send(sender, "homes.save-failed");
            return;
        }
        if (renamed == null) {
            messages.send(sender, "homes.not-found", Map.of("{name}", args[0]));
            return;
        }
        if (home.publicHome()) {
            publicHomes.update(home, player.getName(), false);
            publicHomes.update(renamed, player.getName(), true);
            plugin.maps().refresh();
        }
        if (!home.invited().isEmpty()) {
            sharedHomes.forget(owner, home.name());
            sharedHomes.update(renamed, player.getName(), true, this::playerName);
        }
        messages.send(sender, "homes.renamed", Map.of("{old}", home.name(), "{name}", renamed.name()));
    }

    /** /homedesc &lt;home&gt; [text]: a line shown when hovering over the home in /homes; without text it is removed. */
    private void describe(CommandSender sender, String[] args) {
        if (!(sender instanceof Player player)) {
            messages.send(sender, "general.player-only");
            return;
        }
        if (!sender.hasPermission("dyhomes.sethome")) {
            messages.send(sender, "general.no-permission");
            return;
        }
        if (!descriptionsEnabled()) {
            messages.send(sender, "homes.description-disabled");
            return;
        }
        if (args.length == 0) {
            messages.send(sender, "homes.description-usage");
            return;
        }
        UUID owner = player.getUniqueId();
        Home home = homes.home(owner, args[0]).orElse(null);
        if (home == null) {
            messages.send(sender, "homes.not-found", Map.of("{name}", args[0]));
            return;
        }
        if (homes.locked(owner)) {
            messages.send(sender, "homes.storage-locked");
            return;
        }
        String text = description(String.join(" ", java.util.Arrays.copyOfRange(args, 1, args.length)));
        int max = Math.max(1, plugin.getConfig().getInt("homes.descriptions.max-length", 64));
        if (text.length() > max) {
            messages.send(sender, "homes.description-too-long", Map.of("{max}", String.valueOf(max)));
            return;
        }
        try {
            homes.put(home.withDescription(text));
        } catch (IOException failure) {
            plugin.getLogger().warning("Could not save home " + home.name() + ": " + failure.getMessage());
            messages.send(sender, "homes.save-failed");
            return;
        }
        messages.send(sender, text.isEmpty() ? "homes.description-cleared" : "homes.description-set", Map.of("{name}", home.name()));
    }

    /** A description as stored: colour and formatting codes removed, spaces collapsed. */
    static String description(String typed) {
        return typed.replaceAll("(?i)[&\u00a7]([0-9a-fk-orx#])", "").replaceAll("[\u00a7\\p{Cntrl}]", "").replaceAll("\\s+", " ").trim();
    }

    /** /homeinvite &lt;player&gt; &lt;home&gt; shares a home with one player; /homeuninvite takes it back. */
    private void invite(CommandSender sender, String[] args, boolean invite) {
        if (!(sender instanceof Player player)) {
            messages.send(sender, "general.player-only");
            return;
        }
        if (!sender.hasPermission("dyhomes.homeinvite")) {
            messages.send(sender, "general.no-permission");
            return;
        }
        if (!sharingEnabled()) {
            messages.send(sender, "share.disabled");
            return;
        }
        if (args.length < 2) {
            messages.send(sender, invite ? "share.usage-invite" : "share.usage-uninvite");
            return;
        }
        UUID owner = player.getUniqueId();
        Home home = homes.home(owner, args[1]).orElse(null);
        if (home == null) {
            messages.send(sender, "homes.not-found", Map.of("{name}", args[1]));
            return;
        }
        UUID guest;
        String guestName;
        OfflinePlayer found = Commands.player(args[0]);
        if (found != null) {
            guest = found.getUniqueId();
            guestName = found.getName() == null ? args[0] : found.getName();
        } else if (!invite) {
            // A player whose name the server no longer knows can still be removed by the name in the list.
            guest = null;
            guestName = args[0];
            for (UUID id : home.invited()) {
                String name = playerName(id);
                if (name != null && name.equalsIgnoreCase(args[0])) guest = id;
            }
            if (guest == null) {
                messages.send(sender, "share.not-invited", Map.of("{player}", args[0], "{name}", home.name()));
                return;
            }
        } else {
            messages.send(sender, "general.player-not-found", Map.of("{player}", args[0]));
            return;
        }
        if (guest.equals(owner)) {
            messages.send(sender, "share.self");
            return;
        }
        Map<String, String> values = Map.of("{player}", guestName, "{name}", home.name());
        if (invite == home.invites(guest)) {
            messages.send(sender, invite ? "share.already" : "share.not-invited", values);
            return;
        }
        int max = Math.max(1, plugin.getConfig().getInt("home-sharing.max-per-home", 10));
        if (invite && home.invited().size() >= max) {
            messages.send(sender, "share.limit", Map.of("{limit}", String.valueOf(max)));
            return;
        }
        if (homes.locked(owner)) {
            messages.send(sender, "homes.storage-locked");
            return;
        }
        Home changed = home.withInvite(guest, invite);
        try {
            homes.put(changed);
        } catch (IOException failure) {
            plugin.getLogger().warning("Could not save home " + home.name() + ": " + failure.getMessage());
            messages.send(sender, "homes.save-failed");
            return;
        }
        UUID invited = guest;
        sharedHomes.update(changed, player.getName(), true, id -> id.equals(invited) ? guestName : playerName(id));
        messages.send(sender, invite ? "share.invited" : "share.uninvited", values);
        Player online = plugin.getServer().getPlayer(guest);
        if (invite && online != null) {
            messages.send(online, "share.invited-you", Map.of("{player}", player.getName(), "{name}", home.name(),
                    "{command}", messages.get(online, "commands.home") + " " + player.getName() + ":" + home.name()));
        }
    }

    private boolean sharingEnabled() {
        return plugin.getConfig().getBoolean("home-sharing.enabled", true);
    }

    private boolean descriptionsEnabled() {
        return plugin.getConfig().getBoolean("homes.descriptions.enabled", true);
    }

    /** A player's last known name, or null. */
    private String playerName(UUID id) {
        Player online = plugin.getServer().getPlayer(id);
        if (online != null) return online.getName();
        OfflinePlayer offline = plugin.getServer().getOfflinePlayer(id);
        return offline == null ? null : offline.getName();
    }

    private void set(CommandSender sender, String[] args) {
        if (!(sender instanceof Player player)) {
            messages.send(sender, "general.player-only");
            return;
        }
        if (!sender.hasPermission("dyhomes.sethome")) {
            messages.send(sender, "general.no-permission");
            return;
        }
        String name = args.length == 0 ? Names.DEFAULT_HOME : args[0];
        if (!Names.valid(name)) {
            messages.send(sender, "homes.invalid-name", Map.of("{name}", name));
            return;
        }
        UUID owner = player.getUniqueId();
        if (plugin.getConfig().getStringList("homes.disabled-worlds").stream()
                .anyMatch(world -> world.equalsIgnoreCase(player.getWorld().getName()))
                && !player.hasPermission("dyhomes.bypass.worlds")) {
            messages.send(sender, "homes.world-disabled");
            return;
        }
        if (homes.locked(owner)) {
            messages.send(sender, "homes.storage-locked");
            return;
        }
        Home previous = homes.home(owner, name).orElse(null);
        int limit = ranks.homeLimit(player);
        if (previous == null && homes.count(owner) >= limit) {
            messages.send(sender, "homes.limit", Map.of("{limit}", limitText(sender, limit)));
            return;
        }
        String world = player.getWorld().getName();
        int worldLimit = worldLimit(world);
        if (worldLimit != RankRules.UNLIMITED && !inWorld(previous, world) && !player.hasPermission("dyhomes.bypass.worlds")
                && homes.homes(owner).stream().filter(home -> inWorld(home, world)).count() >= worldLimit) {
            messages.send(sender, "homes.world-limit", Map.of("{limit}", String.valueOf(worldLimit), "{world}", world));
            return;
        }
        ClaimAccess.Result access = claims.canSet(player, player.getLocation());
        if (access != ClaimAccess.Result.ALLOWED) {
            messages.send(sender, access == ClaimAccess.Result.DENIED ? "homes.claim-denied" : "teleport.claim-unavailable");
            return;
        }
        if (previous != null && plugin.getConfig().getBoolean("homes.overwrite-confirm", false) && !confirmed(sender, args, 1)) {
            // homes.overwrite-confirm: the home stays where it is until the command is repeated with the confirm word.
            String confirm = messages.get(sender, "commands.sethome") + " " + previous.name() + " " + messages.get(sender, "words.confirm");
            messages.send(sender, "homes.overwrite-confirm", Map.of("{name}", previous.name(), "{command}", confirm));
            Commands.button(sender, messages, "homes.overwrite-button", "homes.confirm-hover", confirm, "homes.overwrite-hint");
            return;
        }
        Home home = previous == null ? new Home(owner, name, SavedLocation.of(player.getLocation()), System.currentTimeMillis())
                : previous.withLocation(SavedLocation.of(player.getLocation()));
        HomeSetEvent event = new HomeSetEvent(player, home, previous);
        plugin.getServer().getPluginManager().callEvent(event);
        if (event.isCancelled()) return;
        double price = economy.price(player, EconomyService.Action.SETHOME);
        EconomyService.Withdrawal payment = economy.withdraw(player, price);
        if (payment == null) {
            messages.send(sender, "teleport.not-enough-money", Map.of("{cost}", economy.format(price)));
            return;
        }
        try {
            homes.put(home);
        } catch (IOException failure) {
            payment.refund();
            plugin.getLogger().warning("Could not save home " + home.name() + " for " + player.getName() + ": " + failure.getMessage());
            messages.send(sender, "homes.save-failed");
            return;
        }
        Map<String, String> values = new HashMap<>();
        values.put("{name}", home.name());
        values.put("{count}", String.valueOf(homes.count(owner)));
        values.put("{limit}", limitText(sender, limit));
        if (home.publicHome()) {
            publicHomes.update(home, player.getName(), true);
            plugin.maps().refresh();
        }
        messages.send(sender, previous == null ? "homes.set" : "homes.moved", values);
        if (payment.amount() > 0) messages.send(sender, "teleport.charged", Map.of("{cost}", economy.format(payment.amount())));
    }

    private static boolean inWorld(Home home, String world) {
        return home != null && home.location().world().equalsIgnoreCase(world);
    }

    /** The most homes a player may have in a world (homes.world-limits), or UNLIMITED. World names ignore case. */
    private int worldLimit(String world) {
        org.bukkit.configuration.ConfigurationSection limits = plugin.getConfig().getConfigurationSection("homes.world-limits");
        if (limits == null) return RankRules.UNLIMITED;
        // getKeys(true): YAML paths split a world name with a dot into sections.
        for (String name : limits.getKeys(true)) if (name.equalsIgnoreCase(world) && limits.isInt(name)) return Math.max(0, limits.getInt(name));
        return RankRules.UNLIMITED;
    }

    private void delete(CommandSender sender, String[] args) {
        if (!sender.hasPermission("dyhomes.sethome")) {
            messages.send(sender, "general.no-permission");
            return;
        }
        if (args.length == 0) {
            messages.send(sender, "homes.delete-usage");
            return;
        }
        if (!(sender instanceof Player) && !args[0].contains(":")) {
            messages.send(sender, "general.player-only");
            return;
        }
        Target target = target(sender, args[0], false);
        if (target == null) return;
        try {
            deleteHome(sender, target, !plugin.getConfig().getBoolean("homes.delete-confirm", false) || confirmed(sender, args, 1));
        } finally {
            release(target);
        }
    }

    /** "confirm", the Turkish "onayla" or the word of the sender's language, after the home name. */
    private boolean confirmed(CommandSender sender, String[] args, int index) {
        return args.length > index && Commands.matches(args[index], "confirm", "onayla",
                messages.get(sender, "words.confirm").toLowerCase(java.util.Locale.ROOT));
    }

    private void deleteHome(CommandSender sender, Target target, boolean confirmed) {
        Home home = homes.home(target.owner, target.name).orElse(null);
        if (home == null) {
            messages.send(sender, "homes.not-found", Map.of("{name}", target.name));
            return;
        }
        if (homes.locked(target.owner)) {
            messages.send(sender, "homes.storage-locked");
            return;
        }
        if (!confirmed) {
            // homes.delete-confirm: nothing is deleted until the command is repeated with the confirm word.
            String shown = target.other ? target.ownerName + ":" + home.name() : home.name();
            String command = messages.get(sender, "commands.delhome") + " " + shown + " " + messages.get(sender, "words.confirm");
            messages.send(sender, "homes.delete-confirm", Map.of("{name}", shown, "{command}", command));
            Commands.button(sender, messages, "homes.confirm-button", "homes.confirm-hover", command, "homes.delete-confirm-hint");
            return;
        }
        HomeDeleteEvent event = new HomeDeleteEvent(sender, home);
        plugin.getServer().getPluginManager().callEvent(event);
        if (event.isCancelled()) return;
        try {
            homes.remove(target.owner, home.name());
        } catch (IOException failure) {
            plugin.getLogger().warning("Could not delete home " + home.name() + ": " + failure.getMessage());
            messages.send(sender, "homes.save-failed");
            return;
        }
        publicHomes.update(home, target.ownerName, false);
        if (!home.invited().isEmpty()) sharedHomes.update(home, target.ownerName, false, this::playerName);
        if (home.publicHome()) plugin.maps().refresh();
        messages.send(sender, "homes.deleted", Map.of("{name}", target.other ? target.ownerName + ":" + home.name() : home.name()));
    }

    /** /publichome &lt;name&gt; opens a home to everyone or closes it again. */
    private void togglePublic(CommandSender sender, String[] args) {
        if (!(sender instanceof Player player)) {
            messages.send(sender, "general.player-only");
            return;
        }
        if (!sender.hasPermission("dyhomes.publichome")) {
            messages.send(sender, "general.no-permission");
            return;
        }
        if (!plugin.getConfig().getBoolean("public-homes.enabled", true)) {
            messages.send(sender, "public.disabled");
            return;
        }
        if (args.length == 0) {
            messages.send(sender, "public.usage");
            return;
        }
        UUID owner = player.getUniqueId();
        Home home = homes.home(owner, args[0]).orElse(null);
        if (home == null) {
            messages.send(sender, "homes.not-found", Map.of("{name}", args[0]));
            return;
        }
        if (homes.locked(owner)) {
            messages.send(sender, "homes.storage-locked");
            return;
        }
        boolean opening = !home.publicHome();
        int max = Math.max(0, plugin.getConfig().getInt("public-homes.max-per-player", 3));
        if (opening && !player.hasPermission("dyhomes.bypass.public-limit")
                && homes.homes(owner).stream().filter(Home::publicHome).count() >= max) {
            messages.send(sender, "public.limit", Map.of("{limit}", String.valueOf(max)));
            return;
        }
        Home changed = home.withPublic(opening);
        try {
            homes.put(changed);
        } catch (IOException failure) {
            plugin.getLogger().warning("Could not save home " + home.name() + ": " + failure.getMessage());
            messages.send(sender, "homes.save-failed");
            return;
        }
        publicHomes.update(changed, player.getName(), true);
        plugin.getServer().getPluginManager().callEvent(new dev.dyhomes.api.event.HomePublicChangeEvent(player, changed));
        plugin.maps().refresh();
        messages.send(sender, opening ? "public.opened" : "public.closed", Map.of("{name}", home.name()));
    }

    /** /phome &lt;player:home | home | player&gt; visits a public home; several matches are listed to choose from. */
    private void visitPublic(CommandSender sender, String[] args) {
        if (!(sender instanceof Player player)) {
            messages.send(sender, "general.player-only");
            return;
        }
        if (!sender.hasPermission("dyhomes.phome")) {
            messages.send(sender, "general.no-permission");
            return;
        }
        if (!plugin.getConfig().getBoolean("public-homes.enabled", true)) {
            messages.send(sender, "public.disabled");
            return;
        }
        if (args.length == 0) {
            listPublic(sender, args);
            return;
        }
        List<PublicHomeIndex.Entry> matches = matchPublic(args[0]);
        if (matches.isEmpty()) {
            messages.send(sender, "public.not-found", Map.of("{name}", args[0]));
            return;
        }
        if (matches.size() > 1) {
            int pageSize = Commands.pageSize(plugin, sender);
            sendPublic(sender, Commands.Page.of(matches, pageSize, Commands.pageNumber(pageSize, args, 1)), "public.choose",
                    Map.of("{name}", args[0]), messages.get(sender, "commands.phome") + " " + args[0] + " ");
            return;
        }
        PublicHomeIndex.Entry entry = matches.get(0);
        boolean force = Commands.force(args, 1);
        // The owner's file decides: a home closed or deleted since the index was written is not visited.
        withHomes(player, entry.owner(), owned -> {
            Home home = find(owned, entry.home());
            if (home == null || !home.publicHome()) {
                publicHomes.update(new Home(entry.owner(), entry.home(), null, 0L), entry.ownerName(), false);
                messages.send(sender, "public.not-found", Map.of("{name}", args[0]));
                return;
            }
            String shown = entry.ownerName() + ":" + home.name();
            teleports.request(player, TeleportKind.HOME, shown, home.location().toLocation(),
                    messages.get(sender, "commands.phome") + " " + shown + " " + messages.get(sender, "words.force"), force, entry.owner());
        });
    }

    /** /phomes [player] [page] lists every public home, or one player's; pages exist with lists.page-size. */
    private void listPublic(CommandSender sender, String[] args) {
        if (!sender.hasPermission("dyhomes.phome")) {
            messages.send(sender, "general.no-permission");
            return;
        }
        if (!plugin.getConfig().getBoolean("public-homes.enabled", true)) {
            messages.send(sender, "public.disabled");
            return;
        }
        List<PublicHomeIndex.Entry> entries = publicHomes.entries();
        int pageSize = Commands.pageSize(plugin, sender);
        int wanted = Commands.pageNumber(pageSize, args, 0);
        String pages = messages.get(sender, "commands.phomes") + " ";
        if (args.length > 0 && wanted == 0) {
            wanted = Commands.pageNumber(pageSize, args, 1);
            pages += args[0] + " ";
            entries = entries.stream().filter(entry -> entry.ownerName().equalsIgnoreCase(args[0])).toList();
        }
        if (entries.isEmpty()) {
            messages.send(sender, "public.none");
            return;
        }
        sendPublic(sender, Commands.Page.of(entries, pageSize, wanted), "public.list", Map.of("{count}", String.valueOf(entries.size())), pages);
    }

    private void sendPublic(CommandSender sender, Commands.Page<PublicHomeIndex.Entry> page, String header, Map<String, String> values,
                            String pages) {
        Commands.sendNames(sender, messages, header, values,
                page.items().stream().map(entry -> entry.ownerName() + ":" + entry.home()).toList(),
                messages.get(sender, "commands.phome") + " ", List.of());
        Commands.pageFooter(sender, messages, page, pages);
    }

    /** "player:home" exactly; otherwise every public home with that name, or else every public home of that player. */
    private List<PublicHomeIndex.Entry> matchPublic(String argument) {
        List<PublicHomeIndex.Entry> all = publicHomes.entries();
        if (argument.contains(":")) {
            String[] parts = argument.split(":", 2);
            return all.stream().filter(entry -> entry.ownerName().equalsIgnoreCase(parts[0])
                    && Names.key(entry.home()).equals(Names.key(parts[1]))).toList();
        }
        List<PublicHomeIndex.Entry> byName = all.stream().filter(entry -> Names.key(entry.home()).equals(Names.key(argument))).toList();
        if (!byName.isEmpty()) return byName;
        return all.stream().filter(entry -> entry.ownerName().equalsIgnoreCase(argument)).toList();
    }

    /** Homes of offline players read for an administrator are not kept in memory. */
    private void release(Target target) {
        if (target.other && plugin.getServer().getPlayer(target.owner) == null) homes.unload(target.owner);
    }

    /**
     * Reads "home" or, for administrators, "player:home". With {@code guest}, a player may also name a home that was
     * shared with them as "owner:home". Sends the error and returns null when it cannot.
     */
    private Target target(CommandSender sender, String argument, boolean guest) {
        if (argument != null && argument.contains(":")) {
            String[] parts = argument.split(":", 2);
            if (!sender.hasPermission("dyhomes.admin.others")) {
                if (guest && sender instanceof Player player && sharingEnabled() && !parts[1].isEmpty()) {
                    for (SharedHomeIndex.Entry entry : sharedHomes.sharedWith(player.getUniqueId())) {
                        if (entry.ownerName().equalsIgnoreCase(parts[0]) && Names.key(entry.home()).equals(Names.key(parts[1])))
                            return new Target(entry.owner(), entry.ownerName(), entry.home(), true, true);
                    }
                }
                messages.send(sender, "general.no-permission");
                return null;
            }
            OfflinePlayer found = Commands.player(parts[0]);
            if (found == null) {
                messages.send(sender, "general.player-not-found", Map.of("{player}", parts[0]));
                return null;
            }
            String name = parts[1].isEmpty() ? null : parts[1];
            return new Target(found.getUniqueId(), found.getName() == null ? parts[0] : found.getName(), name, true, false);
        }
        Player player = (Player) sender;
        return new Target(player.getUniqueId(), player.getName(), argument, false, false);
    }

    private String limitText(CommandSender sender, int limit) {
        return limit == RankRules.UNLIMITED ? messages.get(sender, "homes.unlimited") : String.valueOf(limit);
    }

    @Override
    public List<String> onTabComplete(CommandSender sender, Command command, String alias, String[] args) {
        if (!(sender instanceof Player player)) return List.of();
        String name = command.getName();
        if (args.length == 1 && (name.equals("home") || name.equals("delhome"))) {
            if (args[0].contains(":") && sender.hasPermission("dyhomes.admin.others")) {
                String[] parts = args[0].split(":", 2);
                OfflinePlayer found = Commands.knownPlayer(parts[0]);
                if (found == null) return List.of();
                return Commands.complete(args[0], homes.peek(found.getUniqueId()).stream()
                        .map(home -> parts[0] + ":" + home.name()).toList());
            }
            List<String> options = new java.util.ArrayList<>(homes.homes(player.getUniqueId()).stream().map(Home::name).toList());
            if (name.equals("home") && sharingEnabled())
                for (SharedHomeIndex.Entry entry : sharedHomes.sharedWith(player.getUniqueId())) options.add(entry.shown());
            return Commands.complete(args[0], options);
        }
        if (args.length == 1 && (name.equals("renamehome") || name.equals("homedesc") || name.equals("sethome"))) {
            return Commands.complete(args[0], homes.homes(player.getUniqueId()).stream().map(Home::name).toList());
        }
        if (name.equals("homeinvite") || name.equals("homeuninvite")) {
            if (args.length == 2) return Commands.complete(args[1], homes.homes(player.getUniqueId()).stream()
                    .filter(home -> name.equals("homeinvite") || !home.invited().isEmpty()).map(Home::name).toList());
            if (args.length != 1) return List.of();
            if (name.equals("homeinvite")) return Commands.complete(args[0], plugin.getServer().getOnlinePlayers().stream()
                    .filter(online -> !online.equals(player) && player.canSee(online)).map(Player::getName).toList());
            List<String> guests = new java.util.ArrayList<>();
            for (Home home : homes.homes(player.getUniqueId()))
                if (!home.invited().isEmpty()) guests.addAll(sharedHomes.guestNames(home.owner(), home.name()));
            return Commands.complete(args[0], guests.stream().distinct().toList());
        }
        if (args.length == 1 && name.equals("publichome")) {
            return Commands.complete(args[0], homes.homes(player.getUniqueId()).stream().map(Home::name).toList());
        }
        if (args.length == 1 && (name.equals("phome") || name.equals("phomes"))) {
            return Commands.complete(args[0], publicHomes.entries().stream()
                    .map(entry -> name.equals("phome") ? entry.ownerName() + ":" + entry.home() : entry.ownerName()).distinct().toList());
        }
        if (args.length == 2 && (name.equals("home") || name.equals("phome"))) {
            return Commands.complete(args[1], List.of(messages.get(sender, "words.force")));
        }
        if (args.length == 2 && (name.equals("delhome") && plugin.getConfig().getBoolean("homes.delete-confirm", false)
                || name.equals("sethome") && plugin.getConfig().getBoolean("homes.overwrite-confirm", false))) {
            return Commands.complete(args[1], List.of(messages.get(sender, "words.confirm")));
        }
        if (args.length == 1 && name.equals("homes") && sender.hasPermission("dyhomes.admin.others")) {
            return Commands.complete(args[0], plugin.getServer().getOnlinePlayers().stream().map(Player::getName).toList());
        }
        return List.of();
    }

    /** {@code guest}: a home shared with the sender, rather than an administrator reaching another player's home. */
    private record Target(UUID owner, String ownerName, String name, boolean other, boolean guest) {
    }
}
