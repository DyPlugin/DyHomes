package dev.dyhomes.command;

import dev.dyhomes.DyHomes;
import dev.dyhomes.lang.MessageService;
import dev.dyhomes.storage.PlayerDataStore;
import dev.dyhomes.teleport.TeleportKind;
import dev.dyhomes.teleport.TeleportService;
import dev.dyhomes.teleport.TpaService;
import net.md_5.bungee.api.chat.BaseComponent;
import net.md_5.bungee.api.chat.ClickEvent;
import net.md_5.bungee.api.chat.HoverEvent;
import net.md_5.bungee.api.chat.TextComponent;
import net.md_5.bungee.api.chat.hover.content.Text;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.command.Command;
import org.bukkit.command.CommandExecutor;
import org.bukkit.command.CommandSender;
import org.bukkit.command.TabCompleter;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.event.player.PlayerQuitEvent;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/**
 * /tpa, /tpahere, /tpaall, /tpaccept, /tpdeny, /tpacancel, /tpatoggle and /tpauto. The player who moves goes through the usual teleport
 * flow (cooldown, price, safety check, warmup, /back). With tpa.enabled: auto and EssentialsX installed, the commands
 * are passed on to EssentialsX so its /tpa keeps working.
 */
public class TpaCommands implements CommandExecutor, TabCompleter, Listener {
    private final DyHomes plugin;
    private final MessageService messages;
    private final TeleportService teleports;
    private final TpaService tpa;
    private final PlayerDataStore playerData;

    public TpaCommands(DyHomes plugin, MessageService messages, TeleportService teleports, TpaService tpa, PlayerDataStore playerData) {
        this.plugin = plugin;
        this.messages = messages;
        this.teleports = teleports;
        this.tpa = tpa;
        this.playerData = playerData;
    }

    /** true, false, or auto: on unless EssentialsX is installed. */
    public static boolean enabled(DyHomes plugin) {
        Object value = plugin.getConfig().get("tpa.enabled", "auto");
        if (value instanceof Boolean on) return on;
        return !essentials();
    }

    private static boolean essentials() {
        return Bukkit.getPluginManager().isPluginEnabled("Essentials");
    }

    @Override
    public boolean onCommand(CommandSender sender, Command command, String label, String[] args) {
        String name = command.getName();
        if (!enabled(plugin)) {
            if (essentials()) {
                // EssentialsX calls this one /tptoggle; the other names are the same.
                String theirs = name.equals("tpatoggle") ? "tptoggle" : name;
                Bukkit.dispatchCommand(sender, "essentials:" + theirs + (args.length > 0 ? " " + String.join(" ", args) : ""));
            } else {
                messages.send(sender, "tpa.disabled");
            }
            return true;
        }
        if (!(sender instanceof Player player)) {
            messages.send(sender, "general.player-only");
            return true;
        }
        switch (name) {
            case "tpa" -> send(player, args, TpaService.Direction.TO);
            case "tpahere" -> send(player, args, TpaService.Direction.HERE);
            case "tpaall" -> sendAll(player);
            case "tpaccept" -> answer(player, args, true);
            case "tpdeny" -> answer(player, args, false);
            case "tpacancel" -> cancel(player);
            case "tpatoggle" -> toggle(player);
            case "tpauto" -> toggleAuto(player);
            default -> messages.send(sender, "general.unknown-command");
        }
        return true;
    }

    private void send(Player player, String[] args, TpaService.Direction direction) {
        String permission = direction == TpaService.Direction.TO ? "dyhomes.tpa" : "dyhomes.tpahere";
        if (!player.hasPermission(permission)) {
            messages.send(player, "general.no-permission");
            return;
        }
        if (direction == TpaService.Direction.HERE && !plugin.getConfig().getBoolean("tpa.here", true)) {
            messages.send(player, "tpa.here-disabled");
            return;
        }
        if (args.length < 1) {
            messages.send(player, direction == TpaService.Direction.TO ? "tpa.usage" : "tpa.usage-here");
            return;
        }
        Player target = Bukkit.getPlayerExact(args[0]);
        if (target == null || !player.canSee(target)) {
            messages.send(player, "general.player-not-found", Map.of("{player}", args[0]));
            return;
        }
        if (direction == TpaService.Direction.TO) {
            long remaining = teleports.cooldownRemaining(player, TeleportKind.TPA);
            if (remaining > 0) {
                messages.send(player, "teleport.cooldown", Map.of("{time}", teleports.formatTime(player, remaining), "{name}", ""));
                return;
            }
        }
        if (requestCooldown(player)) return;
        long lifetime = Math.max(10, plugin.getConfig().getInt("tpa.expire-seconds", 60)) * 1000L;
        Map<String, String> values = Map.of("{player}", target.getName(), "{seconds}", String.valueOf(lifetime / 1000L));
        switch (tpa.send(player.getUniqueId(), player.getName(), target.getUniqueId(), target.getName(), direction, lifetime,
                System.currentTimeMillis())) {
            case SELF -> messages.send(player, "tpa.self");
            case TARGET_DISABLED -> messages.send(player, "tpa.target-disabled", values);
            case SENT, REPLACED -> {
                messages.send(player, direction == TpaService.Direction.TO ? "tpa.sent" : "tpa.sent-here", values);
                if (autoAccept(target, player)) return;
                Map<String, String> incoming = Map.of("{player}", player.getName(), "{seconds}", String.valueOf(lifetime / 1000L));
                messages.send(target, direction == TpaService.Direction.TO ? "tpa.received" : "tpa.received-here", incoming);
                buttons(target, player.getName());
            }
        }
    }

