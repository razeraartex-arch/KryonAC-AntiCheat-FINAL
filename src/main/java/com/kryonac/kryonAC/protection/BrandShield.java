package com.kryonac.kryonAC.protection;

import com.kryonac.kryonAC.KryonAC;
import com.kryonac.kryonAC.utils.GeyserUtils;
import com.kryonac.kryonAC.utils.KryonLogger;
import org.bukkit.Bukkit;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.player.PlayerJoinEvent;

import java.lang.reflect.Method;

public class BrandShield implements Listener {

    private final KryonAC plugin;
    private static final int MAX_RETRIES = 5;
    private static final long RETRY_INTERVAL = 20L;

    private static final String[] FLAGGED_BRANDS = {
            "wurst", "meteor", "liquidbounce", "cheat",
            "sigma", "rusherhack", "aristois", "baritone-plus",
            "fabric", "forge", "optifine", "rift", "legazy"
    };

    public BrandShield(KryonAC plugin) {
        this.plugin = plugin;
    }

    @EventHandler
    public void onPlayerJoin(PlayerJoinEvent event) {
        Player player = event.getPlayer();
        scheduleBrandCheck(player, 0);
    }

    private void scheduleBrandCheck(Player player, int attempt) {
        Bukkit.getScheduler().runTaskLater(plugin, () -> {
            if (!player.isOnline()) return;

            String brand = null;
            String version = null;

            // Get stored brand from BrandDetector
            brand = plugin.getPlayerBrands().getOrDefault(player.getUniqueId(), null);

            if ((brand == null || brand.isEmpty()) && attempt < MAX_RETRIES) {
                scheduleBrandCheck(player, attempt + 1);
                return;
            }

            if (brand == null || brand.isEmpty()) {
                brand = "Unknown";
            }
            if (version == null || version.isEmpty()) {
                version = getPlayerVersion(player);
            }

            sendBrandMessage(player, brand, version);
        }, 60L + (attempt * RETRY_INTERVAL));
    }

    private void sendBrandMessage(Player player, String brand, String version) {
        String brandLower = brand.toLowerCase();
        String displayName = brand;

        if (GeyserUtils.isBedrockPlayer(player)) {
            String platform = GeyserUtils.getBedrockPlatform(player);
            if (platform == null || platform.isEmpty()) {
                platform = getBedrockPlatform(player);
            }
            displayName = "Bedrock" + (platform != null && !platform.isEmpty() ? " (" + formatPlatform(platform) + ")" : "");
        } else if (brandLower.contains("fabric")) {
            displayName = brand + " [Fabric]";
        } else if (brandLower.contains("forge")) {
            displayName = brand + " [Forge]";
        } else if (brandLower.contains("optifine")) {
            displayName = brand + " [OptiFine]";
        }

        boolean isFlagged = false;
        for (String flagged : FLAGGED_BRANDS) {
            if (brandLower.contains(flagged)) {
                isFlagged = true;
                break;
            }
        }

        String msgKey = isFlagged ? "security.alerts.brand-flagged" : "security.alerts.brand-join";
        String alertMsg = plugin.getLanguageManager().getMessage(null, msgKey)
                .replace("{player}", player.getName())
                .replace("{brand}", displayName)
                .replace("{version}", version);

        for (Player staff : Bukkit.getOnlinePlayers()) {
            if (staff.hasPermission("kryonac.alerts") || staff.hasPermission("kryonac.admin")) {
                staff.sendMessage(alertMsg);
            }
        }

        Bukkit.getConsoleSender().sendMessage(alertMsg);
    }

    private String getBedrockPlatform(Player player) {
        // Try Floodgate API via reflection (fallback in case GeyserUtils missed it)
        try {
            Class<?> apiClass = Class.forName("org.geysermc.floodgate.api.FloodgateApi");
            Method getInstance = apiClass.getMethod("getInstance");
            Object api = getInstance.invoke(null);
            Method isFp = api.getClass().getMethod("isFloodgatePlayer", java.util.UUID.class);
            boolean isFloodgate = (boolean) isFp.invoke(api, player.getUniqueId());
            if (isFloodgate) {
                Method getPlayer = api.getClass().getMethod("getPlayer", java.util.UUID.class);
                Object fp = getPlayer.invoke(api, player.getUniqueId());
                if (fp != null) {
                    Method getDeviceOs = fp.getClass().getMethod("getDeviceOs");
                    Object os = getDeviceOs.invoke(fp);
                    if (os != null) return os.toString();
                }
            }
        } catch (ClassNotFoundException ex) { KryonLogger.staticWarn("BrandShield", "Class not found: " + ex.getMessage());
            try {
                Class<?> apiClass = Class.forName("org.geysermc.floodgate.FloodgateApi");
                Method getInstance = apiClass.getMethod("getInstance");
                Object api = getInstance.invoke(null);
                Method isFp = api.getClass().getMethod("isFloodgatePlayer", java.util.UUID.class);
                boolean isFloodgate = (boolean) isFp.invoke(api, player.getUniqueId());
                if (isFloodgate) {
                    Method getPlayer = api.getClass().getMethod("getPlayer", java.util.UUID.class);
                    Object fp = getPlayer.invoke(api, player.getUniqueId());
                    if (fp != null) {
                        Method getDeviceOs = fp.getClass().getMethod("getDeviceOs");
                        Object os = getDeviceOs.invoke(fp);
                        if (os != null) return os.toString();
                    }
                }
            } catch (Exception ex2) { KryonLogger.staticWarn("BrandShield", "Error: " + ex2.getMessage()); }
        } catch (Exception ex2) { KryonLogger.staticWarn("BrandShield", "Error: " + ex2.getMessage()); }
        return null;
    }

    private String formatPlatform(String raw) {
        if (raw == null) return "Unknown";
        String lower = raw.toLowerCase();
        if (lower.contains("windows") || lower.contains("xbox")) return "Xbox/PC";
        if (lower.contains("android")) return "Android";
        if (lower.contains("ios")) return "iOS";
        if (lower.contains("mac") || lower.contains("osx")) return "macOS";
        if (lower.contains("ps4") || lower.contains("ps5") || lower.contains("playstation")) return "PlayStation";
        if (lower.contains("switch")) return "Switch";
        if (lower.contains("fireos") || lower.contains("kindle")) return "Fire OS";
        if (lower.contains("gearvr") || lower.contains("hololens")) return "VR";
        if (lower.contains("tvos") || lower.contains("apple tv")) return "Apple TV";
        return raw;
    }

    private String getPlayerVersion(Player player) {
        try {
            if (Bukkit.getPluginManager().isPluginEnabled("ViaVersion")) {
                Class<?> viaClass = Class.forName("com.viaversion.viaversion.api.Via");
                Object api = viaClass.getMethod("getAPI").invoke(null);
                int protocol = (int) api.getClass().getMethod("getPlayerVersion", java.util.UUID.class)
                        .invoke(api, player.getUniqueId());
                return plugin.protocolToVersion(protocol);
            }
        } catch (Exception ex2) { KryonLogger.staticWarn("BrandShield", "Error: " + ex2.getMessage()); }
        return Bukkit.getMinecraftVersion();
    }
}
