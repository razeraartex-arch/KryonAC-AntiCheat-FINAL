package com.kryonac.kryonAC.utils;

import com.kryonac.kryonAC.utils.Thresholds;

import com.kryonac.kryonAC.KryonAC;
import com.kryonac.kryonAC.checks.CheckType;
import com.kryonac.kryonAC.data.PlayerData;
import com.kryonac.kryonAC.data.PlayerDataManager;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.World;
import org.bukkit.block.Block;
import org.bukkit.block.BlockFace;
import org.bukkit.entity.LivingEntity;
import org.bukkit.entity.Player;
import org.bukkit.potion.PotionEffectType;
import org.bukkit.util.BoundingBox;
import org.bukkit.util.Vector;

import java.util.Collection;
import java.util.UUID;

public final class CheckUtils {

    private CheckUtils() {}

    public static final double GRAVITY = 0.08;
    public static final double VERTICAL_DRAG = 0.98;
    public static final double AIR_DRAG = 0.98;
    public static final double GROUND_FRICTION = 0.91;
    public static final double JUMP_VELOCITY = 0.42;
    public static final double TERMINAL_VELOCITY = -3.92;

    public static final double PLAYER_WIDTH = 0.6;
    public static final double PLAYER_HEIGHT = 1.8;
    public static final double PLAYER_HALF_WIDTH = PLAYER_WIDTH / 2.0;

    public static double[] calculateAngle(Location from, Location to) {
        if (from == null || to == null) return new double[]{0, 0};
        double dx = to.getX() - from.getX();
        double dy = to.getY() - from.getY();
        double dz = to.getZ() - from.getZ();
        double horizontalDistance = Math.sqrt(dx * dx + dz * dz);
        double yaw = Math.toDegrees(Math.atan2(-dx, dz));
        double pitch = Math.toDegrees(Math.atan2(-dy, horizontalDistance));
        return new double[]{yaw, pitch};
    }

    public static double[] calculateAngleToEntity(Location from, Location to, double targetHeight) {
        if (from == null || to == null) return new double[]{0, 0};
        double dx = to.getX() - from.getX();
        double dy = (to.getY() + targetHeight) - (from.getY() + 1.62);
        double dz = to.getZ() - from.getZ();
        double horizontalDistance = Math.sqrt(dx * dx + dz * dz);
        double yaw = Math.toDegrees(Math.atan2(-dx, dz));
        double pitch = Math.toDegrees(Math.atan2(-dy, horizontalDistance));
        return new double[]{yaw, pitch};
    }

    public static float getYawToTarget(Player player, LivingEntity target) {
        double dx = target.getX() - player.getX();
        double dz = target.getZ() - player.getZ();
        return (float) Math.toDegrees(Math.atan2(-dx, dz));
    }

    public static float getPitchToTarget(Player player, LivingEntity target) {
        double dx = target.getX() - player.getX();
        double dz = target.getZ() - player.getZ();
        double dy = (target.getY() + target.getEyeHeight()) - (player.getY() + player.getEyeHeight());
        double horizontalDistance = Math.sqrt(dx * dx + dz * dz);
        return (float) -Math.toDegrees(Math.atan2(dy, horizontalDistance));
    }

    public static float getAngleDifference(float a, float b) {
        float diff = Math.abs(a - b) % 360;
        return diff > 180 ? 360 - diff : diff;
    }

    public static double normalizeAngle(float angle) {
        double a = angle;
        while (a > 180) a -= 360;
        while (a < -180) a += 360;
        return a;
    }

    public static double normalizeAngleAbs(float angle) {
        return Math.abs(normalizeAngle(angle));
    }

    public static double wrapDegrees(double angle) {
        angle %= 360.0;
        if (angle >= 180.0) angle -= 360.0;
        if (angle < -180.0) angle += 360.0;
        return angle;
    }

