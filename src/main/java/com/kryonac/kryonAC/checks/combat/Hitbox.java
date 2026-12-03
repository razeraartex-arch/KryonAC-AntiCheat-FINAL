package com.kryonac.kryonAC.checks.combat;

import com.kryonac.kryonAC.KryonAC;
import com.kryonac.kryonAC.checks.Check;
import com.kryonac.kryonAC.checks.CheckType;
import com.kryonac.kryonAC.utils.CheckUtils;
import com.kryonac.kryonAC.utils.Thresholds;
import com.kryonac.kryonAC.utils.TpsUtil;
import org.bukkit.GameMode;
import org.bukkit.Location;
import org.bukkit.entity.LivingEntity;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.entity.EntityDamageByEntityEvent;

import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

public class Hitbox implements Check, Listener {

    private final KryonAC plugin;
    private boolean enabled = true;
    private final Map<UUID, HitboxData> playerData = new ConcurrentHashMap<>();

    private static final double PLAYER_WIDTH = 0.6;
    private static final double PLAYER_HEIGHT = 1.8;
    private static final double EPSILON = 0.001;

    private int bufferThreshold;
    private int minAttacks;
    private int missWindow;
    private double hitboxExpansion;

    public Hitbox(KryonAC plugin) {
        this.plugin = plugin;
        reloadConfig();
    }

