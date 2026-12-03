package com.kryonac.kryonAC.utils;

import com.kryonac.kryonAC.KryonAC;
import com.kryonac.kryonAC.data.PlayerData;
import org.bukkit.Bukkit;
import org.bukkit.entity.Player;

import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

public class GeyserUtils {

    private static final Set<UUID> bedrockPlayers = ConcurrentHashMap.newKeySet();
    private static final Map<UUID, String> bedrockPlatforms = new ConcurrentHashMap<>();

    public static boolean isBedrockPlayer(Player player) {
        return bedrockPlayers.contains(player.getUniqueId());
    }

    public static boolean isBedrockPlayer(UUID uuid) {
        return bedrockPlayers.contains(uuid);
    }

    public static boolean isBedrockPlayer(PlayerData data) {
        return data != null && bedrockPlayers.contains(data.uuid);
    }

    public static void registerBedrockPlayer(Player player) {
        bedrockPlayers.add(player.getUniqueId());
    }

    public static void registerBedrockPlayer(UUID uuid) {
        bedrockPlayers.add(uuid);
    }

    public static void unregisterBedrockPlayer(Player player) {
        bedrockPlayers.remove(player.getUniqueId());
    }

    public static void unregisterBedrockPlayer(UUID uuid) {
        bedrockPlayers.remove(uuid);
    }

    public static void setBedrockPlatform(UUID uuid, String platform) {
        bedrockPlatforms.put(uuid, platform);
    }

    public static String getBedrockPlatform(UUID uuid) {
        return bedrockPlatforms.get(uuid);
    }

    public static String getBedrockPlatform(Player player) {
        return bedrockPlatforms.get(player.getUniqueId());
    }

    public static void removeBedrockPlatform(UUID uuid) {
        bedrockPlatforms.remove(uuid);
    }

