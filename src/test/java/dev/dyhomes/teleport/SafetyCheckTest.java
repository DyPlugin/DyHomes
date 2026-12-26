package dev.dyhomes.teleport;

import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.World;
import org.bukkit.block.Block;
import org.bukkit.util.BoundingBox;
import org.bukkit.util.VoxelShape;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.util.HashMap;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.Mockito.*;

class SafetyCheckTest {
    private final World world = mock(World.class);
    private final Map<Integer, Block> column = new HashMap<>();

    @BeforeEach void setUp() {
        when(world.getMinHeight()).thenReturn(-64);
        when(world.getMaxHeight()).thenReturn(320);
        when(world.getBlockAt(anyInt(), anyInt(), anyInt())).thenAnswer(call -> column.computeIfAbsent(call.getArgument(1),
                y -> block(Material.AIR, y)));
    }

    private Block block(Material material, int y) {
        Block block = mock(Block.class);
        boolean solid = material != Material.AIR && material != Material.WATER && material != Material.LAVA
                && material != Material.FIRE;
        when(block.getType()).thenReturn(material);
        when(block.isPassable()).thenReturn(!solid);
        when(block.isLiquid()).thenReturn(material == Material.WATER || material == Material.LAVA);
        shape(block, new BoundingBox(0, 0, 0, 1, material.name().endsWith("_SLAB") ? 0.5 : 1.0, 1));
        return block;
    }

    /** What a player collides with, relative to the block. The outline (getBoundingBox) is a full block here. */
    private static void shape(Block block, BoundingBox... boxes) {
        VoxelShape shape = mock(VoxelShape.class);
        when(shape.getBoundingBoxes()).thenReturn(java.util.List.of(boxes));
        when(block.getCollisionShape()).thenReturn(shape);
        when(block.getBoundingBox()).thenReturn(new BoundingBox(0, 0, 0, 1, 1, 1));
    }

    private void put(int y, Material material, BoundingBox... boxes) {
        Block block = block(material, y);
        shape(block, boxes);
        column.put(y, block);
    }

    private void put(int y, Material material) {
        column.put(y, block(material, y));
    }

    private SafetyCheck.Result at(double y) {
        return SafetyCheck.check(new Location(world, 0.5, y, 0.5), 3);
    }

    @Test void standingOnGroundIsSafe() {
        put(63, Material.STONE);
        assertEquals(SafetyCheck.Result.SAFE, at(64));
    }

    @Test void aWallOrLavaIsRefused() {
        put(63, Material.STONE);
        put(65, Material.STONE);
        assertEquals(SafetyCheck.Result.SUFFOCATION, at(64));
        column.clear();
        put(63, Material.STONE);
        put(64, Material.LAVA);
        assertEquals(SafetyCheck.Result.HAZARD, at(64));
        column.clear();
        put(63, Material.MAGMA_BLOCK);
        assertEquals(SafetyCheck.Result.HAZARD, at(64));
    }

    @Test void shortFallsAreFineLongOnesAreNot() {
        put(60, Material.STONE);
        assertEquals(SafetyCheck.Result.SAFE, at(64), "three blocks of air below is still safe");
        column.clear();
        put(55, Material.STONE);
        assertEquals(SafetyCheck.Result.FALL, at(64));
    }

    @Test void slabsAndWaterCount() {
        put(64, Material.OAK_SLAB);
        assertEquals(SafetyCheck.Result.SAFE, at(64.5), "a home set on a bottom slab");
        column.clear();
        put(64, Material.WATER);
        assertEquals(SafetyCheck.Result.SAFE, at(64), "swimming at the destination");
    }

    /** 1.3.0 compared the outline of the block and refused these homes as blocked. */
    @Test void blocksLowerThanTheirOutlineCanBeStoodOn() {
        put(64, Material.SOUL_SAND, new BoundingBox(0, 0, 0, 1, 0.875, 1));
        assertEquals(SafetyCheck.Result.SAFE, at(64.875), "soul sand");
        put(64, Material.HONEY_BLOCK, new BoundingBox(0.0625, 0, 0.0625, 0.9375, 0.9375, 0.9375));
        assertEquals(SafetyCheck.Result.SAFE, at(64.9375), "honey");
        put(64, Material.SNOW, new BoundingBox(0, 0, 0, 1, 0.25, 1));
        assertEquals(SafetyCheck.Result.SAFE, at(64.25), "three layers of snow");
        assertEquals(SafetyCheck.Result.SUFFOCATION, at(64.0), "inside the snow");
    }

    @Test void theLowerHalfOfStairsIsSafeAndTheUpperHalfBlocks() {
        BoundingBox slab = new BoundingBox(0, 0, 0, 1, 0.5, 1);
        put(64, Material.OAK_STAIRS, slab, new BoundingBox(0, 0.5, 0.8, 1, 1, 1));
        assertEquals(SafetyCheck.Result.SAFE, at(64.5), "beside the step");
        put(64, Material.OAK_STAIRS, slab, new BoundingBox(0, 0.5, 0.5, 1, 1, 1));
        assertEquals(SafetyCheck.Result.SUFFOCATION, at(64.5), "half of the body is in the step");
    }

    /** The API of 1.20.4 has none of these names, so the blocks are mocked. */
    @Test void blocksOf262And264AreKnown() {
        for (String name : new String[]{"SULFUR_SPIKE", "ICICLE"}) {
            assertTrue(SafetyCheck.hazard(name), name);
            put(63, named(name));
            assertEquals(SafetyCheck.Result.HAZARD, at(64), name);
        }
        column.clear();
        put(63, named("BRITTLE_ICE"));
        put(50, Material.STONE);
        assertEquals(SafetyCheck.Result.FALL, at(64), "brittle ice breaks under the player");
        put(62, Material.STONE);
        assertEquals(SafetyCheck.Result.SAFE, at(64), "ground right below the brittle ice");
        put(62, Material.LAVA);
        assertEquals(SafetyCheck.Result.HAZARD, at(64), "lava below the brittle ice");
    }

    private static Material named(String name) {
        Material material = mock(Material.class);
        when(material.name()).thenReturn(name);
        return material;
    }

    @Test void outsideTheWorldHeightIsVoid() {
        assertEquals(SafetyCheck.Result.VOID, at(-64));
        assertEquals(SafetyCheck.Result.VOID, at(319));
    }
}
