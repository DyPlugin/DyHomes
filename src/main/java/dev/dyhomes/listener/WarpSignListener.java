package dev.dyhomes.listener;

import dev.dyhomes.DyHomes;
import dev.dyhomes.command.WarpCommands;
import dev.dyhomes.lang.MessageService;
import dev.dyhomes.model.Warp;
import dev.dyhomes.storage.WarpStore;
import org.bukkit.ChatColor;
import org.bukkit.block.Block;
import org.bukkit.block.Sign;
import org.bukkit.block.sign.Side;
import org.bukkit.block.sign.SignSide;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.block.Action;
import org.bukkit.event.block.SignChangeEvent;
import org.bukkit.event.player.PlayerInteractEvent;
import org.bukkit.inventory.EquipmentSlot;

import java.util.Map;

/**
 * Warp signs (warps.signs): "[Warp]" on the first line and a warp name on the second. A right click runs /warp for that
 * warp, with its permission, price, cooldown, warmup and safety check. Writing one needs dyhomes.warpsign.
 */
public class WarpSignListener implements Listener {
    /** The first line of a finished sign. Only the plugin writes this colour, so a typed "[Warp]" alone does nothing. */
    static final String TITLE = ChatColor.DARK_BLUE + "[Warp]";

    private final DyHomes plugin;
    private final MessageService messages;
    private final WarpStore warps;
    private final WarpCommands commands;
    /** Read on every right click on a block; refreshed by {@link #reload()}. */
    private volatile boolean enabled;

    public WarpSignListener(DyHomes plugin, MessageService messages, WarpStore warps, WarpCommands commands) {
        this.plugin = plugin;
        this.messages = messages;
        this.warps = warps;
        this.commands = commands;
        reload();
    }

    public void reload() {
        enabled = plugin.getConfig().getBoolean("warps.signs", false);
    }

    /** Runs late, so a colour plugin that turns "&amp;1[Warp]" into the finished title is seen as well. */
    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void onSignChange(SignChangeEvent event) {
        if (!enabled || !plain(event.getLine(0)).equalsIgnoreCase("[Warp]")) return;
        Player player = event.getPlayer();
        if (!player.hasPermission("dyhomes.warpsign")) {
            event.setCancelled(true);
            messages.send(player, "general.no-permission");
            return;
        }
        String name = plain(event.getLine(1));
        Warp warp = name.isEmpty() ? null : warps.warp(name).orElse(null);
        if (warp == null) {
            event.setCancelled(true);
            if (name.isEmpty()) messages.send(player, "warps.sign-usage");
            else messages.send(player, "warps.not-found", Map.of("{name}", name));
            return;
        }
        event.setLine(0, TITLE);
        event.setLine(1, warp.name());
        messages.send(player, "warps.sign-created", Map.of("{name}", warp.name()));
    }

    /**
     * LOW: a warp sign inside a protected spawn also works for visitors, unless a plugin already refused the click.
     * Players with dyhomes.warpsign who sneak edit the sign as usual.
     */
    @EventHandler(priority = EventPriority.LOW, ignoreCancelled = true)
    public void onClick(PlayerInteractEvent event) {
        if (!enabled || event.getAction() != Action.RIGHT_CLICK_BLOCK) return;
        Block block = event.getClickedBlock();
        if (block == null || !block.getType().name().endsWith("_SIGN") || !(block.getState() instanceof Sign sign)) return;
        Player player = event.getPlayer();
        String warp = warp(sign, player);
        if (warp == null || player.isSneaking() && player.hasPermission("dyhomes.warpsign")) return;
        event.setCancelled(true); // No sign editor, and nothing is placed or used with the item in hand.
        if (event.getHand() == EquipmentSlot.HAND) commands.visit(player, warp, false);
    }

    /** The warp on the side the player stands at, or null when that side is not a warp sign. */
    private static String warp(Sign sign, Player player) {
        SignSide side;
        try {
            side = sign.getTargetSide(player);
        } catch (LinkageError firstReleasesOf120) {
            String front = warp(sign.getSide(Side.FRONT));
            return front != null ? front : warp(sign.getSide(Side.BACK));
        }
        return warp(side);
    }

    private static String warp(SignSide side) {
        if (side == null || !TITLE.equals(side.getLine(0))) return null;
        String name = plain(side.getLine(1));
        return name.isEmpty() ? null : name;
    }

    private static String plain(String line) {
        return line == null ? "" : ChatColor.stripColor(ChatColor.translateAlternateColorCodes('&', line)).trim();
    }
}