    /**
     * Check if a player is using Bedrock via Floodgate API.
     * Uses reflection since Floodgate is provided on the server.
     */
    public static boolean detectBedrockPlayer(Player player) {
        UUID uuid = player.getUniqueId();

        // Check if already registered
        if (bedrockPlayers.contains(uuid)) {
            KryonAC.getInstance().getLogger().info("[KryonAC-Bedrock] " + player.getName() + " already registered as Bedrock");
            return true;
        }

        KryonAC.getInstance().getLogger().info("[KryonAC-Bedrock] Checking " + player.getName() + " UUID=" + uuid);

        // Try Floodgate API via reflection (v1 path)
        try {
            KryonAC.getInstance().getLogger().info("[KryonAC-Bedrock] Trying Floodgate v1 API...");
            Class<?> floodgateApi = Class.forName("org.geysermc.floodgate.api.FloodgateApi");
            KryonAC.getInstance().getLogger().info("[KryonAC-Bedrock] Found class: " + floodgateApi.getName());
            java.lang.reflect.Method getInstance = floodgateApi.getMethod("getInstance");
            Object instance = getInstance.invoke(null);
            KryonAC.getInstance().getLogger().info("[KryonAC-Bedrock] Got FloodgateApi instance: " + instance);
            java.lang.reflect.Method isFloodgatePlayer = instance.getClass().getMethod("isFloodgatePlayer", UUID.class);
            boolean isFloodgate = (boolean) isFloodgatePlayer.invoke(instance, uuid);
            KryonAC.getInstance().getLogger().info("[KryonAC-Bedrock] isFloodgatePlayer(" + uuid + ") = " + isFloodgate);
            if (isFloodgate) {
                Object fp = instance.getClass().getMethod("getPlayer", UUID.class).invoke(instance, uuid);
                registerBedrockPlayer(uuid);

                if (fp != null) {
                    java.lang.reflect.Method getDeviceOs = fp.getClass().getMethod("getDeviceOs");
                    Object os = getDeviceOs.invoke(fp);
                    if (os != null) {
                        setBedrockPlatform(uuid, os.toString());
                    }
                }

                KryonAC.getInstance().getLogger().info("[KryonAC] Detected Bedrock player (Floodgate API): " + player.getName() + " platform=" + (fp != null ? getDeviceOsName(fp) : "unknown"));
                return true;
            }
        } catch (ClassNotFoundException e) {
            KryonAC.getInstance().getLogger().info("[KryonAC-Bedrock] Floodgate v1 API class not found: " + e.getMessage());
        } catch (NoSuchMethodException e) {
            KryonAC.getInstance().getLogger().warning("[KryonAC-Bedrock] Floodgate v1 method not found: " + e.getMessage());
        } catch (Exception e) {
            KryonAC.getInstance().getLogger().warning("[KryonAC-Bedrock] Floodgate v1 API check failed: " + e.getClass().getSimpleName() + ": " + e.getMessage());
        }

        // Try Floodgate v2 API path
        try {
            KryonAC.getInstance().getLogger().info("[KryonAC-Bedrock] Trying Floodgate v2 API...");
            Class<?> floodgateApi = Class.forName("org.geysermc.floodgate.FloodgateApi");
            KryonAC.getInstance().getLogger().info("[KryonAC-Bedrock] Found class: " + floodgateApi.getName());
            java.lang.reflect.Method getInstance = floodgateApi.getMethod("getInstance");
            Object instance = getInstance.invoke(null);
            KryonAC.getInstance().getLogger().info("[KryonAC-Bedrock] Got FloodgateApi v2 instance: " + instance);
            java.lang.reflect.Method isFloodgatePlayer = instance.getClass().getMethod("isFloodgatePlayer", UUID.class);
            boolean isFloodgate = (boolean) isFloodgatePlayer.invoke(instance, uuid);
            KryonAC.getInstance().getLogger().info("[KryonAC-Bedrock] v2 isFloodgatePlayer(" + uuid + ") = " + isFloodgate);
            if (isFloodgate) {
                Object fp = instance.getClass().getMethod("getPlayer", UUID.class).invoke(instance, uuid);
                registerBedrockPlayer(uuid);

                if (fp != null) {
                    java.lang.reflect.Method getDeviceOs = fp.getClass().getMethod("getDeviceOs");
                    Object os = getDeviceOs.invoke(fp);
                    if (os != null) {
                        setBedrockPlatform(uuid, os.toString());
                    }
                }

                KryonAC.getInstance().getLogger().info("[KryonAC] Detected Bedrock player (Floodgate v2): " + player.getName() + " platform=" + getDeviceOsName(fp));
                return true;
            }
        } catch (ClassNotFoundException e) {
            KryonAC.getInstance().getLogger().info("[KryonAC-Bedrock] Floodgate v2 API class not found: " + e.getMessage());
        } catch (Exception e) {
            KryonAC.getInstance().getLogger().warning("[KryonAC-Bedrock] Floodgate v2 API check failed: " + e.getClass().getSimpleName() + ": " + e.getMessage());
        }

        // Fallback: check client brand
        String brand = KryonAC.getInstance().getPlayerBrand(uuid);
        KryonAC.getInstance().getLogger().info("[KryonAC-Bedrock] Brand fallback for " + player.getName() + " brand=" + brand);
        if (brand != null) {
            String lower = brand.toLowerCase();
            if (lower.contains("mcpe") || lower.contains("bedrock") || lower.contains("geyser")
                    || lower.contains("vzl") || lower.contains("craftedbedrock") || lower.contains("lunar client (bedrock)")) {
                registerBedrockPlayer(uuid);
                KryonAC.getInstance().getLogger().info("[KryonAC] Detected Bedrock player (brand): " + player.getName() + " brand=" + brand);
                return true;
            }
        }

        KryonAC.getInstance().getLogger().info("[KryonAC-Bedrock] Not Bedrock: " + player.getName());
        return false;
    }

    private static String getDeviceOsName(Object floodgatePlayer) {
        try {
            if (floodgatePlayer == null) return "unknown";
            java.lang.reflect.Method getDeviceOs = floodgatePlayer.getClass().getMethod("getDeviceOs");
            Object os = getDeviceOs.invoke(floodgatePlayer);
            return os != null ? os.toString() : "unknown";
        } catch (Exception e) {
            return "unknown";
        }
    }

    /**
     * Get movement multiplier for Bedrock players.
     * Bedrock has different physics: higher sprint speed, different friction, etc.
     */
    public static double getSpeedMultiplier() {
        return 1.15; // Bedrock sprint is ~15% faster than Java
    }

    public static double getJumpMultiplier() {
        return 1.05; // Bedrock jump height slightly different
    }

    public static double getFrictionMultiplier() {
        return 0.95; // Bedrock ground friction slightly lower
    }

    public static double getTimerTolerance() {
        return 1.25; // Bedrock sends packets at slightly different rates
    }

    public static boolean shouldExemptFromCheck(String checkName, Player player) {
        if (!isBedrockPlayer(player)) return false;
        return BedrockBypassManager.shouldBypass(checkName, player);
    }

    public static void clearAll() {
        bedrockPlayers.clear();
        bedrockPlatforms.clear();
    }
}
