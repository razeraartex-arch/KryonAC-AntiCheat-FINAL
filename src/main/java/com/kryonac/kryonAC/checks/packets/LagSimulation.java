package com.kryonac.kryonAC.checks.packets;

import com.kryonac.kryonAC.KryonAC;
import com.kryonac.kryonAC.checks.Check;
import com.kryonac.kryonAC.checks.CheckType;
import com.kryonac.kryonAC.utils.CheckUtils;
import com.kryonac.kryonAC.utils.ExemptionUtils;
import com.kryonac.kryonAC.utils.Thresholds;
import com.kryonac.kryonAC.utils.TpsUtil;
import org.bukkit.Bukkit;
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

public class LagSimulation implements Check, Listener {

    private final KryonAC plugin;
    private boolean enabled = true;
    private final Map<UUID, SimulationData> playerData = new ConcurrentHashMap<>();

    private static final long EXPECTED_INTERVAL = 50;
    private static final long GAP_THRESHOLD_MS = 400;

    private double maxSpeedPerTick;
    private double maxVerticalPerTick;
    private double maxVerticalUpPerTick;
    private int maxBacklog;
    private int aViolations;
    private int bViolations;
    private int cViolations;
    private int acceptableLegitMoves;
    private int pingLimit;

    public LagSimulation(KryonAC plugin) {
        this.plugin = plugin;
        reloadConfig();
    }

