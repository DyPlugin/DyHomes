package dev.dyhomes.teleport;

import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.World;
import org.bukkit.block.Block;
import org.bukkit.util.BoundingBox;

import java.util.Set;

/**
 * Checks a saved destination just before teleporting: room for the body, nothing burning at the feet and
 * ground within a short fall. Builds change after a home is set; this catches lava, walls and removed floors.
 * Must run on the thread that owns the destination.
 */
public final class SafetyCheck {
    public enum Result { SAFE, SUFFOCATION, HAZARD, FALL, VOID }

    /**
     * Compared by name, so blocks that older servers do not have are simply never found there.
     * SULFUR_SPIKE came with 26.2 and ICICLE with 26.4; both hurt like pointed dripstone.
     */
    private static final Set<String> HAZARDS = Set.of("LAVA", "FIRE", "SOUL_FIRE", "CAMPFIRE", "SOUL_CAMPFIRE",
            "MAGMA_BLOCK", "CACTUS", "SWEET_BERRY_BUSH", "WITHER_ROSE", "POWDER_SNOW", "POINTED_DRIPSTONE", "SULFUR_SPIKE", "ICICLE");
    /** Blocks that break under a player who stands on them (26.4); what is below them decides. */
    private static final Set<String> BREAKING = Set.of("BRITTLE_ICE");

    private static final double BODY_HEIGHT = 1.8D, TOLERANCE = 1.0E-3D;
    /** Half a player's width, a little less so that touching a wall is not standing in it. */
    private static final double BODY_HALF_WIDTH = 0.3D - TOLERANCE;

    private enum Fit { CLEAR, STANDING_ON, BLOCKED }

    private SafetyCheck() {
    }

    public static Result check(Location location, int maxFall) {
        World world = location.getWorld();
        if (world == null) return Result.VOID;
        int x = location.getBlockX(), y = location.getBlockY(), z = location.getBlockZ();
        int top = (int) Math.floor(location.getY() + 1.79D);
        if (y <= world.getMinHeight() || top >= world.getMaxHeight()) return Result.VOID;
        Block feet = world.getBlockAt(x, y, z);
        // A home set on a slab, carpet, soul sand or snow stands inside the lower block's cell, on top of its shape.
        boolean standing = false;
        for (int bodyY = y; bodyY <= top; bodyY++) {
            Block body = bodyY == y ? feet : world.getBlockAt(x, bodyY, z);
            Material type = body.getType();
            if (hazard(type.name())) return Result.HAZARD;
            if (body.isPassable()) continue;
            Fit fit = fit(body, bodyY, location);
            if (fit == Fit.BLOCKED) return Result.SUFFOCATION;
            if (fit == Fit.STANDING_ON && !breaking(type.name())) standing = true;
        }
        if (standing || feet.isLiquid()) return Result.SAFE; // Water at the feet: the player swims, no fall.
        for (int depth = 1; depth <= Math.max(0, maxFall) + 1; depth++) {
            int groundY = y - depth;
            if (groundY < world.getMinHeight()) return Result.VOID;
            Block ground = world.getBlockAt(x, groundY, z);
            String type = ground.getType().name();
            if (hazard(type)) return Result.HAZARD;
            if (breaking(type)) continue;
            if (!ground.isPassable() || ground.isLiquid()) return Result.SAFE;
        }
        return Result.FALL;
    }

    /**
     * Whether a player's body at the location touches the block's collision shape. The shape is used because the
     * bounding box is the outline, which is higher than what a player stands on for soul sand, mud, honey and snow.
     */
    private static Fit fit(Block block, int blockY, Location location) {
        double x = location.getX() - location.getBlockX(), z = location.getZ() - location.getBlockZ();
        double feet = location.getY() - blockY, head = feet + BODY_HEIGHT;
        Fit fit = Fit.CLEAR;
        for (BoundingBox box : block.getCollisionShape().getBoundingBoxes()) {
            if (box.getMaxX() <= x - BODY_HALF_WIDTH || box.getMinX() >= x + BODY_HALF_WIDTH
                    || box.getMaxZ() <= z - BODY_HALF_WIDTH || box.getMinZ() >= z + BODY_HALF_WIDTH) continue;
            if (box.getMaxY() <= feet + TOLERANCE) fit = Fit.STANDING_ON;
            else if (box.getMinY() < head - TOLERANCE) return Fit.BLOCKED;
        }
        return fit;
    }

    static boolean hazard(String material) {
        return HAZARDS.contains(material);
    }

    static boolean breaking(String material) {
        return BREAKING.contains(material);
    }
}
