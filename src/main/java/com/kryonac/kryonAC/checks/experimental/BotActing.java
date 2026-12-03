package com.kryonac.kryonAC.checks.experimental;

import com.kryonac.kryonAC.KryonAC;
import com.kryonac.kryonAC.checks.Check;
import com.kryonac.kryonAC.checks.CheckType;
import com.kryonac.kryonAC.utils.CheckUtils;
import com.kryonac.kryonAC.utils.Thresholds;
import org.bukkit.GameMode;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.player.AsyncPlayerChatEvent;
import org.bukkit.event.player.PlayerInteractEvent;
import org.bukkit.event.player.PlayerMoveEvent;
import org.bukkit.event.player.PlayerQuitEvent;

import java.util.ArrayDeque;
import java.util.Deque;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

public class BotActing implements Check, Listener {

    private final KryonAC plugin;
    private boolean enabled = false;
    private final Map<UUID, BotData> playerData = new ConcurrentHashMap<>();

    private int rotationWindow;
    private double rotationStdDevThreshold;
    private int aThreshold;
    private int bThreshold;
    private int cThreshold;
    private int idleTimeThresholdMs;
    private int maxNoIdleFlags;

    public BotActing(KryonAC plugin) {
        this.plugin = plugin;
        reloadConfig();
    }

    public void reloadConfig() {
        this.rotationWindow = Thresholds.getInt("botacting", "rotation-window", 40);
        this.rotationStdDevThreshold = Thresholds.getInt("botacting", "rotation-stddev", 1);
        this.aThreshold = Thresholds.getInt("botacting", "a-violations", 20);
        this.bThreshold = Thresholds.getInt("botacting", "b-violations", 10);
        this.cThreshold = Thresholds.getInt("botacting", "c-violations", 5);
        this.idleTimeThresholdMs = Thresholds.getInt("botacting", "idle-time-ms", 3000);
        this.maxNoIdleFlags = Thresholds.getInt("botacting", "max-no-idle", 5);
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void onMove(PlayerMoveEvent event) {
        if (!enabled) return;
        Player player = event.getPlayer();
        if (player.getGameMode() == GameMode.CREATIVE || player.getGameMode() == GameMode.SPECTATOR) return;
        if (player.hasPermission("kryonac.bypass")) return;

        BotData bd = playerData.computeIfAbsent(player.getUniqueId(), k -> new BotData());
        long now = System.currentTimeMillis();

        float yawDelta = Math.abs(event.getTo().getYaw() - event.getFrom().getYaw());
        float pitchDelta = Math.abs(event.getTo().getPitch() - event.getFrom().getPitch());
        double dist = event.getFrom().distance(event.getTo());

        bd.recordRotation(yawDelta + pitchDelta, now, dist);

        int totalScore = bd.rotationScore + bd.noIdleScore + bd.chatScore + bd.diversityScore;

        if (totalScore >= aThreshold) {
            flag(player, "Bot pattern [rotation=" + bd.rotationScore + " idleness=" + bd.noIdleScore
                    + " chat=" + bd.chatScore + " diversity=" + bd.diversityScore + "]", "A");
            bd.resetScores();
        } else if (totalScore >= bThreshold) {
            flag(player, "Bot pattern score=" + totalScore, "B");
        } else if (totalScore >= cThreshold) {
            flag(player, "Bot pattern score=" + totalScore, "C");
        }
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void onInteract(PlayerInteractEvent event) {
        if (!enabled) return;
        Player player = event.getPlayer();
        if (player.getGameMode() == GameMode.CREATIVE || player.getGameMode() == GameMode.SPECTATOR) return;

        BotData bd = playerData.get(player.getUniqueId());
        if (bd == null) return;

        bd.lastActionTime = System.currentTimeMillis();
        bd.trackAction(event.getAction().name());
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void onChat(AsyncPlayerChatEvent event) {
        if (!enabled) return;
        Player player = event.getPlayer();
        BotData bd = playerData.get(player.getUniqueId());
        if (bd == null) return;

        bd.recordChat(System.currentTimeMillis());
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
    public void clearPlayer(UUID uuid) { playerData.remove(uuid); }

    @Override
    public void clearAll() { playerData.clear(); }

    @Override
    public boolean isEnabled() { return enabled; }

    @Override
    public void setEnabled(boolean enabled) { this.enabled = enabled; }

    @Override
    public CheckType getCheckType() { return CheckType.BOTACTING; }

    private static class BotData {
        final Deque<Double> rotationDeltas = new ArrayDeque<>();
        long lastActionTime = System.currentTimeMillis();
        long lastChatTime = 0;
        long lastChatDuration = 0;
        int chatCount = 0;
        int noIdleFlags = 0;

        int rotationScore = 0;
        int noIdleScore = 0;
        int chatScore = 0;
        int diversityScore = 0;

        final java.util.Set<String> seenActions = new java.util.HashSet<>();
        int totalActions = 0;

        void recordRotation(double delta, long now, double moveDist) {
            rotationDeltas.addLast(delta);
            if (rotationDeltas.size() > 40) rotationDeltas.removeFirst();

            if (rotationDeltas.size() >= 20) {
                double mean = 0;
                for (double d : rotationDeltas) mean += d;
                mean /= rotationDeltas.size();

                double variance = 0;
                for (double d : rotationDeltas) variance += (d - mean) * (d - mean);
                double stdDev = Math.sqrt(variance / rotationDeltas.size());

                if (stdDev < 0.5 && moveDist > 0.1) {
                    rotationScore++;
                } else if (rotationScore > 0) {
                    rotationScore--;
                }
            }

            if (moveDist < 0.05) {
                long idleMs = now - lastActionTime;
                if (idleMs > 3000) {
                    if (noIdleFlags > 0) noIdleFlags--;
                }
            } else {
                noIdleFlags++;
                if (noIdleFlags > 5 && noIdleScore < 20) {
                    noIdleScore++;
                }
            }
        }

        void trackAction(String action) {
            seenActions.add(action);
            totalActions++;
            if (totalActions < 50) return;

            double diversity = (double) seenActions.size() / totalActions;
            if (diversity < 0.2 && diversityScore < 20) {
                diversityScore++;
            } else if (diversity > 0.5 && diversityScore > 0) {
                diversityScore--;
            }
        }

        void recordChat(long now) {
            if (lastChatTime > 0) {
                long gap = now - lastChatTime;
                if (chatCount > 3) {
                    long avgGap = (now - lastChatTime) / chatCount;
                    long deviation = Math.abs(gap - avgGap);
                    if (deviation < 200 && chatScore < 10) {
                        chatScore++;
                    }
                }
                chatCount++;
            }
            lastChatTime = now;
            lastActionTime = now;
        }

        void resetScores() {
            rotationScore = 0;
            noIdleScore = 0;
            chatScore = 0;
            diversityScore = 0;
            noIdleFlags = 0;
        }
    }
}
