package dev.dyhomes.command;

import dev.dyhomes.lang.MessageService;
import net.md_5.bungee.api.chat.BaseComponent;
import net.md_5.bungee.api.chat.ClickEvent;
import net.md_5.bungee.api.chat.HoverEvent;
import net.md_5.bungee.api.chat.TextComponent;
import net.md_5.bungee.api.chat.hover.content.Text;
import org.bukkit.Bukkit;
import org.bukkit.OfflinePlayer;
import org.bukkit.command.CommandSender;
import org.bukkit.entity.Player;

import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/** Helpers shared by the command classes. */
final class Commands {
    private Commands() {
    }

    static boolean matches(String value, String... options) {
        if (value == null) return false;
        String normalized = value.toLowerCase(Locale.ROOT);
        for (String option : options) if (normalized.equals(option)) return true;
        return false;
    }

    /** "force" or Turkish "zorla" as the last argument skips the destination safety check. */
    static boolean force(String[] args, int index) {
        return args.length > index && matches(args[index], "force", "zorla", "-f");
    }

    static List<String> complete(String typed, Collection<String> options) {
        String prefix = typed.toLowerCase(Locale.ROOT);
        List<String> result = new ArrayList<>();
        for (String option : options) if (option.toLowerCase(Locale.ROOT).startsWith(prefix)) result.add(option);
        return result;
    }

    /** "world » x, y, z" for hover text, from list.hover-location. */
    static String location(CommandSender sender, MessageService messages, dev.dyhomes.model.SavedLocation location) {
        return messages.get(sender, "list.hover-location", Map.of("{world}", location.world(), "{x}", String.valueOf(location.blockX()),
                "{y}", String.valueOf(location.blockY()), "{z}", String.valueOf(location.blockZ())));
    }

    /**
     * A clickable button that runs {@code command}, with a hover hint. The console, and servers without chat
     * components, get the {@code hintKey} message with the command to type instead.
     */
    static void button(CommandSender sender, MessageService messages, String labelKey, String hoverKey, String command, String hintKey) {
        Map<String, String> values = Map.of("{command}", command);
        if (sender instanceof Player player) {
            List<BaseComponent> parts = new ArrayList<>();
            Text hover = new Text(messages.get(sender, hoverKey, values));
            for (BaseComponent part : TextComponent.fromLegacyText(messages.get(sender, labelKey, values))) {
                part.setClickEvent(new ClickEvent(ClickEvent.Action.RUN_COMMAND, command));
                part.setHoverEvent(new HoverEvent(HoverEvent.Action.SHOW_TEXT, hover));
                parts.add(part);
            }
            try {
                player.spigot().sendMessage(parts.toArray(new BaseComponent[0]));
                return;
            } catch (UnsupportedOperationException | LinkageError noChatComponents) {
                // Plain hint below.
            }
        }
        messages.send(sender, hintKey, values);
    }

    private static final boolean CACHED_PROFILES = hasCachedProfiles();

    /**
     * A player by exact online name, then by a name the server has seen before. Null when unknown. Online players
     * and (on Paper) the server's profile cache are asked first; only then are all known players searched, which
     * reads the whole player list.
     */
    @SuppressWarnings("deprecation")
    static OfflinePlayer player(String name) {
        Player online = Bukkit.getPlayerExact(name);
        if (online != null) return online;
        for (Player player : Bukkit.getOnlinePlayers()) if (player.getName().equalsIgnoreCase(name)) return player;
        if (CACHED_PROFILES) {
            try {
                OfflinePlayer cached = Bukkit.getOfflinePlayerIfCached(name);
                if (cached != null && (cached.hasPlayedBefore() || cached.isOnline())) return cached;
            } catch (RuntimeException | LinkageError ignored) {
                // Fall back to the full search below.
            }
        }
        for (OfflinePlayer known : Bukkit.getOfflinePlayers()) {
            if (known.getName() != null && known.getName().equalsIgnoreCase(name)) return known;
        }
        return null;
    }

    private static boolean hasCachedProfiles() {
        try {
            Bukkit.class.getMethod("getOfflinePlayerIfCached", String.class);
            return true;
        } catch (NoSuchMethodException | LinkageError missing) {
            return false;
        }
    }

    /**
     * Sends a header and a line of names. For players each name is clickable and runs {@code command + name};
     * the console gets plain text.
     */
    static void sendNames(CommandSender sender, MessageService messages, String header, Map<String, String> values,
                          List<String> names, String command) {
        sendNames(sender, messages, header, values, names, command, List.of());
    }

    /** As above; names in {@code highlighted} (public homes) use the list.name-public format. */
    static void sendNames(CommandSender sender, MessageService messages, String header, Map<String, String> values,
                          List<String> names, String command, List<String> highlighted) {
        sendNames(sender, messages, header, values, names, command, highlighted, name -> null);
    }

    /**
     * As above; {@code details} gives extra hover lines for a name (a home's description, who it is shared with),
     * shown above the click hint, or null for none.
     */
    static void sendNames(CommandSender sender, MessageService messages, String header, Map<String, String> values,
                          List<String> names, String command, List<String> highlighted,
                          java.util.function.Function<String, String> details) {
        messages.send(sender, header, values);
        if (!(sender instanceof Player player)) {
            sender.sendMessage(messages.get(sender, "list.names", Map.of("{names}", String.join(", ", names))));
            return;
        }
        String hover = messages.get(sender, "list.hover");
        String separator = messages.get(sender, "list.separator");
        List<BaseComponent> parts = new ArrayList<>();
        for (BaseComponent part : TextComponent.fromLegacyText(messages.get(sender, "list.names", Map.of("{names}", "")))) parts.add(part);
        for (int i = 0; i < names.size(); i++) {
            if (i > 0) for (BaseComponent part : TextComponent.fromLegacyText(separator)) parts.add(part);
            String name = names.get(i);
            String format = highlighted.contains(name) ? "list.name-public" : "list.name";
            String extra = details.apply(name);
            String text = hover.replace("{command}", command + name);
            Text hoverText = new Text(extra == null ? text : extra + "\n" + text);
            for (BaseComponent part : TextComponent.fromLegacyText(messages.get(sender, format, Map.of("{name}", name)))) {
                part.setClickEvent(new ClickEvent(ClickEvent.Action.RUN_COMMAND, command + name));
                part.setHoverEvent(new HoverEvent(HoverEvent.Action.SHOW_TEXT, hoverText));
                parts.add(part);
            }
        }
        try {
            player.spigot().sendMessage(parts.toArray(new BaseComponent[0]));
        } catch (UnsupportedOperationException | LinkageError noChatComponents) {
            // CraftBukkit without Spigot has no chat components; the list is sent as plain text instead.
            player.sendMessage(messages.get(sender, "list.names", Map.of("{names}", String.join(", ", names))));
        }
    }
}