    /**
     * Greatest Common Divisor detection for rotation deltas.
     * Real human input has continuously varying rotations with no clean GCD.
     * Aim-assist / aim-bot modules produce rotations that are quantized (multiples of 0.1°, 0.05° etc).
     */
    public static double computeGcd(double a, double b) {
        if (b < 0.0001) return a;
        return computeGcd(b, a - Math.floor(a / b) * b);
    }

    public static double gcdOfDeltas(Collection<Double> values) {
        if (values == null || values.size() < 4) return 0.0;
        double gcd = 0.0;
        int n = 0;
        Double prev = null;
        for (Double v : values) {
            if (prev != null) {
                double delta = Math.abs(v - prev);
                if (delta > 0.0001) {
                    if (gcd == 0.0) gcd = delta;
                    else gcd = computeGcd(gcd, delta);
                    n++;
                }
            }
            prev = v;
            if (n > 50) break;
        }
        return gcd;
    }

    public static double gcdOfFloats(float[] values) {
        if (values == null || values.length < 4) return 0.0;
        double gcd = 0.0;
        int n = 0;
        Float prev = null;
        for (float v : values) {
            if (prev != null) {
                double delta = Math.abs(v - prev);
                if (delta > 0.0001) {
                    if (gcd == 0.0) gcd = delta;
                    else gcd = computeGcd(gcd, delta);
                    n++;
                }
            }
            prev = v;
            if (n > 50) break;
        }
        return gcd;
    }

    public static double gcdFromAngles(double yaw1, double pitch1, double yaw2, double pitch2) {
        double dy = Math.abs(yaw2 - yaw1);
        double dp = Math.abs(pitch2 - pitch1);
        double gcdY = computeGcd(dy, dp);
        if (gcdY > 0 && dy > 0) gcdY = computeGcd(gcdY, dy);
        return gcdY;
    }

    public static double mean(Collection<? extends Number> values) {
        if (values == null || values.isEmpty()) return 0.0;
        double sum = 0.0;
        for (Number v : values) sum += v.doubleValue();
        return sum / values.size();
    }

    public static double stdDev(Collection<? extends Number> values, double mean) {
        if (values == null || values.size() < 2) return 0.0;
        double sum = 0.0;
        for (Number v : values) {
            double d = v.doubleValue() - mean;
            sum += d * d;
        }
        return Math.sqrt(sum / values.size());
    }

    public static double stdDev(Collection<? extends Number> values) {
        return stdDev(values, mean(values));
    }

    public static double variance(double[] values) {
        if (values == null || values.length < 2) return 0.0;
        double m = 0.0;
        for (double v : values) m += v;
        m /= values.length;
        double sum = 0.0;
        for (double v : values) {
            double d = v - m;
            sum += d * d;
        }
        return sum / values.length;
    }

    public static double stdDev(double[] values) {
        return Math.sqrt(variance(values));
    }

    public static double clamp(double value, double min, double max) {
        return Math.max(min, Math.min(max, value));
    }

    public static double clamp(int value, int min, int max) {
        return Math.max(min, Math.min(max, value));
    }

    public static double getLagCompensatedReach(Player player, int ping) {
        // reach = base + (ping / 1000 * max_velocity)
        // base default: 3.5, max_velocity approx 0.6 blocks/tick * 20 = 12 blocks/sec
        return 3.5 + (ping / 1000.0 * 12.0);
    }

    public static double getLagCompensatedUseTime(int ping) {
        // expected_time - (ping/2)
        return - (ping / 2000.0);
    }

    public static double decayBuffer(int current) {
        return Math.max(0, current - 1);
    }

