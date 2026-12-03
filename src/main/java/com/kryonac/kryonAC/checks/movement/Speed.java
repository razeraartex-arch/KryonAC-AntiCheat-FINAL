package com.kryonac.kryonAC.checks.movement;

import com.kryonac.kryonAC.KryonAC;
import com.kryonac.kryonAC.checks.Check;
import com.kryonac.kryonAC.checks.CheckType;
import com.kryonac.kryonAC.checks.DetectionSource;
import com.kryonac.kryonAC.data.PlayerData;
import com.kryonac.kryonAC.prediction.DetectionLayer;
import com.kryonac.kryonAC.prediction.PredictionResult;
import com.kryonac.kryonAC.utils.CheckUtils;
import com.kryonac.kryonAC.utils.ExemptionUtils;
import com.kryonac.kryonAC.utils.Thresholds;
import com.kryonac.kryonAC.utils.TpsUtil;
import org.bukkit.GameMode;
import org.bukkit.Material;
import org.bukkit.block.BlockFace;
import org.bukkit.enchantments.Enchantment;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.player.PlayerMoveEvent;
import org.bukkit.event.player.PlayerTeleportEvent;
import org.bukkit.event.player.PlayerVelocityEvent;
import org.bukkit.inventory.ItemStack;
import org.bukkit.potion.PotionEffectType;

import java.util.ArrayDeque;
import java.util.Deque;
import java.util.EnumSet;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

public class Speed implements Check, Listener {

    private final KryonAC plugin;
    private boolean enabled = true;
    private final Map<UUID, SpeedData> playerData = new ConcurrentHashMap<>();

    private static final long KB_GRACE_MS = 3500;
    private static final long TELEPORT_GRACE_MS = 200;

    private static final int BPT_HISTORY = 40;

    private double walkBpt;
    private double sprintBpt;
    private double sneakBpt;
    private double swimBpt;
    private double sprintSwimBpt;
    private double iceMultiplier;
    private double blueIceMultiplier;
    private double soulSandReduction;
    private int aViolations;
    private int bViolations;
    private int cViolations;
    private int gcdViolations;
    private int burstViolations;

    public Speed(KryonAC plugin) {
        this.plugin = plugin;
        reloadConfig();
    }

