package com.kryonac.kryonAC.utils;

import org.bukkit.FluidCollisionMode;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.World;
import org.bukkit.util.RayTraceResult;
import org.bukkit.util.Vector;

/**
 * Finds the nearest solid block directly under a player's feet.
 *
 * <p>Only the column the player's hitbox covers counts (0.6 wide: the centre and the four corners). A block next to
 * the player, however low it is, is not under the feet and is never reported. Blocks the player can walk through
 * (grass, flowers, ...) and fluids are skipped; the surface is the real collision shape, so slabs, stairs and
 * snow layers give their true height.</p>
 */
public final class SupportScan {

    /** The block and the height of its top surface (world Y). */
    public record Result(Material material, double topY) {}

    private static final double HALF_WIDTH = 0.3;
    /** The ray starts a little above the feet so a player standing exactly on a surface still hits it. */
    private static final double START_ABOVE_FEET = 0.05;
    private static final double[][] COLUMNS = {
            {0.0, 0.0},
            {-HALF_WIDTH, -HALF_WIDTH}, {-HALF_WIDTH, HALF_WIDTH},
            {HALF_WIDTH, -HALF_WIDTH}, {HALF_WIDTH, HALF_WIDTH}
    };

    private SupportScan() {}

    /**
     * @return the nearest solid block under the feet within {@code maxDepth} blocks, or null when there is none
     *         (void, or a column that is not loaded)
     */
    public static Result below(World world, double x, double feetY, double z, int maxDepth) {
        if (world == null) return null;
        Vector down = new Vector(0, -1, 0);
        Result best = null;
        for (double[] column : COLUMNS) {
            Location origin = new Location(world, x + column[0], feetY + START_ABOVE_FEET, z + column[1]);
            RayTraceResult hit = world.rayTraceBlocks(origin, down, maxDepth + START_ABOVE_FEET,
                    FluidCollisionMode.NEVER, true);
            if (hit == null || hit.getHitBlock() == null) continue;
            double top = hit.getHitPosition().getY();
            if (best == null || top > best.topY()) {
                best = new Result(hit.getHitBlock().getType(), top);
            }
        }
        return best;
    }
}