    /**
     * /tpauto: when the target turned it on (tpa.auto-accept, dyhomes.tpauto), the request from {@code sender} is
     * accepted at once. True when it was.
     */
    private boolean autoAccept(Player target, Player sender) {
        if (!plugin.getConfig().getBoolean("tpa.auto-accept", true) || !target.hasPermission("dyhomes.tpauto")
                || !playerData.tpaAuto(target.getUniqueId())) return false;
        TpaService.Request request = tpa.take(target.getUniqueId(), sender.getName(), System.currentTimeMillis());
        if (request == null) return false;
        messages.send(target, "tpa.auto-accepted", Map.of("{player}", sender.getName()));
        messages.send(sender, "tpa.accepted", Map.of("{player}", target.getName()));
        start(request, sender, target);
        return true;
    }

    /** True (and tells the player) while tpa.request-cooldown keeps them from sending another request. */
    private boolean requestCooldown(Player player) {
        if (player.hasPermission("dyhomes.bypass.cooldown")) return false;
        long cooldown = Math.max(0, plugin.getConfig().getInt("tpa.request-cooldown", 0)) * 1000L;
        long remaining = tpa.cooldownRemaining(player.getUniqueId(), cooldown, System.currentTimeMillis());
        if (remaining <= 0) return false;
        messages.send(player, "tpa.request-cooldown", Map.of("{time}", teleports.formatTime(player, (remaining + 999L) / 1000L)));
        return true;
    }

    /** /tpaall: asks every other online player to come to you (tpa.all, dyhomes.tpaall). */
    private void sendAll(Player player) {
        if (!player.hasPermission("dyhomes.tpaall")) {
            messages.send(player, "general.no-permission");
            return;
        }
        if (!plugin.getConfig().getBoolean("tpa.all", true) || !plugin.getConfig().getBoolean("tpa.here", true)) {
            messages.send(player, "tpa.all-disabled");
            return;
        }
        if (requestCooldown(player)) return;
        Map<java.util.UUID, String> targets = new java.util.LinkedHashMap<>();
        Map<java.util.UUID, Player> online = new java.util.HashMap<>();
        for (Player other : Bukkit.getOnlinePlayers()) {
            if (other.equals(player) || !player.canSee(other)) continue;
            targets.put(other.getUniqueId(), other.getName());
            online.put(other.getUniqueId(), other);
        }
        long lifetime = Math.max(10, plugin.getConfig().getInt("tpa.expire-seconds", 60)) * 1000L;
        List<java.util.UUID> asked = tpa.sendAll(player.getUniqueId(), player.getName(), targets, lifetime, System.currentTimeMillis());
        if (asked.isEmpty()) {
            messages.send(player, "tpa.all-none");
            return;
        }
        messages.send(player, "tpa.sent-all", Map.of("{count}", String.valueOf(asked.size()), "{seconds}", String.valueOf(lifetime / 1000L)));
        Map<String, String> incoming = Map.of("{player}", player.getName(), "{seconds}", String.valueOf(lifetime / 1000L));
        for (java.util.UUID id : asked) {
            Player target = online.get(id);
            if (autoAccept(target, player)) continue;
            messages.send(target, "tpa.received-here", incoming);
            buttons(target, player.getName());
        }
    }

    /** Clickable accept and deny under an incoming request, with a hover hint; plain text where chat components are missing. */
    private void buttons(Player target, String senderName) {
        List<BaseComponent> parts = new ArrayList<>();
        Map<String, String> values = Map.of("{player}", senderName);
        button(parts, messages.get(target, "tpa.accept-button"), messages.get(target, "tpa.accept-hover", values), "/dyhomes:tpaccept " + senderName);
        parts.add(new TextComponent(" "));
        button(parts, messages.get(target, "tpa.deny-button"), messages.get(target, "tpa.deny-hover", values), "/dyhomes:tpdeny " + senderName);
        try {
            target.spigot().sendMessage(parts.toArray(new BaseComponent[0]));
        } catch (UnsupportedOperationException | LinkageError noChatComponents) {
            messages.send(target, "tpa.answer-hint", Map.of("{player}", senderName));
        }
    }

    private static void button(List<BaseComponent> parts, String label, String hover, String command) {
        Text hoverText = new Text(hover);
        for (BaseComponent part : TextComponent.fromLegacyText(label)) {
            part.setClickEvent(new ClickEvent(ClickEvent.Action.RUN_COMMAND, command));
            part.setHoverEvent(new HoverEvent(HoverEvent.Action.SHOW_TEXT, hoverText));
            parts.add(part);
        }
    }

