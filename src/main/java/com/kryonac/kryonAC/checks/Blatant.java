package com.kryonac.kryonAC.checks;

import com.kryonac.kryonAC.KryonAC;
import com.kryonac.kryonAC.managers.AlertManager;
import com.kryonac.kryonAC.utils.CheckUtils;
import com.kryonac.kryonAC.utils.Thresholds;
import com.kryonac.kryonAC.utils.TpsUtil;
import org.bukkit.Bukkit;
import org.bukkit.GameMode;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.scheduler.BukkitTask;

import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

public class Blatant implements Check, Listener {

    private final KryonAC plugin;
    private boolean enabled = true;
    private final Map<UUID, BlatantData> playerData = new ConcurrentHashMap<>();
    private BukkitTask scanTask;

    private long scanPeriodTicks;
    private long scanDelayTicks;
    private double flySpeedThreshold;
    private double kaReachAcThreshold;
    private double nofallFlyThreshold;
    private double singleCheckThreshold;
    private double singleCheckHigh;
    private int massViolationsCount;
    private int massViolationTicks;

    public Blatant(KryonAC plugin) {
        this.plugin = plugin;
        reloadConfig();
        startScanTask();
    }

    public void reloadConfig() {
        scanPeriodTicks = Thresholds.getLong("blatant", "scan-period-ticks", 100L);
        scanDelayTicks = Thresholds.getLong("blatant", "scan-delay-ticks", 100L);
        flySpeedThreshold = Thresholds.get("blatant", "fly-speed-threshold", 10.0);
        kaReachAcThreshold = Thresholds.get("blatant", "ka-reach-ac-threshold", 5.0);
        nofallFlyThreshold = Thresholds.get("blatant", "nofall-fly-threshold", 5.0);
        singleCheckThreshold = Thresholds.get("blatant", "single-check-threshold", 50.0);
        singleCheckHigh = Thresholds.get("blatant", "single-check-high", 30.0);
        massViolationsCount = Thresholds.getInt("blatant", "mass-violations-count", 4);
        massViolationTicks = Thresholds.getInt("blatant", "mass-violation-ticks", 2);
    }

    private void startScanTask() {
        if (scanTask != null && !scanTask.isCancelled()) scanTask.cancel();
        scanTask = Bukkit.getScheduler().runTaskTimer(plugin, this::scanAllPlayers, scanDelayTicks, scanPeriodTicks);
    }

    private void scanAllPlayers() {
        if (!enabled) return;
        if (TpsUtil.isCriticalTps()) return;

        for (Player player : Bukkit.getOnlinePlayers()) {
            if (player.hasPermission("kryonac.bypass")) continue;
            if (player.getGameMode() == GameMode.CREATIVE || player.getGameMode() == GameMode.SPECTATOR) continue;
            BlatantData bd = playerData.computeIfAbsent(player.getUniqueId(), k -> new BlatantData());

            try {
                AlertManager am = plugin.getAlertManager();
                Map<String, Double> allVL = am.getAllVL(player.getUniqueId());

                double flyVL = allVL.getOrDefault("Fly", 0.0);
                double speedVL = allVL.getOrDefault("Speed", 0.0);
                double killAuraVL = allVL.getOrDefault("KillAura", 0.0);
                double reachVL = allVL.getOrDefault("Reach", 0.0);
                double autoClickerVL = allVL.getOrDefault("AutoClicker", 0.0);
                double noFallVL = allVL.getOrDefault("NoFall", 0.0);
                double aimAssistVL = allVL.getOrDefault("AimAssist", 0.0);
                double phaseVL = allVL.getOrDefault("Phase", 0.0);
                double nukerVL = allVL.getOrDefault("Nuker", 0.0);
                double timerVL = allVL.getOrDefault("Timer", 0.0);

                if (flyVL > flySpeedThreshold && speedVL > flySpeedThreshold) {
                    flag(player, "Multi-check: Fly+Speed (VL: " + (int) flyVL + "+" + (int) speedVL
                            + ") — likely fly-speed mod", "A");
                    continue;
                }

                if (killAuraVL > kaReachAcThreshold && reachVL > kaReachAcThreshold
                        && autoClickerVL > kaReachAcThreshold) {
                    flag(player, "Multi-check: KA+Reach+AC (VL: " + (int) killAuraVL + "+"
                            + (int) reachVL + "+" + (int) autoClickerVL + ") — killaura client", "A");
                    continue;
                }

                if (aimAssistVL > 5 && killAuraVL > 5 && autoClickerVL > 5) {
                    flag(player, "Multi-check: Aim+KA+AC (VL: " + (int) aimAssistVL + "+"
                            + (int) killAuraVL + "+" + (int) autoClickerVL + ") — aimbot + killaura", "A");
                    continue;
                }

                if (noFallVL > 10 && flyVL > nofallFlyThreshold) {
                    flag(player, "NoFall+Fly suspected (VL: " + (int) noFallVL + "+" + (int) flyVL + ")", "B");
                    continue;
                }

                if (phaseVL > 3 && flyVL > 5) {
                    flag(player, "Phase+Fly: phase " + (int) phaseVL + " + fly " + (int) flyVL, "B");
                    continue;
                }

                if (nukerVL > 3 && timerVL > 5) {
                    flag(player, "Nuker+Timer: nuker " + (int) nukerVL + " + timer " + (int) timerVL, "B");
                    continue;
                }

                for (Map.Entry<String, Double> entry : allVL.entrySet()) {
                    double v = entry.getValue();
                    if (v > singleCheckThreshold) {
                        flag(player, "Single check EXTREME " + entry.getKey() + " (VL: " + (int) v + ")", "A");
                        break;
                    } else if (v > singleCheckHigh) {
                        flag(player, "Single check HIGH " + entry.getKey() + " (VL: " + (int) v + ")", "B");
                        break;
                    }
                }

                long activeChecks = allVL.entrySet().stream()
                        .filter(e -> e.getValue() > 5)
                        .count();
                if (activeChecks >= massViolationsCount) {
                    bd.massViolationTicks++;
                    if (bd.massViolationTicks > massViolationTicks) {
                        flag(player, "Mass violations (" + activeChecks + " checks > 5 VL — likely cheat client)", "A");
                        bd.massViolationTicks = 0;
                    }
                } else {
                    bd.massViolationTicks = Math.max(0, bd.massViolationTicks - 1);
                }

            } catch (Exception e) {
                plugin.getLogger().warning("[KryonAC] Blatant scan error for " + player.getName() + ": " + e.getMessage());
            }
        }
    }

    @EventHandler
    public void onJoin(PlayerJoinEvent event) {
        playerData.computeIfAbsent(event.getPlayer().getUniqueId(), k -> new BlatantData());
    }

    @EventHandler
    public void onQuit(PlayerQuitEvent event) {
        playerData.remove(event.getPlayer().getUniqueId());
    }

    @Override
    public void flag(Player player, String info, String tier) {
        plugin.alertStaff(player, getCheckType().getDisplayName(), tier,
                getCheckType().getCheckKind().getDisplayName(),
                () -> CheckUtils.formatAlertInfo(plugin, player, getCheckType().getDisplayName(), info), 5);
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
    public CheckType getCheckType() { return CheckType.BLATANT; }

    private static class BlatantData {
        int massViolationTicks = 0;
    }
}
