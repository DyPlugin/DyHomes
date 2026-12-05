package dev.dyhomes.command;

import dev.dyhomes.DyHomes;
import dev.dyhomes.importer.EssentialsImporter;
import dev.dyhomes.importer.HuskHomesImporter;
import dev.dyhomes.storage.PublicHomeIndex;
import java.io.File;
import dev.dyhomes.lang.Language;
import dev.dyhomes.lang.MessageService;
import dev.dyhomes.model.Home;
import dev.dyhomes.model.Warp;
import dev.dyhomes.storage.HomeStore;
import dev.dyhomes.storage.PlayerDataStore;
import dev.dyhomes.storage.SpawnStore;
import dev.dyhomes.storage.WarpStore;
import net.md_5.bungee.api.chat.BaseComponent;
import net.md_5.bungee.api.chat.ClickEvent;
import net.md_5.bungee.api.chat.HoverEvent;
import net.md_5.bungee.api.chat.TextComponent;
import net.md_5.bungee.api.chat.hover.content.Text;
import org.bukkit.command.Command;
import org.bukkit.command.CommandExecutor;
import org.bukkit.command.CommandSender;
import org.bukkit.command.TabCompleter;
import org.bukkit.entity.Player;

import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicBoolean;

/** /dyhomes: help, language, reload and the EssentialsX and HuskHomes imports. Turkish subcommands are accepted too. */
public class DyHomesCommand implements CommandExecutor, TabCompleter {
    private final DyHomes plugin;
    private final MessageService messages;
    private final PlayerDataStore players;
    private final HomeStore homes;
    private final WarpStore warps;
    private final SpawnStore spawns;
    private final PublicHomeIndex publicHomes;
    private final AtomicBoolean importing = new AtomicBoolean();

    public DyHomesCommand(DyHomes plugin, MessageService messages, PlayerDataStore players, HomeStore homes,
                          WarpStore warps, SpawnStore spawns, PublicHomeIndex publicHomes) {
        this.plugin = plugin;
        this.messages = messages;
        this.players = players;
        this.homes = homes;
        this.warps = warps;
        this.spawns = spawns;
        this.publicHomes = publicHomes;
    }

    @Override
    public boolean onCommand(CommandSender sender, Command command, String label, String[] args) {
        if (args.length == 0 || Commands.matches(args[0], "help", "yardım", "yardim")) help(sender, args.length > 1 ? args[1] : null);
        else if (Commands.matches(args[0], "language", "lang", "dil")) language(sender, args);
        else if (Commands.matches(args[0], "reload", "yenile")) reload(sender);
        else if (Commands.matches(args[0], "import", "aktar")) importData(sender, args);
        else messages.send(sender, "general.unknown-command");
        return true;
    }

    /** Help lines per page in game; the console always gets every line. */
    static final int HELP_PAGE_SIZE = 10;

    /**
     * /dyhomes help [page]: the player commands, then the admin commands for those who may use them, in pages.
     * In game each command can be clicked to type it, and the footer has clickable previous and next buttons.
     */
    private void help(CommandSender sender, String pageArgument) {
        List<String> player = messages.getList(sender, "help.player");
        String header = player.isEmpty() ? "" : player.get(0);
        List<String> lines = new ArrayList<>(player.subList(Math.min(1, player.size()), player.size()));
        if (sender.hasPermission("dyhomes.setwarp") || sender.hasPermission("dyhomes.setspawn") || sender.hasPermission("dyhomes.admin"))
            lines.addAll(messages.getList(sender, "help.admin"));
        if (!(sender instanceof Player target)) {
            sender.sendMessage(header);
            for (String line : lines) sender.sendMessage(line);
            return;
        }
        int pages = Math.max(1, (lines.size() + HELP_PAGE_SIZE - 1) / HELP_PAGE_SIZE);
        int page = 1;
        try {
            if (pageArgument != null) page = Integer.parseInt(pageArgument.trim());
        } catch (NumberFormatException ignored) {
            // Not a number: the first page.
        }
        page = Math.max(1, Math.min(pages, page));
        sender.sendMessage(header);
        for (String line : lines.subList((page - 1) * HELP_PAGE_SIZE, Math.min(lines.size(), page * HELP_PAGE_SIZE))) helpLine(target, line);
        if (pages > 1) helpFooter(target, page, pages);
    }

    /** One help line; its command is typed into the chat box when clicked. */
    private void helpLine(Player player, String line) {
        String command = helpCommand(line);
        if (command == null) {
            player.sendMessage(line);
            return;
        }
        Text hover = new Text(messages.get(player, "help.hover-command", Map.of("{command}", command.trim())));
        List<BaseComponent> parts = new ArrayList<>();
        for (BaseComponent part : TextComponent.fromLegacyText(line)) {
            part.setClickEvent(new ClickEvent(ClickEvent.Action.SUGGEST_COMMAND, command));
            part.setHoverEvent(new HoverEvent(HoverEvent.Action.SHOW_TEXT, hover));
            parts.add(part);
        }
        if (!send(player, parts)) player.sendMessage(line);
    }

