package com.kryonac.kryonAC.checks.movement;

import com.kryonac.kryonAC.KryonAC;
import com.kryonac.kryonAC.utils.KryonLogger;
import com.kryonac.kryonAC.checks.Check;
import com.kryonac.kryonAC.checks.CheckType;
import com.kryonac.kryonAC.utils.CheckUtils;
import com.kryonac.kryonAC.utils.Thresholds;
import com.kryonac.kryonAC.utils.TpsUtil;
import org.bukkit.GameMode;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.World;
import org.bukkit.block.Block;
import org.bukkit.block.BlockFace;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.block.BlockPlaceEvent;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.event.player.PlayerMoveEvent;
import org.bukkit.event.player.PlayerRespawnEvent;
import org.bukkit.event.player.PlayerTeleportEvent;
import org.bukkit.block.data.Waterlogged;

import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.EnumSet;

public class Phase implements Check, Listener {

    private final KryonAC plugin;
    private boolean enabled = true;
    private final Map<UUID, PhaseData> playerData = new ConcurrentHashMap<>();
    /** A point on the surface of a collision box (the feet on a slab top) is outside it, not inside. */
    private static final double SURFACE_EPS = 0.001;

    private double playerWidth;
    private double playerHeight;
    private double playerHeightSneak;
    private double halfWidth;

    private static final long PLACE_LAG_COMP_MS = 500;
    private final Map<Long, Long> recentBlockPlacements = new ConcurrentHashMap<>();

    private static final long VELOCITY_GRACE_MS = 1500;

    private int phaseAViolations;
    private int phaseBViolations;
    private int collisionRequiredTicks;
    private int teleportGraceTicks;
    private int respawnGraceTicks;
    private int pistonCheckRadius;
    private double pistonGraceTicks;

    private static final Set<Material> PHASE_EXCLUDED = EnumSet.of(
            Material.COBWEB,
            Material.SCAFFOLDING,
            Material.SWEET_BERRY_BUSH,
            Material.BAMBOO,
            Material.POWDER_SNOW,
            Material.BUBBLE_COLUMN,
            Material.KELP,
            Material.KELP_PLANT,
            Material.SEA_PICKLE,
            Material.TURTLE_EGG,
            Material.DRAGON_EGG,
            Material.END_ROD,
            Material.BREWING_STAND,
            Material.COMPOSTER,
            Material.DIRT_PATH,
            Material.FARMLAND
    );

    public Phase(KryonAC plugin) {
        this.plugin = plugin;
        reloadConfig();
    }

