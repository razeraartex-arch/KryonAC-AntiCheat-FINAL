package com.kryonac.kryonAC.checks.movement;

import com.kryonac.kryonAC.KryonAC;
import com.kryonac.kryonAC.checks.Check;
import com.kryonac.kryonAC.checks.CheckType;
import com.kryonac.kryonAC.checks.DetectionSource;
import com.kryonac.kryonAC.data.PlayerData;
import com.kryonac.kryonAC.prediction.DetectionLayer;
import com.kryonac.kryonAC.prediction.MovementSnapshot;
import com.kryonac.kryonAC.prediction.PredictionResult;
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
import org.bukkit.event.entity.EntityDamageEvent;
import org.bukkit.event.player.PlayerMoveEvent;
import org.bukkit.event.player.PlayerTeleportEvent;
import org.bukkit.event.player.PlayerVelocityEvent;
import org.bukkit.potion.PotionEffectType;

import java.util.EnumSet;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

public class Fly implements Check, Listener {

    private final KryonAC plugin;
    private boolean enabled = true;
    private final Map<UUID, FlyData> playerData = new ConcurrentHashMap<>();

    private static final Set<Material> FLUID_LIKE = EnumSet.of(
            Material.WATER, Material.LAVA, Material.BUBBLE_COLUMN
    );

    private static final Set<Material> CLIMBABLE = EnumSet.of(
            Material.LADDER, Material.VINE, Material.TWISTING_VINES,
            Material.TWISTING_VINES_PLANT, Material.WEEPING_VINES,
            Material.WEEPING_VINES_PLANT, Material.CAVE_VINES,
            Material.CAVE_VINES_PLANT
    );

    private int groundTicksForReset;
    private int noFallAscentViolations;
    private double ascentRate;
    private double nearGroundDist;
    private int airBufferTicks;
    private double flyThresholdMax;
    private double hoverAccelThreshold;
    private int hoverTicksThreshold;
    private double predictionVerticalThreshold;
    private double predictionHorizontalThreshold;

    public Fly(KryonAC plugin) {
        this.plugin = plugin;
        reloadConfig();
    }

