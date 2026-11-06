package dev.dyhomes.model;

import java.util.UUID;

/**
 * A server warp. {@code creator} is null for warps created from the console or imported. {@code category},
 * {@code price} (replaces economy.prices.warp) and {@code permission} are optional and null when not set.
 */
public record Warp(String name, SavedLocation location, UUID creator, long createdAt, String category, Double price,
                   String permission) {
    public Warp {
        if (category != null && category.isBlank()) category = null;
        if (permission != null && permission.isBlank()) permission = null;
        if (price != null && (!Double.isFinite(price) || price < 0)) price = null;
    }

    public Warp(String name, SavedLocation location, UUID creator, long createdAt) {
        this(name, location, creator, createdAt, null, null, null);
    }

    public String key() {
        return Names.key(name);
    }

    /** The category compared without case, or null. */
    public String categoryKey() {
        return category == null ? null : Names.key(category);
    }

    /** Moved or recreated here; category, price and permission are kept. */
    public Warp withLocation(SavedLocation moved, UUID by, long at) {
        return new Warp(name, moved, by, at, category, price, permission);
    }

    public Warp withCategory(String value) {
        return new Warp(name, location, creator, createdAt, value, price, permission);
    }
}