    private void helpFooter(Player player, int page, int pages) {
        Map<String, String> values = Map.of("{page}", String.valueOf(page), "{pages}", String.valueOf(pages));
        List<BaseComponent> parts = new ArrayList<>();
        if (page > 1) pageButton(player, parts, "help.previous", page - 1);
        for (BaseComponent part : TextComponent.fromLegacyText(messages.get(player, "help.page", values))) parts.add(part);
        if (page < pages) pageButton(player, parts, "help.next", page + 1);
        if (!send(player, parts)) player.sendMessage(messages.get(player, "help.page", values));
    }

    private void pageButton(Player player, List<BaseComponent> parts, String key, int target) {
        Text hover = new Text(messages.get(player, "help.hover-page", Map.of("{page}", String.valueOf(target))));
        for (BaseComponent part : TextComponent.fromLegacyText(messages.get(player, key))) {
            part.setClickEvent(new ClickEvent(ClickEvent.Action.RUN_COMMAND, "/dyhomes help " + target));
            part.setHoverEvent(new HoverEvent(HoverEvent.Action.SHOW_TEXT, hover));
            parts.add(part);
        }
    }

    private static boolean send(Player player, List<BaseComponent> parts) {
        try {
            player.spigot().sendMessage(parts.toArray(new BaseComponent[0]));
            return true;
        } catch (UnsupportedOperationException | LinkageError noChatComponents) {
            return false;
        }
    }

    /**
     * The command a help line describes, as typed before its arguments ("/home ", "/dyhomes language "), or null for a
     * line that does not start with a command (a heading).
     */
    static String helpCommand(String line) {
        String plain = org.bukkit.ChatColor.stripColor(org.bukkit.ChatColor.translateAlternateColorCodes('&', line)).trim();
        if (!plain.startsWith("/")) return null;
        for (String separator : new String[]{" » ", " - ", " , ", ", "}) {
            int cut = plain.indexOf(separator);
            if (cut > 0) plain = plain.substring(0, cut);
        }
        StringBuilder command = new StringBuilder();
        for (String word : plain.split(" ")) {
            if (word.isEmpty() || word.startsWith("<") || word.startsWith("[")) break;
            command.append(word).append(' ');
        }
        String result = command.toString();
        int colon = result.indexOf('<');
        return result.isBlank() ? null : colon > 0 ? result.substring(0, colon) : result;
    }

    private void language(CommandSender sender, String[] args) {
        boolean admin = sender.hasPermission("dyhomes.admin");
        if (args.length < 2) {
            messages.send(sender, "general.invalid-language");
            return;
        }
        String code = Commands.matches(args[1], "oto", "otomatik") ? "auto" : args[1].toLowerCase(java.util.Locale.ROOT);
        if (!code.equals("auto") && !Language.codes().contains(code)) {
            messages.send(sender, "general.invalid-language");
            return;
        }
        if (sender instanceof Player player) {
            players.setLanguage(player.getUniqueId(), code);
            messages.send(sender, "general.language-changed", Map.of("{language}", messages.get(sender, "value.language-" + code)));
            return;
        }
        if (!admin) {
            messages.send(sender, "general.no-permission");
            return;
        }
        if (!plugin.applyConfigChanges(Map.of("language.default", code))) {
            messages.send(sender, "general.reload-failed");
            return;
        }
        messages.send(sender, "general.server-language-changed", Map.of("{language}", messages.get(sender, "value.language-" + code)));
    }

    private void reload(CommandSender sender) {
        if (!sender.hasPermission("dyhomes.admin")) {
            messages.send(sender, "general.no-permission");
            return;
        }
        messages.send(sender, plugin.tryReloadPlugin() ? "general.reload" : "general.reload-failed");
    }

