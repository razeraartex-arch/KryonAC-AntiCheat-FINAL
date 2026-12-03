package com.kryonac.kryonAC.checks.movement;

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
import org.bukkit.event.Listener;
import org.bukkit.event.player.PlayerMoveEvent;

import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Detects NoWeb-style cheats (e.g. Wurst NoWeb), which zero the client's
 * stuckSpeedMultiplier so the cobweb slowdown never applies. Vanilla movement
 * inside a cobweb is cut to roughly a quarter of normal speed, so sustained
 * horizontal movement above {@code max-web-speed} while standing in cobweb
 * means the slowdown is being ignored.
 */
public class NoWeb implements Check, Listener {

    private final KryonAC plugin;
    private boolean enabled = true;
    private final Map<UUID, WebData> playerData = new ConcurrentHashMap<>();

    private double maxWebSpeed;
    private int consecutiveThreshold;
    private int pingLimit;

    public NoWeb(KryonAC plugin) {
        this.plugin = plugin;
        reloadConfig();
    }

    @Override
    public void reloadConfig() {
        this.maxWebSpeed = Thresholds.get("noweb", "max-web-speed", 0.08);
        this.consecutiveThreshold = Thresholds.getInt("noweb", "consecutive-threshold", 5);
        this.pingLimit = Thresholds.getInt("noweb", "ping-limit", 300);
    }

    @EventHandler
    public void onMove(PlayerMoveEvent event) {
        if (!enabled) return;
        Player player = event.getPlayer();
        if (player.getGameMode() == GameMode.CREATIVE || player.getGameMode() == GameMode.SPECTATOR) return;
        if (player.isFlying() || player.isInsideVehicle()) return;
        if (CheckUtils.shouldSkipBedrock(player, "NoWeb")) return;
        if (TpsUtil.isCriticalTps()) return;
        // Lag merges several ticks of movement into one move event, which looks too fast
        if (player.getPing() > pingLimit) return;

        // Cobwebs slow the player in the block they occupy (feet or body)
        boolean inWeb = event.getTo().getBlock().getType() == Material.COBWEB
                || event.getTo().clone().add(0, 1, 0).getBlock().getType() == Material.COBWEB;

        WebData data = playerData.computeIfAbsent(player.getUniqueId(), k -> new WebData());
        if (!inWeb) {
            data.consecutive = 0;
            return;
        }

        double dx = event.getTo().getX() - event.getFrom().getX();
        double dz = event.getTo().getZ() - event.getFrom().getZ();
        double horizontal = Math.sqrt(dx * dx + dz * dz);

        if (horizontal > maxWebSpeed) {
            data.consecutive++;
            if (data.consecutive >= consecutiveThreshold) {
                flag(player, String.format("Moving %.3f b/t inside cobweb (max %.2f) for %d moves",
                        horizontal, maxWebSpeed, data.consecutive), "B");
                data.consecutive = 0;
            }
        } else {
            data.consecutive = Math.max(0, data.consecutive - 1);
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
    public CheckType getCheckType() { return CheckType.NOWEB; }

    private static class WebData {
        int consecutive = 0;
    }
}
