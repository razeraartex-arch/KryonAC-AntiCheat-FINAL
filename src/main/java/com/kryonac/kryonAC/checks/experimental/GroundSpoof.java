package com.kryonac.kryonAC.checks.experimental;

import com.kryonac.kryonAC.KryonAC;
import com.kryonac.kryonAC.checks.Check;
import com.kryonac.kryonAC.checks.CheckType;
import com.kryonac.kryonAC.utils.CheckUtils;
import com.kryonac.kryonAC.utils.Thresholds;
import org.bukkit.GameMode;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.block.Block;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.block.BlockPlaceEvent;
import org.bukkit.event.player.PlayerMoveEvent;

import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

public class GroundSpoof implements Check, Listener {

    private final KryonAC plugin;
    private boolean enabled = false;
    private final Map<UUID, GroundSpoofData> playerData = new ConcurrentHashMap<>();

    private static final String EXPERIMENTAL_TAG = "&c&lEXPERIMENTAL CHECKS&f ";
    private int aViolations;
    private int bViolations;
    private int cViolations;
    private int pingLimit;
    private long placeGraceMs;
    private double groundCheckOffset;

    public GroundSpoof(KryonAC plugin) {
        this.plugin = plugin;
        reloadConfig();
    }

    public void reloadConfig() {
        aViolations = Thresholds.getInt("groundspoof", "a-violations", 10);
        bViolations = Thresholds.getInt("groundspoof", "b-violations", 15);
        cViolations = Thresholds.getInt("groundspoof", "c-violations", 20);
        pingLimit = Thresholds.getInt("groundspoof", "ping-limit", 400);
        placeGraceMs = Thresholds.getLong("groundspoof", "place-grace-ms", 150L);
        groundCheckOffset = Thresholds.get("groundspoof", "ground-check-offset", 0.1);
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void onBlockPlace(BlockPlaceEvent event) {
        if (!enabled) return;
        Player player = event.getPlayer();
        if (player.getGameMode() == GameMode.CREATIVE || player.getGameMode() == GameMode.SPECTATOR) return;
        if (player.hasPermission("kryonac.bypass")) return;
        if (player.getPing() > pingLimit) return;

        GroundSpoofData gd = playerData.computeIfAbsent(player.getUniqueId(), k -> new GroundSpoofData());
        gd.lastPlaceTime = System.currentTimeMillis();
        gd.lastPlaceX = event.getBlock().getX();
        gd.lastPlaceY = event.getBlock().getY();
        gd.lastPlaceZ = event.getBlock().getZ();
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void onPlayerMove(PlayerMoveEvent event) {
        if (!enabled) return;
        Player player = event.getPlayer();
        if (player.getGameMode() == GameMode.CREATIVE || player.getGameMode() == GameMode.SPECTATOR) return;
        if (player.hasPermission("kryonac.bypass")) return;
        if (player.isFlying() || player.isGliding() || player.isInsideVehicle()) return;

        GroundSpoofData gd = playerData.computeIfAbsent(player.getUniqueId(), k -> new GroundSpoofData());

        if (System.currentTimeMillis() - gd.lastPlaceTime < placeGraceMs) {
            if (isNearLastPlace(player, gd)) {
                gd.violations = Math.max(0, gd.violations - 1);
                return;
            }
        }

        boolean claimsOnGround = player.isOnGround();
        Location loc = player.getLocation();
        Block feetBlock = loc.getBlock();
        Block belowBlock = loc.clone().add(0, -groundCheckOffset, 0).getBlock();

        boolean serverSideGround = isServerGroundBetter(feetBlock, belowBlock);

        if (claimsOnGround && !serverSideGround) {
            gd.violations++;
            if (gd.violations >= aViolations) {
                double dy = loc.getY() - Math.floor(loc.getY());
                String tier = gd.violations >= aViolations ? "A"
                        : gd.violations >= bViolations ? "B" : "C";
                flag(player, EXPERIMENTAL_TAG + "Claimed ground but feet in air (y_frac="
                        + String.format("%.3f", dy) + ", violations=" + gd.violations + ")", tier);
                if (tier.equals("A")) gd.violations = 0;
            }
        } else {
            gd.violations = Math.max(0, gd.violations - 1);
        }
    }

    private boolean isServerGroundBetter(Block feet, Block below) {
        Material ft = feet.getType();
        Material bl = below.getType();
        if (CheckUtils.isSolid(ft) || CheckUtils.isSolid(bl)) return true;
        String fn = ft.name();
        String bn = bl.name();
        if (fn.endsWith("_SLAB") || fn.endsWith("_STAIRS") || fn.endsWith("_CARPET")
                || fn.endsWith("_FENCE") || fn.endsWith("_WALL") || fn.endsWith("_DOOR")
                || fn.endsWith("_TRAPDOOR") || fn.contains("BED")
                || ft == Material.SNOW || ft == Material.CAKE) return true;
        if (bn.endsWith("_SLAB") || bn.endsWith("_STAIRS") || bn.endsWith("_CARPET")
                || bn.endsWith("_FENCE") || bn.endsWith("_WALL") || bn.endsWith("_DOOR")
                || bn.endsWith("_TRAPDOOR") || bn.contains("BED")
                || bl == Material.SNOW || bl == Material.CAKE) return true;
        return false;
    }

    private boolean isNearLastPlace(Player player, GroundSpoofData gd) {
        Location loc = player.getLocation();
        return Math.abs(loc.getBlockX() - gd.lastPlaceX) <= 1
                && Math.abs(loc.getBlockY() - gd.lastPlaceY) <= 1
                && Math.abs(loc.getBlockZ() - gd.lastPlaceZ) <= 1;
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
    public CheckType getCheckType() { return CheckType.GROUNDSPOOF; }

    private static class GroundSpoofData {
        int violations = 0;
        long lastPlaceTime = 0;
        int lastPlaceX = 0;
        int lastPlaceY = 0;
        int lastPlaceZ = 0;
    }
}
