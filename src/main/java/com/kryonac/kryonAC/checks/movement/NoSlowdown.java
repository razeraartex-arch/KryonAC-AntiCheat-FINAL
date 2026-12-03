package com.kryonac.kryonAC.checks.movement;

import com.kryonac.kryonAC.KryonAC;
import com.kryonac.kryonAC.checks.Check;
import com.kryonac.kryonAC.checks.CheckType;
import com.kryonac.kryonAC.utils.CheckUtils;
import com.kryonac.kryonAC.utils.ExemptionUtils;
import com.kryonac.kryonAC.utils.Thresholds;
import com.kryonac.kryonAC.utils.TpsUtil;
import org.bukkit.GameMode;
import org.bukkit.Material;
import org.bukkit.block.BlockFace;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.player.PlayerInteractEvent;
import org.bukkit.event.player.PlayerItemConsumeEvent;
import org.bukkit.event.player.PlayerMoveEvent;
import org.bukkit.inventory.ItemStack;
import org.bukkit.potion.PotionEffectType;

import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

public class NoSlowdown implements Check, Listener {

    private final KryonAC plugin;
    private boolean enabled = true;
    private final Map<UUID, SlowdownData> playerData = new ConcurrentHashMap<>();

    private static final double SPRINT_BPT = 0.286;
    private static final double WALK_BPT = 0.221;
    private static final double SWIM_BPT = 0.213;
    private static final long USING_TIMEOUT_MS = 1600;

    private double maxSlowdownFactor;
    private int sprintViolations;
    private int overThresholdViolations;
    private int mildViolations;
    private double speedFractionOver;
    private double speedFractionMild;
    private int pingLimit;

    public NoSlowdown(KryonAC plugin) {
        this.plugin = plugin;
        reloadConfig();
    }

    public void reloadConfig() {
        this.maxSlowdownFactor = Thresholds.get("noslowdown", "max-slowdown-factor", 0.08);
        this.sprintViolations = Thresholds.getInt("noslowdown", "sprint-violations", 2);
        this.overThresholdViolations = Thresholds.getInt("noslowdown", "over-threshold-violations", 2);
        this.mildViolations = Thresholds.getInt("noslowdown", "mild-violations", 1);
        this.speedFractionOver = Thresholds.get("noslowdown", "speed-fraction-over", 0.30);
        this.speedFractionMild = Thresholds.get("noslowdown", "speed-fraction-mild", 0.15);
        this.pingLimit = Thresholds.getInt("noslowdown", "ping-limit", 500);
    }

    @EventHandler
    public void onItemConsume(PlayerItemConsumeEvent event) {
        Player p = event.getPlayer();
        SlowdownData d = playerData.computeIfAbsent(p.getUniqueId(), k -> new SlowdownData());
        d.using = true;
        d.usingSince = System.currentTimeMillis();
        d.usingType = "consume";
    }

