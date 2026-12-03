package com.kryonac.kryonAC.services;

import com.kryonac.kryonAC.KryonAC;
import com.kryonac.kryonAC.checks.CheckType;
import com.kryonac.kryonAC.utils.KryonLogger;
import com.kryonac.kryonAC.utils.Thresholds;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.entity.Player;

import java.util.*;
import java.util.concurrent.ConcurrentHashMap;

public class RewindService {

    private final KryonAC plugin;
    private boolean enabled;
    private final int globalVlThreshold;
    private final int bufferTicks;
    private final int safeInterval;
    private final int rollbackTicks;
    private final int burstFlags;
    private final long burstWindowMs;
    private final double averageMultiplier;
    private final double averageMinVl;

    private final Map<UUID, LinkedList<Location>> positionHistory = new ConcurrentHashMap<>();
    private final Set<UUID> recentlyRewound = ConcurrentHashMap.newKeySet();
    private final Map<UUID, Map<String, ArrayDeque<Long>>> flagTimes = new ConcurrentHashMap<>();
    private org.bukkit.scheduler.BukkitTask task;

    public RewindService(KryonAC plugin) {
        this.plugin = plugin;
        this.enabled = plugin.getConfig().getBoolean("rewind.enabled", true);
        this.globalVlThreshold = plugin.getConfig().getInt("rewind.vl-threshold", 10);
        this.bufferTicks = plugin.getConfig().getInt("rewind.buffer-ticks", 40);
        this.safeInterval = plugin.getConfig().getInt("rewind.safe-interval", 5);
        this.rollbackTicks = plugin.getConfig().getInt("rewind.rollback-ticks", 10);
        this.burstFlags = plugin.getConfig().getInt("rewind.burst-flags", 3);
        this.burstWindowMs = plugin.getConfig().getLong("rewind.burst-window-ms", 1500L);
        this.averageMultiplier = plugin.getConfig().getDouble("rewind.average-multiplier", 2.5);
        this.averageMinVl = plugin.getConfig().getDouble("rewind.average-min-vl", 6.0);

        if (enabled) {
            task = Bukkit.getScheduler().runTaskTimer(plugin, this::recordPositions, 1L, 1L);
        }
    }

    private void recordPositions() {
        for (Player player : Bukkit.getOnlinePlayers()) {
            UUID uuid = player.getUniqueId();
            LinkedList<Location> history = positionHistory.computeIfAbsent(uuid, k -> new LinkedList<>());
            synchronized (history) {
                history.addLast(player.getLocation().clone());
                while (history.size() > bufferTicks) {
                    history.removeFirst();
                }
            }
        }
    }

    public void onFlag(Player player, String checkName, String tier, double vl) {
        if (!enabled) return;
        UUID uuid = player.getUniqueId();
        if (recentlyRewound.contains(uuid)) return;

        String configKey = resolveConfigKey(checkName);

        boolean shouldRewind = false;

        // 1) Classic: accumulated VL above threshold
        int effectiveThreshold = perCheckThreshold(configKey);
        if (vl >= effectiveThreshold) {
            shouldRewind = true;
        }

        // 2) Blatant burst: rapid A-tier flags = impossible stats
        if (!shouldRewind && "A".equals(tier)) {
            shouldRewind = isBlatantBurst(uuid, checkName);
        }

        // 3) Above average: this player is way above the server average
        if (!shouldRewind && !checkName.isEmpty()) {
            shouldRewind = isAboveServerAverage(checkName, vl);
        }

        if (!shouldRewind) return;

        LinkedList<Location> history = positionHistory.get(uuid);
        if (history == null) return;

        final Location safe;
        synchronized (history) {
            if (history.size() > rollbackTicks) {
                safe = history.get(history.size() - rollbackTicks).clone();
            } else if (!history.isEmpty()) {
                safe = history.getFirst().clone();
            } else {
                return;
            }
        }

        recentlyRewound.add(uuid);
        Bukkit.getScheduler().runTask(plugin, () -> {
            try {
                if (player.isOnline() && player.isValid()) {
                    player.teleport(safe);
                }
            } catch (Exception e) {
                KryonLogger.staticWarn("RewindService", "Failed to rewind " + player.getName() + ": " + e.getMessage());
            }
        });

        long cooldownTicks = Math.max(20L, (long) safeInterval * 4L);
        Bukkit.getScheduler().runTaskLater(plugin, () -> recentlyRewound.remove(uuid), cooldownTicks);
    }

    private int perCheckThreshold(String configKey) {
        if (configKey == null) return globalVlThreshold;
        int t = Thresholds.getInt(configKey, "rewind-threshold", -1);
        return t > 0 ? t : globalVlThreshold;
    }

    private boolean isBlatantBurst(UUID uuid, String checkName) {
        long now = System.currentTimeMillis();
        Map<String, ArrayDeque<Long>> perCheck = flagTimes.computeIfAbsent(uuid, k -> new ConcurrentHashMap<>());
        ArrayDeque<Long> times = perCheck.computeIfAbsent(checkName, k -> new ArrayDeque<>());
        synchronized (times) {
            while (!times.isEmpty() && now - times.peekFirst() > burstWindowMs) {
                times.pollFirst();
            }
            times.addLast(now);
            return times.size() >= burstFlags;
        }
    }

    private boolean isAboveServerAverage(String checkName, double playerVl) {
        if (playerVl < averageMinVl) return false;
        double total = 0;
        int count = 0;
        Map<UUID, Map<String, Double>> allVL = plugin.getAlertManager().getAllPlayersVL();
        for (Map<String, Double> playerVls : allVL.values()) {
            Double v = playerVls.get(checkName);
            if (v != null) {
                total += v;
                count++;
            }
        }
        if (count < 2) return false;
        double avg = total / count;
        return playerVl >= avg * averageMultiplier;
    }

    private static String resolveConfigKey(String displayName) {
        CheckType ct = CheckType.fromConfigKey(displayName);
        return ct != null ? ct.name().toLowerCase() : null;
    }

    public void clearPlayer(UUID uuid) {
        positionHistory.remove(uuid);
        recentlyRewound.remove(uuid);
        flagTimes.remove(uuid);
    }

    public void shutdown() {
        if (task != null) task.cancel();
        positionHistory.clear();
        recentlyRewound.clear();
        flagTimes.clear();
    }

    public boolean isEnabled() { return enabled; }
    public int getVlThreshold() { return globalVlThreshold; }
}
