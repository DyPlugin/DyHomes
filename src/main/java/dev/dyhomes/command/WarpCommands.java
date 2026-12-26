package dev.dyhomes.command;

import dev.dyhomes.DyHomes;
import dev.dyhomes.lang.MessageService;
import dev.dyhomes.model.Names;
import dev.dyhomes.model.SavedLocation;
import dev.dyhomes.model.Warp;
import dev.dyhomes.storage.WarpStore;
import dev.dyhomes.teleport.TeleportKind;
import dev.dyhomes.teleport.TeleportService;
import org.bukkit.command.Command;
import org.bukkit.command.CommandExecutor;
import org.bukkit.command.CommandSender;
import org.bukkit.command.TabCompleter;
import org.bukkit.entity.Player;

import java.io.IOException;
import java.util.List;
import java.util.Map;

/**
 * /warp, /warps [category], /setwarp &lt;name&gt; [category] and /delwarp. With warps.per-warp-permission each warp needs
 * dyhomes.warp.&lt;name&gt;; a warp's own permission and price in warps.yml apply with warps.custom-settings. Warp signs
 * use {@link #visit(Player, String, boolean)} too, so the same rules apply to them.
 */
public class WarpCommands implements CommandExecutor, TabCompleter {
    private final DyHomes plugin;
    private final MessageService messages;
    private final WarpStore warps;
    private final TeleportService teleports;

    public WarpCommands(DyHomes plugin, MessageService messages, WarpStore warps, TeleportService teleports) {
        this.plugin = plugin;
        this.messages = messages;
        this.warps = warps;
        this.teleports = teleports;
    }

    @Override
    public boolean onCommand(CommandSender sender, Command command, String label, String[] args) {
        switch (command.getName()) {
            case "warp" -> {
                if (args.length == 0) list(sender, args);
                else warp(sender, args);
            }
            case "warps" -> list(sender, args);
            case "setwarp" -> set(sender, args);
            case "delwarp" -> delete(sender, args);
            default -> { return false; }
        }
        return true;
    }

    private void warp(CommandSender sender, String[] args) {
        if (!(sender instanceof Player player)) {
            messages.send(sender, "general.player-only");
            return;
        }
        visit(player, args[0], Commands.force(args, 1));
    }

    /** Sends a player to a warp with every rule of /warp: permission, price, cooldown, warmup and safety check. */
    public void visit(Player player, String name, boolean force) {
        if (!player.hasPermission("dyhomes.warp")) {
            messages.send(player, "general.no-permission");
            return;
        }
        Warp warp = warps.warp(name).filter(found -> canUse(player, found)).orElse(null);
        if (warp == null) {
            messages.send(player, "warps.not-found", Map.of("{name}", name));
            return;
        }
        String forceCommand = messages.get(player, "commands.warp") + " " + warp.name() + " " + messages.get(player, "words.force");
        if (customSettings() && warp.price() != null) {
            teleports.request(player, TeleportKind.WARP, warp.name(), warp.location().toLocation(), forceCommand, force, null, warp.price());
        } else {
            teleports.request(player, TeleportKind.WARP, warp.name(), warp.location().toLocation(), forceCommand, force);
        }
    }

