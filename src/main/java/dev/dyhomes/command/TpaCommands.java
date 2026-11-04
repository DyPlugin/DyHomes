package dev.dyhomes.command;

import dev.dyhomes.DyHomes;
import dev.dyhomes.lang.MessageService;
import dev.dyhomes.storage.PlayerDataStore;
import dev.dyhomes.teleport.TeleportKind;
import dev.dyhomes.teleport.TeleportService;
import dev.dyhomes.teleport.TpaService;
import net.md_5.bungee.api.chat.BaseComponent;
import net.md_5.bungee.api.chat.ClickEvent;
import net.md_5.bungee.api.chat.TextComponent;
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
 * /tpa, /tpahere, /tpaccept, /tpdeny, /tpacancel and /tpatoggle. The player who moves goes through the usual teleport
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
                Bukkit.dispatchCommand(sender, "essentials:" + name + (args.length > 0 ? " " + String.join(" ", args) : ""));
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
            case "tpaccept" -> answer(player, args, true);
            case "tpdeny" -> answer(player, args, false);
            case "tpacancel" -> cancel(player);
            case "tpatoggle" -> toggle(player);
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
        long lifetime = Math.max(10, plugin.getConfig().getInt("tpa.expire-seconds", 60)) * 1000L;
        Map<String, String> values = Map.of("{player}", target.getName(), "{seconds}", String.valueOf(lifetime / 1000L));
        switch (tpa.send(player.getUniqueId(), player.getName(), target.getUniqueId(), target.getName(), direction, lifetime,
                System.currentTimeMillis())) {
            case SELF -> messages.send(player, "tpa.self");
            case TARGET_DISABLED -> messages.send(player, "tpa.target-disabled", values);
            case SENT, REPLACED -> {
                messages.send(player, direction == TpaService.Direction.TO ? "tpa.sent" : "tpa.sent-here", values);
                Map<String, String> incoming = Map.of("{player}", player.getName(), "{seconds}", String.valueOf(lifetime / 1000L));
                messages.send(target, direction == TpaService.Direction.TO ? "tpa.received" : "tpa.received-here", incoming);
                buttons(target, player.getName());
            }
        }
    }

    /** Clickable accept and deny under an incoming request; plain text where chat components are missing. */
    private void buttons(Player target, String senderName) {
        List<BaseComponent> parts = new ArrayList<>();
        for (BaseComponent part : TextComponent.fromLegacyText(messages.get(target, "tpa.accept-button"))) {
            part.setClickEvent(new ClickEvent(ClickEvent.Action.RUN_COMMAND, "/dyhomes:tpaccept " + senderName));
            parts.add(part);
        }
        parts.add(new TextComponent(" "));
        for (BaseComponent part : TextComponent.fromLegacyText(messages.get(target, "tpa.deny-button"))) {
            part.setClickEvent(new ClickEvent(ClickEvent.Action.RUN_COMMAND, "/dyhomes:tpdeny " + senderName));
            parts.add(part);
        }
        try {
            target.spigot().sendMessage(parts.toArray(new BaseComponent[0]));
        } catch (UnsupportedOperationException | LinkageError noChatComponents) {
            messages.send(target, "tpa.answer-hint", Map.of("{player}", senderName));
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
        Player mover = request.direction() == TpaService.Direction.TO ? sender : player;
        Player anchor = mover == sender ? player : sender;
        // Read the destination on the anchor's own thread (Folia), then start the teleport on the mover's.
        plugin.scheduler().run(anchor, () -> {
            Location destination = anchor.getLocation().clone();
            plugin.scheduler().run(mover, () -> teleports.request(mover, TeleportKind.TPA, anchor.getName(), destination, null, false, null));
        });
    }

    private void cancel(Player player) {
        TpaService.Request request = tpa.cancel(player.getUniqueId(), System.currentTimeMillis());
        if (request == null) {
            messages.send(player, "tpa.cancel-none");
            return;
        }
        messages.send(player, "tpa.cancelled", Map.of("{player}", request.targetName()));
        Player target = Bukkit.getPlayer(request.target());
        if (target != null) messages.send(target, "tpa.cancelled-by", Map.of("{player}", player.getName()));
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

    @EventHandler
    public void onJoin(PlayerJoinEvent event) {
        tpa.setAccepting(event.getPlayer().getUniqueId(), playerData.tpaAccepting(event.getPlayer().getUniqueId()));
    }

    @EventHandler
    public void onQuit(PlayerQuitEvent event) {
        tpa.forget(event.getPlayer().getUniqueId());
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
