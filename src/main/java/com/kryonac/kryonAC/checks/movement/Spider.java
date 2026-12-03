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
import org.bukkit.block.Block;
import org.bukkit.block.BlockFace;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.player.PlayerMoveEvent;
import org.bukkit.event.player.PlayerTeleportEvent;

import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

public class Spider implements Check, Listener {

    private final KryonAC plugin;
    private boolean enabled = true;
    private final Map<UUID, SpiderData> playerData = new ConcurrentHashMap<>();

    private int bufferThreshold;
    private int pingLimit;

    public Spider(KryonAC plugin) {
        this.plugin = plugin;
        reloadConfig();
    }

    @Override
    public void reloadConfig() {
        this.bufferThreshold = Thresholds.getInt("spider", "buffer-threshold", 6);
        this.pingLimit = Thresholds.getInt("spider", "ping-limit", 500);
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
        if (CheckUtils.shouldSkipBedrock(player, "Spider")) return;
        if (ExemptionUtils.isLevitating(player) || ExemptionUtils.hasSlowFalling(player)) return;
        if (ExemptionUtils.hasWindChargeNear(player)) return;
        if (player.getPing() > pingLimit) return;
        var pd2 = plugin.getPlayerDataManager() != null ? plugin.getPlayerDataManager().get(player) : null;
        if (pd2 != null && (pd2.recentlyJoined() || pd2.recentlyTeleported() || System.currentTimeMillis() - pd2.joinTime < 10000)) return;
        SpiderData sd = playerData.computeIfAbsent(player.getUniqueId(), k -> new SpiderData());

        double deltaY = event.getTo().getY() - event.getFrom().getY();
        if (deltaY > 0.05 && !player.isOnGround()) {
            // Check if the player is next to a wall but not on a climbable block
            if (!CheckUtils.isOnClimbable(player)) {
                if (isNextToWall(player)) {
                    sd.buffer++;
                    if (sd.buffer >= bufferThreshold) {
                        flag(player, "Spider: climbing wall without ladder (dy=" + String.format("%.3f", deltaY) + ")", "A");
                        sd.buffer = 0;
                    }
                } else {
                    sd.buffer = Math.max(0, sd.buffer - 1);
                }
            } else {
                sd.buffer = Math.max(0, sd.buffer - 1);
            }
        } else {
            sd.buffer = Math.max(0, sd.buffer - 1);
        }
    }

    private boolean isNextToWall(Player player) {
        Location loc = player.getLocation();
        double x = loc.getX();
        double y = loc.getY();
        double z = loc.getZ();
        
        // Check 4 sides
        if (loc.getBlock().getRelative(BlockFace.NORTH).getType().isSolid()) return true;
        if (loc.getBlock().getRelative(BlockFace.SOUTH).getType().isSolid()) return true;
        if (loc.getBlock().getRelative(BlockFace.EAST).getType().isSolid()) return true;
        if (loc.getBlock().getRelative(BlockFace.WEST).getType().isSolid()) return true;
        
        return false;
    }

    @EventHandler
    public void onTeleport(PlayerTeleportEvent event) {
        SpiderData data = playerData.get(event.getPlayer().getUniqueId());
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
    public CheckType getCheckType() { return CheckType.SPIDER; }

    private static class SpiderData {
        int buffer = 0;
    }
}
