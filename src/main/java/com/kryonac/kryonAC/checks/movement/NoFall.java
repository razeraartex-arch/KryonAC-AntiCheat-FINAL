package com.kryonac.kryonAC.checks.movement;

import com.kryonac.kryonAC.KryonAC;
import com.kryonac.kryonAC.checks.Check;
import com.kryonac.kryonAC.checks.CheckType;
import com.kryonac.kryonAC.data.PlayerData;
import com.kryonac.kryonAC.checks.DetectionSource;
import com.kryonac.kryonAC.prediction.DetectionLayer;
import com.kryonac.kryonAC.prediction.PredictionResult;
import com.kryonac.kryonAC.utils.CheckUtils;
import com.kryonac.kryonAC.utils.ExemptionUtils;
import com.kryonac.kryonAC.utils.Thresholds;
import com.kryonac.kryonAC.utils.TpsUtil;
import org.bukkit.GameMode;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.block.BlockFace;
import org.bukkit.enchantments.Enchantment;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.entity.EntityDamageEvent;
import org.bukkit.event.player.PlayerMoveEvent;
import org.bukkit.event.player.PlayerTeleportEvent;
import org.bukkit.inventory.ItemStack;
import org.bukkit.potion.PotionEffectType;

import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

public class NoFall implements Check, Listener {

    private final KryonAC plugin;
    private boolean enabled = true;
    private final Map<UUID, NoFallData> playerData = new ConcurrentHashMap<>();

    private static final double Y_INCREMENT = 1.0 / 64.0;
    private static final double EPSILON = 0.001;
    /** False ground claims, close together, that make an alert. */
    private static final int SPOOF_CLAIMS_TO_FLAG = 3;
    private static final long SPOOF_WINDOW_MS = 3000;

    private int bufferThreshold;
    private int cancelledFallViolations;
    private int noDamageViolations;
    private double fallDamageThreshold;
    private int pingLimit;

    public NoFall(KryonAC plugin) {
        this.plugin = plugin;
        reloadConfig();
    }

