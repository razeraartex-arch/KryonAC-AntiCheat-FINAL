package com.kryonac.kryonAC.checks.movement;

import com.kryonac.kryonAC.KryonAC;
import com.kryonac.kryonAC.checks.Check;
import com.kryonac.kryonAC.checks.CheckType;
import com.kryonac.kryonAC.data.PlayerData;
import com.kryonac.kryonAC.utils.CheckUtils;
import com.kryonac.kryonAC.utils.ExemptionUtils;
import com.kryonac.kryonAC.utils.Thresholds;
import com.kryonac.kryonAC.utils.TpsUtil;
import org.bukkit.GameMode;
import org.bukkit.Location;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.player.PlayerMoveEvent;
import org.bukkit.event.player.PlayerTeleportEvent;
import org.bukkit.event.player.PlayerVelocityEvent;

import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

public class LongJump implements Check, Listener {

    private final KryonAC plugin;
    private boolean enabled = true;
    private final Map<UUID, LongJumpData> playerData = new ConcurrentHashMap<>();

    private double maxJumpDist;
    private int bufferThreshold;
    private int pingLimit;

    public LongJump(KryonAC plugin) {
        this.plugin = plugin;
        reloadConfig();
    }

    @Override
    public void reloadConfig() {
        this.maxJumpDist = Thresholds.get("longjump", "max-jump-dist", 6.0);
        this.bufferThreshold = Thresholds.getInt("longjump", "buffer-threshold", 2);
        this.pingLimit = Thresholds.getInt("longjump", "ping-limit", 500);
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
        if (CheckUtils.shouldSkipBedrock(player, "LongJump")) return;
        if (ExemptionUtils.isLevitating(player) || ExemptionUtils.hasSlowFalling(player)) return;
        LongJumpData lj = playerData.computeIfAbsent(player.getUniqueId(), k -> new LongJumpData());
        PlayerData pd = plugin.getPlayerDataManager().get(player);
        if (ExemptionUtils.isOnSlime(player) || ExemptionUtils.isOnIce(player)
                || ExemptionUtils.hasWindChargeNear(player)
                || plugin.hasRecentVelocity(player.getUniqueId(), 1500)
                || (pd != null && pd.recentlyTeleported())) {
            // Not checked, but the jump is measured from here: a run of hops over ice must not count as one jump
            // that ends on the first block after it.
            restart(lj, player);
            return;
        }
        if (player.getPing() > pingLimit) return;

        // Whether the movement of this jump has matched vanilla physics, as the prediction engine judges it.
        var prediction = plugin.getMovementPredictionService() != null
                ? plugin.getMovementPredictionService().getLastResult(player.getUniqueId()) : null;
        if (prediction != null && prediction.horizontalOffset() > 0.03) {
            lj.sawOverspeed = true;
        }

        // We only check distance when the player lands after a jump
        if (player.isOnGround() && !lj.lastOnGround) {
            double jumpDist = Math.sqrt(Math.pow(event.getTo().getX() - lj.startPosX, 2) 
                                     + Math.pow(event.getTo().getZ() - lj.startPosZ, 2));
            
            // A long jump that vanilla physics explains (speed, sprint, momentum) is not a hack: it needs the
            // prediction engine to have seen the speed, whenever the engine is there to ask.
            boolean explained = plugin.getMovementPredictionService() != null && !lj.sawOverspeed;
            if (jumpDist > maxJumpDist && !explained) {
                lj.buffer++;
                if (lj.buffer >= bufferThreshold) {
                    flag(player, "Long Jump: " + String.format("%.2f", jumpDist) + "m (max " + String.format("%.1f", maxJumpDist) + "m)", "A");
                    lj.buffer = 0;
                }
            } else {
                lj.buffer = Math.max(0, lj.buffer - 1);
            }
        } else if (!player.isOnGround() && lj.lastOnGround) {
            // Start of a jump
            lj.startPosX = player.getLocation().getX();
            lj.startPosZ = player.getLocation().getZ();
            lj.sawOverspeed = prediction != null && prediction.horizontalOffset() > 0.03;
        }
        
        lj.lastOnGround = player.isOnGround();
    }

    private static void restart(LongJumpData lj, Player player) {
        lj.lastOnGround = player.isOnGround();
        lj.startPosX = player.getLocation().getX();
        lj.startPosZ = player.getLocation().getZ();
        lj.sawOverspeed = false;
        lj.buffer = 0;
    }

    @EventHandler
    public void onTeleport(PlayerTeleportEvent event) {
        LongJumpData data = playerData.get(event.getPlayer().getUniqueId());
        if (data != null) {
            data.buffer = 0;
            data.lastOnGround = true;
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
    public CheckType getCheckType() { return CheckType.LONGJUMP; }

    private static class LongJumpData {
        double startPosX = 0;
        double startPosZ = 0;
        boolean lastOnGround = true;
        boolean sawOverspeed = false;
        int buffer = 0;
    }
}