    private void importData(CommandSender sender, String[] args) {
        if (!sender.hasPermission("dyhomes.admin")) {
            messages.send(sender, "general.no-permission");
            return;
        }
        boolean husk = args.length >= 2 && Commands.matches(args[1], "huskhomes", "husk");
        if (args.length < 2 || !husk && !Commands.matches(args[1], "essentials", "essentialsx")) {
            messages.send(sender, "import.usage");
            return;
        }
        File plugins = plugin.getDataFolder().getParentFile();
        EssentialsImporter essentials = new EssentialsImporter(plugins, plugin.getLogger());
        HuskHomesImporter huskHomes = new HuskHomesImporter(plugins, new File(plugin.getDataFolder(), "tmp"), plugin.getLogger());
        if (husk ? !huskHomes.present() : !essentials.present()) {
            messages.send(sender, husk ? "import.husk-not-found" : "import.not-found");
            return;
        }
        if (husk && !huskHomes.databaseType().equals("SQLITE")) {
            messages.send(sender, "import.husk-database", Map.of("{type}", huskHomes.databaseType()));
            return;
        }
        if (!importing.compareAndSet(false, true)) {
            messages.send(sender, "import.running");
            return;
        }
        messages.send(sender, "import.started");
        plugin.scheduler().runAsync(() -> {
            try {
                EssentialsImporter.Result read;
                Map<java.util.UUID, String> names = Map.of();
                if (husk) {
                    HuskHomesImporter.Result husked = huskHomes.read();
                    read = new EssentialsImporter.Result();
                    read.homes.addAll(husked.homes);
                    read.warps.addAll(husked.warps);
                    read.skipped = husked.skipped;
                    names = husked.names;
                } else {
                    read = essentials.read();
                }
                int[] counts = apply(read, names);
                plugin.maps().refresh();
                plugin.scheduler().runGlobal(() -> {
                    Map<String, String> values = new java.util.HashMap<>();
                    values.put("{homes}", String.valueOf(counts[0]));
                    values.put("{warps}", String.valueOf(counts[1]));
                    values.put("{spawn}", messages.get(sender, counts[2] == 1 ? "value.yes" : "value.no"));
                    values.put("{kept}", String.valueOf(counts[3]));
                    values.put("{skipped}", String.valueOf(read.skipped + read.unreadable + counts[4]));
                    messages.send(sender, "import.done", values);
                });
            } catch (Exception failure) {
                plugin.getLogger().warning((husk ? "HuskHomes" : "Essentials") + " import failed: " + failure);
                plugin.scheduler().runGlobal(() -> messages.send(sender, "import.failed"));
            } finally {
                importing.set(false);
            }
        });
    }

    /** Adds what DyHomes does not have yet: homes, warps, kept, failed. Never replaces an existing entry. */
    private int[] apply(EssentialsImporter.Result read, Map<java.util.UUID, String> names) {
        int addedHomes = 0, addedWarps = 0, addedSpawn = 0, kept = 0, failed = 0;
        List<java.util.UUID> touched = new ArrayList<>();
        for (Home home : read.homes) {
            if (homes.home(home.owner(), home.name()).isPresent()) {
                kept++;
                continue;
            }
            try {
                homes.put(home);
                addedHomes++;
                touched.add(home.owner());
                if (home.publicHome()) {
                    String owner = names.get(home.owner());
                    if (owner == null) owner = plugin.getServer().getOfflinePlayer(home.owner()).getName();
                    if (owner == null) owner = home.owner().toString().substring(0, 8);
                    publicHomes.update(home, owner, true);
                }
            } catch (IOException failure) {
                failed++;
            }
        }
        for (Warp warp : read.warps) {
            if (warps.warp(warp.name()).isPresent()) {
                kept++;
                continue;
            }
            try {
                warps.put(warp);
                addedWarps++;
            } catch (IOException failure) {
                failed++;
            }
        }
        if (read.spawn != null && spawns.spawn() == null) {
            try {
                spawns.set(read.spawn);
                addedSpawn = 1;
            } catch (IOException failure) {
                failed++;
            }
        }
        // Offline players' homes need not stay in memory after the import.
        for (java.util.UUID owner : touched) if (plugin.getServer().getPlayer(owner) == null) homes.unload(owner);
        return new int[]{addedHomes, addedWarps, addedSpawn, kept, failed};
    }

    @Override
    public List<String> onTabComplete(CommandSender sender, Command command, String alias, String[] args) {
        boolean turkish = messages.language(sender) == Language.TR;
        if (args.length == 1) {
            List<String> options = new ArrayList<>(List.of(turkish ? "yardım" : "help", turkish ? "dil" : "language"));
            if (sender.hasPermission("dyhomes.admin")) {
                options.add(turkish ? "yenile" : "reload");
                options.add(turkish ? "aktar" : "import");
            }
            return Commands.complete(args[0], options);
        }
        if (args.length == 2 && Commands.matches(args[0], "language", "lang", "dil")) {
            List<String> codes = new ArrayList<>();
            codes.add(turkish ? "oto" : "auto");
            codes.addAll(Language.codes());
            return Commands.complete(args[1], codes);
        }
        if (args.length == 2 && Commands.matches(args[0], "import", "aktar") && sender.hasPermission("dyhomes.admin")) {
            return Commands.complete(args[1], List.of("essentials", "huskhomes"));
        }
        return List.of();
    }
}
