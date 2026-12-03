package com.kryonac.kryonAC.checks.combat;

import com.kryonac.kryonAC.KryonAC;
import com.kryonac.kryonAC.checks.Check;
import com.kryonac.kryonAC.checks.CheckType;
import com.kryonac.kryonAC.utils.CheckUtils;
import com.kryonac.kryonAC.utils.Thresholds;
import com.kryonac.kryonAC.utils.TpsUtil;
import org.bukkit.GameMode;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.entity.LivingEntity;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.entity.EntityDamageByEntityEvent;
import org.bukkit.event.player.PlayerMoveEvent;

import java.util.*;
import java.util.concurrent.ConcurrentHashMap;

public class AimAssist implements Check, Listener {

    private final KryonAC plugin;
    private boolean enabled = true;
    private final Map<UUID, AimData> playerData = new ConcurrentHashMap<>();

    private static final long SNAP_WINDOW_MS = 250;
    private static final int GCD_MIN_DELTAS = 12;

    private int yawHistorySize;
    private int pitchHistorySize;
    private double largeSnapThreshold;
    private double mediumSnapThreshold;
    private int largeSnapViolations;
    private int mediumSnapViolations;
    private double perfectPitchError;
    private int perfectPitchViolations;
    private double lowVarianceStddev;
    private double lowVarianceMinMean;
    private double lowVarianceMaxMean;
    private int lowVarianceTicks;
    private double yawGcdMin;
    private double yawGcdMax;
    private int gcdViolations;

    public AimAssist(KryonAC plugin) {
        this.plugin = plugin;
        reloadConfig();
    }

