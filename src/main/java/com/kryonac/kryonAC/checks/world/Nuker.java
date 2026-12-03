package com.kryonac.kryonAC.checks.world;

import com.kryonac.kryonAC.KryonAC;
import com.kryonac.kryonAC.checks.Check;
import com.kryonac.kryonAC.checks.CheckType;
import com.kryonac.kryonAC.utils.CheckUtils;
import com.kryonac.kryonAC.utils.Thresholds;
import com.kryonac.kryonAC.utils.TpsUtil;
import org.bukkit.GameMode;
import org.bukkit.Material;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.block.BlockBreakEvent;

import java.util.ArrayDeque;
import java.util.Deque;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

public class Nuker implements Check, Listener {

    private final KryonAC plugin;
    private boolean enabled = true;
    private final Map<UUID, NukerData> playerData = new ConcurrentHashMap<>();

    private int aViolations;
    private int bViolations;
    private int cViolations;
    private int pingLimit;
    private int windowMs;
    private int extremeBps;
    private int highBps;
    private int moderateBps;
    private int gcdViolations;

    public Nuker(KryonAC plugin) {
        this.plugin = plugin;
        reloadConfig();
    }

    @Override
    public void reloadConfig() {
        this.aViolations = Thresholds.getInt("nuker", "a-violations", 1);
        this.bViolations = Thresholds.getInt("nuker", "b-violations", 3);
        this.cViolations = Thresholds.getInt("nuker", "c-violations", 5);
        this.pingLimit = Thresholds.getInt("nuker", "ping-limit", 400);
        this.windowMs = Thresholds.getInt("nuker", "window-ms", 1000);
        this.extremeBps = Thresholds.getInt("nuker", "extreme-bps", 10);
        this.highBps = Thresholds.getInt("nuker", "high-bps", 7);
        this.moderateBps = Thresholds.getInt("nuker", "moderate-bps", 5);
        this.gcdViolations = Thresholds.getInt("nuker", "gcd-violations", 5);
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void onBlockBreak(BlockBreakEvent event) {
        if (!enabled) return;
        if (TpsUtil.isCriticalTps()) return;

        Player player = event.getPlayer();
        if (player.getGameMode() == GameMode.CREATIVE || player.getGameMode() == GameMode.SPECTATOR) return;
        if (player.hasPermission("kryonac.bypass")) return;
        if (player.getPing() > pingLimit) return;

        Material blockType = event.getBlock().getType();
        boolean smashMode = blockType.getHardness() <= 0.1;
        NukerData nd = playerData.computeIfAbsent(player.getUniqueId(), k -> new NukerData());
        if (smashMode) {
            nd.smashTimes.add(System.currentTimeMillis());
            while (!nd.smashTimes.isEmpty() && System.currentTimeMillis() - nd.smashTimes.peekFirst() > windowMs) nd.smashTimes.pollFirst();
            if (nd.smashTimes.size() > 12) {
                flag(player, "Nuker Smash: " + nd.smashTimes.size() + " instant breaks/sec", "A");
                nd.smashTimes.clear(); return;
            }
        }


        long now = System.currentTimeMillis();
        nd.breakTimes.add(now);
        while (!nd.breakTimes.isEmpty() && now - nd.breakTimes.peekFirst() > windowMs) {
            nd.breakTimes.pollFirst();
        }

        int bps = nd.breakTimes.size();

        if (bps > extremeBps) {
            nd.extremeVl++;
            if (nd.extremeVl >= aViolations) {
                flag(player, "Nuker: " + bps + " blocks/sec (impossible)", "A");
                nd.extremeVl = 0;
            }
        } else if (bps > highBps) {
            nd.highVl++;
            if (nd.highVl >= bViolations) {
                flag(player, "Nuker sustained: " + bps + " blocks/sec", "B");
                nd.highVl = 0;
            }
        } else if (bps > moderateBps) {
            nd.moderateVl++;
            if (nd.moderateVl >= cViolations) {
                flag(player, "Nuker borderline: " + bps + " blocks/sec", "C");
                nd.moderateVl = 0;
            }
        } else {
            nd.extremeVl = Math.max(0, nd.extremeVl - 1);
            nd.highVl = Math.max(0, nd.highVl - 1);
            nd.moderateVl = Math.max(0, nd.moderateVl - 1);
        }

        if (nd.breakTimes.size() >= 5) {
            Deque<Long> times = nd.breakTimes;
            int n = times.size();
            Double[] intervals = new Double[n - 1];
            int idx = 0;
            Long prev = null;
            for (Long t : times) {
                if (prev != null) intervals[idx++] = (double) (t - prev);
                prev = t;
            }
            if (idx > 1) {
                double gcd = CheckUtils.gcdOfDeltas(java.util.Arrays.asList(intervals));
                if (gcd > 0.1 && gcd < 50.0) {
                    nd.gcdVl++;
                    if (nd.gcdVl >= gcdViolations) {
                        flag(player, "Nuker interval quantization: gcd="
                                + String.format("%.1f", gcd) + "ms over " + n + " breaks", "A");
                        nd.gcdVl = 0;
                    }
                } else {
                    nd.gcdVl = Math.max(0, nd.gcdVl - 1);
                }
            }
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
    public CheckType getCheckType() { return CheckType.NUKER; }

    private static class NukerData {
        final Deque<Long> breakTimes = new ArrayDeque<>();
        final Deque<Long> smashTimes = new ArrayDeque<>();
        int extremeVl = 0;
        int highVl = 0;
        int moderateVl = 0;
        int gcdVl = 0;
    }
}