    public void reloadConfig() {
        this.playerWidth = Thresholds.get("phase", "player-width", 0.6);
        this.playerHeight = Thresholds.get("phase", "player-height", 1.8);
        this.playerHeightSneak = Thresholds.get("phase", "player-height-sneak", 1.5);
        this.halfWidth = Thresholds.get("phase", "half-width", 0.3);
        this.phaseAViolations = Thresholds.getInt("phase", "phase-a-violations", 4);
        this.phaseBViolations = Thresholds.getInt("phase", "phase-b-violations", 5);
        this.collisionRequiredTicks = Thresholds.getInt("phase", "collision-required-ticks", 3);
        this.teleportGraceTicks = Thresholds.getInt("phase", "teleport-grace-ticks", 8);
        this.respawnGraceTicks = Thresholds.getInt("phase", "respawn-grace-ticks", 5);
        this.pistonCheckRadius = Thresholds.getInt("phase", "piston-check-radius", 3);
        this.pistonGraceTicks = Thresholds.get("phase", "piston-grace-ticks", 5.0);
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
        if (player.hasPotionEffect(org.bukkit.potion.PotionEffectType.LEVITATION)) return;
        if (player.hasPotionEffect(org.bukkit.potion.PotionEffectType.SLOW_FALLING)) return;
        if (player.getPing() > 500) return;
        if (plugin.hasRecentVelocity(player.getUniqueId(), VELOCITY_GRACE_MS)) return;
        if (plugin.hasFallImmunity(player.getUniqueId())) return;
        if (com.kryonac.kryonAC.utils.ExemptionUtils.hasWindChargeNear(player)) return;
        if (CheckUtils.shouldSkipBedrock(player, "Phase")) return;

        PhaseData pd = playerData.computeIfAbsent(player.getUniqueId(), k -> new PhaseData());

        if (pd.teleportGraceTicks > 0) { pd.teleportGraceTicks--; return; }
        if (pd.respawnGraceTicks > 0) { pd.respawnGraceTicks--; return; }
        if (pd.pistonGraceTicks > 0) { pd.pistonGraceTicks--; pd.phaseAVl = Math.max(0, pd.phaseAVl - 1); pd.phaseBVl = Math.max(0, pd.phaseBVl - 1); }

        Location to = event.getTo();
        Location from = event.getFrom();
        if (to.getX() == from.getX() && to.getY() == from.getY() && to.getZ() == from.getZ()) return;

        World world = player.getWorld();
        double dist = from.toVector().distance(to.toVector());

        boolean pistonNear = isPistonNearby(player, world);
        if (pistonNear) {
            pd.pistonGraceTicks = pistonGraceTicks;
            return;
        }

        boolean playerCollision = aabbCollidesWithWorld(player, to, world);

        // Phase A: ray trace during movement
        boolean rayTraceCollision = false;
        if (dist > 0.05) {
            rayTraceCollision = rayTraceCollides(player, from, to, world);
        }

        boolean collisionThisTick = playerCollision || rayTraceCollision;

        if (collisionThisTick) {
            pd.consecutiveCollisionTicks++;
        } else {
            pd.consecutiveCollisionTicks = 0;
        }

        if (pd.consecutiveCollisionTicks < collisionRequiredTicks) {
            decayVL(pd);
            return;
        }

        // Phase A (Tier A): ray trace through solid block
        if (rayTraceCollision) {
            pd.phaseAVl++;
                if (pd.phaseAVl > phaseAViolations) {
                flag(player, "Phase A: passed through solid block ("
                        + String.format("%.2f", dist) + "m)", "A");
                pd.phaseAVl = 0;
            }
        } else {
            pd.phaseAVl = Math.max(0, pd.phaseAVl - 1);
        }

        // Phase B (Tier B): standing inside solid block
        if (playerCollision) {
            if (isRecentlyPlaced(to)) {
                pd.phaseBVl = Math.max(0, pd.phaseBVl - 1);
            } else {
                pd.phaseBVl++;
                if (pd.phaseBVl > phaseBViolations) {
                    String extra = dist > 1.0 ? " (teleport-speed dist="
                            + String.format("%.2f", dist) + "m)" : "";
                    flag(player, "Phase B: inside solid block" + extra, "B");
                    pd.phaseBVl = 0;
                }
            }
        } else {
            pd.phaseBVl = Math.max(0, pd.phaseBVl - 1);
        }
    }

    private boolean isPassable(Material mat, Block block) {
        if (PHASE_EXCLUDED.contains(mat)) return true;
        if (block.getBlockData() instanceof Waterlogged wl && wl.isWaterlogged()) return true;
        return false;
    }

    private boolean aabbCollidesWithWorld(Player player, Location loc, World world) {
        double height = player.isSneaking() ? playerHeightSneak : playerHeight;
        double px = loc.getX();
        double py = loc.getY();
        double pz = loc.getZ();

        int minBX = CheckUtils.floor(px - halfWidth + 0.01);
        int maxBX = CheckUtils.floor(px + halfWidth - 0.01);
        int minBY = CheckUtils.floor(py + 0.01);
        int maxBY = CheckUtils.floor(py + height - 0.01);
        int minBZ = CheckUtils.floor(pz - halfWidth + 0.01);
        int maxBZ = CheckUtils.floor(pz + halfWidth - 0.01);

        for (int bx = minBX; bx <= maxBX; bx++) {
            for (int by = minBY; by <= maxBY; by++) {
                for (int bz = minBZ; bz <= maxBZ; bz++) {
                    Block block = world.getBlockAt(bx, by, bz);
                    Material mat = block.getType();
                    if (!mat.isSolid()) continue;
                    if (isPassable(mat, block)) continue;

                    if (mat.isOccluding()) {
                        if (px > bx && px < bx + 1 && py > by && py < by + 1 && pz > bz && pz < bz + 1) {
                            return true;
                        }
                    } else {
                        try {
                            org.bukkit.util.VoxelShape shape = block.getCollisionShape();
                            if (shape == null) continue;
                            for (org.bukkit.util.BoundingBox box : shape.getBoundingBoxes()) {
                                double bMinX = bx + box.getMinX();
                                double bMaxX = bx + box.getMaxX();
                                double bMinY = by + box.getMinY();
                                double bMaxY = by + box.getMaxY();
                                double bMinZ = bz + box.getMinZ();
                                double bMaxZ = bz + box.getMaxZ();
                                if (px > bMinX + SURFACE_EPS && px < bMaxX - SURFACE_EPS
                                        && py > bMinY + SURFACE_EPS && py < bMaxY - SURFACE_EPS
                                        && pz > bMinZ + SURFACE_EPS && pz < bMaxZ - SURFACE_EPS) {
                                    return true;
                                }
                            }
                        } catch (Exception e) {
                        KryonLogger.staticWarn("Phase", "Exception: " + e.getMessage());
                    }
                    }
                }
            }
        }
        return false;
    }

