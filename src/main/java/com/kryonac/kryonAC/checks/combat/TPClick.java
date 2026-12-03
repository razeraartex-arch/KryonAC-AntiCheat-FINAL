package com.kryonac.kryonAC.checks.combat;

import com.kryonac.kryonAC.KryonAC;
import com.kryonac.kryonAC.checks.Check;
import com.kryonac.kryonAC.checks.CheckType;
import com.kryonac.kryonAC.utils.CheckUtils;
import com.kryonac.kryonAC.utils.Thresholds;
import org.bukkit.GameMode;
import org.bukkit.Location;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.player.PlayerInteractEvent;
import org.bukkit.event.player.PlayerMoveEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.util.Vector;

import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

public class TPClick implements Check, Listener {

    private final KryonAC plugin;
    private boolean enabled = true;
    private final Map<UUID, ClickSnapshot> pendingClicks = new ConcurrentHashMap<>();
    private final Map<UUID, ViolationData> violationData = new ConcurrentHashMap<>();

    private int maxTeleportDistance;
    private int aThreshold;
    private int bThreshold;
    private int clickTimeoutMs;
    private double maxAngleDegrees;

    public TPClick(KryonAC plugin) {
        this.plugin = plugin;
        reloadConfig();
    }

    public void reloadConfig() {
        this.maxTeleportDistance = Thresholds.getInt("tpclick", "max-teleport-distance", 5);
        this.aThreshold = Thresholds.getInt("tpclick", "a-violations", 5);
        this.bThreshold = Thresholds.getInt("tpclick", "b-violations", 3);
        this.clickTimeoutMs = Thresholds.getInt("tpclick", "click-timeout-ms", 1000);
        this.maxAngleDegrees = Thresholds.getInt("tpclick", "max-angle", 15);
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void onInteract(PlayerInteractEvent event) {
        if (!enabled) return;
        Player player = event.getPlayer();
        if (player.getGameMode() == GameMode.CREATIVE || player.getGameMode() == GameMode.SPECTATOR) return;
        if (CheckUtils.shouldSkipCombat(player)) return;

        Location eyeLoc = player.getEyeLocation();
        pendingClicks.put(player.getUniqueId(), new ClickSnapshot(
                System.currentTimeMillis(),
                eyeLoc.getX(), eyeLoc.getY(), eyeLoc.getZ(),
                eyeLoc.getYaw(), eyeLoc.getPitch()
        ));
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void onMove(PlayerMoveEvent event) {
        if (!enabled) return;
        Player player = event.getPlayer();
        if (player.getGameMode() == GameMode.CREATIVE || player.getGameMode() == GameMode.SPECTATOR) return;
        if (player.hasPermission("kryonac.bypass")) return;

        ClickSnapshot snap = pendingClicks.get(player.getUniqueId());
        if (snap == null) return;

        long elapsed = System.currentTimeMillis() - snap.time;
        if (elapsed > clickTimeoutMs) {
            pendingClicks.remove(player.getUniqueId());
            return;
        }

        Location from = event.getFrom();
        Location to = event.getTo();
        if (to == null) return;

        double dist = from.distance(to);
        if (dist < maxTeleportDistance || dist > 50) return;

        Vector lookDir = snap.direction();
        Vector moveDir = new Vector(to.getX() - snap.x, to.getY() - snap.y, to.getZ() - snap.z);
        if (moveDir.lengthSquared() < 0.01) return;

        double angle = lookDir.angle(moveDir);
        double angleDeg = Math.toDegrees(angle);

        if (angleDeg < maxAngleDegrees) {
            ViolationData vd = violationData.computeIfAbsent(player.getUniqueId(), k -> new ViolationData());
            vd.consecutiveTpClicks++;
            vd.totalTpClicks++;

            if (vd.consecutiveTpClicks >= aThreshold) {
                flag(player, "Teleport-click pattern (" + vd.consecutiveTpClicks + "x)", "A");
                vd.consecutiveTpClicks = 0;
            } else if (vd.consecutiveTpClicks >= bThreshold) {
                flag(player, "Suspicious teleport-click (" + vd.consecutiveTpClicks + "x, angle=" + (int) angleDeg + ")", "B");
            }
        }

        pendingClicks.remove(player.getUniqueId());
    }

    @EventHandler
    public void onQuit(PlayerQuitEvent event) {
        clearPlayer(event.getPlayer().getUniqueId());
    }

    @Override
    public void flag(Player player, String info, String tier) {
        plugin.alertStaff(player, getCheckType().getDisplayName(), tier,
                getCheckType().getCheckKind().getDisplayName(),
                () -> CheckUtils.formatAlertInfo(plugin, player, getCheckType().getDisplayName(), info), 1);
    }

    @Override
    public void clearPlayer(UUID uuid) {
        pendingClicks.remove(uuid);
        violationData.remove(uuid);
    }

    @Override
    public void clearAll() {
        pendingClicks.clear();
        violationData.clear();
    }

    @Override
    public boolean isEnabled() { return enabled; }

    @Override
    public void setEnabled(boolean enabled) { this.enabled = enabled; }

    @Override
    public CheckType getCheckType() { return CheckType.TPCLICK; }

    private static class ClickSnapshot {
        final long time;
        final double x, y, z;
        final float yaw, pitch;

        ClickSnapshot(long time, double x, double y, double z, float yaw, float pitch) {
            this.time = time; this.x = x; this.y = y; this.z = z; this.yaw = yaw; this.pitch = pitch;
        }

        Vector direction() {
            double radYaw = Math.toRadians(yaw);
            double radPitch = Math.toRadians(pitch);
            double cosPitch = Math.cos(radPitch);
            return new Vector(
                    -Math.sin(radYaw) * cosPitch,
                    -Math.sin(radPitch),
                    Math.cos(radYaw) * cosPitch
            ).normalize();
        }
    }

    private static class ViolationData {
        int consecutiveTpClicks = 0;
        int totalTpClicks = 0;
    }
}
