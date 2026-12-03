package com.kryonac.kryonAC.checks.combat;

import com.kryonac.kryonAC.KryonAC;
import com.kryonac.kryonAC.checks.Check;
import com.kryonac.kryonAC.checks.CheckType;
import com.kryonac.kryonAC.data.PlayerData;
import com.kryonac.kryonAC.combat.CombatPacketValidator;
import com.kryonac.kryonAC.combat.CombatRaycast;
import com.kryonac.kryonAC.utils.CheckUtils;
import com.kryonac.kryonAC.utils.Thresholds;
import com.kryonac.kryonAC.utils.LagCompensation;
import com.kryonac.kryonAC.utils.TpsUtil;
import org.bukkit.GameMode;
import org.bukkit.Location;
import org.bukkit.entity.LivingEntity;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.entity.EntityDamageByEntityEvent;
import org.bukkit.util.BoundingBox;
import org.bukkit.util.Vector;

import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

public class Reach implements Check, Listener {

    private final KryonAC plugin;
    private boolean enabled = true;
    private final Map<UUID, ReachData> playerData = new ConcurrentHashMap<>();

    private final double maxReachSurvival;
    private final double maxReachCreative;
    private final double blatantReach;
    private final double moderateReach;
    private final double subtleReach;
    private final int tierABuffer;
    private final int tierBBuffer;
    private final int tierCBuffer;
    private final long bufferDecayInterval;
    private final double horizontalReachReduction;
    private final double pingCompensationFactor;
    private final int pingLimit;
    private final double velocityHitboxExpansion;