    /**
     * Computes effective max speed for a player based on movement context.
     * Returns a base value in blocks per tick.
     */
    public static double getBaseMaxBlocksPerTick(Player player) {
        double base;
        if (player.isInWater() || player.isInLava()) {
            base = player.isSprinting() ? 0.213 : 0.133;
        } else if (player.isSneaking()) {
            base = 0.065;
        } else if (player.isSprinting()) {
            base = 0.287;
        } else {
            base = 0.221;
        }

        if (player.hasPotionEffect(PotionEffectType.SPEED)) {
            int level = player.getPotionEffect(PotionEffectType.SPEED).getAmplifier() + 1;
            base *= (1.0 + (level * 0.2));
        }
        if (player.hasPotionEffect(PotionEffectType.JUMP_BOOST)) {
            int level = player.getPotionEffect(PotionEffectType.JUMP_BOOST).getAmplifier() + 1;
            base += level * 0.02;
        }
        if (player.isInWater() && player.hasPotionEffect(PotionEffectType.DOLPHINS_GRACE)) {
            base *= 1.7;
        }
        return base;
    }

    public static double diagonalMultiplier() {
        return Math.sqrt(2.0);
    }

    public static double distance3D(Location a, Location b) {
        if (a == null || b == null) return 0.0;
        double dx = a.getX() - b.getX();
        double dy = a.getY() - b.getY();
        double dz = a.getZ() - b.getZ();
        return Math.sqrt(dx * dx + dy * dy + dz * dz);
    }

    public static double distance2D(Location a, Location b) {
        if (a == null || b == null) return 0.0;
        double dx = a.getX() - b.getX();
        double dz = a.getZ() - b.getZ();
        return Math.sqrt(dx * dx + dz * dz);
    }

    public static double horizontalDistance(Location a, Location b) {
        return distance2D(a, b);
    }

    /**
     * Check if a position would collide with a solid block at the player's hitbox.
     * Used by phase checks and other movement checks.
     */
    public static boolean aabbCollidesWithSolid(Location loc, World world) {
        double minX = loc.getX() - PLAYER_HALF_WIDTH;
        double maxX = loc.getX() + PLAYER_HALF_WIDTH;
        double minY = loc.getY();
        double maxY = loc.getY() + PLAYER_HEIGHT;
        double minZ = loc.getZ() - PLAYER_HALF_WIDTH;
        double maxZ = loc.getZ() + PLAYER_HALF_WIDTH;

        int minBX = floor(minX + 0.01);
        int maxBX = floor(maxX - 0.01);
        int minBY = floor(minY + 0.01);
        int maxBY = floor(maxY - 0.01);
        int minBZ = floor(minZ + 0.01);
        int maxBZ = floor(maxZ - 0.01);

        for (int bx = minBX; bx <= maxBX; bx++) {
            for (int by = minBY; by <= maxBY; by++) {
                for (int bz = minBZ; bz <= maxBZ; bz++) {
                    Block block = world.getBlockAt(bx, by, bz);
                    if (isSolid(block.getType())) return true;
                }
            }
        }
        return false;
    }

    public static int floor(double value) {
        int i = (int) value;
        return value < i ? i - 1 : i;
    }

