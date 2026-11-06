package dev.dyhomes.command;

import dev.dyhomes.DyHomes;
import dev.dyhomes.lang.MessageService;
import dev.dyhomes.model.SavedLocation;
import dev.dyhomes.storage.SpawnStore;
import dev.dyhomes.teleport.TeleportKind;
import dev.dyhomes.teleport.TeleportService;
import org.bukkit.Location;
import org.bukkit.World;
import org.bukkit.command.Command;
import org.bukkit.command.CommandExecutor;
import org.bukkit.command.CommandSender;
import org.bukkit.command.TabCompleter;
import org.bukkit.entity.Player;

import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/**
 * /spawn and /setspawn. Without /setspawn, /spawn uses the main world's spawn when spawn.use-world-spawn is on.
 * With spawn.per-world each world can have its own spawn; /spawn &lt;world&gt; (dyhomes.spawn.world) goes to another
 * world's spawn.
 */
public class SpawnCommands implements CommandExecutor, TabCompleter {
    private final DyHomes plugin;
    private final MessageService messages;
    private final SpawnStore spawns;
    private final TeleportService teleports;

    public SpawnCommands(DyHomes plugin, MessageService messages, SpawnStore spawns, TeleportService teleports) {
        this.plugin = plugin;
        this.messages = messages;
        this.spawns = spawns;
        this.teleports = teleports;
    }

    @Override
    public boolean onCommand(CommandSender sender, Command command, String label, String[] args) {
        if (!(sender instanceof Player player)) {
            messages.send(sender, "general.player-only");
            return true;
        }
        if (command.getName().equals("setspawn")) {
            setSpawn(player);
            return true;
        }
        if (!sender.hasPermission("dyhomes.spawn")) {
            messages.send(sender, "general.no-permission");
            return true;
        }
        // Players without dyhomes.spawn.world keep the old behaviour: any word other than force is ignored.
        if (args.length > 0 && !Commands.force(args, 0) && sender.hasPermission("dyhomes.spawn.world")) {
            spawnInWorld(player, args);
            return true;
        }
        Location spawn = spawnLocation(player.getWorld());
        if (spawn == null) {
            messages.send(sender, "spawn.not-set");
            return true;
        }
        teleports.request(player, TeleportKind.SPAWN, null, spawn, messages.get(sender, "commands.spawn") + " " + messages.get(sender, "words.force"),
                Commands.force(args, 0));
        return true;
    }

    /** /spawn &lt;world&gt; [force]: the spawn of another world, for administrators. */
    private void spawnInWorld(Player player, String[] args) {
        World world = plugin.getServer().getWorld(args[0]);
        if (world == null) {
            messages.send(player, "spawn.world-not-found", Map.of("{world}", args[0]));
            return;
        }
        Location spawn = worldSpawnLocation(world);
        teleports.request(player, TeleportKind.SPAWN, null, spawn,
                messages.get(player, "commands.spawn") + " " + world.getName() + " " + messages.get(player, "words.force"), Commands.force(args, 1));
    }

    private void setSpawn(Player player) {
        if (!player.hasPermission("dyhomes.setspawn")) {
            messages.send(player, "general.no-permission");
            return;
        }
        Location location = player.getLocation();
        try {
            SavedLocation saved = SavedLocation.of(location);
            if (perWorld()) {
                spawns.setWorld(saved);
                // The first spawn set also becomes the server spawn, used for new players.
                if (spawns.spawn() == null) spawns.set(saved);
            } else {
                spawns.set(saved);
            }
        } catch (IOException failure) {
            plugin.getLogger().warning("Could not save spawn: " + failure.getMessage());
            messages.send(player, "homes.save-failed");
            return;
        }
        if (plugin.getConfig().getBoolean("spawn.set-world-spawn", true)) {
            try {
                location.getWorld().setSpawnLocation(location);
            } catch (RuntimeException ignored) {
                // The DyHomes spawn is saved either way.
            }
        }
        messages.send(player, "spawn.set", Map.of("{world}", location.getWorld().getName(),
                "{x}", String.valueOf(location.getBlockX()), "{y}", String.valueOf(location.getBlockY()),
                "{z}", String.valueOf(location.getBlockZ())));
    }

    private boolean perWorld() {
        return plugin.getConfig().getBoolean("spawn.per-world", false);
    }

    /** The spawn from /setspawn, or the main world's spawn when allowed; null when neither is available. */
    public Location spawnLocation() {
        SavedLocation saved = spawns.spawn();
        if (saved != null) {
            Location location = saved.toLocation();
            if (location != null) return location;
        }
        if (!plugin.getConfig().getBoolean("spawn.use-world-spawn", true)) return null;
        List<World> worlds = plugin.getServer().getWorlds();
        if (worlds.isEmpty()) return null;
        return centred(worlds.get(0).getSpawnLocation());
    }

    /** Where /spawn leads from a world: with spawn.per-world that world's own spawn when set, otherwise the server spawn. */
    public Location spawnLocation(World world) {
        if (perWorld() && world != null) {
            SavedLocation saved = spawns.worldSpawn(world.getName());
            Location location = saved == null ? null : saved.toLocation();
            if (location != null) return location;
        }
        return spawnLocation();
    }

    /** Where a player respawns after dying in {@code world}; the same as {@link #spawnLocation(World)}. */
    public Location respawnLocation(World world) {
        return spawnLocation(world);
    }

    /** /spawn &lt;world&gt;: that world's own spawn when set, the server spawn when it is in that world, else the vanilla spawn. */
    Location worldSpawnLocation(World world) {
        SavedLocation saved = perWorld() ? spawns.worldSpawn(world.getName()) : null;
        if (saved == null && spawns.spawn() != null && spawns.spawn().world().equalsIgnoreCase(world.getName())) saved = spawns.spawn();
        Location location = saved == null ? null : saved.toLocation();
        return location != null ? location : centred(world.getSpawnLocation());
    }

    private static Location centred(Location spawn) {
        return new Location(spawn.getWorld(), spawn.getBlockX() + 0.5, spawn.getBlockY(), spawn.getBlockZ() + 0.5);
    }

    @Override
    public List<String> onTabComplete(CommandSender sender, Command command, String alias, String[] args) {
        if (!command.getName().equals("spawn")) return List.of();
        if (args.length == 1) {
            List<String> options = new ArrayList<>(List.of(messages.get(sender, "words.force")));
            if (sender.hasPermission("dyhomes.spawn.world")) for (World world : plugin.getServer().getWorlds()) options.add(world.getName());
            return Commands.complete(args[0], options);
        }
        if (args.length == 2 && sender.hasPermission("dyhomes.spawn.world"))
            return Commands.complete(args[1], List.of(messages.get(sender, "words.force")));
        return List.of();
    }
}
