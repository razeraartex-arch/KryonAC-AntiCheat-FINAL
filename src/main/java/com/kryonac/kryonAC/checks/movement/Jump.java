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

public class Jump implements Check, Listener {

    private final KryonAC plugin;
    private boolean enabled = true;
    private final Map<UUID, JumpData> playerData = new ConcurrentHashMap<>();

    private static final Set<Material> LAUNCH_BLOCKS = EnumSet.of(
            Material.SLIME_BLOCK, Material.HONEY_BLOCK
    );

    private static final Set<Material> FLUID_LIKE = EnumSet.of(
            Material.WATER, Material.LAVA, Material.BUBBLE_COLUMN
    );

    private static final double[] MAX_HEIGHTS = new double[5];
    static {
        for (int i = 0; i < 5; i++) {
            double v = 0.42 + 0.1 * i;
            double h = 0;
            while (v > 0) {
                h += v;
                v = (v - CheckUtils.GRAVITY) * CheckUtils.VERTICAL_DRAG;
            }
            MAX_HEIGHTS[i] = h;
        }
    }

    private int gcdViolations;
    private int yHistorySize;
    private double yGcdMin;
    private double heightTolerance;

    public Jump(KryonAC plugin) {
        this.plugin = plugin;
        reloadConfig();
    }