    public static boolean isSolid(Material m) {
        if (m == null) return false;
        if (m == Material.AIR || m == Material.CAVE_AIR || m == Material.VOID_AIR) return false;
        if (m == Material.WATER || m == Material.LAVA) return false;
        String name = m.name();
        if (name.endsWith("_STAIRS") || name.endsWith("_SLAB")) return false;
        if (name.endsWith("_FENCE") || name.endsWith("_WALL")) return false;
        if (name.endsWith("_CARPET") || name.endsWith("_FENCE_GATE")) return false;
        if (name.endsWith("_DOOR") || name.endsWith("_TRAPDOOR")) return false;
        if (name.endsWith("_SIGN") || name.endsWith("_HANGING_SIGN")) return false;
        if (name.endsWith("_PRESSURE_PLATE") || name.endsWith("_BUTTON")) return false;
        if (name.contains("TORCH") || name.contains("RAIL") || name.contains("SAPLING")
                || name.contains("MUSHROOM") || name.contains("FUNGUS")) return false;
        if (m == Material.SNOW || m == Material.SNOW_BLOCK) return false;
        if (m == Material.POWDER_SNOW || m == Material.COBWEB) return false;
        if (m == Material.REDSTONE_WIRE || m == Material.TRIPWIRE) return false;
        if (m == Material.STRING || m == Material.LIGHTNING_ROD) return false;
        if (m == Material.LIGHT || m == Material.SOUL_TORCH) return false;
        if (m == Material.FIRE || m == Material.SOUL_FIRE) return false;
        if (m == Material.LADDER || m == Material.VINE || m == Material.SCAFFOLDING) return false;
        if (m == Material.FARMLAND || m == Material.DIRT_PATH) return false;
        if (name.endsWith("_HEAD") || name.endsWith("_SKULL")) return false;
        if (m == Material.END_ROD || name.equals("CHAIN")) return false;
        if (m == Material.BREWING_STAND || m == Material.CAULDRON || m == Material.BEACON) return false;
        if (m == Material.FLOWER_POT || m == Material.DECORATED_POT) return false;
        if (m == Material.END_PORTAL_FRAME || m == Material.DRAGON_EGG) return false;
        if (m == Material.ANVIL || m == Material.CHIPPED_ANVIL || m == Material.DAMAGED_ANVIL) return false;
        if (m == Material.GRINDSTONE || m == Material.STONECUTTER) return false;
        if (m == Material.LECTERN || m == Material.BELL) return false;
        if (name.contains("CARPET")) return false;
        if (name.contains("_WALL_SIGN")) return false;
        if (name.contains("_BANNER")) return false;
        if (m.name().contains("CORAL") && !m.name().contains("BLOCK")) return false;
        return m.isSolid();
    }

    public static boolean isOnGroundLike(Player player) {
        Block below = player.getLocation().getBlock().getRelative(BlockFace.DOWN);
        Material at = player.getLocation().getBlock().getType();
        if (isSolid(below.getType()) || isSolid(at)) return true;
        String bn = below.getType().name();
        String an = at.name();
        if (bn.endsWith("_SLAB") || bn.endsWith("_STAIRS") || bn.endsWith("_CARPET")
                || bn.endsWith("_FENCE") || bn.endsWith("_WALL")) return true;
        if (an.endsWith("_SLAB") || an.endsWith("_STAIRS") || an.endsWith("_CARPET")) return true;
        return false;
    }

    /**
     * A combined exclusion check that adds check-specific reasons on top of
     * the base ExemptionUtils. Returns true if player should be skipped.
     */
    public static boolean shouldSkipPlayer(Player player, PlayerDataManager manager, String group) {
        if (player == null || !player.isOnline()) return true;
        if (player.hasPermission("kryonac.bypass")) return true;
        KryonAC plugin = KryonAC.getInstance();
        if (plugin.getConfigManager().isBypassAll(player.getName())) return true;
        if (plugin.getConfigManager().isBypassCheck(player.getName(), group)) return true;
        switch (player.getGameMode()) {
            case CREATIVE:
            case SPECTATOR:
                return true;
        }
        if (player.isFlying() || player.isGliding()) return true;
        if (player.isDead() || player.isSleeping()) return true;
        if (player.isInsideVehicle()) return true;

        int ping = player.getPing();
        int pingLimit = group.equals("COMBAT") ? 400 : 500;
        if (ping > pingLimit) return true;

        if (TpsUtil.isCriticalTps()) return true;

        if (group.equals("MOVEMENT")) {
            if (player.hasPotionEffect(PotionEffectType.LEVITATION)) return true;
            if (player.hasPotionEffect(PotionEffectType.SLOW_FALLING)) return true;
        }

        PlayerData data = manager != null ? manager.get(player) : null;
        if (data != null) {
            if (group.equals("MOVEMENT") && data.recentlyTeleported()) return true;
        }
        return false;
    }