    /**
     * /warps lists the warps. With warps.categories and warps that have a category, it shows the categories
     * (clickable) and the warps without one; /warps &lt;category&gt; lists one category. With lists.page-size, a number at
     * the end chooses the page; a category whose name is that number still wins.
     */
    private void list(CommandSender sender, String[] args) {
        if (!sender.hasPermission("dyhomes.warp")) {
            messages.send(sender, "general.no-permission");
            return;
        }
        List<Warp> usable = warps.warps().stream().filter(warp -> canUse(sender, warp)).toList();
        String warpCommand = messages.get(sender, "commands.warp") + " ";
        String pages = messages.get(sender, "commands.warps") + " ";
        boolean categories = plugin.getConfig().getBoolean("warps.categories", true) && usable.stream().anyMatch(warp -> warp.category() != null);
        String category = args.length == 0 ? null : args[0];
        String key = category == null ? "" : Names.key(category);
        int pageSize = Commands.pageSize(plugin, sender);
        int wanted = Commands.pageNumber(pageSize, args, 0);
        if (wanted > 0 && categories && usable.stream().anyMatch(warp -> key.equals(warp.categoryKey()))) wanted = 0;
        if (wanted > 0) category = null;
        else wanted = Commands.pageNumber(pageSize, args, 1);
        if (category != null && categories) {
            List<Warp> inCategory = usable.stream().filter(warp -> key.equals(warp.categoryKey())).toList();
            if (inCategory.isEmpty()) {
                messages.send(sender, "warps.category-not-found", Map.of("{category}", category));
                return;
            }
            Commands.Page<Warp> page = Commands.Page.of(inCategory, pageSize, wanted);
            Commands.sendNames(sender, messages, "warps.category-list", Map.of("{category}", inCategory.get(0).category(),
                    "{count}", String.valueOf(inCategory.size())), names(page), warpCommand, List.of(), details(sender, page.items(), false));
            Commands.pageFooter(sender, messages, page, pages + inCategory.get(0).category() + " ");
            return;
        }
        if (usable.isEmpty()) {
            messages.send(sender, "warps.none");
            return;
        }
        if (!categories) {
            Commands.Page<Warp> page = Commands.Page.of(usable, pageSize, wanted);
            Commands.sendNames(sender, messages, "warps.list", Map.of("{count}", String.valueOf(usable.size())),
                    names(page), warpCommand, List.of(), details(sender, page.items(), true));
            Commands.pageFooter(sender, messages, page, pages);
            return;
        }
        List<Warp> other = usable.stream().filter(warp -> warp.category() == null).toList();
        Commands.Page<Warp> page = Commands.Page.of(other, pageSize, wanted);
        Map<String, String> found = new java.util.TreeMap<>();
        for (Warp warp : usable) if (warp.category() != null) found.putIfAbsent(warp.categoryKey(), warp.category());
        List<String> names = List.copyOf(found.values());
        if (page.number() == 1)
            Commands.sendNames(sender, messages, "warps.categories", Map.of("{count}", String.valueOf(names.size())), names, pages);
        if (other.isEmpty()) return;
        Commands.sendNames(sender, messages, "warps.uncategorized", Map.of("{count}", String.valueOf(other.size())), names(page), warpCommand,
                List.of(), details(sender, page.items(), false));
        Commands.pageFooter(sender, messages, page, pages);
    }

    private static List<String> names(Commands.Page<Warp> page) {
        return page.items().stream().map(Warp::name).toList();
    }

    /** Hover lines for a warp in a list: its category (when the list mixes them), price and where it is. */
    private java.util.function.Function<String, String> details(CommandSender sender, List<Warp> listed, boolean showCategory) {
        Map<String, Warp> byName = new java.util.HashMap<>();
        for (Warp warp : listed) byName.put(warp.name(), warp);
        dev.dyhomes.economy.EconomyService economy = plugin.economy();
        return name -> {
            Warp warp = byName.get(name);
            if (warp == null) return null;
            StringBuilder text = new StringBuilder();
            if (showCategory && warp.category() != null && plugin.getConfig().getBoolean("warps.categories", true))
                text.append(messages.get(sender, "list.hover-category", Map.of("{category}", warp.category()))).append('\n');
            if (economy != null && sender instanceof Player player) {
                double price = customSettings() && warp.price() != null ? economy.price(player, warp.price())
                        : economy.price(player, dev.dyhomes.economy.EconomyService.Action.WARP);
                if (price > 0) text.append(messages.get(sender, "list.hover-price", Map.of("{price}", economy.format(price)))).append('\n');
            }
            return text.append(Commands.location(sender, messages, warp.location())).toString();
        };
    }

