package com.kryonac.kryonAC.combat;

import org.bukkit.util.BoundingBox;
import org.bukkit.util.Vector;

import java.util.Optional;

/**
 * Ray-AABB intersection for transaction-grade reach validation.
 * Pure math — no Bukkit entity dependency beyond BoundingBox.
 */
public final class CombatRaycast {

    private CombatRaycast() {}

    /**
     * @return hit distance along the ray, or empty if no intersection within maxDistance
     */
    public static Optional<Double> rayHitDistance(
            double ox, double oy, double oz,
            double dx, double dy, double dz,
            BoundingBox box,
            double maxDistance
    ) {
        double len = Math.sqrt(dx * dx + dy * dy + dz * dz);
        if (len < 1.0E-9) return Optional.empty();
        dx /= len;
        dy /= len;
        dz /= len;

        double tMin = 0.0;
        double tMax = maxDistance;

        double[] origin = {ox, oy, oz};
        double[] dir = {dx, dy, dz};
        double[] min = {box.getMinX(), box.getMinY(), box.getMinZ()};
        double[] max = {box.getMaxX(), box.getMaxY(), box.getMaxZ()};

        for (int i = 0; i < 3; i++) {
            if (Math.abs(dir[i]) < 1.0E-9) {
                if (origin[i] < min[i] || origin[i] > max[i]) {
                    return Optional.empty();
                }
            } else {
                double inv = 1.0 / dir[i];
                double t1 = (min[i] - origin[i]) * inv;
                double t2 = (max[i] - origin[i]) * inv;
                if (t1 > t2) {
                    double tmp = t1;
                    t1 = t2;
                    t2 = tmp;
                }
                tMin = Math.max(tMin, t1);
                tMax = Math.min(tMax, t2);
                if (tMin > tMax) return Optional.empty();
            }
        }

        return tMin <= maxDistance ? Optional.of(tMin) : Optional.empty();
    }

    public static Optional<Double> rayHitDistance(Vector origin, Vector direction, BoundingBox box, double maxDistance) {
        return rayHitDistance(
                origin.getX(), origin.getY(), origin.getZ(),
                direction.getX(), direction.getY(), direction.getZ(),
                box, maxDistance
        );
    }

    /**
     * Closest point on box surface to a point (used as fallback when ray misses due to lag).
     */
    public static double distanceToBox(double x, double y, double z, BoundingBox box) {
        double cx = clamp(x, box.getMinX(), box.getMaxX());
        double cy = clamp(y, box.getMinY(), box.getMaxY());
        double cz = clamp(z, box.getMinZ(), box.getMaxZ());
        double dx = cx - x;
        double dy = cy - y;
        double dz = cz - z;
        return Math.sqrt(dx * dx + dy * dy + dz * dz);
    }

    private static double clamp(double v, double min, double max) {
        return Math.max(min, Math.min(max, v));
    }
}
