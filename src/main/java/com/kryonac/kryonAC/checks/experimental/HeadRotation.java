package com.kryonac.kryonAC.checks.experimental;

import com.kryonac.kryonAC.KryonAC;
import com.kryonac.kryonAC.checks.Check;
import com.kryonac.kryonAC.checks.CheckType;
import com.kryonac.kryonAC.utils.CheckUtils;
import com.kryonac.kryonAC.utils.Thresholds;
import com.kryonac.kryonAC.utils.TpsUtil;
import org.bukkit.GameMode;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.player.PlayerMoveEvent;

import java.util.ArrayDeque;
import java.util.Deque;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

public class HeadRotation implements Check, Listener {

    private final KryonAC plugin;
    private boolean enabled = false;
    private final Map<UUID, HeadRotationData> playerData = new ConcurrentHashMap<>();

    private static final String EXPERIMENTAL_TAG = "&c&lEXPERIMENTAL CHECKS&f ";
    private int yawHistory;
    private int aViolations;
    private int bViolations;
    private int cViolations;
    private int gcdViolations;
    private double minMovement;
    private double zeroStddevThreshold;
    private double constantRotationVar;
    private double meanRotationMin;
    private double meanRotationMax;

    public HeadRotation(KryonAC plugin) {
        this.plugin = plugin;
        reloadConfig();
    }

    public void reloadConfig() {
        yawHistory = Thresholds.getInt("headrotation", "yaw-history", 20);
        aViolations = Thresholds.getInt("headrotation", "a-violations", 30);
        bViolations = Thresholds.getInt("headrotation", "b-violations", 50);
        cViolations = Thresholds.getInt("headrotation", "c-violations", 40);
        gcdViolations = Thresholds.getInt("headrotation", "gcd-violations", 15);
        minMovement = Thresholds.get("headrotation", "min-movement", 0.01);
        zeroStddevThreshold = Thresholds.get("headrotation", "zero-stddev-threshold", 0.001);
        constantRotationVar = Thresholds.get("headrotation", "constant-rotation-var", 0.5);
        meanRotationMin = Thresholds.get("headrotation", "mean-rotation-min", 0.5);
        meanRotationMax = Thresholds.get("headrotation", "mean-rotation-max", 30.0);
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void onPlayerMove(PlayerMoveEvent event) {
        if (!enabled) return;
        if (TpsUtil.isCriticalTps()) return;
        Player player = event.getPlayer();
        if (player.getGameMode() == GameMode.CREATIVE || player.getGameMode() == GameMode.SPECTATOR) return;
        if (player.hasPermission("kryonac.bypass")) return;

        HeadRotationData hd = playerData.computeIfAbsent(player.getUniqueId(), k -> new HeadRotationData());

        float yaw = event.getTo().getYaw();
        double dx = event.getTo().getX() - event.getFrom().getX();
        double dz = event.getTo().getZ() - event.getFrom().getZ();
        double moved = Math.sqrt(dx * dx + dz * dz);

        if (moved < minMovement) return;

        if (hd.lastYaw != Float.MIN_VALUE) {
            float yawDelta = Math.abs(yaw - hd.lastYaw);
            if (yawDelta > 180) yawDelta = 360 - yawDelta;

            hd.yawChanges.add((double) yawDelta);
            if (hd.yawChanges.size() > yawHistory) hd.yawChanges.removeFirst();
        }

        hd.lastYaw = yaw;

        if (hd.yawChanges.size() >= yawHistory) {
            double mean = CheckUtils.mean(hd.yawChanges);
            double stdDev = CheckUtils.stdDev(hd.yawChanges, mean);

            if (mean < zeroStddevThreshold) {
                hd.zeroStdDevTicks++;
                if (hd.zeroStdDevTicks > aViolations) {
                    flag(player, EXPERIMENTAL_TAG + "Yaw stdDev=0 over " + yawHistory
                            + " ticks while moving (robot precision)", "A");
                    hd.zeroStdDevTicks = 0;
                }
            } else {
                hd.zeroStdDevTicks = Math.max(0, hd.zeroStdDevTicks - 2);
            }

            if (stdDev < constantRotationVar && mean > meanRotationMin && mean < meanRotationMax) {
                hd.constantRotationTicks++;
                if (hd.constantRotationTicks > bViolations) {
                    flag(player, EXPERIMENTAL_TAG + "Constant rotation while moving (μ="
                            + String.format("%.2f", mean) + "°, σ=" + String.format("%.2f", stdDev) + "°)", "B");
                    hd.constantRotationTicks = 0;
                }
            } else {
                hd.constantRotationTicks = Math.max(0, hd.constantRotationTicks - 2);
            }

            if (hd.yawChanges.size() >= 10) {
                Double[] arr = hd.yawChanges.toArray(new Double[0]);
                double gcd = CheckUtils.gcdOfDeltas(java.util.Arrays.asList(arr));
                if (gcd >= 0.01 && gcd <= 1.0) {
                    hd.gcdTicks++;
                    if (hd.gcdTicks >= gcdViolations) {
                        flag(player, EXPERIMENTAL_TAG + "Yaw deltas quantized (gcd="
                                + String.format("%.4f", gcd) + "°)", "A");
                        hd.gcdTicks = 0;
                    }
                } else {
                    hd.gcdTicks = Math.max(0, hd.gcdTicks - 1);
                }
            }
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
    public CheckType getCheckType() { return CheckType.HEADROTATION; }

    private static class HeadRotationData {
        float lastYaw = Float.MIN_VALUE;
        final Deque<Double> yawChanges = new ArrayDeque<>();
        int zeroStdDevTicks = 0;
        int constantRotationTicks = 0;
        int gcdTicks = 0;
    }
}
