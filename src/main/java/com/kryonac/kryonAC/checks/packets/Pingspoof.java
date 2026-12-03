package com.kryonac.kryonAC.checks.packets;

import com.kryonac.kryonAC.KryonAC;
import com.kryonac.kryonAC.checks.Check;
import com.kryonac.kryonAC.checks.CheckType;
import com.kryonac.kryonAC.data.PlayerData;
import com.kryonac.kryonAC.utils.CheckUtils;
import com.kryonac.kryonAC.utils.Thresholds;
import com.kryonac.kryonAC.utils.TpsUtil;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.player.PlayerMoveEvent;
import org.bukkit.event.player.PlayerQuitEvent;

import java.util.ArrayDeque;
import java.util.Deque;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

public class Pingspoof implements Check, Listener {

    private final KryonAC plugin;
    private boolean enabled = true;
    private final Map<UUID, PingspoofData> playerData = new ConcurrentHashMap<>();

    private int aViolations;
    private int bViolations;
    private int cViolations;
    private int pingHistory;
    private int impossibleDropThreshold;
    private int largeChangeThreshold;
    private int stuckPingThreshold;
    private int gcdViolations;
    private int gcdMinRange;
    private int gcdMaxRange;

    public Pingspoof(KryonAC plugin) {
        this.plugin = plugin;
        reloadConfig();
    }

    @Override
    public void reloadConfig() {
        this.aViolations = Thresholds.getInt("pingspoof", "a-violations", 5);
        this.bViolations = Thresholds.getInt("pingspoof", "b-violations", 8);
        this.cViolations = Thresholds.getInt("pingspoof", "c-violations", 15);
        this.pingHistory = Thresholds.getInt("pingspoof", "ping-history", 30);
        this.impossibleDropThreshold = Thresholds.getInt("pingspoof", "impossible-drop-threshold", 150);
        this.largeChangeThreshold = Thresholds.getInt("pingspoof", "large-change-threshold", 250);
        this.stuckPingThreshold = Thresholds.getInt("pingspoof", "stuck-ping-threshold", 3);
        this.gcdViolations = Thresholds.getInt("pingspoof", "gcd-violations", 8);
        this.gcdMinRange = Thresholds.getInt("pingspoof", "gcd-min-range", 50);
        this.gcdMaxRange = Thresholds.getInt("pingspoof", "gcd-max-range", 200);
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void onPlayerMove(PlayerMoveEvent event) {
        if (!enabled) return;
        if (TpsUtil.isCriticalTps()) return;
        Player player = event.getPlayer();
        if (player.hasPermission("kryonac.bypass")) return;
        if (player.getGameMode() == org.bukkit.GameMode.CREATIVE
                || player.getGameMode() == org.bukkit.GameMode.SPECTATOR) return;
        if (player.isDead() || player.isSleeping()) return;
        if (player.isFlying() || player.isGliding()) return;
        if (player.isInsideVehicle()) return;

        PingspoofData pd = playerData.computeIfAbsent(player.getUniqueId(), k -> new PingspoofData());
        PlayerData data = plugin.getPlayerDataManager().get(player);

        long now = System.currentTimeMillis();
        if (pd.firstMoveTime == 0) {
            pd.firstMoveTime = now;
        }
        // Skip first 3 seconds after join (ping stabilizes)
        if (now - pd.firstMoveTime < 3000) {
            pd.lastPing = player.getPing();
            return;
        }

        int ping = player.getPing();
        pd.pingHistory.addLast((double) ping);
        if (pd.pingHistory.size() > pingHistory) pd.pingHistory.pollFirst();

        if (pd.lastPing >= 0) {
            int delta = Math.abs(ping - pd.lastPing);

            if (delta > impossibleDropThreshold && ping < pd.lastPing) {
                pd.impossibleDrops++;
                if (pd.impossibleDrops >= aViolations) {
                    flag(player, "Ping dropped " + (pd.lastPing - ping) + "ms (" + pd.lastPing
                            + " -> " + ping + "ms in one tick)", "A");
                    pd.impossibleDrops = 0;
                }
            } else {
                pd.impossibleDrops = Math.max(0, pd.impossibleDrops - 1);
            }

            // Tolerance window of ±20% for legitimate ping oscillation
            double tolerance = pd.lastPing * 0.2;
            if (delta > largeChangeThreshold && delta > tolerance) {
                pd.largeChanges++;
                if (pd.largeChanges >= bViolations) {
                    flag(player, "Ping jump: " + pd.lastPing + "ms -> " + ping
                            + "ms (Δ" + delta + "ms)", "B");
                    pd.largeChanges = 0;
                }
            } else {
                pd.largeChanges = Math.max(0, pd.largeChanges - 1);
            }

            if (delta <= stuckPingThreshold && ping > 20 && ping < 50) {
                pd.stuckTicks++;
                if (pd.stuckTicks >= cViolations) {
                    flag(player, "Ping stuck at " + ping + "ms for " + pd.stuckTicks + " ticks", "C");
                    pd.stuckTicks = 0;
                }
            } else {
                pd.stuckTicks = Math.max(0, pd.stuckTicks - 1);
            }
        }

        pd.lastPing = ping;
    }

    @EventHandler
    public void onQuit(PlayerQuitEvent event) {
        playerData.remove(event.getPlayer().getUniqueId());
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
    public CheckType getCheckType() { return CheckType.PINGSPOOF; }

    private static class PingspoofData {
        int lastPing = -1;
        int impossibleDrops = 0;
        long firstMoveTime = 0;
        int largeChanges = 0;
        int stuckTicks = 0;
        int gcdTicks = 0;
        final Deque<Double> pingHistory = new ArrayDeque<>();
    }
}