    @Override
    public void reloadConfig() {
        this.maxSpeedPerTick = Thresholds.get("lagsimulation", "max-speed-per-tick", 0.65);
        this.maxVerticalPerTick = Thresholds.get("lagsimulation", "max-vertical-per-tick", 0.80);
        this.maxVerticalUpPerTick = Thresholds.get("lagsimulation", "max-vertical-up-per-tick", 0.55);
        this.maxBacklog = Thresholds.getInt("lagsimulation", "max-backlog", 60);
        this.aViolations = Thresholds.getInt("lagsimulation", "a-violations", 3);
        this.bViolations = Thresholds.getInt("lagsimulation", "b-violations", 5);
        this.cViolations = Thresholds.getInt("lagsimulation", "c-violations", 12);
        this.acceptableLegitMoves = Thresholds.getInt("lagsimulation", "acceptable-legit-moves", 4);
        this.pingLimit = Thresholds.getInt("lagsimulation", "ping-limit", 500);
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void onPlayerMove(PlayerMoveEvent event) {
        if (!enabled) return;
        if (TpsUtil.isCriticalTps()) return;

        Player p = event.getPlayer();
        if (p == null || p.hasPermission("kryonac.bypass")) return;
        if (p.getGameMode() == GameMode.CREATIVE || p.getGameMode() == GameMode.SPECTATOR) return;
        if (p.isDead() || p.isSleeping()) return;
        if (p.isFlying()) return;
        if (ExemptionUtils.hasWindChargeNear(p)) return;
        if (p.getPing() > pingLimit) return;

        if (plugin.hasRecentVelocity(p.getUniqueId(), 1500)) {
            playerData.remove(p.getUniqueId());
            return;
        }

        UUID uuid = p.getUniqueId();
        SimulationData data = playerData.computeIfAbsent(uuid, k -> new SimulationData());
        long now = System.currentTimeMillis();
        double[] tps = Bukkit.getTPS();
        double serverTps = (tps != null && tps.length > 0) ? tps[0] : 20.0;

        try {
            double dy = event.getTo().getY() - event.getFrom().getY();

            if (p.isOnGround() || p.isInsideVehicle()) {
                data.fallTicks = 0;
                data.excessVl = 0;
                data.excessBlatantVl = 0;
                data.mildVl = 0;
            } else if (ExemptionUtils.isGliding(p) || ExemptionUtils.hasElytra(p)
                    || ExemptionUtils.isOnIce(p) || ExemptionUtils.isFlyingLike(p)
                    || ExemptionUtils.isLevitating(p) || ExemptionUtils.hasSlowFalling(p)) {
                data.fallTicks = 0;
                return;
            } else if (dy < -0.05) {
                data.fallTicks++;
            }

            long sinceLast = data.lastPacketTime == 0 ? EXPECTED_INTERVAL : now - data.lastPacketTime;

            if (sinceLast > GAP_THRESHOLD_MS && data.backlog.isEmpty()) {
                data.inBacklog = true;
            }

            if (data.inBacklog) {
                data.backlog.add(event.getTo().clone());
                if (data.backlog.size() > maxBacklog) {
                    data.inBacklog = false;
                    data.backlog.clear();
                }
            }

            if (data.inBacklog && !data.backlog.isEmpty() && sinceLast >= EXPECTED_INTERVAL) {
                boolean flagged = simulateBacklog(p, data, serverTps);
                data.inBacklog = false;
                data.backlog.clear();
                if (!flagged && !data.backlogPositions.isEmpty()) {
                    Location lastValid = data.backlogPositions.get(data.backlogPositions.size() - 1);
                    data.lastSimX = lastValid.getX();
                    data.lastSimY = lastValid.getY();
                    data.lastSimZ = lastValid.getZ();
                }
                data.backlogPositions.clear();
            }

            data.lastPacketTime = now;

            if (!data.inBacklog && data.lastSimX != Double.MAX_VALUE) {
                Location to = event.getTo();
                double dx = to.getX() - data.lastSimX;
                double dySim = to.getY() - data.lastSimY;
                double dz = to.getZ() - data.lastSimZ;
                double horizontal = Math.sqrt(dx * dx + dz * dz);
                double vertical = Math.abs(dySim);

                double maxV = dySim >= 0 ? maxVerticalUpPerTick : getMaxVerticalDown(data.fallTicks);
                if (horizontal > maxSpeedPerTick * 1.5 || vertical > maxV * 1.5) {
                    data.excessBlatantVl++;
                    if (data.excessBlatantVl >= aViolations) {
                        String dir = dySim >= 0 ? "up" : "down";
                        flag(p, "Blatant speed: " + String.format("%.2f", horizontal) + " h, "
                                + String.format("%.2f", vertical) + " v(" + dir + ")", "A");
                        data.excessBlatantVl = 0;
                    }
                } else if (horizontal > maxSpeedPerTick || vertical > maxV) {
                    data.excessVl++;
                    if (data.excessVl >= bViolations) {
                        String dir = dySim >= 0 ? "up" : "down";
                        flag(p, "Excess speed: " + String.format("%.2f", horizontal) + " h, "
                                + String.format("%.2f", vertical) + " v(" + dir + ")", "B");
                        data.excessVl = 0;
                    }
                } else if (horizontal > maxSpeedPerTick * 0.95 || vertical > maxV * 0.95) {
                    data.mildVl++;
                    if (data.mildVl >= cViolations) {
                        flag(p, "Borderline: " + String.format("%.2f", horizontal) + " h, "
                                + String.format("%.2f", vertical) + " v", "C");
                        data.mildVl = 0;
                    }
                } else {
                    data.excessVl = Math.max(0, data.excessVl - 1);
                    data.mildVl = Math.max(0, data.mildVl - 1);
                    data.excessBlatantVl = Math.max(0, data.excessBlatantVl - 1);
                }
            }

            if (!data.inBacklog) {
                data.lastSimX = event.getTo().getX();
                data.lastSimY = event.getTo().getY();
                data.lastSimZ = event.getTo().getZ();
            }

        } catch (Exception e) {
            plugin.getLogger().warning("[KryonAC] LagSimulation error for " + p.getName() + ": " + e.getMessage());
        }
    }

    private double getMaxVerticalDown(int fallTicks) {
        if (fallTicks <= 0) return maxVerticalPerTick;
        double v = 0.0;
        double expectedVelocity = 0.0;
        for (int i = 0; i < Math.min(fallTicks, 50); i++) {
            v = (v + 0.08) * 0.98;
            expectedVelocity = v;
        }
        return Math.max(maxVerticalPerTick, expectedVelocity * 1.2);
    }

    private boolean simulateBacklog(Player p, SimulationData data, double serverTps) {
        List<Location> raw = data.backlog;
        if (raw.size() < 2) return false;

        int arrivalsLegit = countLegitMoves(raw);
        if (arrivalsLegit >= raw.size() - acceptableLegitMoves) {
            data.backlogPositions = raw;
            return false;
        }

        List<Location> byY = new ArrayList<>(raw);
        byY.sort(Comparator.comparingDouble(l -> l.getY()));
        int yLegit = countLegitMoves(byY);
        if (yLegit >= byY.size() - acceptableLegitMoves) {
            data.backlogPositions = byY;
            return false;
        }

        List<Location> greedy = reconstructGreedy(raw);
        int greedyLegit = countLegitMoves(greedy);
        if (greedyLegit >= greedy.size() - acceptableLegitMoves) {
            data.backlogPositions = greedy;
            return false;
        }

        Location first = raw.get(0);
        List<Location> byDistance = new ArrayList<>(raw);
        byDistance.sort(Comparator.comparingDouble(l -> l.distanceSquared(first)));
        int distLegit = countLegitMoves(byDistance);
        if (distLegit >= byDistance.size() - acceptableLegitMoves) {
            data.backlogPositions = byDistance;
            return false;
        }

        data.simulationBuffer++;
        if (data.simulationBuffer >= aViolations) {
            int arrivalsBad = raw.size() - arrivalsLegit;
            flag(p, "Impossible path: " + arrivalsBad + "/" + raw.size()
                    + " invalid after 4 re-ordering strategies (tps=" + String.format("%.1f", serverTps) + ")", "A");
            data.simulationBuffer = 0;
        }
        return true;
    }

    private int countLegitMoves(List<Location> path) {
        int legit = 0;
        for (int i = 1; i < path.size(); i++) {
            Location prev = path.get(i - 1);
            Location cur = path.get(i);
            double dx = cur.getX() - prev.getX();
            double dy = cur.getY() - prev.getY();
            double dz = cur.getZ() - prev.getZ();
            double horizontal = Math.sqrt(dx * dx + dz * dz);
            double vertical = Math.abs(dy);
            double maxV = dy >= 0 ? maxVerticalUpPerTick : maxVerticalPerTick;
            if (horizontal <= maxSpeedPerTick && vertical <= maxV) {
                legit++;
            }
        }
        return legit;
    }

    private List<Location> reconstructGreedy(List<Location> points) {
        List<Location> result = new ArrayList<>();
        List<Location> remaining = new ArrayList<>(points);
        result.add(remaining.remove(0));

        while (!remaining.isEmpty()) {
            Location last = result.get(result.size() - 1);
            int closestIdx = 0;
            double closestDist = Double.MAX_VALUE;
            for (int i = 0; i < remaining.size(); i++) {
                double dist = last.distanceSquared(remaining.get(i));
                if (dist < closestDist) {
                    closestDist = dist;
                    closestIdx = i;
                }
            }
            result.add(remaining.remove(closestIdx));
        }
        return result;
    }

    @EventHandler
    public void onTeleport(PlayerTeleportEvent event) {
        SimulationData d = playerData.get(event.getPlayer().getUniqueId());
        if (d != null) {
            d.lastSimX = event.getTo().getX();
            d.lastSimY = event.getTo().getY();
            d.lastSimZ = event.getTo().getZ();
            d.excessVl = 0;
            d.excessBlatantVl = 0;
            d.mildVl = 0;
            d.inBacklog = false;
            d.backlog.clear();
            d.backlogPositions.clear();
            d.simulationBuffer = 0;
            d.fallTicks = 0;
        }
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
    public CheckType getCheckType() { return CheckType.LAGSIMULATION; }

    private static class SimulationData {
        long lastPacketTime = 0;
        boolean inBacklog = false;
        List<Location> backlog = new ArrayList<>();
        List<Location> backlogPositions = new ArrayList<>();
        double lastSimX = Double.MAX_VALUE;
        double lastSimY = Double.MAX_VALUE;
        double lastSimZ = Double.MAX_VALUE;
        int excessBlatantVl = 0;
        int excessVl = 0;
        int mildVl = 0;
        int simulationBuffer = 0;
        int fallTicks = 0;
    }
}
