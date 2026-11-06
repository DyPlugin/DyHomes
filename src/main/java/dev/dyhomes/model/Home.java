package dev.dyhomes.model;

import java.util.HashSet;
import java.util.Set;
import java.util.UUID;

/**
 * A player's named home. {@code name} keeps the spelling the player typed. A public home can be visited by
 * other players with /phome; {@code invited} players may use it with /home owner:name. {@code description}
 * is shown when hovering over the home in /homes, or null.
 */
public record Home(UUID owner, String name, SavedLocation location, long createdAt, boolean publicHome,
                   String description, Set<UUID> invited) {
    public Home {
        if (description != null && description.isBlank()) description = null;
        invited = invited == null || invited.isEmpty() ? Set.of() : Set.copyOf(invited);
    }

    public Home(UUID owner, String name, SavedLocation location, long createdAt) {
        this(owner, name, location, createdAt, false);
    }

    public Home(UUID owner, String name, SavedLocation location, long createdAt, boolean publicHome) {
        this(owner, name, location, createdAt, publicHome, null, Set.of());
    }

    public String key() {
        return Names.key(name);
    }

    public boolean invites(UUID player) {
        return invited.contains(player);
    }

    public Home withLocation(SavedLocation moved) {
        return new Home(owner, name, moved, createdAt, publicHome, description, invited);
    }

    public Home withPublic(boolean value) {
        return new Home(owner, name, location, createdAt, value, description, invited);
    }

    public Home withName(String renamed) {
        return new Home(owner, renamed, location, createdAt, publicHome, description, invited);
    }

    public Home withDescription(String text) {
        return new Home(owner, name, location, createdAt, publicHome, text, invited);
    }

    /** This home with {@code player} invited (true) or no longer invited (false). */
    public Home withInvite(UUID player, boolean invite) {
        Set<UUID> changed = new HashSet<>(invited);
        if (invite) changed.add(player);
        else changed.remove(player);
        return new Home(owner, name, location, createdAt, publicHome, description, changed);
    }
}