    public void reloadConfig() {
        this.walkBpt = Thresholds.get("speed", "walk-bpt", 0.221);
        this.sprintBpt = Thresholds.get("speed", "sprint-bpt", 0.287);
        this.sneakBpt = Thresholds.get("speed", "sneak-bpt", 0.065);
        this.swimBpt = Thresholds.get("speed", "swim-bpt", 0.155);
        this.sprintSwimBpt = Thresholds.get("speed", "sprint-swim-bpt", 0.240);
        this.iceMultiplier = Thresholds.get("speed", "ice-multiplier", 4.0);
        this.blueIceMultiplier = Thresholds.get("speed", "blue-ice-multiplier", 8.0);
        this.soulSandReduction = Thresholds.get("speed", "soul-sand-reduction", 0.8);
        this.aViolations = Thresholds.getInt("speed", "a-violations", 6);
        this.bViolations = Thresholds.getInt("speed", "b-violations", 12);
        this.cViolations = Thresholds.getInt("speed", "c-violations", 16);
        this.gcdViolations = Thresholds.getInt("speed", "gcd-violations", 10);
        this.burstViolations = Thresholds.getInt("speed", "burst-violations", 6);
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void onPlayerMove(PlayerMoveEvent event) {
        if (!enabled) return;
        if (TpsUtil.isCriticalTps()) return;

        Player player = event.getPlayer();
        if (player.getGameMode() == GameMode.CREATIVE || player.getGameMode() == GameMode.SPECTATOR) return;
        if (CheckUtils.shouldSkipPlayer(player, plugin.getPlayerDataManager(), "MOVEMENT")) return;
        if (isExcluded(player)) return;
        if (CheckUtils.shouldSkipBedrock(player, "Speed")) return;

        PlayerData data = plugin.getPlayerDataManager().get(player);
        DetectionSource source = DetectionLayer.resolveSource(plugin, player);
        SpeedData sd = playerData.computeIfAbsent(player.getUniqueId(), k -> new SpeedData());

        try {
            double x = event.getTo().getX();
            double y = event.getTo().getY();
            double z = event.getTo().getZ();

            if (!sd.initialized) {
                sd.lastX = x; sd.lastZ = z;
                sd.initialized = true;
                return;
            }

            double deltaX = x - sd.lastX;
            double deltaZ = z - sd.lastZ;
            double horizontalDist = Math.sqrt(deltaX * deltaX + deltaZ * deltaZ);

            if (horizontalDist < 0.001) {
                sd.lastX = x; sd.lastZ = z;
                return;
            }

            if (data != null) {
                if (data.recentlyTeleported() || data.recentlyJoined()) {
                    sd.kbGraceTicks = 5;
                }
                if (data.recentlyVelocitized()) {
                    sd.kbGraceTicks = 5;
                }
            }
            if (plugin.hasRecentVelocity(player.getUniqueId(), KB_GRACE_MS)) {
                sd.kbGraceTicks = 5;
            }
            if (sd.kbGraceTicks > 0) {
                sd.kbGraceTicks--;
                sd.lastX = x; sd.lastZ = z;
                return;
            }

            boolean diagonal = Math.abs(deltaX) > 1e-6 && Math.abs(deltaZ) > 1e-6;
            double maxSpeed = computeMaxSpeed(player, data, diagonal);

            double tpsScale = TpsUtil.scale(1.0);
            int ping = data != null ? data.ping : player.getPing();
            double pingExtra = ping > 100 ? Math.min(0.5, (ping / 50.0) * 0.015) : 0;
            double threshold = (maxSpeed + pingExtra) * tpsScale;

            sd.bptHistory.addLast(horizontalDist);
            if (sd.bptHistory.size() > BPT_HISTORY) sd.bptHistory.pollFirst();

            // When the prediction engine says this tick is what vanilla physics produces, a static cap must not
            // overrule it: the caps cannot see momentum left after a key change, ice, or the sneak pose lag.
            PredictionResult engineResult = plugin.getMovementPredictionService() != null
                    ? plugin.getMovementPredictionService().getLastResult(player.getUniqueId()) : null;
            boolean engineAgrees = engineResult != null && engineResult.horizontalOffset() <= 0.03;
            double checkedDist = engineAgrees ? Math.min(horizontalDist, threshold) : horizontalDist;

            if (checkedDist > threshold * 1.5) {
                sd.excessTicks++;
                if (sd.excessTicks >= Math.min(aViolations, 3)) {
                    flag(player, "Speed blatant: " + String.format("%.3f", horizontalDist)
                            + " b/t (max " + String.format("%.3f", threshold) + ")", "A", source);
                    sd.excessTicks = 0;
                }
            } else if (checkedDist > threshold * 1.15) {
                sd.moderateTicks++;
                if (sd.moderateTicks >= Math.min(bViolations, 5)) {
                    flag(player, "Speed moderate: " + String.format("%.3f", horizontalDist)
                            + " b/t (max " + String.format("%.3f", threshold) + ")", "B", source);
                    sd.moderateTicks = 0;
                }
            } else if (checkedDist > threshold * 1.05) {
                sd.mildTicks++;
                if (sd.mildTicks >= Math.min(cViolations, 8)) {
                    flag(player, "Speed sustained: " + String.format("%.3f", horizontalDist)
                            + " b/t over baseline " + String.format("%.3f", maxSpeed), "C", source);
                    sd.mildTicks = 0;
                }
            } else {
                sd.excessTicks = Math.max(0, sd.excessTicks - 1);
                sd.moderateTicks = Math.max(0, sd.moderateTicks - 1);
                sd.mildTicks = Math.max(0, sd.mildTicks - 1);
            }
            if (horizontalDist > 0.42 && horizontalDist < 0.72 && y - event.getFrom().getY() > -0.05 && y - event.getFrom().getY() < 0.14 && player.isSprinting() && !player.isSneaking()) {
                sd.wurstTicks++;
                if (sd.wurstTicks >= 3) {
                    flag(player, "Speed Wurst 1.8x bhop: " + String.format("%.3f", horizontalDist) + " b/t dy=" + String.format("%.3f", y - event.getFrom().getY()) + " (cap 0.66)", "A", source);
                    sd.wurstTicks = 0;
                }
            } else {
                sd.wurstTicks = Math.max(0, sd.wurstTicks - 1);
            }

            // Speed B: BPT GCD detection - speed modules produce quantized BPT values
            if (sd.bptHistory.size() >= 20) {
                Double[] arr = sd.bptHistory.toArray(new Double[0]);
                double bptGcd = CheckUtils.gcdOfDeltas(java.util.Arrays.asList(arr));
                if (bptGcd > 0.01 && bptGcd < 0.05) {
                    sd.gcdTicks++;
                    if (sd.gcdTicks >= gcdViolations) {
                        flag(player, "Speed BPT quantized (gcd="
                                + String.format("%.5f", bptGcd) + " over " + sd.bptHistory.size() + " ticks)", "A", source);
                        sd.gcdTicks = 0;
                    }
                } else {
                    sd.gcdTicks = Math.max(0, sd.gcdTicks - 1);
                }
            }

            // Burst detection: sudden jump > 2x expected
            if (sd.lastDist > 0.001) {
                double jumpFactor = horizontalDist / sd.lastDist;
                if (jumpFactor > 3.0 && horizontalDist > 0.5) {
                    sd.burstTicks++;
                    if (sd.burstTicks >= burstViolations) {
                        flag(player, "Speed burst: " + String.format("%.3f", horizontalDist)
                                + " b/t (prev " + String.format("%.3f", sd.lastDist)
                                + ", x" + String.format("%.2f", jumpFactor) + ")", "B", source);
                        sd.burstTicks = 0;
                    }
                } else {
                    sd.burstTicks = Math.max(0, sd.burstTicks - 1);
                }
            }
            sd.lastDist = horizontalDist;

            if (plugin.getMovementPredictionService() != null) {
                PredictionResult prediction = plugin.getMovementPredictionService()
                        .getLastResult(player.getUniqueId());
                if (prediction != null && !prediction.withinHorizontalBounds()
                        && prediction.horizontalOffset() > 0.03) {
                    sd.predictionTicks++;
                    if (sd.predictionTicks >= 3) {
                        flag(player, "Prediction speed: off=" + String.format("%.3f", prediction.horizontalOffset())
                                + " (" + prediction.detail() + ")", "A", source);
                        sd.predictionTicks = 0;
                    }
                } else {
                    sd.predictionTicks = Math.max(0, sd.predictionTicks - 1);
                }
            }

            sd.lastX = x; sd.lastZ = z;

        } catch (Exception e) {
            plugin.getLogger().warning("[KryonAC] Speed check error for " + player.getName() + ": " + e.getMessage());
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
            data.markKb();
        }
        SpeedData sd = playerData.get(p.getUniqueId());
        if (sd != null) {
            sd.kbGraceTicks = 5;
        }
    }

    @EventHandler
    public void onTeleport(PlayerTeleportEvent event) {
        SpeedData data = playerData.get(event.getPlayer().getUniqueId());
        if (data != null) {
            data.initialized = false;
            data.excessTicks = 0;
            data.moderateTicks = 0;
            data.mildTicks = 0;
            data.burstTicks = 0;
            data.gcdTicks = 0;
            data.bptHistory.clear();
        }
    }

    private double computeMaxSpeed(Player player, PlayerData data, boolean diagonal) {
        double base = CheckUtils.getBaseMaxBlocksPerTick(player);
        if (diagonal) base *= CheckUtils.diagonalMultiplier();
        
        if (player.isInWater() || player.isInLava()) {
            base = player.isSprinting() ? sprintSwimBpt : swimBpt;
            if (diagonal) base *= CheckUtils.diagonalMultiplier();
        }
        if (player.isSneaking()) {
            base = sneakBpt;
            if (diagonal) base *= CheckUtils.diagonalMultiplier();
        }
        
        // Ice/Blue Ice multipliers, kept through a jump: the momentum built on ice outlives the contact
        double supportFriction = data != null ? data.groundFriction : com.kryonac.kryonAC.utils.BlockFriction.DEFAULT;
        if (isOnIce(player) || supportFriction >= 0.98) {
            Material below = player.getLocation().getBlock().getRelative(BlockFace.DOWN).getType();
            boolean blueIce = below == Material.BLUE_ICE || supportFriction >= 0.989;
            base *= blueIce ? blueIceMultiplier : iceMultiplier;
        }

        // Soul sand reduction
        if (isOnSoulSand(player)) base *= soulSandReduction;

        // Speed potion effect is already handled in CheckUtils.getBaseMaxBlocksPerTick
        
        return base;
    }

    private boolean isOnIce(Player player) {
        org.bukkit.Location loc = player.getLocation();
        Material below = loc.getBlock().getRelative(BlockFace.DOWN).getType();
        Material atFeet = loc.getBlock().getType();
        return ExemptionUtils.isIceBlock(below) || ExemptionUtils.isIceBlock(atFeet);
    }

    private boolean isOnSoulSand(Player player) {
        return player.getLocation().getBlock().getRelative(org.bukkit.block.BlockFace.DOWN).getType() == Material.SOUL_SAND;
    }

    private boolean isExcluded(Player player) {
        if (player.isDead() || player.isSleeping()) return true;
        if (player.isGliding() || player.isFlying()) return true;
        if (player.isInsideVehicle()) return true;
        if (player.hasPotionEffect(PotionEffectType.LEVITATION)
                || player.hasPotionEffect(PotionEffectType.SLOW_FALLING)) return true;
        if (player.getPing() > 500) return true;
        if (ExemptionUtils.hasWindChargeNear(player)) return true;
        if (player.getLocation().getBlock().getType() == Material.BUBBLE_COLUMN) return true;
        if (player.getLocation().getBlock().getType() == Material.HONEY_BLOCK) return true;
        if (ExemptionUtils.isOnBlock(player, EnumSet.of(
                Material.SLIME_BLOCK, Material.SCAFFOLDING, Material.COBWEB, Material.POWDER_SNOW))) return true;
        return false;
    }

    @Override
    public void flag(Player player, String info, String tier) {
        flag(player, info, tier, DetectionLayer.resolveSource(plugin, player));
    }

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
    public CheckType getCheckType() { return CheckType.SPEED; }

        private static class SpeedData {
        double lastX = 0, lastZ = 0;
        double lastDist = 0;
        int excessTicks = 0;
        int moderateTicks = 0;
        int mildTicks = 0;
        int gcdTicks = 0;
        int burstTicks = 0;
        int kbGraceTicks = 0;
        boolean initialized = false;
        final Deque<Double> bptHistory = new ArrayDeque<>();
        int predictionTicks = 0;
        int wurstTicks = 0;
    }
}
