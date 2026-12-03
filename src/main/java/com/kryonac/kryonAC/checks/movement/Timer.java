package com.kryonac.kryonAC.checks.movement;

import com.kryonac.kryonAC.KryonAC;
import com.kryonac.kryonAC.checks.Check;
import com.kryonac.kryonAC.checks.CheckType;
import com.kryonac.kryonAC.data.PlayerData;
import com.kryonac.kryonAC.prediction.DetectionLayer;
import com.kryonac.kryonAC.utils.CheckUtils;
import com.kryonac.kryonAC.utils.Thresholds;
import com.kryonac.kryonAC.utils.TpsUtil;
import org.bukkit.GameMode;
import org.bukkit.Location;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.player.PlayerMoveEvent;
import org.bukkit.event.player.PlayerTeleportEvent;

import java.util.ArrayDeque;
import java.util.Deque;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

public class Timer implements Check, Listener {

    private final KryonAC plugin;
    private boolean enabled = true;
    private final Map<UUID, TimerData> playerData = new ConcurrentHashMap<>();

    private static final long EXPECTED_TICK_MS = 50;
    private static final int WINDOW_SIZE = 40;
    private static final int SHORT_WINDOW_SIZE = 10;

    private static final long DISTANCE_WINDOW_MS = 2000;

    private double vanillaWalkSpeed;
    private double vanillaSprintSpeed;
    private int pingLimit;
    private double thresholdA;
    private double thresholdB;
    private double thresholdC;
    private double shortWindowThreshold;
    private int violationsA;
    private int violationsB;
    private int violationsC;
    private int subVlBurstThreshold;
    private double maxSigma;
    private double shortSigmaThreshold;
    private double distanceTolerance;
    private double distanceFlagRatio;

    public Timer(KryonAC plugin) {
        this.plugin = plugin;
        reloadConfig();
    }

