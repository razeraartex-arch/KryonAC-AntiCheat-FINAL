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
import org.bukkit.Material;
import org.bukkit.block.Block;
import org.bukkit.block.BlockFace;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.player.PlayerMoveEvent;
import org.bukkit.event.player.PlayerTeleportEvent;
import org.bukkit.event.player.PlayerVelocityEvent;
import org.bukkit.potion.PotionEffectType;

import java.util.ArrayDeque;
import java.util.Deque;
import java.util.EnumSet;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

public class AirJump implements Check, Listener {

    private final KryonAC plugin;
    private boolean enabled = true;
    private final Map<UUID, AirJumpData> playerData = new ConcurrentHashMap<>();

    private static final double JUMP_VELOCITY = 0.42;

    private double jumpTolerance;
    private int bufferThreshold;
    private int minAirTicks;
    private int yHistorySize;
    private int gcdViolations;
    private int upwardBurstViolations;
    private double yGcdMin;
    private double upwardBurstThreshold;

    private static final Set<Material> CLIMBABLE = EnumSet.of(
            Material.LADDER, Material.VINE, Material.TWISTING_VINES,
            Material.TWISTING_VINES_PLANT, Material.WEEPING_VINES,
            Material.WEEPING_VINES_PLANT, Material.CAVE_VINES,
            Material.CAVE_VINES_PLANT, Material.SCAFFOLDING
    );

    private static final Set<Material> LAUNCH_BLOCKS = EnumSet.of(
            Material.SLIME_BLOCK, Material.HONEY_BLOCK
    );

    public AirJump(KryonAC plugin) {
        this.plugin = plugin;
        reloadConfig();
    }