    private void set(CommandSender sender, String[] args) {
        if (!(sender instanceof Player player)) {
            messages.send(sender, "general.player-only");
            return;
        }
        if (!sender.hasPermission("dyhomes.setwarp")) {
            messages.send(sender, "general.no-permission");
            return;
        }
        if (args.length == 0) {
            messages.send(sender, "warps.set-usage");
            return;
        }
        if (!Names.valid(args[0])) {
            messages.send(sender, "homes.invalid-name", Map.of("{name}", args[0]));
            return;
        }
        String category = args.length > 1 && plugin.getConfig().getBoolean("warps.categories", true) ? args[1] : null;
        if (category != null && !Names.valid(category)) {
            messages.send(sender, "homes.invalid-name", Map.of("{name}", category));
            return;
        }
        Warp previous = warps.warp(args[0]).orElse(null);
        Warp warp = previous == null
                ? new Warp(args[0], SavedLocation.of(player.getLocation()), player.getUniqueId(), System.currentTimeMillis())
                : previous.withLocation(SavedLocation.of(player.getLocation()), player.getUniqueId(), System.currentTimeMillis());
        if (category != null) warp = warp.withCategory(category);
        try {
            warps.put(warp);
        } catch (IOException failure) {
            plugin.getLogger().warning("Could not save warp " + warp.name() + ": " + failure.getMessage());
            messages.send(sender, "homes.save-failed");
            return;
        }
        plugin.getServer().getPluginManager().callEvent(new dev.dyhomes.api.event.WarpChangeEvent(sender, warp, previous == null, false));
        plugin.maps().refresh();
        messages.send(sender, previous == null ? "warps.set" : "warps.moved", Map.of("{name}", warp.name()));
        if (category != null) messages.send(sender, "warps.category-set", Map.of("{name}", warp.name(), "{category}", warp.category()));
    }

    private void delete(CommandSender sender, String[] args) {
        if (!sender.hasPermission("dyhomes.delwarp")) {
            messages.send(sender, "general.no-permission");
            return;
        }
        if (args.length == 0) {
            messages.send(sender, "warps.delete-usage");
            return;
        }
        Warp removed;
        try {
            removed = warps.remove(args[0]);
        } catch (IOException failure) {
            plugin.getLogger().warning("Could not delete warp " + args[0] + ": " + failure.getMessage());
            messages.send(sender, "homes.save-failed");
            return;
        }
        if (removed == null) messages.send(sender, "warps.not-found", Map.of("{name}", args[0]));
        else {
            plugin.getServer().getPluginManager().callEvent(new dev.dyhomes.api.event.WarpChangeEvent(sender, removed, false, true));
            plugin.maps().refresh();
            messages.send(sender, "warps.deleted", Map.of("{name}", removed.name()));
        }
    }

    private boolean canUse(CommandSender sender, Warp warp) {
        if (customSettings() && warp.permission() != null && !sender.hasPermission(warp.permission())) return false;
        return !plugin.getConfig().getBoolean("warps.per-warp-permission", false)
                || sender.hasPermission("dyhomes.warp." + warp.key()) || sender.hasPermission("dyhomes.warp.*");
    }

    /** A warp's own price and permission from warps.yml apply (warps.custom-settings). */
    private boolean customSettings() {
        return plugin.getConfig().getBoolean("warps.custom-settings", true);
    }

    private List<String> usable(CommandSender sender) {
        return warps.warps().stream().filter(warp -> canUse(sender, warp)).map(Warp::name).toList();
    }

    @Override
    public List<String> onTabComplete(CommandSender sender, Command command, String alias, String[] args) {
        String name = command.getName();
        if (args.length == 1 && name.equals("warp") && sender.hasPermission("dyhomes.warp")) return Commands.complete(args[0], usable(sender));
        if (args.length == 1 && name.equals("delwarp") && sender.hasPermission("dyhomes.delwarp"))
            return Commands.complete(args[0], warps.warps().stream().map(Warp::name).toList());
        if (args.length == 2 && name.equals("warp")) return Commands.complete(args[1], List.of(messages.get(sender, "words.force")));
        if (args.length == 1 && name.equals("warps") && sender.hasPermission("dyhomes.warp"))
        {
            Map<String, String> categories = new java.util.TreeMap<>();
            for (Warp warp : warps.warps()) if (warp.category() != null && canUse(sender, warp)) categories.putIfAbsent(warp.categoryKey(), warp.category());
            return Commands.complete(args[0], List.copyOf(categories.values()));
        }
        if (args.length == 2 && name.equals("setwarp") && sender.hasPermission("dyhomes.setwarp"))
            return Commands.complete(args[1], warps.categories());
        return List.of();
    }
}
