package com.kryonac.kryonAC.checks.packets;

import com.kryonac.kryonAC.KryonAC;
import com.kryonac.kryonAC.checks.Check;
import com.kryonac.kryonAC.checks.CheckType;
import com.kryonac.kryonAC.utils.CheckUtils;
import com.kryonac.kryonAC.utils.ExemptionUtils;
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

import java.util.*;
import java.util.concurrent.ConcurrentHashMap;

public class WeirdPackets implements Check, Listener {

    private final KryonAC plugin;
    private boolean enabled = true;
    private final Map<UUID, WeirdPacketsData> playerData = new ConcurrentHashMap<>();

    private static final float PITCH_LIMIT = 90.0f;

    private int aViolations;
    private int bViolations;
    private int cViolations;
    private double impossibleDelta;
    private double largeDelta;
    private double moderateDelta;
    private float maxYawDelta;
    private float extremeYawDelta;
    private int rotationPacketLimit;
    private float pitchTolerance;

    public WeirdPackets(KryonAC plugin) {
        this.plugin = plugin;
        reloadConfig();
    }

    @Override
    public void reloadConfig() {
        this.aViolations = Thresholds.getInt("weirdpackets", "a-violations", 2);
        this.bViolations = Thresholds.getInt("weirdpackets", "b-violations", 4);
        this.cViolations = Thresholds.getInt("weirdpackets", "c-violations", 7);
        this.impossibleDelta = Thresholds.get("weirdpackets", "impossible-delta", 20.0);
        this.largeDelta = Thresholds.get("weirdpackets", "large-delta", 10.0);
        this.moderateDelta = Thresholds.get("weirdpackets", "moderate-delta", 5.0);
        this.maxYawDelta = (float) Thresholds.get("weirdpackets", "max-yaw-delta", 180.0);
        this.extremeYawDelta = (float) Thresholds.get("weirdpackets", "extreme-yaw-delta", 120.0);
        this.rotationPacketLimit = Thresholds.getInt("weirdpackets", "rotation-packet-limit", 200);
        this.pitchTolerance = (float) Thresholds.get("weirdpackets", "pitch-tolerance", 0.1);
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void onPlayerMove(PlayerMoveEvent event) {
        if (!enabled) return;
        if (TpsUtil.isCriticalTps()) return;

        Player player = event.getPlayer();
        if (player == null) return;
        if (player.isDead() || player.isSleeping()) return;
        if (CheckUtils.shouldSkipBedrock(player, "WeirdPackets")) return;
        if (player.getGameMode() == GameMode.CREATIVE || player.getGameMode() == GameMode.SPECTATOR) return;
        if (player.isFlying()) return;
        if (player.getPing() > 300) return;
        if (ExemptionUtils.isInVehicle(player) || ExemptionUtils.isOnIce(player)
                || ExemptionUtils.isGliding(player) || ExemptionUtils.isFlyingLike(player)
                || ExemptionUtils.isLevitating(player) || ExemptionUtils.hasSlowFalling(player)
                || ExemptionUtils.hasWindChargeNear(player)) return;

        UUID uuid = player.getUniqueId();
        WeirdPacketsData data = playerData.computeIfAbsent(uuid, k -> new WeirdPacketsData());

        try {
            Location to = event.getTo();

            double x = to.getX();
            double y = to.getY();
            double z = to.getZ();

            if (Double.isNaN(x) || Double.isNaN(y) || Double.isNaN(z)
                    || Double.isInfinite(x) || Double.isInfinite(y) || Double.isInfinite(z)) {
                flag(player, "Location contains NaN or Infinity: ("
                        + x + "," + y + "," + z + ")", "A");
                return;
            }

            if (Math.abs(x) > 3.0E7 || Math.abs(z) > 3.0E7 || Math.abs(y) > 4096) {
                data.outOfBoundsVl++;
                if (data.outOfBoundsVl >= aViolations) {
                    flag(player, "Out of world bounds: ("
                            + String.format("%.1f", x) + "," + String.format("%.1f", y) + ","
                            + String.format("%.1f", z) + ")", "A");
                    data.outOfBoundsVl = 0;
                }
            } else {
                data.outOfBoundsVl = Math.max(0, data.outOfBoundsVl - 1);
            }

            if (data.lastX != Double.MAX_VALUE) {
                double dx = Math.abs(x - data.lastX);
                double dy = Math.abs(y - data.lastY);
                double dz = Math.abs(z - data.lastZ);
                double totalMove = Math.sqrt(dx * dx + dy * dy + dz * dz);

                if (totalMove > impossibleDelta) {
                    if (data.impossibleDeltaTicks > 0) {
                        data.impossibleDeltaTicks--;
                        data.lastX = x;
                        data.lastY = y;
                        data.lastZ = z;
                        return;
                    }
                    data.impossibleDeltaTicks++;
                    if (data.impossibleDeltaTicks >= aViolations) {
                        flag(player, "Impossible move: " + String.format("%.1f", totalMove) + " blocks/tick", "A");
                        data.impossibleDeltaTicks = 0;
                    }
                    data.lastX = x;
                    data.lastY = y;
                    data.lastZ = z;
                    data.largeDeltaTicks = 0;
                    data.moderateDeltaTicks = 0;
                    return;
                }

                if (totalMove > largeDelta) {
                    data.largeDeltaTicks++;
                    if (data.largeDeltaTicks >= bViolations) {
                        flag(player, "Large move: " + String.format("%.1f", totalMove) + " blocks/tick", "B");
                        data.largeDeltaTicks = 0;
                    }
                } else if (totalMove > moderateDelta) {
                    data.moderateDeltaTicks++;
                    if (data.moderateDeltaTicks >= cViolations) {
                        flag(player, "Suspicious large move: " + String.format("%.1f", totalMove) + " blocks/tick", "C");
                        data.moderateDeltaTicks = 0;
                    }
                } else {
                    data.largeDeltaTicks = Math.max(0, data.largeDeltaTicks - 1);
                    data.moderateDeltaTicks = Math.max(0, data.moderateDeltaTicks - 1);
                }
            }

            data.lastX = x;
            data.lastY = y;
            data.lastZ = z;

            float yaw = to.getYaw();
            float pitch = to.getPitch();

            if (pitch > PITCH_LIMIT + pitchTolerance || pitch < -PITCH_LIMIT - pitchTolerance) {
                data.illegalPitchVl++;
                if (data.illegalPitchVl >= aViolations) {
                    flag(player, "Illegal pitch: " + String.format("%.2f", pitch) + "°", "A");
                    data.illegalPitchVl = 0;
                }
            } else {
                data.illegalPitchVl = Math.max(0, data.illegalPitchVl - 1);
            }

            if (data.lastYaw != Float.MIN_VALUE) {
                float rawYawDiff = Math.abs(yaw - data.lastYaw);
                if (rawYawDiff > 180.0f) {
                    rawYawDiff = 360.0f - rawYawDiff;
                }

                if (rawYawDiff > maxYawDelta) {
                    data.impossibleRotations++;
                    if (data.impossibleRotations >= aViolations) {
                        flag(player, "Impossible rotation: " + String.format("%.1f", rawYawDiff) + "°/tick", "A");
                        data.impossibleRotations = 0;
                    }
                } else if (rawYawDiff > extremeYawDelta) {
                    data.extremeRotations++;
                    if (data.extremeRotations >= cViolations) {
                        flag(player, "Extreme rotation: " + String.format("%.1f", rawYawDiff) + "°/tick", "C");
                        data.extremeRotations = 0;
                    }
                } else {
                    data.impossibleRotations = Math.max(0, data.impossibleRotations - 1);
                    data.extremeRotations = Math.max(0, data.extremeRotations - 1);
                }
            }

            data.lastYaw = yaw;
            data.lastPitch = pitch;

            long now = System.currentTimeMillis();
            data.rotationTimestamps.add(now);
            data.rotationTimestamps.removeIf(t -> now - t > 1000);

            if (data.rotationTimestamps.size() > rotationPacketLimit) {
                data.rotationFloodVl++;
                if (data.rotationFloodVl >= bViolations) {
                    flag(player, "Rotation packet flood: " + data.rotationTimestamps.size() + " packets/sec", "B");
                    data.rotationFloodVl = 0;
                }
            } else {
                data.rotationFloodVl = Math.max(0, data.rotationFloodVl - 1);
            }

        } catch (Exception e) {
            plugin.getLogger().warning("[KryonAC] WeirdPackets check error for " + player.getName() + ": " + e.getMessage());
        }
    }

    @EventHandler
    public void onTeleport(PlayerTeleportEvent event) {
        WeirdPacketsData d = playerData.get(event.getPlayer().getUniqueId());
        if (d != null) {
            d.lastX = event.getTo().getX();
            d.lastY = event.getTo().getY();
            d.lastZ = event.getTo().getZ();
            d.impossibleDeltaTicks = 5;
            d.largeDeltaTicks = 0;
            d.moderateDeltaTicks = 0;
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
    public CheckType getCheckType() { return CheckType.WEIRDPACKETS; }

    private static class WeirdPacketsData {
        final List<Long> rotationTimestamps = Collections.synchronizedList(new ArrayList<>());
        float lastYaw = Float.MIN_VALUE;
        float lastPitch = Float.MIN_VALUE;
        int illegalPitchVl = 0;
        int impossibleRotations = 0;
        int extremeRotations = 0;
        int rotationFloodVl = 0;
        int impossibleDeltaTicks = 0;
        int largeDeltaTicks = 0;
        int moderateDeltaTicks = 0;
        int outOfBoundsVl = 0;
        double lastX = Double.MAX_VALUE;
        double lastY = Double.MAX_VALUE;
        double lastZ = Double.MAX_VALUE;
    }
}