    @Override
    public void reloadConfig() {
        this.jumpTolerance = Thresholds.get("airjump", "jump-tolerance", 0.08);
        this.bufferThreshold = Thresholds.getInt("airjump", "buffer-threshold", 4);
        this.minAirTicks = Thresholds.getInt("airjump", "min-air-ticks", 6);
        this.yHistorySize = Thresholds.getInt("airjump", "y-history-size", 30);
        this.gcdViolations = Thresholds.getInt("airjump", "gcd-violations", 15);
        this.upwardBurstViolations = Thresholds.getInt("airjump", "upward-burst-violations", 5);
        this.yGcdMin = Thresholds.get("airjump", "y-gcd-min", 0.005);
        this.upwardBurstThreshold = Thresholds.get("airjump", "upward-burst-threshold", 0.35);
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void onPlayerMove(PlayerMoveEvent event) {
        if (!enabled) return;
        if (TpsUtil.isCriticalTps()) return;

        Player player = event.getPlayer();
        if (player.getGameMode() == GameMode.CREATIVE || player.getGameMode() == GameMode.SPECTATOR) return;
        if (isExcluded(player)) return;
        if (CheckUtils.shouldSkipBedrock(player, "AirJump")) return;

        PlayerData data = plugin.getPlayerDataManager().get(player);
        if (data == null) return;

        AirJumpData ad = playerData.computeIfAbsent(player.getUniqueId(), k -> new AirJumpData());

        try {
            double y = event.getTo().getY();
            if (!ad.initialized) {
                ad.lastY = y;
                ad.initialized = true;
                return;
            }

            double deltaY = y - ad.lastY;
            boolean onGround = player.isOnGround();
            boolean nearGround = isNearGround(player);

            if (onGround || nearGround) {
                ad.airTicks = 0;
                ad.lastDeltaY = deltaY;
                ad.lastY = y;
                ad.wasOnGroundTicks = 0;
                return;
            }

            ad.wasOnGroundTicks++;
            if (ad.wasOnGroundTicks < 5) {
                ad.lastDeltaY = deltaY;
                ad.lastY = y;
                return;
            }

            ad.airTicks++;

            if (ad.airTicks < minAirTicks) {
                ad.lastDeltaY = deltaY;
                ad.lastY = y;
                return;
            }

            if (CheckUtils.isOnClimbable(player) || CheckUtils.isInLiquid(player)) {
                ad.lastDeltaY = deltaY;
                ad.lastY = y;
                return;
            }

            if (isOnLaunchBlock(player)) {
                ad.lastDeltaY = deltaY;
                ad.lastY = y;
                return;
            }

            if (data.recentlyVelocitized() || data.recentlyKb() || plugin.hasRecentVelocity(player.getUniqueId(), 1500)) {
                ad.lastDeltaY = deltaY;
                ad.lastY = y;
                return;
            }

            if (data.jumpBoostLevel > 2) {
                // Jump Boost III+ can produce anomalous upward motion
                ad.lastDeltaY = deltaY;
                ad.lastY = y;
                return;
            }
            double effectiveJumpVelocity = JUMP_VELOCITY;
            if (data.jumpBoostLevel > 0) {
                effectiveJumpVelocity += data.jumpBoostLevel * 0.1;
            }

            // Sudden upward motion in air (likely an additional jump)
            boolean suddenUpward = deltaY >= effectiveJumpVelocity - jumpTolerance
                    && ad.lastDeltaY < 0.3
                    && deltaY > ad.lastDeltaY + 0.1;

            if (suddenUpward) {
                ad.buffer++;
                if (ad.buffer >= bufferThreshold) {
                    flag(player, "Air jump (dy=" + String.format("%.3f", deltaY)
                            + " last=" + String.format("%.3f", ad.lastDeltaY)
                            + " air=" + ad.airTicks + "t, jumpVel=" + String.format("%.3f", effectiveJumpVelocity) + ")", "A");
                    ad.buffer = 0;
                }
            } else {
                ad.buffer = Math.max(0, ad.buffer - 1);
            }

            // Y GCD detection (auto-jump cheats produce constant Y deltas)
            ad.yHistory.add(deltaY);
            if (ad.yHistory.size() > yHistorySize) ad.yHistory.removeFirst();
            if (ad.yHistory.size() >= 20) {
                double gcd = CheckUtils.gcdOfDeltas(ad.yHistory);
                if (gcd > yGcdMin && gcd < 0.01) {
                    ad.gcdViolations++;
                    if (ad.gcdViolations > gcdViolations) {
                        flag(player, "Y-delta GCD anomaly (gcd=" + String.format("%.5f", gcd)
                                + " - constant jump height suggests auto-jump)", "A");
                        ad.gcdViolations = 0;
                    }
                } else {
                    ad.gcdViolations = Math.max(0, ad.gcdViolations - 1);
                }
            }

            // Sustained upward motion (cheat that keeps jumping)
            if (deltaY > upwardBurstThreshold) {
                ad.upwardBurstTicks++;
                if (ad.upwardBurstTicks > upwardBurstViolations) {
                    flag(player, "Sustained upward motion in air (dy=" + String.format("%.3f", deltaY)
                            + " for " + ad.upwardBurstTicks + " ticks)", "A");
                    ad.upwardBurstTicks = 0;
                }
            } else {
                ad.upwardBurstTicks = Math.max(0, ad.upwardBurstTicks - 1);
            }

            ad.lastDeltaY = deltaY;
            ad.lastY = y;

        } catch (Exception e) {
            plugin.getLogger().warning("[KryonAC] AirJump error for " + player.getName() + ": " + e.getMessage());
        }
    }

    @EventHandler
    public void onTeleport(PlayerTeleportEvent event) {
        AirJumpData data = playerData.get(event.getPlayer().getUniqueId());
        if (data != null) {
            data.airTicks = 0;
            data.buffer = 0;
            data.gcdViolations = 0;
            data.upwardBurstTicks = 0;
            data.wasOnGroundTicks = 0;
        }
    }

    @EventHandler
    public void onVelocity(PlayerVelocityEvent event) {
        Player p = event.getPlayer();
        PlayerData data = plugin.getPlayerDataManager().get(p);
        if (data != null) {
            data.markKb();
        }
    }

    private boolean isNearGround(Player player) {
        Location loc = player.getLocation();
        for (double dy = 0.05; dy <= 1.5; dy += 0.25) {
            Block block = loc.clone().subtract(0, dy, 0).getBlock();
            Material type = block.getType();
            if (type.isSolid() || type.name().endsWith("_STAIRS")
                    || type.name().endsWith("_SLAB") || type.name().endsWith("_FENCE")
                    || type.name().endsWith("_WALL") || type.name().endsWith("_CARPET")
                    || type.name().endsWith("_TRAPDOOR")) {
                return true;
            }
        }
        return false;
    }

    private boolean isOnLaunchBlock(Player player) {
        Material below = player.getLocation().getBlock().getRelative(BlockFace.DOWN).getType();
        if (LAUNCH_BLOCKS.contains(below)) return true;
        Material at = player.getLocation().getBlock().getType();
        return LAUNCH_BLOCKS.contains(at);
    }

    private boolean isExcluded(Player player) {
        if (player.hasPermission("kryonac.bypass")) return true;
        if (player.isDead() || player.isSleeping()) return true;
        if (player.isGliding() || player.isFlying()) return true;
        if (player.isInsideVehicle()) return true;
        if (player.hasPotionEffect(PotionEffectType.LEVITATION)) return true;
        if (player.hasPotionEffect(PotionEffectType.SLOW_FALLING)) return true;
        if (ExemptionUtils.hasWindChargeNear(player)) return true;
        if (player.getPing() > 500) return true;
        return false;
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
    public CheckType getCheckType() { return CheckType.AIRJUMP; }

    private static class AirJumpData {
        boolean initialized = false;
        double lastY = 0;
        double lastDeltaY = 0;
        int airTicks = 0;
        int buffer = 0;
        int gcdViolations = 0;
        int upwardBurstTicks = 0;
        int wasOnGroundTicks = 0;
        Deque<Double> yHistory = new ArrayDeque<>();
    }
}
