package com.kryonac.kryonAC.utils;

import net.md_5.bungee.api.ChatColor;
import org.bukkit.configuration.file.FileConfiguration;
import org.bukkit.entity.Player;

import com.kryonac.kryonAC.KryonAC;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

public class MessageUtil {

    private static String cachedPrefix = null;

    public static String getPrefix(FileConfiguration config) {
        if (cachedPrefix == null) {
            String prefix = config.getString("prefix", "§bKryonAC");
            cachedPrefix = translateHexColorCodes(prefix);
        }
        return cachedPrefix;
    }

    public static String translateHexColorCodes(String message) {
        // Pattern to capture HEX color codes like &#RRGGBB
        Pattern pattern = Pattern.compile("&#([A-Fa-f0-9]{6})");
        Matcher matcher = pattern.matcher(message);
        StringBuffer buffer = new StringBuffer();

        while (matcher.find()) {
            try {
                // Try using .of() method for HEX (modern versions)
                matcher.appendReplacement(buffer, ChatColor.of("#" + matcher.group(1)).toString());
            } catch (NoSuchMethodError | Exception e) {
                // On 1.8.8, ChatColor.of does not exist. Use standard light blue as fallback.
                matcher.appendReplacement(buffer, "§b");
            }
        }

        String result = matcher.appendTail(buffer).toString();
        // Convert classic '&' codes (e.g. &c -> §c)
        return org.bukkit.ChatColor.translateAlternateColorCodes('&', result);
    }

    public static void sendMessage(Player player, String message, FileConfiguration config) {
        String prefix = getPrefix(config);
        String fullMessage = prefix + " §8» §f" + message;
        player.sendMessage(translateHexColorCodes(fullMessage));
    }

    public static void broadcastToStaff(Iterable<? extends Player> players, String message, FileConfiguration config) {
        String prefix = getPrefix(config);
        String fullMessage = prefix + " §8» §f" + message;
        String formatted = translateHexColorCodes(fullMessage);

        for (Player player : players) {
            if (player.hasPermission("kryonac.staff")) {
                player.sendMessage(formatted);
            }
        }
    }

    public static void logMessage(String message, FileConfiguration config) {
        String prefix = getPrefix(config);
        String fullMessage = prefix + " §8» §f" + message;
        KryonAC.getInstance().getLogger().info(org.bukkit.ChatColor.stripColor(translateHexColorCodes(fullMessage)));
    }

    public static void resetCache() {
        cachedPrefix = null;
    }
}