    public static boolean shouldSkipCombat(Player player) {
        if (player == null || !player.isOnline()) return true;
        if (player.hasPermission("kryonac.bypass")) return true;
        KryonAC plugin = KryonAC.getInstance();
        if (plugin.getConfigManager().isBypassAll(player.getName())) return true;
        if (plugin.getConfigManager().isBypassCheck(player.getName(), "COMBAT")) return true;
        if (player.getGameMode() == org.bukkit.GameMode.CREATIVE
                || player.getGameMode() == org.bukkit.GameMode.SPECTATOR) return true;
        if (player.isFlying() || player.isGliding()) return true;
        if (player.getPing() > 400) return true;
        if (TpsUtil.isCriticalTps()) return true;
        if (player.isDead() || player.isSleeping()) return true;
        if (player.isInsideVehicle()) return true;
        return false;
    }

    public static boolean shouldSkipWorld(Player player) {
        if (player == null || !player.isOnline()) return true;
        if (player.hasPermission("kryonac.bypass")) return true;
        KryonAC plugin = KryonAC.getInstance();
        if (plugin.getConfigManager().isBypassAll(player.getName())) return true;
        if (plugin.getConfigManager().isBypassCheck(player.getName(), "WORLD")) return true;
        if (player.getGameMode() == org.bukkit.GameMode.CREATIVE
                || player.getGameMode() == org.bukkit.GameMode.SPECTATOR) return true;
        if (TpsUtil.isCriticalTps()) return true;
        return false;
    }

    /**
     * Rewind a bounding box by player position at rewindMs ago.
     * Falls back to current position if rewind not available.
     */
    public static BoundingBox getRewoundHitbox(LagCompensation lagComp, Player target, long rewindMs) {
        if (lagComp == null || rewindMs <= 0) return target.getBoundingBox();
        return lagComp.getRewoundHitbox(target, rewindMs);
    }

    private static Boolean bedwarsPluginsCached = null;
    private static final String[] BEDWARS_PLUGIN_NAMES = {
            "BedWars1058", "BedWars", "ScreamingBedWars", "BedwarsReloded",
            "jumpering", "BedWarsProxy", "PikaBedWars", "SuperiorBedwars",
            "FashionBedWars", "Taboo", "CrazyBedWars", "XBedwars"
    };

    public static String formatAlertInfo(KryonAC plugin, Player target, String checkName, String detail) {
        int ping = target.getPing();
        double tps = TpsUtil.getTps();
        String worldName = target.getWorld().getName().toLowerCase();
        String bedwarsHint = buildBedwarsHint(worldName);
        return detail + " | ping=" + ping + "ms tps=" + String.format("%.1f", tps)
                + " pos=(" + String.format("%.2f", target.getLocation().getX()) + ","
                + String.format("%.1f", target.getLocation().getY()) + ","
                + String.format("%.2f", target.getLocation().getZ()) + ")" + bedwarsHint;
    }

    private static String buildBedwarsHint(String worldName) {
        if (bedwarsPluginsCached == null) {
            bedwarsPluginsCached = false;
            for (org.bukkit.plugin.Plugin p : org.bukkit.Bukkit.getPluginManager().getPlugins()) {
                String name = p.getName().toLowerCase();
                for (String bw : BEDWARS_PLUGIN_NAMES) {
                    if (name.contains(bw.toLowerCase())) {
                        bedwarsPluginsCached = true;
                        break;
                    }
                }
                if (bedwarsPluginsCached) break;
            }
        }

        boolean worldMatch = worldName.contains("bedwar") || worldName.contains("bed_wars")
                || worldName.contains("bw") || worldName.contains("arena");
        String mapName = extractMapName(worldName);

        if (bedwarsPluginsCached && worldMatch) {
            return " | Bedwars" + (mapName.isEmpty() ? "" : " (" + mapName + ")");
        } else if (bedwarsPluginsCached || worldMatch) {
            return " | Possible Bedwars" + (mapName.isEmpty() ? "" : " (" + mapName + ")");
        }
        return "";
    }