    @Override
    public void reloadConfig() {
        this.gcdViolations = Thresholds.getInt("jump", "gcd-violations", 20);
        this.yHistorySize = Thresholds.getInt("jump", "y-history-size", 30);
        this.yGcdMin = Thresholds.get("jump", "y-gcd-min", 0.001);
        this.heightTolerance = Thresholds.get("jump", "height-tolerance", 0.55);
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void onPlayerMove(PlayerMoveEvent event) {
        if (!enabled) return;
        if (TpsUtil.isCriticalTps()) return;

        Player player = event.getPlayer();
        if (CheckUtils.shouldSkipPlayer(player, plugin.getPlayerDataManager(), "MOVEMENT")) return;
        if (CheckUtils.shouldSkipBedrock(player, "Jump")) return;
        if (ExemptionUtils.hasWindChargeNear(player)) return;

        PlayerData data = plugin.getPlayerDataManager().get(player);
        JumpData jd = playerData.computeIfAbsent(player.getUniqueId(), k -> new JumpData());

        try {
            double x = event.getTo().getX();
            double y = event.getTo().getY();
            double z = event.getTo().getZ();
            double deltaY = y - jd.lastY;
            boolean onGround = player.isOnGround();

            if (!jd.initialized) {
                jd.lastY = y;
                jd.lastOnGround = onGround;
                jd.airStartY = y;
                jd.airPeakY = y;
                jd.airTicks = 0;
                jd.initialized = true;
                return;
            }

            // Liquid resets tracking
            if (CheckUtils.isInLiquid(player)) {
                jd.airStartY = y;
                jd.airPeakY = y;
                jd.airTicks = 0;
                jd.velocityAppliedThisJump = false;
                jd.lastY = y; jd.lastOnGround = onGround;
                return;
            }

            // What the prediction engine has seen of this player's rise since it was last asked. The check
            // sees one move per server tick even when the client sent several, so a landing and the next jump
            // (pillaring up, holding jump) can fall between two of its moves; the engine sees every packet.
            if (plugin.getMovementPredictionService() != null) {
                long excess = plugin.getMovementPredictionService().upwardExcessCount(player.getUniqueId());
                if (excess != jd.lastExcessCount) {
                    jd.lastExcessCount = excess;
                    jd.sawExcess = true;
                }
            }

            // === LEFT GROUND ===
            if (!onGround && jd.lastOnGround) {
                Block feetBlock = event.getFrom().getBlock();
                jd.sawExcess = false;
                double slabOffset = ExemptionUtils.getBlockYOffset(feetBlock);
                jd.airStartY = event.getFrom().getY() - slabOffset;
                jd.airPeakY = event.getFrom().getY() - slabOffset;
                jd.airTicks = 0;
                jd.velocityAppliedThisJump = false;

                Block belowBlock = player.getLocation().getBlock().getRelative(BlockFace.DOWN);
                if (LAUNCH_BLOCKS.contains(belowBlock.getType())) {
                    jd.skipThisAirPhase = true;
                } else {
                    jd.skipThisAirPhase = false;
                }
            }

            // === IN AIR ===
            if (!onGround) {
                jd.airTicks++;
                if (y > jd.airPeakY) jd.airPeakY = y;
                
                // Exception: Scaffolding or Honey blocks may cause different jump heights
                Block feetBlock = player.getLocation().getBlock();
                if (feetBlock.getType() == Material.SCAFFOLDING || feetBlock.getType() == Material.HONEY_BLOCK) {
                    jd.skipThisAirPhase = true;
                }

                if (data.recentlyVelocitized() && data.velocityY > 0) {
                    jd.velocityAppliedThisJump = true;
                }

                if (jd.airTicks > 3 && !jd.skipThisAirPhase && !data.recentlyTeleported()
                        && !plugin.hasRecentVelocity(player.getUniqueId(), 2000)) {
                    double height = jd.airPeakY - jd.airStartY;
                    double maxAllowed = getMaxAllowed(data, jd);
                    if (height > maxAllowed && engineSawOvershoot(jd)) {
                        flag(player, "Jump height " + String.format("%.2f", height)
                                + "m (max " + String.format("%.2f", maxAllowed) + "m, air=" + jd.airTicks
                                + "t, velApplied=" + jd.velocityAppliedThisJump + ")", "A");
                        jd.airStartY = y;
                        jd.airPeakY = y;
                    }
                }
            }

            // === LANDING ===
            if (onGround && !jd.lastOnGround) {
                if (!jd.skipThisAirPhase && !plugin.hasRecentVelocity(player.getUniqueId(), 2000)) {
                    double height = jd.airPeakY - jd.airStartY;
                    double maxAllowed = getMaxAllowed(data, jd);
                    if (height > maxAllowed && engineSawOvershoot(jd)) {
                        flag(player, "Jump height " + String.format("%.2f", height)
                                + "m (max " + String.format("%.2f", maxAllowed) + "m on landing)", "A");
                    }
                }
                jd.sawExcess = false;
                double slabOffset = ExemptionUtils.getBlockYOffset(player.getLocation().getBlock());
                jd.airStartY = y - slabOffset;
                jd.airPeakY = y - slabOffset;
                jd.airTicks = 0;
                jd.velocityAppliedThisJump = false;
                jd.skipThisAirPhase = false;
            }

            // Y GCD detection (auto-jump with exact Y trajectory)
            jd.yHistory.add(deltaY);
            if (jd.yHistory.size() > yHistorySize) jd.yHistory.removeFirst();
            if (jd.yHistory.size() >= 20) {
                double gcd = CheckUtils.gcdOfDeltas(jd.yHistory);
                if (gcd > 0.005 && gcd < 0.01) {
                    jd.gcdViolations++;
                    if (jd.gcdViolations > gcdViolations) {
                        flag(player, "Y-delta GCD anomaly (gcd=" + String.format("%.5f", gcd)
                                + " - exact jump trajectory)", "A");
                        jd.gcdViolations = 0;
                    }
                } else {
                    jd.gcdViolations = Math.max(0, jd.gcdViolations - 1);
                }
            }

            jd.lastY = y;
            jd.lastOnGround = onGround;

        } catch (Exception e) {
            plugin.getLogger().warning("[KryonAC] Jump error for " + player.getName() + ": " + e.getMessage());
        }
    }

    /** A jump higher than the cap is only a hack when the engine saw the rise leave vanilla physics. */
    private boolean engineSawOvershoot(JumpData jd) {
        return plugin.getMovementPredictionService() == null || jd.sawExcess;
    }

    private double getMaxAllowed(PlayerData data, JumpData jd) {
        int level = Math.min(data.jumpBoostLevel, MAX_HEIGHTS.length - 1);
        double max = MAX_HEIGHTS[level] + heightTolerance;
        if (jd.velocityAppliedThisJump && data.velocityY > 0) {
            double v = data.velocityY;
            while (v > 0) {
                max += v;
                v = (v - CheckUtils.GRAVITY) * CheckUtils.VERTICAL_DRAG;
            }
        }
        return max;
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
    public void onTeleport(PlayerTeleportEvent event) {
        JumpData data = playerData.get(event.getPlayer().getUniqueId());
        if (data != null) {
            data.initialized = false;
            data.airTicks = 0;
            data.skipThisAirPhase = false;
            data.velocityAppliedThisJump = false;
            data.gcdViolations = 0;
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
    public CheckType getCheckType() { return CheckType.JUMP; }

    private static class JumpData {
        boolean initialized = false;
        double lastY = 0;
        boolean lastOnGround = false;
        double airStartY = 0;
        double airPeakY = 0;
        int airTicks = 0;
        boolean velocityAppliedThisJump = false;
        boolean skipThisAirPhase = false;
        int gcdViolations = 0;
        boolean sawExcess = false;
        long lastExcessCount = 0;
        Deque<Double> yHistory = new ArrayDeque<>();
    }
}
