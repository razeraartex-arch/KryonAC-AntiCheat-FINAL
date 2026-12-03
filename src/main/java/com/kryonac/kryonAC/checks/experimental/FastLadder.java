package com.kryonac.kryonAC.checks.experimental;

import com.kryonac.kryonAC.KryonAC;
import com.kryonac.kryonAC.checks.Check;
import com.kryonac.kryonAC.checks.CheckType;
import com.kryonac.kryonAC.utils.CheckUtils;
import com.kryonac.kryonAC.utils.Thresholds;
import com.kryonac.kryonAC.utils.TpsUtil;
import org.bukkit.GameMode;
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

public class FastLadder implements Check, Listener {

    private final KryonAC plugin;
    private boolean enabled = true;
    private final Map<UUID, FastLadderData> playerData = new ConcurrentHashMap<>();

    private static final String EXPERIMENTAL_TAG = "&c&lEXPERIMENTAL CHECKS&f ";
    private double vanillaLadderSpeed;
    private double threshold;
    private int aViolations;
    private int bViolations;
    private int cViolations;
    private double extremeRatio;
    private double moderateRatio;
    private int pingLimit;

    public FastLadder(KryonAC plugin) {
        this.plugin = plugin;
        reloadConfig();
    }

    public void reloadConfig() {
        vanillaLadderSpeed = Thresholds.get("fastladder", "vanilla-ladder-speed", 0.118);
        threshold = Thresholds.get("fastladder", "threshold", 0.12);
        aViolations = Thresholds.getInt("fastladder", "a-violations", 2);
        bViolations = Thresholds.getInt("fastladder", "b-violations", 4);
        cViolations = Thresholds.getInt("fastladder", "c-violations", 6);
        extremeRatio = Thresholds.get("fastladder", "extreme-ratio", 2.0);
        moderateRatio = Thresholds.get("fastladder", "moderate-ratio", 1.3);
        pingLimit = Thresholds.getInt("fastladder", "ping-limit", 500);
    }

    private boolean isLadder(Block block) {
        if (block == null) return false;
        Material type = block.getType();
        return type == Material.LADDER || type == Material.VINE
                || type == Material.WEEPING_VINES || type == Material.WEEPING_VINES_PLANT
                || type == Material.TWISTING_VINES || type == Material.TWISTING_VINES_PLANT
                || type == Material.SCAFFOLDING;
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void onPlayerMove(PlayerMoveEvent event) {
        if (!enabled) return;
        if (TpsUtil.isCriticalTps()) return;

        Player player = event.getPlayer();
        if (player.getGameMode() == GameMode.CREATIVE || player.getGameMode() == GameMode.SPECTATOR) return;
        if (player.hasPermission("kryonac.bypass")) return;
        if (player.isFlying() || player.isGliding() || player.isInsideVehicle()) return;
        if (player.getPing() > pingLimit) return;

        FastLadderData fd = playerData.computeIfAbsent(player.getUniqueId(), k -> new FastLadderData());

        Block at = player.getLocation().getBlock();
        boolean onLadder = isLadder(at)
                || isLadder(at.getRelative(BlockFace.NORTH))
                || isLadder(at.getRelative(BlockFace.SOUTH))
                || isLadder(at.getRelative(BlockFace.EAST))
                || isLadder(at.getRelative(BlockFace.WEST));

        if (!onLadder) {
            fd.sustainedTicks = 0;
            fd.moderateTicks = 0;
            fd.mildTicks = 0;
            fd.lastY = event.getTo().getY();
            return;
        }

        double deltaY = event.getTo().getY() - fd.lastY;

        if (deltaY > threshold) {
            double ratio = deltaY / vanillaLadderSpeed;
            if (ratio > extremeRatio) {
                fd.sustainedTicks++;
                if (fd.sustainedTicks >= aViolations) {
                    flag(player, EXPERIMENTAL_TAG + "Ladder speed " + String.format("%.3f", deltaY)
                            + " b/t (vanilla max: " + vanillaLadderSpeed
                            + ", ratio=" + String.format("%.1f", ratio) + "x)", "A");
                    fd.sustainedTicks = 0;
                }
            } else if (ratio > moderateRatio) {
                fd.moderateTicks++;
                if (fd.moderateTicks >= bViolations) {
                    flag(player, EXPERIMENTAL_TAG + "Ladder speed " + String.format("%.3f", deltaY)
                            + " b/t (ratio=" + String.format("%.1f", ratio) + "x)", "B");
                    fd.moderateTicks = 0;
                }
            } else {
                fd.mildTicks++;
                if (fd.mildTicks >= cViolations) {
                    flag(player, EXPERIMENTAL_TAG + "Ladder speed slightly over: " + String.format("%.3f", deltaY) + " b/t", "C");
                    fd.mildTicks = 0;
                }
            }
        } else {
            fd.sustainedTicks = Math.max(0, fd.sustainedTicks - 1);
            fd.moderateTicks = Math.max(0, fd.moderateTicks - 1);
            fd.mildTicks = Math.max(0, fd.mildTicks - 1);
        }

        fd.lastY = event.getTo().getY();
    }

    @EventHandler
    public void onTeleport(PlayerTeleportEvent event) {
        FastLadderData d = playerData.get(event.getPlayer().getUniqueId());
        if (d != null) {
            d.sustainedTicks = 0;
            d.moderateTicks = 0;
            d.mildTicks = 0;
            d.lastY = 0.0;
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
    public CheckType getCheckType() { return CheckType.FASTLADDER; }

    private static class FastLadderData {
        double lastY = 0;
        int sustainedTicks = 0;
        int moderateTicks = 0;
        int mildTicks = 0;
    }
}