    private static String extractMapName(String worldName) {
        String cleaned = worldName
                .replaceAll("(?i)(bedwar|bed_wars|bw[\\-_]?|arena[\\-_]?|game[\\-_]?|lobby[\\-_]?|world[\\-_]?)", "")
                .replaceAll("[\\-_]", " ")
                .replaceAll("\\d+$", "")
                .trim();
        if (cleaned.length() > 20) cleaned = cleaned.substring(0, 20).trim();
        if (cleaned.length() < 2) return "";
        return cleaned.substring(0, 1).toUpperCase() + cleaned.substring(1);
    }

    /**
     * Track VL using internal AlertManager and decay it per tick.
     * Returns true if a flag was already triggered this tick (to suppress duplicates).
     */
    public static double trackAndReturnVL(KryonAC plugin, Player player, CheckType type, double amount) {
        return plugin.addVL(player, type.getDisplayName(), amount);
    }

    public static Vector vectorFromYawPitch(float yaw, float pitch) {
        double radYaw = Math.toRadians(yaw);
        double radPitch = Math.toRadians(pitch);
        double xz = Math.cos(radPitch);
        return new Vector(-xz * Math.sin(radYaw), -Math.sin(radPitch), xz * Math.cos(radYaw));
    }

    public static double angleDelta(float a, float b) {
        double diff = a - b;
        while (diff > 180) diff -= 360;
        while (diff < -180) diff += 360;
        return diff;
    }

    public static float smallestAngleDelta(float a, float b) {
        return (float) Math.abs(angleDelta(a, b));
    }

    public static boolean isOnClimbable(Player player) {
        Location loc = player.getLocation();
        Material at = loc.getBlock().getType();
        Material below = loc.getBlock().getRelative(BlockFace.DOWN).getType();
        return isClimbableMaterial(at) || isClimbableMaterial(below);
    }

    public static boolean isClimbableMaterial(Material m) {
        if (m == null) return false;
        String n = m.name();
        if (n.contains("LADDER") || n.contains("VINE")) return true;
        if (m == Material.SCAFFOLDING) return true;
        if (m == Material.TWISTING_VINES || m == Material.TWISTING_VINES_PLANT) return true;
        if (m == Material.WEEPING_VINES || m == Material.WEEPING_VINES_PLANT) return true;
        if (m == Material.CAVE_VINES || m == Material.CAVE_VINES_PLANT) return true;
        return false;
    }

    public static boolean isInLiquid(Player player) {
        Location loc = player.getLocation();
        Material at = loc.getBlock().getType();
        Material below = loc.getBlock().getRelative(BlockFace.DOWN).getType();
        if (at == Material.WATER || at == Material.LAVA || at == Material.BUBBLE_COLUMN) return true;
        if (below == Material.WATER || below == Material.LAVA || below == Material.BUBBLE_COLUMN) return true;
        return player.isInWater() || player.isInLava();
    }

    public static boolean shouldSkipBedrock(Player player, String checkName) {
        if (player == null) return false;
        return BedrockBypassManager.shouldBypass(checkName, player);
    }

    public static boolean shouldSkipBedrock(PlayerData data, String checkName) {
        if (data == null) return false;
        return BedrockBypassManager.shouldBypass(checkName, data.uuid);
    }

    /**
     * Get the threshold multiplier for a Bedrock player.
     * Returns the configured multiplier (e.g. 1.15 for 15% more lenient)
     * or 1.0 if the player is not Bedrock or bypass is disabled.
     */
    public static double getBedrockMultiplier(Player player, String checkName) {
        if (player == null || !BedrockBypassManager.isEnabled()) return 1.0;
        if (!GeyserUtils.isBedrockPlayer(player)) return 1.0;
        return BedrockBypassManager.getMultiplierForCheck(checkName);
    }

    /**
     * Get the threshold multiplier for a Bedrock player (by UUID).
     */
    public static double getBedrockMultiplier(UUID uuid, String checkName) {
        if (uuid == null || !BedrockBypassManager.isEnabled()) return 1.0;
        if (!GeyserUtils.isBedrockPlayer(uuid)) return 1.0;
        return BedrockBypassManager.getMultiplierForCheck(checkName);
    }
}