    @EventHandler
    public void onInteract(PlayerInteractEvent event) {
        Player p = event.getPlayer();
        ItemStack hand = event.getItem();
        if (hand == null) return;
        Material type = hand.getType();
        if (type == Material.BOW || type == Material.CROSSBOW
                || type == Material.SHIELD || type == Material.TRIDENT
                || type == Material.SPYGLASS) {
            SlowdownData d = playerData.computeIfAbsent(p.getUniqueId(), k -> new SlowdownData());
            d.using = true;
            d.usingSince = System.currentTimeMillis();
            d.usingType = type.name().toLowerCase();
        }
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void onMove(PlayerMoveEvent event) {
        if (!enabled) return;
        if (TpsUtil.isCriticalTps()) return;

        Player player = event.getPlayer();
        if (player.getGameMode() == GameMode.CREATIVE || player.getGameMode() == GameMode.SPECTATOR) return;
        if (player.hasPermission("kryonac.bypass")) return;
        if (player.isDead() || player.isSleeping()) return;
        if (ExemptionUtils.isOnIce(player) || ExemptionUtils.isOnSlime(player) || ExemptionUtils.hasWindChargeNear(player)) return;
        if (player.isGliding() || player.isFlying() || player.isInsideVehicle()) return;
        if (ExemptionUtils.isLevitating(player) || ExemptionUtils.hasSlowFalling(player)) return;
        if (CheckUtils.shouldSkipBedrock(player, "NoSlowdown")) return;
        if (player.getPing() > pingLimit) return;
        if (plugin.hasRecentVelocity(player.getUniqueId(), 1500)) return;

        SlowdownData d = playerData.computeIfAbsent(player.getUniqueId(), k -> new SlowdownData());
        boolean isHandRaised = player.isHandRaised();
        if (!isHandRaised && System.currentTimeMillis() - d.usingSince > USING_TIMEOUT_MS) {
            d.using = false;
            d.usingType = null;
            d.usingSince = 0;
            d.lastX = event.getFrom().getX();
            d.lastZ = event.getFrom().getZ();
            return;
        }
        if (!d.using) return;

        if (d.lastX == 0 && d.lastZ == 0) {
            d.lastX = event.getFrom().getX();
            d.lastZ = event.getFrom().getZ();
            return;
        }

        double dx = event.getTo().getX() - d.lastX;
        double dz = event.getTo().getZ() - d.lastZ;
        double dist = Math.sqrt(dx * dx + dz * dz);

        // Base speed based on state
        double baseMax = player.isInWater() ? SWIM_BPT : (player.isSprinting() ? SPRINT_BPT : WALK_BPT);
        
        // Speed effect net calculation: each level adds 20%
        if (player.hasPotionEffect(PotionEffectType.SPEED)) {
            int lvl = player.getPotionEffect(PotionEffectType.SPEED).getAmplifier() + 1;
            baseMax *= (1.0 + (lvl * 0.2));
        }

        // Apply slow block multiplier
        Material below = player.getLocation().getBlock().getRelative(BlockFace.DOWN).getType();
        double blockMultiplier = 1.0;
        if (below == Material.COBWEB) blockMultiplier = 0.2;
        else if (below == Material.SOUL_SAND) blockMultiplier = 0.5;
        else if (below == Material.SWEET_BERRY_BUSH) blockMultiplier = 0.4;
        else if (below == Material.HONEY_BLOCK) blockMultiplier = 0.6;

        double effectiveMax = baseMax * maxSlowdownFactor * blockMultiplier;
        double speedFraction = dist / effectiveMax;
        double thresholdOver = 1.0;
        if (dist > 0.08 && dist > effectiveMax * 1.5) {
            flag(player, "Instant NoSlow: " + String.format("%.3f", dist) + " b/t while " + d.usingType + " (max " + String.format("%.3f", effectiveMax) + ")", "A");
            d.lastX = event.getTo().getX(); d.lastZ = event.getTo().getZ(); return;
        } 

        // Sprinting while using item - skip when on slow blocks (player moves slower legitimately)
        if (blockMultiplier >= 1.0 && dist > SPRINT_BPT * 0.8 && player.isSprinting() && dist > 0.2) {
            d.sprintTicks++;
            if (d.sprintTicks > sprintViolations) {
                flag(player, "Full sprint while " + (d.usingType == null ? "using item" : d.usingType)
                        + " (dist=" + String.format("%.3f", dist) + " b/t, expected max="
                        + String.format("%.3f", effectiveMax) + ")", "A");
                d.sprintTicks = 0;
            }
        } else {
            d.sprintTicks = Math.max(0, d.sprintTicks - 1);
        }

        if (speedFraction > thresholdOver) {
            d.overThresholdTicks++;
            if (d.overThresholdTicks > overThresholdViolations) {
                flag(player, "Speed " + Math.round(speedFraction * 100)
                        + "% of normal while " + (d.usingType == null ? "using item" : d.usingType)
                        + " (dist=" + String.format("%.3f", dist) + " b/t)", "B");
                d.overThresholdTicks = 0;
            }
            } else if (speedFraction > speedFractionMild) {
            d.mildTicks++;
                if (d.mildTicks > mildViolations) {
                flag(player, "Speed " + Math.round(speedFraction * 100)
                        + "% while " + (d.usingType == null ? "using item" : d.usingType), "C");
                d.mildTicks = 0;
            }
        } else {
            d.overThresholdTicks = Math.max(0, d.overThresholdTicks - 1);
            d.mildTicks = Math.max(0, d.mildTicks - 1);
        }

        d.lastX = event.getTo().getX();
        d.lastZ = event.getTo().getZ();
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
    public CheckType getCheckType() { return CheckType.NOSLOWDOWN; }

    private static class SlowdownData {
        boolean using = false;
        long usingSince = 0;
        String usingType = null;
        double lastX = 0, lastZ = 0;
        int sprintTicks = 0;
        int overThresholdTicks = 0;
        int mildTicks = 0;
    }
}