    @Override
    public void reloadConfig() {
        this.bufferThreshold = Thresholds.getInt("nofall", "buffer-threshold", 5);
        this.cancelledFallViolations = Thresholds.getInt("nofall", "cancelled-fall-violations", 3);
        this.noDamageViolations = Thresholds.getInt("nofall", "no-damage-violations", 4);
        this.fallDamageThreshold = Thresholds.get("nofall", "fall-damage-threshold", 0.3);
        this.pingLimit = Thresholds.getInt("nofall", "ping-limit", 500);
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void onPlayerMove(PlayerMoveEvent event) {
        if (!enabled) return;
        if (TpsUtil.isCriticalTps()) return;

        Player player = event.getPlayer();
        if (player.getGameMode() == GameMode.CREATIVE || player.getGameMode() == GameMode.SPECTATOR) return;
        if (isExcluded(player)) return;
        if (CheckUtils.shouldSkipBedrock(player, "NoFall")) return;

        PlayerData data = plugin.getPlayerDataManager().get(player);
        NoFallData nd = playerData.computeIfAbsent(player.getUniqueId(), k -> new NoFallData());
        DetectionSource source = DetectionLayer.resolveSource(plugin, player);

        try {
            double x = event.getTo().getX();
            double y = event.getTo().getY();
            double z = event.getTo().getZ();
            boolean clientGround = source == DetectionSource.PACKET_EVENTS
                    ? data.clientMovement.onGround
                    : player.isOnGround();

            double yMod = y % Y_INCREMENT;
            if (yMod < 0) yMod += Y_INCREMENT;
            boolean serverGround = yMod < EPSILON;
            if (!serverGround && !clientGround && y < nd.lastY) {
                if (nd.fallStartY == 0 || nd.lastY > nd.fallStartY) {
                    nd.fallStartY = nd.lastY;
                }
            } else if (serverGround && nd.fallStartY != 0 && y >= nd.fallStartY) {
                nd.fallStartY = 0;
            }

            // Compare client claim against LAST server ground (1-tick desync compensation)
            if (clientGround && !nd.lastServerGround) {
                nd.buffer++;
                if (nd.buffer > bufferThreshold) {
                    flag(player, "Client ground=true but server ground=false (y_mod="
                            + String.format("%.6f", yMod) + ", y=" + String.format("%.3f", y) + ")", "A", source);
                    nd.buffer = 0;
                }
            } else {
                nd.buffer = Math.max(0, nd.buffer - 1);
            }

            // Prediction: client claims ground while physics says airborne descent is impossible
            if (plugin.getMovementPredictionService() != null) {
                PredictionResult prediction = plugin.getMovementPredictionService()
                        .getLastResult(player.getUniqueId());
                if (clientGround && prediction != null && !prediction.withinVerticalBounds()
                        && prediction.verticalOffset() > 0.1 && data != null && data.airTicks > 3) {
                    nd.predictionViolations++;
                    if (nd.predictionViolations >= 3) {
                        flag(player, "Prediction nofall (off=" + String.format("%.3f", prediction.verticalOffset())
                                + ", " + prediction.detail() + ")", "A", source);
                        nd.predictionViolations = 0;
                    }
                } else {
                    nd.predictionViolations = Math.max(0, nd.predictionViolations - 1);
                }
            }

            // The engine counts every ground claim made with no block close below, status-only packets included.
            // This check reads one move per tick and only the latest claim, so a lie sent ahead of the true move
            // would never reach it.
            if (plugin.getMovementPredictionService() != null) {
                long claims = plugin.getMovementPredictionService().groundSpoofCount(player.getUniqueId());
                long now = System.currentTimeMillis();
                long recent = claims - nd.lastSpoofCount;
                if (recent <= 0) {
                    nd.lastSpoofCount = claims;
                    nd.spoofWindowStartMs = 0;
                } else {
                    if (nd.spoofWindowStartMs == 0) nd.spoofWindowStartMs = now;
                    if (recent >= SPOOF_CLAIMS_TO_FLAG && now - nd.lastSpoofFlagMs > 1000) {
                        flag(player, "Ground claimed with no block below (" + recent + " claims, last "
                                + String.format("%.2f", plugin.getMovementPredictionService()
                                .lastSpoofDistance(player.getUniqueId()))
                                + "m above the nearest block)", "A", source);
                        nd.lastSpoofCount = claims;
                        nd.lastSpoofFlagMs = now;
                        nd.spoofWindowStartMs = 0;
                    } else if (now - nd.spoofWindowStartMs > SPOOF_WINDOW_MS) {
                        // Stray claims (an edge, a late packet) age out instead of adding up over minutes.
                        nd.lastSpoofCount = claims;
                        nd.spoofWindowStartMs = 0;
                    }
                }
            }

            nd.lastServerGround = serverGround;
            nd.lastY = y;

        } catch (Exception e) {
            plugin.getLogger().warning("[KryonAC] NoFall error for " + player.getName() + ": " + e.getMessage());
        }
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void onEntityDamage(EntityDamageEvent event) {
        if (!(event.getEntity() instanceof Player player)) return;
        if (event.getCause() != EntityDamageEvent.DamageCause.FALL) return;
        if (isExcluded(player)) return;

        NoFallData nd = playerData.get(player.getUniqueId());
        if (nd == null) return;

        if (event.isCancelled()) {
            nd.cancelledFalls++;
            if (nd.cancelledFalls > cancelledFallViolations) {
                    flag(player, "NoFall: FALL event suppressed (x" + nd.cancelledFalls + ")", "C");
                nd.cancelledFalls = 0;
            }
        } else {
            double rawDamage = event.getDamage();
            double fallDist = computeFallDist(player, nd);
            double expected = computeExpectedDamage(player, fallDist);
            if (expected > 0 && rawDamage < 0.5) {
                flag(player, "NoFall: raw=" + String.format("%.1f", rawDamage)
                        + " expected=" + String.format("%.1f", expected)
                        + " (" + String.format("%.1f", fallDist) + "m fall)", "B");
            } else if (expected > 0 && Math.abs(rawDamage - expected) < 0.5) {
                nd.expectedDamageCount++;
            } else {
                nd.expectedDamageCount = 0;
            }
            nd.fallStartY = 0;
        }
    }

    private double computeFallDist(Player player, NoFallData nd) {
        if (nd.fallStartY == 0) return 0;
        return Math.max(0, nd.fallStartY - nd.lastY);
    }

    @EventHandler
    public void onTeleport(PlayerTeleportEvent event) {
        NoFallData data = playerData.get(event.getPlayer().getUniqueId());
        if (data != null) {
            data.fallStartY = event.getTo().getY();
            data.cancelledFalls = 0;
            data.lastServerGround = true;
            data.buffer = 0;
            data.expectedDamageCount = 0;
            data.lastY = event.getTo().getY();
        }
    }

    private double computeExpectedDamage(Player player, double fallDistance) {
        if (fallDistance <= 3.0) return 0.0;

        // Exception: check if landing block is Water, Lava, Hay, Bed, Slime
        Location loc = player.getLocation();
        Material below = loc.getBlock().getRelative(BlockFace.DOWN).getType();
        if (below == Material.WATER || below == Material.LAVA || below == Material.HAY_BLOCK 
                || below.name().endsWith("_BED") || below.name().equals("BED_BLOCK") || below.name().equals("BED")
                || below == Material.SLIME_BLOCK || below == Material.COBWEB) return 0.0;

        if (player.getLocation().getBlock().isLiquid()) return 0.0;

        double damage = (fallDistance - 3.0) * 0.5;
        ItemStack boots = player.getInventory().getBoots();
        if (boots != null && boots.containsEnchantment(Enchantment.FEATHER_FALLING)) {
            int level = boots.getEnchantmentLevel(Enchantment.FEATHER_FALLING);
            // document says: damage - (FFlivello * 3)
            damage = Math.max(0, damage - (level * 3.0));
        }
        return damage;
    }

    private boolean isExcluded(Player player) {
        if (player.hasPermission("kryonac.bypass")) return true;
        if (player.isDead() || player.isSleeping()) return true;
        if (player.isGliding() || player.isFlying()) return true;
        if (player.isInsideVehicle()) return true;
        if (player.getGameMode() == GameMode.CREATIVE || player.getGameMode() == GameMode.SPECTATOR) return true;
        if (player.hasPotionEffect(PotionEffectType.LEVITATION)) return true;
        if (player.hasPotionEffect(PotionEffectType.SLOW_FALLING)) return true;
        if (player.isInWater() || player.getLocation().getBlock().isLiquid() || CheckUtils.isInLiquid(player)) return true;
        if (player.isSwimming() || player.isSneaking() && player.getLocation().getBlock().getType() == Material.WATER) return true;
        Material below = player.getLocation().clone().subtract(0,0.3,0).getBlock().getType();
        if (below == Material.WATER || below == Material.LAVA || below == Material.KELP || below == Material.SEAGRASS) return true;
        if (ExemptionUtils.hasWindChargeNear(player)) return true;
        if (player.getPing() > pingLimit) return true;
        if (plugin.hasRecentVelocity(player.getUniqueId(), 2000)) return true;
        if (plugin.hasFallImmunity(player.getUniqueId())) return true;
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
    public CheckType getCheckType() { return CheckType.NOFALL; }

    private static class NoFallData {
        double fallStartY = 0;
        int cancelledFalls = 0;
        boolean lastServerGround = true;
        int buffer = 0;
        double lastY = 0;
        int expectedDamageCount = 0;
        int predictionViolations = 0;
        long lastSpoofCount = 0;
        long lastSpoofFlagMs = 0;
        long spoofWindowStartMs = 0;
    }
}