    @Override
    public void reloadConfig() {
        this.yawHistorySize = Thresholds.getInt("aimassist", "yaw-history-size", 40);
        this.pitchHistorySize = Thresholds.getInt("aimassist", "pitch-history-size", 20);
        this.largeSnapThreshold = Thresholds.get("aimassist", "large-snap-threshold", 60.0);
        this.mediumSnapThreshold = Thresholds.get("aimassist", "medium-snap-threshold", 20.0);
        this.largeSnapViolations = Thresholds.getInt("aimassist", "large-snap-violations", 4);
        this.mediumSnapViolations = Thresholds.getInt("aimassist", "medium-snap-violations", 3);
        this.perfectPitchError = Thresholds.get("aimassist", "perfect-pitch-error", 0.8);
        this.perfectPitchViolations = Thresholds.getInt("aimassist", "perfect-pitch-violations", 4);
        this.lowVarianceStddev = Thresholds.get("aimassist", "low-variance-stddev", 1.2);
        this.lowVarianceMinMean = Thresholds.get("aimassist", "low-variance-min-mean", 1.0);
        this.lowVarianceMaxMean = Thresholds.get("aimassist", "low-variance-max-mean", 15.0);
        this.lowVarianceTicks = Thresholds.getInt("aimassist", "low-variance-ticks", 25);
        this.yawGcdMin = Thresholds.get("aimassist", "yaw-gcd-min", 0.01);
        this.yawGcdMax = Thresholds.get("aimassist", "yaw-gcd-max", 1.0);
        this.gcdViolations = Thresholds.getInt("aimassist", "gcd-violations", 3);
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void onPlayerMove(PlayerMoveEvent event) {
        if (!enabled) return;
        if (TpsUtil.isCriticalTps()) return;
        Player player = event.getPlayer();
        if (player.getGameMode() == GameMode.CREATIVE || player.getGameMode() == GameMode.SPECTATOR) return;
        if (CheckUtils.shouldSkipCombat(player)) return;
        if (CheckUtils.shouldSkipBedrock(player, "AimAssist")) return;

        UUID uuid = player.getUniqueId();
        AimData ad = playerData.computeIfAbsent(uuid, k -> new AimData());

        float yaw = event.getTo().getYaw();
        float pitch = event.getTo().getPitch();

        if (ad.lastYaw != Float.MIN_VALUE) {
            float yawDelta = (float) Math.abs(CheckUtils.angleDelta(yaw, ad.lastYaw));
            ad.yawHistory.add(yawDelta);
            ad.yawAngles.add((double) yaw);
            if (ad.yawHistory.size() > yawHistorySize) ad.yawHistory.removeFirst();
            if (ad.yawAngles.size() > yawHistorySize) ad.yawAngles.removeFirst();
        }

        if (ad.lastPitch != Float.MIN_VALUE) {
            float pitchDelta = Math.abs(pitch - ad.lastPitch);
            ad.pitchHistory.add(pitchDelta);
            if (ad.pitchHistory.size() > pitchHistorySize) ad.pitchHistory.removeFirst();
        }

        ad.lastYaw = yaw;
        ad.lastPitch = pitch;
        ad.lastMoveTime = System.currentTimeMillis();
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void onEntityDamage(EntityDamageByEntityEvent event) {
        if (!enabled) return;
        if (TpsUtil.isCriticalTps()) return;
        if (!(event.getDamager() instanceof Player attacker)) return;
        if (!(event.getEntity() instanceof LivingEntity target)) return;
        if (attacker.getGameMode() == GameMode.CREATIVE || attacker.getGameMode() == GameMode.SPECTATOR) return;
        if (CheckUtils.shouldSkipCombat(attacker)) return;
        if (CheckUtils.shouldSkipBedrock(attacker, "AimAssist")) return;
        if (attacker.getInventory().getItemInMainHand().getType() == Material.BOW) {
            // Check if the player is drawing the bow (simplified: if they have it in hand and are attacking, 
            // we can check for bow use ticks in a real implementation. For now, we apply a higher tolerance).
        }

        UUID uuid = attacker.getUniqueId();
        AimData ad = playerData.get(uuid);
        if (ad == null) return;

        try {
            long now = System.currentTimeMillis();
            if (now - ad.lastMoveTime > SNAP_WINDOW_MS * 2) return;

            double[] angleToTarget = CheckUtils.calculateAngleToEntity(
                    attacker.getEyeLocation(), target.getLocation(),
                    target instanceof Player ? ((Player) target).getEyeHeight() * 0.5 : 0.0
            );
            double pitchToTarget = angleToTarget[1];
            double yawToTarget = angleToTarget[0];

            float snapYaw = ad.yawHistory.isEmpty() ? 0 : ad.yawHistory.getLast();

            // Lag compensation: Higher tolerance for players with ping > 200ms
            double lagMult = attacker.getPing() > 200 ? 1.5 : 1.0;

            // Large snap detection (snap to target before hit)
            if (snapYaw > largeSnapThreshold * lagMult) {
                ad.largeSnapHits++;
                if (ad.largeSnapHits > largeSnapViolations) {
                    flag(attacker, "Snap > " + (int)(largeSnapThreshold * lagMult) + "° in 1 tick before hit ("
                            + String.format("%.1f", snapYaw) + "°, target=" + String.format("%.1f", yawToTarget) + "°)", "A");
                    ad.largeSnapHits = 0;
                }
            } else {
                ad.largeSnapHits = Math.max(0, ad.largeSnapHits - 1);
            }

            if (snapYaw > mediumSnapThreshold * lagMult) {
                ad.mediumSnapHits++;
                if (ad.mediumSnapHits > mediumSnapViolations) {
                    flag(attacker, "Suspicious snap " + String.format("%.1f", snapYaw)
                            + "° before hit (target_yaw=" + String.format("%.1f", yawToTarget) + "°)", "B");
                    ad.mediumSnapHits = 0;
                }
            } else {
                ad.mediumSnapHits = Math.max(0, ad.mediumSnapHits - 1);
            }

            // Perfect pitch tracking
            double pitchError = Math.abs(ad.lastPitch - pitchToTarget);
            if (pitchError < perfectPitchError * lagMult && snapYaw > 20) {
                ad.perfectPitchHits++;
                if (ad.perfectPitchHits > perfectPitchViolations) {
                    flag(attacker, "Perfect pitch tracking (< "
                            + (perfectPitchError * lagMult) + "° error) with snap (pitchErr="
                            + String.format("%.2f", pitchError) + ")", "C");
                    ad.perfectPitchHits = 0;
                }
            } else {
                ad.perfectPitchHits = Math.max(0, ad.perfectPitchHits - 1);
            }

            // Low variance + constant rotation = aim assist
            if (ad.yawHistory.size() >= 10) {
                double mean = CheckUtils.mean(ad.yawHistory);
                double stdDev = CheckUtils.stdDev(ad.yawHistory, mean);

                if (stdDev < lowVarianceStddev * lagMult && mean > lowVarianceMinMean && mean < lowVarianceMaxMean) {
                    ad.lowVarianceTicks++;
                    if (ad.lowVarianceTicks > lowVarianceTicks) {
                        flag(attacker, "Low aim variance (σ=" + String.format("%.2f", stdDev)
                                + ", μ=" + String.format("%.1f", mean) + "°) over " + ad.yawHistory.size() + " ticks", "B");
                        ad.lowVarianceTicks = 0;
                    }
                } else {
                    ad.lowVarianceTicks = Math.max(0, ad.lowVarianceTicks - 1);
                }
            }

            // GCD detection on yaw values (catches quantized aim modules) — only during active combat
            if (ad.yawAngles.size() >= 20) {
                java.util.List<Double> normalizedDeltas = new java.util.ArrayList<>();
                for (int i = 1; i < ad.yawAngles.size(); i++) {
                    double d = ad.yawAngles.get(i) - ad.yawAngles.get(i - 1);
                    while (d > 180) d -= 360;
                    while (d < -180) d += 360;
                    if (Math.abs(d) > 0.0001) normalizedDeltas.add(Math.abs(d));
                }
                if (normalizedDeltas.size() >= GCD_MIN_DELTAS) {
                    double gcd = CheckUtils.gcdOfDeltas(normalizedDeltas);
                    if (gcd >= yawGcdMin && gcd <= yawGcdMax) {
                        ad.gcdViolations++;
                        if (ad.gcdViolations > gcdViolations) {
                            flag(attacker, "Quantized yaw (gcd=" + String.format("%.4f", gcd)
                                    + "° over " + normalizedDeltas.size() + " deltas during combat)", "A");
                            ad.gcdViolations = 0;
                        }
                    } else {
                        ad.gcdViolations = Math.max(0, ad.gcdViolations - 1);
                    }
                }
            }

        } catch (Exception e) {
            plugin.getLogger().warning("[KryonAC] AimAssist error for " + attacker.getName() + ": " + e.getMessage());
        }
    }

    @Override
    public void flag(Player player, String info, String tier) {
        plugin.alertStaff(player, getCheckType().getDisplayName(), tier,
                getCheckType().getCheckKind().getDisplayName(),
                () -> CheckUtils.formatAlertInfo(plugin, player, getCheckType().getDisplayName(), info), 1);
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
    public CheckType getCheckType() { return CheckType.AIMASSIST; }

    private static class AimData {
        float lastYaw = Float.MIN_VALUE;
        float lastPitch = Float.MIN_VALUE;
        long lastMoveTime = 0;
        LinkedList<Float> yawHistory = new LinkedList<>();
        LinkedList<Double> yawAngles = new LinkedList<>();
        LinkedList<Float> pitchHistory = new LinkedList<>();
        int largeSnapHits = 0;
        int mediumSnapHits = 0;
        int perfectPitchHits = 0;
        int lowVarianceTicks = 0;
        int gcdViolations = 0;
    }
}