    public void reloadConfig() {
        this.vanillaWalkSpeed = Thresholds.get("timer", "vanilla-walk-speed", 4.317);
        this.vanillaSprintSpeed = Thresholds.get("timer", "vanilla-sprint-speed", 5.612);
        this.pingLimit = Thresholds.getInt("timer", "ping-limit", 300);
        this.thresholdA = Thresholds.get("timer", "threshold-a", 1.75);
        this.thresholdB = Thresholds.get("timer", "threshold-b", 1.55);
        this.thresholdC = Thresholds.get("timer", "threshold-c", 1.40);
        this.shortWindowThreshold = Thresholds.get("timer", "short-window-threshold", 1.50);
        this.violationsA = Thresholds.getInt("timer", "violations-a", 3);
        this.violationsB = Thresholds.getInt("timer", "violations-b", 5);
        this.violationsC = Thresholds.getInt("timer", "violations-c", 8);
        this.subVlBurstThreshold = Thresholds.getInt("timer", "sub-vl-burst-threshold", 15);
        this.maxSigma = Thresholds.get("timer", "max-sigma", 20.0);
        this.shortSigmaThreshold = Thresholds.get("timer", "short-sigma-threshold", 15.0);
        this.distanceTolerance = Thresholds.get("timer", "distance-tolerance", 0.5);
        this.distanceFlagRatio = Thresholds.get("timer", "distance-flag-ratio", 1.15);
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void onPlayerMove(PlayerMoveEvent event) {
        if (!enabled) return;
        if (TpsUtil.getTps() < 18) return;

        Player player = event.getPlayer();
        if (player.getGameMode() == GameMode.CREATIVE || player.getGameMode() == GameMode.SPECTATOR) return;
        if (isExcluded(player)) return;
        if (CheckUtils.shouldSkipBedrock(player, "Timer")) return;

        UUID uuid = player.getUniqueId();
        TimerData td = playerData.computeIfAbsent(uuid, k -> new TimerData());
        PlayerData data = plugin.getPlayerDataManager().get(player);

        long now = DetectionLayer.isPacketAuthoritative(plugin, player) && data != null
                ? Math.max(data.clientMovement.lastMovementPacketMs, System.currentTimeMillis() - 50)
                : System.currentTimeMillis();

        if (data != null && data.recentlyTeleported()) {
            td.reset();
            return;
        }

        if (td.lastPacketTime == 0) {
            td.lastPacketTime = now;
            td.lastDistX = event.getTo().getX();
            td.lastDistZ = event.getTo().getZ();
            td.distStartTime = now;
            return;
        }

        long deltaMs = now - td.lastPacketTime;
        td.lastPacketTime = now;

        if (deltaMs > 500 || deltaMs < 1) {
            return;
        }

        // Main window
        td.intervals.addLast(deltaMs);
        if (td.intervals.size() > WINDOW_SIZE) td.intervals.pollFirst();

        // Short burst window (last 10)
        td.shortIntervals.addLast(deltaMs);
        if (td.shortIntervals.size() > SHORT_WINDOW_SIZE) td.shortIntervals.pollFirst();

        // Distance tracking
        trackDistance(td, event.getTo());

        // Need enough samples for main check
        if (td.intervals.size() < 20) return;

        double avg = mean(td.intervals);
        double stdDev = stdDev(td.intervals, avg);

        double tps = TpsUtil.getTps();
        double tpsScale = tps < 19.5 ? 20.0 / Math.max(tps, 18.0) : 1.0;
        double ratio = (EXPECTED_TICK_MS * tpsScale) / avg;

        if (stdDev > maxSigma) {
            td.violations = Math.max(0, td.violations - 2);
            return;
        }

        // Short-window burst analysis
        if (td.shortIntervals.size() >= SHORT_WINDOW_SIZE) {
            double shortAvg = mean(td.shortIntervals);
            double shortStd = stdDev(td.shortIntervals, shortAvg);
            double shortRatio = EXPECTED_TICK_MS / shortAvg;
            if (shortRatio > shortWindowThreshold && shortStd < shortSigmaThreshold) {
                td.subViolations++;
            } else {
                td.subViolations = Math.max(0, td.subViolations - 1);
            }
        }

        // Distance-per-second check
        if (now - td.distStartTime >= DISTANCE_WINDOW_MS && td.distAccumulator > 0) {
            double elapsedSec = (now - td.distStartTime) / 1000.0;
            double bps = td.distAccumulator / elapsedSec;
            double expected = player.isSprinting() ? vanillaSprintSpeed : vanillaWalkSpeed;
            if (player.hasPotionEffect(org.bukkit.potion.PotionEffectType.SPEED)) {
                int lvl = player.getPotionEffect(org.bukkit.potion.PotionEffectType.SPEED).getAmplifier() + 1;
                expected *= 1.0 + lvl * 0.2;
            }
            if (bps > expected * distanceFlagRatio + distanceTolerance) {
                td.subViolations++;
            } else {
                td.subViolations = Math.max(0, td.subViolations - 1);
            }
            td.distAccumulator = 0;
            td.distStartTime = now;
        }

        if (ratio > thresholdA) {
            td.violations++;
            if (td.violations >= violationsA) {
                flag(player, "Timer A: avg=" + String.format("%.1f", avg) + "ms ("
                        + String.format("%.2f", ratio) + "x, sigma=" + String.format("%.1f", stdDev)
                        + ", " + td.intervals.size() + " samples)", "A");
                td.violations = 0;
            }
        } else         if (ratio > thresholdB) {
            td.violations++;
            if (td.violations >= violationsB) {
                flag(player, "Timer B: avg=" + String.format("%.1f", avg) + "ms ("
                        + String.format("%.2f", ratio) + "x, sigma=" + String.format("%.1f", stdDev)
                        + ", " + td.intervals.size() + " samples)", "B");
                td.violations = 0;
            }
        } else         if (ratio > thresholdC) {
            td.violations++;
            if (td.violations >= violationsC) {
                flag(player, "Timer C: avg=" + String.format("%.1f", avg) + "ms ("
                        + String.format("%.2f", ratio) + "x, sigma=" + String.format("%.1f", stdDev)
                        + ", " + td.intervals.size() + " samples)", "C");
                td.violations = 0;
            }
        } else {
            td.violations = Math.max(0, td.violations - 1);
        }

        // Sub-threshold escalation: burst + distance signals contribute to a separate counter
        if (td.subViolations >= subVlBurstThreshold && td.violations < violationsC - 1) {
            td.violations++;
            td.subViolations = 0;
        }
    }

    private void trackDistance(TimerData td, Location to) {
        double dx = to.getX() - td.lastDistX;
        double dz = to.getZ() - td.lastDistZ;
        td.distAccumulator += Math.sqrt(dx * dx + dz * dz);
        td.lastDistX = to.getX();
        td.lastDistZ = to.getZ();
    }

    @EventHandler
    public void onTeleport(PlayerTeleportEvent event) {
        TimerData d = playerData.get(event.getPlayer().getUniqueId());
        if (d != null) d.reset();
    }

    private double mean(Deque<Long> values) {
        long sum = 0;
        for (long v : values) sum += v;
        return (double) sum / values.size();
    }

    private double stdDev(Deque<Long> values, double mean) {
        double sum = 0;
        for (long v : values) sum += (v - mean) * (v - mean);
        return Math.sqrt(sum / values.size());
    }

    private boolean isExcluded(Player player) {
        if (player.hasPermission("kryonac.bypass")) return true;
        if (player.isDead() || player.isSleeping()) return true;
        if (player.isGliding() || player.isFlying()) return true;
        if (player.isInsideVehicle()) return true;
        if (player.hasPotionEffect(org.bukkit.potion.PotionEffectType.LEVITATION)
                || player.hasPotionEffect(org.bukkit.potion.PotionEffectType.SLOW_FALLING)) return true;
        if (player.getPing() > pingLimit) return true;
        if (com.kryonac.kryonAC.utils.ExemptionUtils.hasWindChargeNear(player)) return true;
        return false;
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
    public CheckType getCheckType() { return CheckType.TIMER; }

    private static class TimerData {
        long lastPacketTime = 0;
        int violations = 0;
        int subViolations = 0;
        final Deque<Long> intervals = new ArrayDeque<>();
        final Deque<Long> shortIntervals = new ArrayDeque<>();
        double lastDistX = 0, lastDistZ = 0;
        double distAccumulator = 0;
        long distStartTime = 0;

        void reset() {
            lastPacketTime = 0;
            violations = 0;
            subViolations = 0;
            intervals.clear();
            shortIntervals.clear();
            distAccumulator = 0;
        }
    }
}