    private void answer(Player player, String[] args, boolean accept) {
        if (!player.hasPermission("dyhomes.tpa") && !player.hasPermission("dyhomes.tpahere")) {
            messages.send(player, "general.no-permission");
            return;
        }
        TpaService.Request request = tpa.take(player.getUniqueId(), args.length > 0 ? args[0] : null, System.currentTimeMillis());
        if (request == null) {
            messages.send(player, args.length > 0 ? "tpa.none-from" : "tpa.none", Map.of("{player}", args.length > 0 ? args[0] : ""));
            return;
        }
        Player sender = Bukkit.getPlayer(request.sender());
        if (sender == null) {
            messages.send(player, "tpa.offline", Map.of("{player}", request.senderName()));
            return;
        }
        if (!accept) {
            messages.send(player, "tpa.denied-you", Map.of("{player}", sender.getName()));
            messages.send(sender, "tpa.denied", Map.of("{player}", player.getName()));
            return;
        }
        messages.send(player, "tpa.accepted-you", Map.of("{player}", sender.getName()));
        messages.send(sender, "tpa.accepted", Map.of("{player}", player.getName()));
        start(request, sender, player);
    }

    /** Starts the teleport of an accepted request: {@code sender} sent it, {@code player} accepted it. */
    private void start(TpaService.Request request, Player sender, Player player) {
        Player mover = request.direction() == TpaService.Direction.TO ? sender : player;
        Player anchor = mover == sender ? player : sender;
        // Read the destination on the anchor's own thread (Folia), then start the teleport on the mover's.
        plugin.scheduler().run(anchor, () -> {
            Location destination = anchor.getLocation().clone();
            plugin.scheduler().run(mover, () -> teleports.request(mover, TeleportKind.TPA, anchor.getName(), destination, null, false, null));
        });
    }

    private void cancel(Player player) {
        List<TpaService.Request> requests = tpa.cancel(player.getUniqueId(), System.currentTimeMillis());
        if (requests.isEmpty()) {
            messages.send(player, "tpa.cancel-none");
            return;
        }
        if (requests.size() == 1) messages.send(player, "tpa.cancelled", Map.of("{player}", requests.get(0).targetName()));
        else messages.send(player, "tpa.cancelled-all", Map.of("{count}", String.valueOf(requests.size())));
        for (TpaService.Request request : requests) {
            Player target = Bukkit.getPlayer(request.target());
            if (target != null) messages.send(target, "tpa.cancelled-by", Map.of("{player}", player.getName()));
        }
    }

    private void toggle(Player player) {
        if (!player.hasPermission("dyhomes.tpatoggle")) {
            messages.send(player, "general.no-permission");
            return;
        }
        boolean accepting = tpa.toggle(player.getUniqueId());
        playerData.setTpaAccepting(player.getUniqueId(), accepting);
        messages.send(player, accepting ? "tpa.toggled-on" : "tpa.toggled-off");
    }

    /** /tpauto: accept incoming requests at once, or ask again (tpa.auto-accept, dyhomes.tpauto). */
    private void toggleAuto(Player player) {
        if (!player.hasPermission("dyhomes.tpauto")) {
            messages.send(player, "general.no-permission");
            return;
        }
        if (!plugin.getConfig().getBoolean("tpa.auto-accept", true)) {
            messages.send(player, "tpa.auto-disabled");
            return;
        }
        boolean auto = !playerData.tpaAuto(player.getUniqueId());
        playerData.setTpaAuto(player.getUniqueId(), auto);
        messages.send(player, auto ? "tpa.auto-on" : "tpa.auto-off");
    }

    @EventHandler
    public void onJoin(PlayerJoinEvent event) {
        loadChoice(event.getPlayer());
    }

    /** Applies the player's saved /tpatoggle choice; also called for players already online when the plugin starts. */
    public void loadChoice(Player player) {
        tpa.setAccepting(player.getUniqueId(), playerData.tpaAccepting(player.getUniqueId()));
    }

    @EventHandler
    public void onQuit(PlayerQuitEvent event) {
        tpa.forget(event.getPlayer().getUniqueId());
        playerData.forget(event.getPlayer().getUniqueId());
    }

    @Override
    public List<String> onTabComplete(CommandSender sender, Command command, String alias, String[] args) {
        if (args.length != 1 || !enabled(plugin) || !(sender instanceof Player player)) return List.of();
        String name = command.getName();
        if (name.equals("tpa") || name.equals("tpahere")) {
            List<String> names = new ArrayList<>();
            for (Player online : Bukkit.getOnlinePlayers()) if (!online.equals(player) && player.canSee(online)) names.add(online.getName());
            return Commands.complete(args[0], names);
        }
        if (name.equals("tpaccept") || name.equals("tpdeny")) {
            List<String> names = new ArrayList<>();
            for (TpaService.Request request : tpa.incoming(player.getUniqueId(), System.currentTimeMillis())) names.add(request.senderName());
            return Commands.complete(args[0], names);
        }
        return List.of();
    }
}