    public Reach(KryonAC plugin) {
        this.plugin = plugin;
        this.maxReachSurvival = Thresholds.get("reach", "max-reach-survival", 3.1);
        this.maxReachCreative = Thresholds.get("reach", "max-reach-creative", 6.0);
        this.blatantReach = Thresholds.get("reach", "blatant-reach", 3.6);
        this.moderateReach = Thresholds.get("reach", "moderate-reach", 3.3);
        this.subtleReach = Thresholds.get("reach", "subtle-reach", 3.1);
        this.tierABuffer = Thresholds.getInt("reach", "tier-a-buffer", 4);
        this.tierBBuffer = Thresholds.getInt("reach", "tier-b-buffer", 6);
        this.tierCBuffer = Thresholds.getInt("reach", "tier-c-buffer", 8);
        this.bufferDecayInterval = Thresholds.getLong("reach", "buffer-decay-interval", 1000L);
        this.horizontalReachReduction = Thresholds.get("reach", "horizontal-reach-reduction", 0.1);
        this.pingCompensationFactor = Thresholds.get("reach", "ping-compensation-factor", 0.003);
        this.pingLimit = Thresholds.getInt("reach", "ping-limit", 400);
        this.velocityHitboxExpansion = 0.015;
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void onEntityDamage(EntityDamageByEntityEvent event) {
        if (!enabled) return;
        if (TpsUtil.isCriticalTps()) return;
        if (!(event.getDamager() instanceof Player attacker)) return;
        if (!(event.getEntity() instanceof LivingEntity target)) return;
        if (attacker.getGameMode() == GameMode.CREATIVE || attacker.getGameMode() == GameMode.SPECTATOR) return;
        if (CheckUtils.shouldSkipCombat(attacker)) return;
        if (isNonMeleeDamage(event)) return;
        if (attacker.isGliding()) return;
        if (attacker.isInsideVehicle()) return;
        if (attacker.isInWater()) return;
        if (CheckUtils.shouldSkipBedrock(attacker, "Reach")) return;

        UUID uuid = attacker.getUniqueId();
        Long wurstCrit = Criticals.LAST_WURST_PACKET.get(uuid);
        if (wurstCrit != null && System.currentTimeMillis() - wurstCrit < 500) return;
        if (plugin.hasRecentVelocity(uuid, 1500)) return;

        ReachData data = playerData.computeIfAbsent(uuid, k -> new ReachData());

        try {
            long now = System.currentTimeMillis();
            if (now - data.lastReachTime > bufferDecayInterval) {
                data.tierABuffer = Math.max(0, data.tierABuffer - 1);
                data.tierBBuffer = Math.max(0, data.tierBBuffer - 1);
                data.tierCBuffer = Math.max(0, data.tierCBuffer - 1);
            }

            Location eyeLoc = attacker.getEyeLocation();
            double ex = eyeLoc.getX(), ey = eyeLoc.getY(), ez = eyeLoc.getZ();

            int attackerPing = attacker.getPing();
            if (attackerPing > pingLimit) return;
            LagCompensation lagComp = plugin.getLagCompensation();
            long rewindMs = LagCompensation.getRewindMs(attackerPing);

            BoundingBox rewoundBB = lagComp.getRewoundHitbox(target, rewindMs);
            double rewoundDistance = distanceToBox(ex, ey, ez, rewoundBB);

            BoundingBox currentBB = target.getBoundingBox();
            double currentDistance = distanceToBox(ex, ey, ez, currentBB);

            double pingComp = Math.min(attackerPing * pingCompensationFactor, 0.5);
            double compensatedDistance = currentDistance - pingComp;

            double effectiveDistance;
            String method;
            if (attackerPing > 50 && rewoundDistance + 0.05 < currentDistance) {
                effectiveDistance = rewoundDistance;
                method = "rewound";
            } else if (compensatedDistance < currentDistance) {
                effectiveDistance = compensatedDistance;
                method = "compensated";
            } else {
                effectiveDistance = currentDistance;
                method = "raw";
            }

            BoundingBox targetBox = rewoundBB;
            double dx = clampToBox(ex, targetBox.getMinX(), targetBox.getMaxX()) - ex;
            double dz = clampToBox(ez, targetBox.getMinZ(), targetBox.getMaxZ()) - ez;
            double horizReach = Math.sqrt(dx * dx + dz * dz);

            double tpsScale = TpsUtil.scale(1.0);
            double maxReach = attacker.getGameMode() == GameMode.CREATIVE
                    ? maxReachCreative : maxReachSurvival;
            double lagCompReach = maxReach * tpsScale;
            double pingBonus = Math.min(attackerPing * 0.001, 0.30);
            lagCompReach += pingBonus;

            // Raycast validation — eye ray must intersect hitbox within allowed reach
            org.bukkit.util.Vector look = attacker.getEyeLocation().getDirection().normalize();
            double rayMax = lagCompReach + 0.5;
            var rayHit = CombatRaycast.rayHitDistance(ex, ey, ez, look.getX(), look.getY(), look.getZ(),
                    rewoundBB, rayMax);
            double rayDistance = rayHit.orElse(effectiveDistance);
            if (!rayHit.isPresent() && effectiveDistance > maxReachSurvival + 0.2) {
                data.tierABuffer += 2;
                if (data.tierABuffer >= tierABuffer) {
                    flag(attacker, "Raycast miss at " + String.format("%.3f", effectiveDistance) + "m (no LOS)", "A");
                    data.tierABuffer = 0;
                }
            }
            double combatDistance = Math.min(effectiveDistance, rayDistance);

            // Velocity-based hitbox expansion for moving targets
            Vector targetVel = target.getVelocity();
            double targetHSpeed = Math.sqrt(targetVel.getX() * targetVel.getX() + targetVel.getZ() * targetVel.getZ());
            double velocityTolerance = targetHSpeed * velocityHitboxExpansion;

            double effectiveMax = lagCompReach + velocityTolerance;

            PlayerData attackerData = plugin.getPlayerDataManager() != null
                    ? plugin.getPlayerDataManager().get(attacker) : null;
            boolean firstJoin = attackerData != null && (attackerData.recentlyJoined() || attackerData.recentlyTeleported()) || (plugin.getDatabaseManager() != null && !plugin.getDatabaseManager().hasPlayer(attacker.getUniqueId()));
            if (attackerData != null && plugin.isPacketEventsAvailable()) {
                var packetVal = CombatPacketValidator.validateHit(attacker, target, attackerData, lagCompReach);
                if (!packetVal.valid()) {
                    if (firstJoin || attackerPing > 150) {
                        data.tierABuffer = Math.max(0, data.tierABuffer - 1);
                    } else {
                        data.tierABuffer += 2;
                        if (data.tierABuffer >= tierABuffer) {
                            flag(attacker, "Packet combat: " + packetVal.reason()
                                    + (packetVal.hadAttackPacket() ? "" : " (ghost-hit)"), "A");
                            data.tierABuffer = 0;
                        }
                    }
                }
            }

            if (combatDistance > effectiveMax || horizReach > effectiveMax - horizontalReachReduction) {
                if (combatDistance > blatantReach) {
                    data.tierABuffer += 4;
                    if (data.tierABuffer >= tierABuffer) {
                        flag(attacker, formatDetail("A", attackerPing, combatDistance, horizReach,
                                currentDistance, rewoundDistance, lagCompReach, method, velocityTolerance), "A");
                        data.tierABuffer = 0;
                    }
                } else if (combatDistance > moderateReach) {
                    data.tierBBuffer++;
                    if (data.tierBBuffer >= tierBBuffer) {
                        flag(attacker, formatDetail("B", attackerPing, combatDistance, horizReach,
                                currentDistance, rewoundDistance, lagCompReach, method, velocityTolerance), "B");
                        data.tierBBuffer = 0;
                    }
                } else {
                    data.tierCBuffer++;
                    if (data.tierCBuffer >= tierCBuffer) {
                        flag(attacker, formatDetail("C", attackerPing, combatDistance, horizReach,
                                currentDistance, rewoundDistance, lagCompReach, method, velocityTolerance), "C");
                        data.tierCBuffer = 0;
                    }
                }
            } else {
                data.tierABuffer = Math.max(0, data.tierABuffer - 1);
                data.tierBBuffer = Math.max(0, data.tierBBuffer - 1);
                data.tierCBuffer = Math.max(0, data.tierCBuffer - 1);
            }

            data.lastReachTime = now;

        } catch (Exception e) {
            plugin.getLogger().warning("[KryonAC] Reach error for " + attacker.getName() + ": " + e.getMessage());
        }
    }

    private String formatDetail(String tier, int ping, double eff, double horiz,
                                 double curr, double rew, double max, String method, double velTol) {
        return "Reach " + tier + ": " + method + "=" + String.format("%.3f", eff)
                + "m (h=" + String.format("%.2f", horiz)
                + ", c=" + String.format("%.2f", curr)
                + ", rew=" + String.format("%.2f", rew)
                + ", ping=" + ping
                + ", max=" + String.format("%.2f", max)
                + ", velTol=" + String.format("%.3f", velTol) + ")";
    }

    private double distanceToBox(double x, double y, double z, BoundingBox box) {
        double cx = clampToBox(x, box.getMinX(), box.getMaxX());
        double cy = clampToBox(y, box.getMinY(), box.getMaxY());
        double cz = clampToBox(z, box.getMinZ(), box.getMaxZ());
        return Math.sqrt((cx - x) * (cx - x) + (cy - y) * (cy - y) + (cz - z) * (cz - z));
    }

    private double clampToBox(double v, double min, double max) {
        return Math.max(min, Math.min(max, v));
    }

    private boolean isNonMeleeDamage(EntityDamageByEntityEvent event) {
        if (event.getDamager() instanceof org.bukkit.entity.Projectile) return true;
        org.bukkit.event.entity.EntityDamageEvent.DamageCause cause = event.getCause();
        if (cause == org.bukkit.event.entity.EntityDamageEvent.DamageCause.THORNS) return true;
        if (cause == org.bukkit.event.entity.EntityDamageEvent.DamageCause.ENTITY_SWEEP_ATTACK) return true;
        if (cause == org.bukkit.event.entity.EntityDamageEvent.DamageCause.MAGIC) return true;
        if (cause == org.bukkit.event.entity.EntityDamageEvent.DamageCause.ENTITY_EXPLOSION) return true;
        return false;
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
    public CheckType getCheckType() { return CheckType.REACH; }

    private static class ReachData {
        int tierABuffer = 0;
        int tierBBuffer = 0;
        int tierCBuffer = 0;
        long lastReachTime = 0;
    }
}
