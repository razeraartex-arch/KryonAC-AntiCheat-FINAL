package com.kryonac.kryonAC.checks.combat;

import com.kryonac.kryonAC.KryonAC;
import com.kryonac.kryonAC.checks.Check;
import com.kryonac.kryonAC.checks.CheckType;
import com.kryonac.kryonAC.utils.CheckUtils;
import com.kryonac.kryonAC.utils.LagCompensation;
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
import org.bukkit.event.player.PlayerAnimationEvent;
import org.bukkit.event.player.PlayerMoveEvent;
import org.bukkit.event.player.PlayerTeleportEvent;

import java.util.*;
import java.util.concurrent.ConcurrentHashMap;

public class KillAura implements Check, Listener {

    private final KryonAC plugin;
    private boolean enabled = true;
    private final Map<UUID, KillAuraData> playerData = new ConcurrentHashMap<>();

    private static final long SWING_GRACE_MS = 100;

    private static final long RAPID_SWITCH_MS = 150;
    private static final long GCD_COMBAT_WINDOW_MS = 2000;
    private static final int GCD_MIN_DELTAS = 12;

    private int yawHistory;
    private int angleDiffHistory;
    private int gcdHistory;
    private int perfectAimViolations;
    private int consistentAimViolations;
    private int multiTargetViolations;
    private int attackBehindViolations;
    private int noRotationViolations;
    private int rapidSwitchViolations;
    private int gcdViolations;
    private int rotationResetViolations;
    private int missingSwingViolations;
    private int incompatibleStateViolations;
    private double perfectAimThreshold;
    private double consistentAimThreshold;
    private double attackBehindAngle;
    private double noRotationYawThreshold;
    private double yawGcdMin;
    private double yawGcdMax;
    private double rotationResetThreshold;

    public KillAura(KryonAC plugin) {
        this.plugin = plugin;
        reloadConfig();
    }