    private boolean rayTraceCollides(Player player, Location from, Location to, World world) {
        double dx = to.getX() - from.getX();
        double dy = to.getY() - from.getY();
        double dz = to.getZ() - from.getZ();
        double dist = Math.sqrt(dx * dx + dy * dy + dz * dz);
        if (dist < 0.1) return false;

        int steps = Math.max(2, (int) Math.ceil(dist / 0.25));

        for (int i = 1; i < steps; i++) {
            double t = (double) i / steps;
            double px = from.getX() + dx * t;
            double py = from.getY() + dy * t;
            double pz = from.getZ() + dz * t;
            Location sample = new Location(world, px, py, pz);
            if (aabbCollidesWithWorld(player, sample, world)) return true;
        }
        return false;
    }

    private boolean isPistonNearby(Player player, World world) {
        Location loc = player.getLocation();
        int bx = loc.getBlockX(), by = loc.getBlockY(), bz = loc.getBlockZ();
        for (int x = bx - pistonCheckRadius; x <= bx + pistonCheckRadius; x++) {
            for (int y = by - pistonCheckRadius; y <= by + pistonCheckRadius; y++) {
                for (int z = bz - pistonCheckRadius; z <= bz + pistonCheckRadius; z++) {
                    Block block = world.getBlockAt(x, y, z);
                    Material m = block.getType();
                    if (m == Material.PISTON || m == Material.STICKY_PISTON
                            || m == Material.MOVING_PISTON || m == Material.PISTON_HEAD) {
                        return true;
                    }
                }
            }
        }
        return false;
    }

    @EventHandler
    public void onBlockPlace(BlockPlaceEvent event) {
        Block block = event.getBlock();
        long key = packBlockPos(block.getX(), block.getY(), block.getZ());
        recentBlockPlacements.put(key, System.currentTimeMillis());
        if (recentBlockPlacements.size() > 500) {
            long cutoff = System.currentTimeMillis() - PLACE_LAG_COMP_MS;
            recentBlockPlacements.values().removeIf(v -> v < cutoff);
        }
    }

    @EventHandler
    public void onTeleport(PlayerTeleportEvent event) {
        PhaseData d = playerData.get(event.getPlayer().getUniqueId());
        if (d != null) resetData(d);
    }

    @EventHandler
    public void onPlayerJoin(PlayerJoinEvent event) {
        PhaseData d = playerData.computeIfAbsent(event.getPlayer().getUniqueId(), k -> new PhaseData());
        d.respawnGraceTicks = respawnGraceTicks;
    }

    @EventHandler
    public void onPlayerRespawn(PlayerRespawnEvent event) {
        PhaseData d = playerData.computeIfAbsent(event.getPlayer().getUniqueId(), k -> new PhaseData());
        d.respawnGraceTicks = respawnGraceTicks;
    }

    private long packBlockPos(int x, int y, int z) {
        return ((long) x & 0x3FFFFFF) << 38 | ((long) y & 0xFFF) << 26 | ((long) z & 0x3FFFFFF);
    }

    private boolean isRecentlyPlaced(Location loc) {
        long cutoff = System.currentTimeMillis() - PLACE_LAG_COMP_MS;
        long key = packBlockPos(loc.getBlockX(), loc.getBlockY(), loc.getBlockZ());
        Long placed = recentBlockPlacements.get(key);
        return placed != null && placed > cutoff;
    }

    private void decayVL(PhaseData pd) {
        pd.phaseAVl = Math.max(0, pd.phaseAVl - 1);
        pd.phaseBVl = Math.max(0, pd.phaseBVl - 1);
    }

    private void resetData(PhaseData d) {
        d.phaseAVl = 0;
        d.phaseBVl = 0;
        d.consecutiveCollisionTicks = 0;
        d.teleportGraceTicks = teleportGraceTicks;
        d.pistonGraceTicks = 0;
        d.respawnGraceTicks = 0;
    }

    @Override
    public void flag(Player player, String info, String tier) {
        plugin.alertStaff(player, getCheckType().getDisplayName(), tier,
                getCheckType().getCheckKind().getDisplayName(),
                () -> CheckUtils.formatAlertInfo(plugin, player, getCheckType().getDisplayName(), info), 2);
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
    public CheckType getCheckType() { return CheckType.PHASE; }

    private static class PhaseData {
        int phaseAVl = 0;
        int phaseBVl = 0;
        int consecutiveCollisionTicks = 0;
        int teleportGraceTicks = 0;
        double pistonGraceTicks = 0;
        int respawnGraceTicks = 0;
    }
}
