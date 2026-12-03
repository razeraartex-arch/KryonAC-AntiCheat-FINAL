package com.kryonac.kryonAC.checks.movement;

import com.kryonac.kryonAC.KryonAC;
import com.kryonac.kryonAC.checks.Check;
import com.kryonac.kryonAC.checks.CheckType;
import com.kryonac.kryonAC.utils.CheckUtils;
import com.kryonac.kryonAC.utils.ExemptionUtils;
import com.kryonac.kryonAC.utils.Thresholds;
import com.kryonac.kryonAC.utils.TpsUtil;
import org.bukkit.GameMode;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.block.BlockFace;
import org.bukkit.entity.Boat;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.player.PlayerMoveEvent;
import org.bukkit.event.player.PlayerTeleportEvent;

import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

public class Jesus implements Check, Listener {

    private final KryonAC plugin;
    private boolean enabled = true;
    private final Map<UUID, JesusData> playerData = new ConcurrentHashMap<>();

    private int bufferThreshold;
    private int pingLimit;

    public Jesus(KryonAC plugin) {
        this.plugin = plugin;
        reloadConfig();
    }

    @Override
    public void reloadConfig() {
        this.bufferThreshold = Thresholds.getInt("jesus", "buffer-threshold", 3);
        this.pingLimit = Thresholds.getInt("jesus", "ping-limit", 500);
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void onPlayerMove(PlayerMoveEvent event) {
        if (!enabled) return;
        if (TpsUtil.isCriticalTps()) return;

        Player player = event.getPlayer();
        if (player.getGameMode() == GameMode.CREATIVE || player.getGameMode() == GameMode.SPECTATOR) return;
        if (player.hasPermission("kryonac.bypass")) return;
        if (player.isDead() || player.isSleeping()) return;
        if (player.isGliding() || player.isFlying() || player.isInsideVehicle()) return;
        if (CheckUtils.shouldSkipBedrock(player, "Jesus")) return;
        if (ExemptionUtils.isLevitating(player) || ExemptionUtils.hasSlowFalling(player)) return;
        if (ExemptionUtils.hasWindChargeNear(player)) return;
        if (player.getPing() > pingLimit) return;
        var pd = plugin.getPlayerDataManager() != null ? plugin.getPlayerDataManager().get(player) : null;
        if (pd != null && (pd.recentlyJoined() || pd.recentlyTeleported() || System.currentTimeMillis() - pd.joinTime < 10000)) return;
        JesusData jd = playerData.computeIfAbsent(player.getUniqueId(), k -> new JesusData());

        Location to = event.getTo();
        if (CheckUtils.isInLiquid(player)) {
            if (player.isSwimming()) { jd.buffer = Math.max(0, jd.buffer - 2); jd.lastY = to.getY(); return; }
            Material feet = to.getBlock().getType();
            Material below = to.clone().subtract(0,0.3,0).getBlock().getType();
            if (feet == Material.WATER && below == Material.WATER) { jd.buffer = Math.max(0, jd.buffer - 2); jd.lastY = to.getY(); return; }
            double y = to.getY();
            double deltaY = Math.abs(y - jd.lastY);
            if (deltaY < 0.08 && !player.isOnGround() && !player.isSwimming()) {
                jd.buffer++;
                if (jd.buffer >= bufferThreshold) {
                    flag(player, "Jesus: walking on liquid (y=" + String.format("%.2f", y) + " dy=" + String.format("%.3f", deltaY) + ")", "A");
                    jd.buffer = 0;
                }
            } else {
                jd.buffer = Math.max(0, jd.buffer - 1);
            }
        } else {
            jd.buffer = Math.max(0, jd.buffer - 1);
        }
        jd.lastY = to.getY();
    }

    @EventHandler
    public void onTeleport(PlayerTeleportEvent event) {
        JesusData data = playerData.get(event.getPlayer().getUniqueId());
        if (data != null) {
            data.buffer = 0;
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
    public CheckType getCheckType() { return CheckType.JESUS; }

    private static class JesusData {
        double lastY = 0;
        int buffer = 0;
    }
}