    @Override
    public void reloadConfig() {
        this.yawHistory = Thresholds.getInt("killaura", "yaw-history", 8);
        this.angleDiffHistory = Thresholds.getInt("killaura", "angle-diff-history", 30);
        this.gcdHistory = Thresholds.getInt("killaura", "gcd-history", 50);
        this.perfectAimViolations = Thresholds.getInt("killaura", "perfect-aim-violations", 3);
        this.consistentAimViolations = Thresholds.getInt("killaura", "consistent-aim-violations", 3);
        this.multiTargetViolations = Thresholds.getInt("killaura", "multi-target-violations", 3);
        this.attackBehindViolations = Thresholds.getInt("killaura", "attack-behind-violations", 3);
        this.noRotationViolations = Thresholds.getInt("killaura", "no-rotation-violations", 3);
        this.rapidSwitchViolations = Thresholds.getInt("killaura", "rapid-switch-violations", 2);
        this.gcdViolations = Thresholds.getInt("killaura", "gcd-violations", 3);
        this.rotationResetViolations = Thresholds.getInt("killaura", "rotation-reset-violations", 2);
        this.missingSwingViolations = Thresholds.getInt("killaura", "missing-swing-violations", 2);
        this.incompatibleStateViolations = Thresholds.getInt("killaura", "incompatible-state-violations", 2);
        this.perfectAimThreshold = Thresholds.get("killaura", "perfect-aim-threshold", 2.2);
        this.consistentAimThreshold = Thresholds.get("killaura", "consistent-aim-threshold", 4.0);
        this.attackBehindAngle = Thresholds.get("killaura", "attack-behind-angle", 165.0);
        this.noRotationYawThreshold = Thresholds.get("killaura", "no-rotation-yaw-threshold", 1.5);
        this.yawGcdMin = Thresholds.get("killaura", "yaw-gcd-min", 0.02);
        this.yawGcdMax = Thresholds.get("killaura", "yaw-gcd-max", 1.0);
        this.rotationResetThreshold = Thresholds.get("killaura", "rotation-reset-threshold", 0.04);
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void onEntityDamage(EntityDamageByEntityEvent event) {
        if (!enabled) return;
        if (TpsUtil.isCriticalTps()) return;
        if (!(event.getDamager() instanceof Player attacker)) return;
        if (!(event.getEntity() instanceof LivingEntity target)) return;
        if (attacker.getGameMode() == GameMode.CREATIVE || attacker.getGameMode() == GameMode.SPECTATOR) return;
        if (CheckUtils.shouldSkipCombat(attacker)) return;
        if (CheckUtils.shouldSkipBedrock(attacker, "KillAura")) return;
        if (isAoEDamage(event)) return;
        if (plugin.hasRecentVelocity(attacker.getUniqueId(), 500)) return;

        boolean isNotPlayer = !(target instanceof Player);

        UUID uuid = attacker.getUniqueId();
        KillAuraData data = playerData.computeIfAbsent(uuid, k -> new KillAuraData());

        try {
            long now = System.currentTimeMillis();

            // Track CPS for low-click exemption
            data.clickTimestamps.add(now);
            while (data.clickTimestamps.size() > 20) data.clickTimestamps.removeFirst();
            long oneSecAgo = now - 1000;
            long cps = data.clickTimestamps.stream().filter(t -> t > oneSecAgo).count();
            boolean lowCps = cps < 3;

            long currentTick = now / 50;

            // Multi-target hit (more than 1 entity in same tick, targets >5 blocks apart)
            if (currentTick == data.lastHitTick && data.lastHitTarget != null && !data.lastHitTarget.equals(target.getUniqueId())) {
                Location prevTargetLoc = data.lastTargetLocation;
                if (prevTargetLoc != null && prevTargetLoc.getWorld() != null
                        && prevTargetLoc.getWorld().equals(target.getWorld())
                        && prevTargetLoc.distance(target.getLocation()) > 5.0) {
                    data.multiTargetHits++;
                    if (data.multiTargetHits > multiTargetViolations) {
                        flag(attacker, "Multi-target: hit 2 entities in same tick", "A");
                        data.multiTargetHits = 0;
                    }
                }
            } else {
                data.multiTargetHits = Math.max(0, data.multiTargetHits - 1);
            }
            data.lastHitTick = currentTick;
            data.lastHitTarget = target.getUniqueId();
            data.lastTargetLocation = target.getLocation();

            // Calculate angle to target (lag-compensated)
            double[] angleToTarget;
            if (target instanceof Player targetPlayer) {
                LagCompensation lagComp = plugin.getLagCompensation();
                int ping = attacker.getPing();
                long rewindMs = LagCompensation.getRewindMs(ping);
                LagCompensation.PositionSnapshot snap = lagComp.getPositionAt(
                        target.getUniqueId(), now - rewindMs);
                Location rewound;
                if (snap != null) {
                    rewound = new Location(target.getWorld(), snap.x(), snap.y(), snap.z());
                } else {
                    rewound = target.getLocation();
                }
                angleToTarget = CheckUtils.calculateAngleToEntity(
                        attacker.getEyeLocation(), rewound, targetPlayer.getEyeHeight() * 0.5);
            } else {
                angleToTarget = CheckUtils.calculateAngleToEntity(
                        attacker.getEyeLocation(), target.getLocation(), 0.0);
            }

            double yawDiff = Math.abs(CheckUtils.angleDelta((float) angleToTarget[0], data.lastYaw));
            double pitchDiff = Math.abs(CheckUtils.angleDelta((float) angleToTarget[1], data.lastPitch));

            double dist = attacker.getLocation().distance(target.getLocation());
            if (dist > 4.8 && yawDiff < 5 && pitchDiff < 5) {
                flag(attacker, "Wurst Killaura range " + String.format("%.2f", dist) + "m perfect-aim + FOV 360 (checkLOS off)", "A");
            } else if (dist > 4.2 && yawDiff < 8) {
                flag(attacker, "Extended reach killaura " + String.format("%.2f", dist) + "m", "B");
            }

            // Attack from behind (angle > 135) - keep as is, but refine threshold
            if (yawDiff > attackBehindAngle) {
                data.attackBehindHits++;
                if (data.attackBehindHits > attackBehindViolations) {
                    flag(attacker, "Attack behind (angle: " + String.format("%.1f", yawDiff) + "°)", "C");
                    data.attackBehindHits = 0;
                }
            } else {
                data.attackBehindHits = Math.max(0, data.attackBehindHits - 1);
            }

            // General Aim Check: if yawDiff > 120, it's very suspicious unless very close
            if (yawDiff > 120.0 && dist > 2.0) {
                data.impossibleAngleHits++;
                if (data.impossibleAngleHits > perfectAimViolations) {
                    flag(attacker, "Impossible hit angle (diff: " + String.format("%.1f", yawDiff) + "°)", "B");
                    data.impossibleAngleHits = 0;
                }
            } else {
                data.impossibleAngleHits = Math.max(0, data.impossibleAngleHits - 1);
            }

            // Hit with no rotation before hit
            if (!isNotPlayer && !lowCps) {
                boolean hasRotationBeforeHit = data.yawHistory.stream().anyMatch(y -> Math.abs(y) > noRotationYawThreshold);

                if (!hasRotationBeforeHit && data.yawHistory.size() >= 4 && yawDiff > 30) {
                    data.noRotationHits++;
                    if (data.noRotationHits > noRotationViolations) {
                        flag(attacker, "No rotation before hit (yaw diff to target: "
                                + String.format("%.1f", yawDiff) + "°)", "B");
                        data.noRotationHits = 0;
                    }
                } else {
                    data.noRotationHits = Math.max(0, data.noRotationHits - 1);
                }
            }

            data.hitYawDiffs.add(yawDiff);
            data.hitPitchDiffs.add(pitchDiff);
            if (data.hitYawDiffs.size() > angleDiffHistory) data.hitYawDiffs.removeFirst();
            if (data.hitPitchDiffs.size() > angleDiffHistory) data.hitPitchDiffs.removeFirst();

            // Perfect aim tracking
            if (!isNotPlayer && !lowCps) {
                if (yawDiff < perfectAimThreshold && pitchDiff < perfectAimThreshold) {
                    data.perfectAimHits++;
                    if (data.perfectAimHits > perfectAimViolations) {
                        flag(attacker, "Perfect aim tracking (Yaw: " + String.format("%.2f", yawDiff)
                                + "°, Pitch: " + String.format("%.2f", pitchDiff) + "°)", "A");
                        data.perfectAimHits = 0;
                    }
                } else {
                    data.perfectAimHits = Math.max(0, data.perfectAimHits - 1);
                }
            }

            // Consistent accurate aim
            if (!isNotPlayer && !lowCps && data.hitYawDiffs.size() >= 30) {
                double avgYawDiff = CheckUtils.mean(data.hitYawDiffs);
                double avgPitchDiff = CheckUtils.mean(data.hitPitchDiffs);
                if (avgYawDiff < consistentAimThreshold && avgPitchDiff < consistentAimThreshold) {
                    data.consistentAimHits++;
                    if (data.consistentAimHits > consistentAimViolations) {
                        flag(attacker, "Consistent accurate aim (Avg Yaw: " + String.format("%.2f", avgYawDiff)
                                + "°, Avg Pitch: " + String.format("%.2f", avgPitchDiff)
                                + "° over " + data.hitYawDiffs.size() + " hits)", "B");
                        data.consistentAimHits = 0;
                        data.hitYawDiffs.clear();
                        data.hitPitchDiffs.clear();
                    }
                } else {
                    data.consistentAimHits = 0;
                }
            }

            // Rapid target switch
            if (!isNotPlayer && !data.lastTargetId.equals(target.getUniqueId().toString())) {
                if (now - data.lastTargetChangeTime < RAPID_SWITCH_MS) {
                    data.rapidTargetSwitches++;
                    if (data.rapidTargetSwitches > rapidSwitchViolations) {
                        flag(attacker, "Rapid target switching (" + (now - data.lastTargetChangeTime) + "ms)", "C");
                        data.rapidTargetSwitches = 0;
                    }
                } else {
                    data.rapidTargetSwitches = 0;
                }
                data.lastTargetChangeTime = now;
            }
            data.lastTargetId = target.getUniqueId().toString();

            // Missing swing packet detection
            if (!isNotPlayer && !lowCps && data.lastSwingTime != 0 && now - data.lastSwingTime > SWING_GRACE_MS) {
                data.missingSwingHits++;
                if (data.missingSwingHits > missingSwingViolations) {
                    flag(attacker, "Missing swing arm packet before attack", "B");
                    data.missingSwingHits = 0;
                }
            } else {
                data.missingSwingHits = Math.max(0, data.missingSwingHits - 1);
            }

            // Attack while using item / incompatible state
            if (attacker.isBlocking() || attacker.isHandRaised()
                    || attacker.isSleeping() || attacker.isRiptiding()) {
                data.incompatibleStateHits++;
                if (data.incompatibleStateHits > incompatibleStateViolations) {
                    flag(attacker, "Attack while in incompatible state (blocking/using item)", "A");
                    data.incompatibleStateHits = 0;
                }
            } else {
                data.incompatibleStateHits = Math.max(0, data.incompatibleStateHits - 1);
            }

            data.lastHitTime = now;

        } catch (Exception e) {
            plugin.getLogger().warning("[KryonAC] KillAura error for " + attacker.getName() + ": " + e.getMessage());
        }
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void onPlayerMove(PlayerMoveEvent event) {
        if (!enabled) return;
        if (TpsUtil.isCriticalTps()) return;
        Player player = event.getPlayer();
        if (player.getGameMode() == GameMode.CREATIVE || player.getGameMode() == GameMode.SPECTATOR) return;
        if (CheckUtils.shouldSkipBedrock(player, "KillAura")) return;

        UUID uuid = player.getUniqueId();
        KillAuraData data = playerData.computeIfAbsent(uuid, k -> new KillAuraData());
        float yaw = event.getTo().getYaw();
        float pitch = event.getTo().getPitch();

        data.lastYaw = yaw;
        data.lastPitch = pitch;

        if (data.lastYawStored != Float.MIN_VALUE) {
            float delta = (float) Math.abs(CheckUtils.angleDelta(yaw, data.lastYawStored));
            data.yawHistory.add(delta);
            if (data.yawHistory.size() > yawHistory) data.yawHistory.removeFirst();

            // Rotation reset check: use delta BEFORE overwriting lastYawStored
            long timeSinceResetCheckHit = System.currentTimeMillis() - data.lastHitTime;
            if (timeSinceResetCheckHit < GCD_COMBAT_WINDOW_MS) {
                if (delta < rotationResetThreshold) {
                    data.lowRotationTicks++;
                } else {
                    if (data.lowRotationTicks > 5 && delta > 10) {
                        data.rotationResetHits++;
                        if (data.rotationResetHits > rotationResetViolations) {
                            flag(player, "Rotation reset pattern in combat (no aim for " + data.lowRotationTicks
                                    + " ticks, then " + String.format("%.1f", delta) + "° snap)", "A");
                            data.rotationResetHits = 0;
                        }
                    } else {
                        data.rotationResetHits = Math.max(0, data.rotationResetHits - 1);
                    }
                    data.lowRotationTicks = 0;
                }
            } else {
                data.lowRotationTicks = 0;
                data.rotationResetHits = Math.max(0, data.rotationResetHits - 1);
            }
        }
        data.lastYawStored = yaw;

        // Store raw yaw for GCD analysis
        data.yawAngles.add((double) yaw);
        if (data.yawAngles.size() > gcdHistory) data.yawAngles.removeFirst();

        // GCD analysis on yaw — only when actively in combat to avoid false positives
        long timeSinceHit = System.currentTimeMillis() - data.lastHitTime;
        if (data.yawAngles.size() >= 30 && timeSinceHit < GCD_COMBAT_WINDOW_MS) {
            // Compute GCD on normalized angle deltas (handle yaw wrap-around)
            java.util.List<Double> normalizedDeltas = new java.util.ArrayList<>();
            for (int i = 1; i < data.yawAngles.size(); i++) {
                double d = data.yawAngles.get(i) - data.yawAngles.get(i - 1);
                while (d > 180) d -= 360;
                while (d < -180) d += 360;
                if (Math.abs(d) > 0.0001) normalizedDeltas.add(Math.abs(d));
            }
            if (normalizedDeltas.size() >= GCD_MIN_DELTAS) {
                double gcd = CheckUtils.gcdOfDeltas(normalizedDeltas);
                if (gcd >= yawGcdMin && gcd <= yawGcdMax) {
                    data.gcdViolations++;
                    if (data.gcdViolations > gcdViolations) {
                        flag(player, "Quantized yaw during combat (gcd="
                                + String.format("%.4f", gcd) + "° over " + normalizedDeltas.size() + " deltas)", "A");
                        data.gcdViolations = 0;
                    }
                } else {
                    data.gcdViolations = Math.max(0, data.gcdViolations - 1);
                }
            }
        } else {
            data.gcdViolations = Math.max(0, data.gcdViolations - 1);
        }
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void onPlayerAnimation(PlayerAnimationEvent event) {
        if (!enabled) return;
        Player player = event.getPlayer();
        KillAuraData data = playerData.get(player.getUniqueId());
        if (data != null) {
            data.lastSwingTime = System.currentTimeMillis();
        }
    }

    @EventHandler
    public void onTeleport(PlayerTeleportEvent event) {
        KillAuraData d = playerData.get(event.getPlayer().getUniqueId());
        if (d != null) {
            d.yawHistory.clear();
            d.noRotationHits = 0;
            d.lowRotationTicks = 0;
        }
    }

    private boolean isAoEDamage(EntityDamageByEntityEvent event) {
        org.bukkit.event.entity.EntityDamageEvent.DamageCause cause = event.getCause();
        if (cause == org.bukkit.event.entity.EntityDamageEvent.DamageCause.ENTITY_EXPLOSION) return true;
        if (cause == org.bukkit.event.entity.EntityDamageEvent.DamageCause.MAGIC) return true;
        if (cause == org.bukkit.event.entity.EntityDamageEvent.DamageCause.ENTITY_SWEEP_ATTACK) return true;
        if (cause == org.bukkit.event.entity.EntityDamageEvent.DamageCause.THORNS) return true;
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
    public CheckType getCheckType() { return CheckType.KILLAURA; }

    private static class KillAuraData {
        float lastYaw = 0, lastPitch = 0;
        float lastYawStored = Float.MIN_VALUE;
        Location lastTargetLocation = null;
        int perfectAimHits = 0;
        int impossibleAngleHits = 0;
        int consistentAimHits = 0;
        int rapidTargetSwitches = 0;
        int multiTargetHits = 0;
        int attackBehindHits = 0;
        int noRotationHits = 0;
        int gcdViolations = 0;
        int rotationResetHits = 0;
        int lowRotationTicks = 0;
        String lastTargetId = "";
        UUID lastHitTarget = null;
        long lastHitTick = 0;
        long lastTargetChangeTime = 0;
        long lastHitTime = 0;
        long lastSwingTime = 0;
        int missingSwingHits = 0;
        int incompatibleStateHits = 0;
        LinkedList<Float> yawHistory = new LinkedList<>();
        LinkedList<Double> yawAngles = new LinkedList<>();
        LinkedList<Double> hitYawDiffs = new LinkedList<>();
        LinkedList<Double> hitPitchDiffs = new LinkedList<>();
        LinkedList<Long> clickTimestamps = new LinkedList<>();
    }
}