    @Override
    public void reloadConfig() {
        this.bufferThreshold = Thresholds.getInt("hitbox", "buffer-threshold", 2);
        this.minAttacks = Thresholds.getInt("hitbox", "min-attacks", 5);
        this.missWindow = Thresholds.getInt("hitbox", "miss-window", 20);
        this.hitboxExpansion = Thresholds.get("hitbox", "hitbox-expansion", 0.1);
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void onEntityDamage(EntityDamageByEntityEvent event) {
        if (!enabled) return;
        if (TpsUtil.isCriticalTps()) return;
        if (!(event.getDamager() instanceof Player)) return;
        Player attacker = (Player) event.getDamager();
        if (!(event.getEntity() instanceof LivingEntity)) return;
        LivingEntity target = (LivingEntity) event.getEntity();
        if (attacker.getGameMode() == GameMode.CREATIVE || attacker.getGameMode() == GameMode.SPECTATOR) return;
        if (CheckUtils.shouldSkipCombat(attacker)) return;
        if (CheckUtils.shouldSkipBedrock(attacker, "Hitbox")) return;

        UUID uuid = attacker.getUniqueId();
        HitboxData data = playerData.computeIfAbsent(uuid, k -> new HitboxData());

        try {
            data.totalAttacks++;

            Location eyeLoc = attacker.getEyeLocation();
            double ex = eyeLoc.getX();
            double ey = eyeLoc.getY();
            double ez = eyeLoc.getZ();

            float yaw = eyeLoc.getYaw();
            float pitch = eyeLoc.getPitch();

            double[] lookVec = getLookVector(yaw, pitch);
            double lx = lookVec[0], ly = lookVec[1], lz = lookVec[2];

            Box targetBox = getEntityBox(target);
            double[] intersection = rayIntersectAABB(ex, ey, ez, lx, ly, lz, targetBox);

            if (intersection == null) {
                data.missCount++;
                data.consecutiveMisses++;

                if (data.totalAttacks >= minAttacks && data.consecutiveMisses >= missWindow) {
                    data.buffer++;
                    if (data.buffer >= bufferThreshold) {
                        double missRate = (double) data.missCount / data.totalAttacks * 100;
                        flag(attacker, "Hitbox mismatch: rotation misses target "
                                + String.format("%.0f", missRate) + "% (" + data.missCount + "/" + data.totalAttacks
                                + " attacks, " + data.consecutiveMisses + " consecutive misses)", "A");
                        data.buffer = 0;
                        data.totalAttacks = 0;
                        data.missCount = 0;
                        data.consecutiveMisses = 0;
                    }
                }
            } else {
                data.consecutiveMisses = 0;
                data.buffer = Math.max(0, data.buffer - 1);
            }

        } catch (Exception e) {
            plugin.getLogger().warning("[KryonAC] Hitbox error for " + attacker.getName() + ": " + e.getMessage());
        }
    }

    private double[] getLookVector(float yaw, float pitch) {
        double yawRad = Math.toRadians(yaw);
        double pitchRad = Math.toRadians(pitch);
        double xz = Math.cos(pitchRad);
        double x = -xz * Math.sin(yawRad);
        double y = -Math.sin(pitchRad);
        double z = xz * Math.cos(yawRad);
        double len = Math.sqrt(x * x + y * y + z * z);
        if (len < EPSILON) return new double[]{0, 0, 0};
        return new double[]{x / len, y / len, z / len};
    }

    private double[] rayIntersectAABB(double ox, double oy, double oz,
                                       double dx, double dy, double dz,
                                       Box box) {
        double tmin = Double.NEGATIVE_INFINITY;
        double tmax = Double.POSITIVE_INFINITY;

        double[] axes = {dx, dy, dz};
        double[] origins = {ox, oy, oz};
        double[] boxMin = {box.minX, box.minY, box.minZ};
        double[] boxMax = {box.maxX, box.maxY, box.maxZ};

        for (int i = 0; i < 3; i++) {
            if (Math.abs(axes[i]) < EPSILON) {
                if (origins[i] < boxMin[i] || origins[i] > boxMax[i]) {
                    return null;
                }
            } else {
                double inv = 1.0 / axes[i];
                double t1 = (boxMin[i] - origins[i]) * inv;
                double t2 = (boxMax[i] - origins[i]) * inv;
                if (t1 > t2) {
                    double tmp = t1;
                    t1 = t2;
                    t2 = tmp;
                }
                tmin = Math.max(tmin, t1);
                tmax = Math.min(tmax, t2);
                if (tmin > tmax) return null;
            }
        }

        if (tmax < 0) return null;

        double t = tmin >= 0 ? tmin : tmax;
        double hitX = ox + dx * t;
        double hitY = oy + dy * t;
        double hitZ = oz + dz * t;
        return new double[]{hitX, hitY, hitZ, t};
    }

    private Box getEntityBox(LivingEntity entity) {
        Location loc = entity.getLocation();
        double half = (PLAYER_WIDTH + hitboxExpansion) / 2.0;
        double expand = hitboxExpansion / 2.0;
        return new Box(loc.getX() - half, loc.getY() - expand, loc.getZ() - half,
                loc.getX() + half, loc.getY() + PLAYER_HEIGHT + expand, loc.getZ() + half);
    }

    @Override
    public void flag(Player player, String info, String tier) {
        plugin.alertStaff(player, getCheckType().getDisplayName(), tier,
                getCheckType().getCheckKind().getDisplayName(),
                () -> CheckUtils.formatAlertInfo(plugin, player, getCheckType().getDisplayName(), info), 2);
    }

    @Override
    public void clearPlayer(UUID uuid) { playerData.remove(uuid); }
    @Override
    public void clearAll() { playerData.clear(); }
    @Override
    public boolean isEnabled() { return enabled; }
    @Override
    public void setEnabled(boolean enabled) { this.enabled = enabled; }
    @Override
    public CheckType getCheckType() { return CheckType.HITBOX; }

    private static final class Box {
        final double minX, minY, minZ, maxX, maxY, maxZ;

        Box(double minX, double minY, double minZ, double maxX, double maxY, double maxZ) {
            this.minX = minX; this.minY = minY; this.minZ = minZ;
            this.maxX = maxX; this.maxY = maxY; this.maxZ = maxZ;
        }
    }

    private static class HitboxData {
        int buffer = 0;
        int totalAttacks = 0;
        int missCount = 0;
        int consecutiveMisses = 0;
    }
}