    @Override
    public void reloadConfig() {
        this.groundTicksForReset = Thresholds.getInt("fly", "ground-ticks-for-reset", 3);
        this.noFallAscentViolations = Thresholds.getInt("fly", "no-fall-ascent-violations", 8);
        this.ascentRate = Thresholds.get("fly", "ascent-rate", 0.15);
        this.nearGroundDist = Thresholds.get("fly", "near-ground-dist", 0.8);
        this.airBufferTicks = Thresholds.getInt("fly", "air-buffer-ticks", 5);
        this.flyThresholdMax = Thresholds.get("fly", "max-threshold", 2.0);
        this.hoverAccelThreshold = Thresholds.get("fly", "hover-accel", 0.001);
        this.hoverTicksThreshold = Thresholds.getInt("fly", "hover-ticks", 5);
        this.predictionVerticalThreshold = Thresholds.get("fly", "prediction-vertical-threshold", 0.45);
        this.predictionHorizontalThreshold = Thresholds.get("fly", "prediction-horizontal-threshold", 0.25);
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void onPlayerMove(PlayerMoveEvent event) {
        if (!enabled) return;
        if (TpsUtil.isCriticalTps()) return;
        Player player = event.getPlayer();
        if (CheckUtils.shouldSkipPlayer(player, plugin.getPlayerDataManager(), "MOVEMENT")) return;
        if (CheckUtils.shouldSkipBedrock(player, "Fly")) return;

        PlayerData data = plugin.getPlayerDataManager().get(player);
        MovementSnapshot snapshot = DetectionLayer.resolveMovement(
                player, data, event.getFrom(), event.getTo());
        FlyData fd = playerData.computeIfAbsent(player.getUniqueId(), k -> new FlyData());
        processMovement(player, data, fd, snapshot.from(), snapshot.to(), snapshot.source());
    }

    private void processMovement(Player player, PlayerData data, FlyData fd, Location from, Location to, DetectionSource source) {
        try {
            if (data != null && (data.recentlyJoined() || data.recentlyTeleported() || System.currentTimeMillis() - data.joinTime < 10000)) return;
            if (player.isFlying()) return; // Actually in fly mode

            final boolean clientGround = source == DetectionSource.PACKET_EVENTS
                    ? data.clientMovement.onGround
                    : player.isOnGround();

            double x = to.getX();
            double y = to.getY();
            double z = to.getZ();

            if (!fd.initialized) {
                fd.lastY = y; fd.lastX = x; fd.lastZ = z;
                fd.initialized = true;
                fd.groundTickCounter = 0;
                return;
            }


            // The prediction engine sees every packet; this check sees one move per server tick, and with the
            // landings of a pillar-up between two of its moves it counts one long ascent. The rules below need the
            // engine to have seen a rise leave vanilla physics before they flag.
            if (plugin.getMovementPredictionService() != null) {
                long excess = plugin.getMovementPredictionService().upwardExcessCount(player.getUniqueId());
                if (excess != fd.lastExcessCount) {
                    fd.lastExcessCount = excess;
                    fd.sawExcess = true;
                }
            }

            double deltaY = y - fd.lastY;
            double deltaX = x - fd.lastX;
            double deltaZ = z - fd.lastZ;
            double horizontalDist = Math.sqrt(deltaX * deltaX + deltaZ * deltaZ);
            double accel = deltaY - fd.lastDeltaY;

            if (clientGround) {
                fd.groundTickCounter++;
                if (fd.groundTickCounter >= groundTicksForReset) {
                    data.inAirTicks = 0;
                    fd.flyThreshold = 0f;
                }
            } else {
                fd.groundTickCounter = 0;
                data.inAirTicks++;
            }

            // On ground → decay threshold
            if (clientGround) {
                fd.flyThreshold = Math.max(0f, fd.flyThreshold - 0.5f);
                fd.hoverThreshold = 0;
                fd.ascentViolations = 0;
                fd.sawExcess = false;
                fd.lastDeltaY = deltaY;
                fd.lastY = y; fd.lastX = x; fd.lastZ = z;
                return;
            }

            if (data.recentlyVelocitized()) {
                fd.lastDeltaY = deltaY;
                fd.lastY = y; fd.lastX = x; fd.lastZ = z;
                return;
            }

            if (data.inAirTicks < airBufferTicks) {
                fd.lastDeltaY = deltaY;
                fd.lastY = y; fd.lastX = x; fd.lastZ = z;
                return;
            }

            if (isOnSpecialBlock(player) || CheckUtils.isInLiquid(player)) {
                fd.flyThreshold = Math.max(0f, fd.flyThreshold - 0.3f);
                fd.hoverThreshold = 0;
                fd.lastDeltaY = deltaY;
                fd.lastY = y; fd.lastX = x; fd.lastZ = z;
                return;
            }

            if (data.levitationLevel > 0 || data.slowFallingLevel > 0
                    || data.isGliding
                    || data.isRiptiding) {
                fd.lastDeltaY = deltaY;
                fd.lastY = y; fd.lastX = x; fd.lastZ = z;
                return;
            }

            if (ExemptionUtils.hasWindChargeNear(player)) {
                fd.lastDeltaY = deltaY;
                fd.lastY = y; fd.lastX = x; fd.lastZ = z;
                return;
            }

            if (plugin.hasRecentVelocity(player.getUniqueId(), 500)) {
                fd.lastDeltaY = deltaY;
                fd.lastY = y; fd.lastX = x; fd.lastZ = z;
                return;
            }

            if (plugin.hasFallImmunity(player.getUniqueId())) {
                fd.lastDeltaY = deltaY;
                fd.lastY = y; fd.lastX = x; fd.lastZ = z;
                return;
            }

            // Acceleration fly detection — only flag if player is clearly ascending unnaturally
            if (deltaY > -0.1 && accel > 0.025 && deltaY > 0.05) {
                fd.flyThreshold += (float) Math.min(accel, 1.0);
            } else if (fd.flyThreshold > 0f) {
                fd.flyThreshold -= 0.15f;
            }

            if (fd.flyThreshold > flyThresholdMax && engineConfirms(fd)) {
                fd.sawExcess = false;
                flag(player, "Acceleration fly (dy=" + String.format("%.3f", deltaY)
                        + ", accel=" + String.format("%.3f", accel)
                        + ", air=" + data.inAirTicks + "t)", "A", source);
                fd.flyThreshold = 0f;
            }

            // Hover detection — requires extended stationary hover with no horizontal movement
            if (Math.abs(accel) < hoverAccelThreshold && horizontalDist < 0.1 && deltaY > -0.05) {
                fd.hoverThreshold++;
                if (fd.hoverThreshold > hoverTicksThreshold && engineConfirms(fd)) {
                    fd.sawExcess = false;
                    flag(player, "Hover (air=" + data.inAirTicks + "t, dy="
                            + String.format("%.3f", deltaY) + ")", "B", source);
                    fd.hoverThreshold = 0;
                }
            } else {
                fd.hoverThreshold = Math.max(0, fd.hoverThreshold - 1);
            }

            // Sustained ascent (no fall damage) detection
            if (deltaY > ascentRate && horizontalDist < 0.1) {
                fd.ascentViolations++;
                if (fd.ascentViolations > noFallAscentViolations && engineConfirms(fd)) {
                    fd.sawExcess = false;
                    flag(player, "Sustained no-fall ascent (dy=" + String.format("%.3f", deltaY)
                            + " for " + fd.ascentViolations + " ticks)", "A", source);
                    fd.ascentViolations = 0;
                }
            } else {
                fd.ascentViolations = Math.max(0, fd.ascentViolations - 1);
            }

            fd.lastDeltaY = deltaY;
            fd.lastY = y; fd.lastX = x; fd.lastZ = z;

            // Physics prediction engine (validated once per tick in EventHub)
            if (plugin.getMovementPredictionService() != null) {
                PredictionResult prediction = plugin.getMovementPredictionService()
                        .getLastResult(player.getUniqueId());
                if (prediction != null && !prediction.withinVerticalBounds()
                        && prediction.verticalOffset() > predictionVerticalThreshold) {
                    flag(player, "Prediction fly (off=" + String.format("%.3f", prediction.verticalOffset())
                            + ", " + prediction.detail() + ")", "A", source);
                } else if (prediction != null && !prediction.withinHorizontalBounds()
                        && prediction.horizontalOffset() > predictionHorizontalThreshold && data.inAirTicks > airBufferTicks) {
                    flag(player, "Prediction speed (off=" + String.format("%.3f", prediction.horizontalOffset())
                            + ", " + prediction.detail() + ")", "B", source);
                }
            }

        } catch (Exception e) {
            plugin.getLogger().warning("[KryonAC] Fly error for " + player.getName() + ": " + e.getMessage());
        }
    }

    @EventHandler
    public void onTeleport(PlayerTeleportEvent event) {
        if (plugin.getMovementPredictionService() != null) {
            plugin.getMovementPredictionService().reset(event.getPlayer());
        }
        FlyData data = playerData.get(event.getPlayer().getUniqueId());
        if (data != null) {
            data.initialized = false;
            data.flyThreshold = 0f;
            data.hoverThreshold = 0;
            data.ascentViolations = 0;
        }
        FlyData pd = playerData.get(event.getPlayer().getUniqueId());
        if (pd != null) {
            pd.initialized = false;
            pd.flyThreshold = 0f;
            pd.hoverThreshold = 0;
            pd.ascentViolations = 0;
        }
    }

    @EventHandler
    public void onVelocity(PlayerVelocityEvent event) {
        Player p = event.getPlayer();
        PlayerData data = plugin.getPlayerDataManager().get(p);
        if (data != null) {
            data.velocityApplied = true;
            data.velocityAppliedTime = System.currentTimeMillis();
            data.velocityY = event.getVelocity().getY();
            data.velocityX = event.getVelocity().getX();
            data.velocityZ = event.getVelocity().getZ();
        }
    }

    @EventHandler
    public void onEntityDamage(EntityDamageEvent event) {
        if (event.getEntity() instanceof Player p
                && event.getCause() == EntityDamageEvent.DamageCause.FALL) {
            PlayerData data = plugin.getPlayerDataManager().get(p);
            if (data != null) {
                data.fallDistance = 0;
                data.wasFalling = false;
            }
        }
    }

    private boolean isNearGround(Player player) {
        Location loc = player.getLocation();
        for (double dy = 0.05; dy <= nearGroundDist; dy += 0.25) {
            Block block = loc.clone().subtract(0, dy, 0).getBlock();
            Material type = block.getType();
            if (type.isSolid()) return true;
            String n = type.name();
            if (n.endsWith("_STAIRS") || n.endsWith("_SLAB") || n.endsWith("_FENCE")
                    || n.endsWith("_WALL") || n.endsWith("_CARPET") || n.endsWith("_TRAPDOOR")
                    || FLUID_LIKE.contains(type)) {
                return true;
            }
        }
        return false;
    }

    private boolean isOnClimbable(Player player) {
        Location loc = player.getLocation();
        return CLIMBABLE.contains(loc.getBlock().getType())
                || CLIMBABLE.contains(loc.getBlock().getRelative(BlockFace.DOWN).getType());
    }

    private boolean isOnSpecialBlock(Player player) {
        Location loc = player.getLocation();
        Block below = loc.getBlock().getRelative(BlockFace.DOWN);
        Material type = below.getType();
        Material feetType = loc.getBlock().getType();
        Material headType = loc.getBlock().getRelative(BlockFace.UP).getType();
        if (feetType == Material.COBWEB || type == Material.COBWEB
                || headType == Material.COBWEB
                || loc.getBlock().getRelative(BlockFace.UP, 2).getType() == Material.COBWEB) return true;
        return type == Material.SLIME_BLOCK || type == Material.HONEY_BLOCK
                || type == Material.SCAFFOLDING || type == Material.POWDER_SNOW
                || type == Material.BELL
                || isOnClimbable(player);
    }

    @Override
    public void flag(Player player, String info, String tier) {
        flag(player, info, tier, DetectionLayer.resolveSource(plugin, player));
    }

    @Override
    public void flag(Player player, String info, String tier, DetectionSource source) {
        plugin.alertStaff(player, getCheckType().getDisplayName(), tier,
                getCheckType().getCheckKind().getDisplayName(),
                () -> CheckUtils.formatAlertInfo(plugin, player, getCheckType().getDisplayName(), info), 1, source);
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
    public CheckType getCheckType() { return CheckType.FLY; }

    /** A static rule only flags when the engine saw the rise leave vanilla physics, if the engine is there. */
    private boolean engineConfirms(FlyData fd) {
        return plugin.getMovementPredictionService() == null || fd.sawExcess;
    }

    private static class FlyData {
        boolean initialized = false;
        double lastY = 0, lastX = 0, lastZ = 0;
        double lastDeltaY = 0;
        int groundTickCounter = 0;
        float flyThreshold = 0f;
        int hoverThreshold = 0;
        int ascentViolations = 0;
        boolean sawExcess = false;
        long lastExcessCount = 0;
    }
}
