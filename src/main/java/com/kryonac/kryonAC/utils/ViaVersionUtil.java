package com.kryonac.kryonAC.utils;

import com.kryonac.kryonAC.KryonAC;
import org.bukkit.Bukkit;
import org.bukkit.entity.Player;

import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

public final class ViaVersionUtil {

    private static final ConcurrentHashMap<UUID, Integer> cache = new ConcurrentHashMap<>();
    private static Boolean available = null;

    public static boolean isAvailable() {
        if (available == null) {
            available = Bukkit.getPluginManager().isPluginEnabled("ViaVersion");
        }
        return available;
    }

    public static int getProtocol(Player player) {
        Integer cached = cache.get(player.getUniqueId());
        if (cached != null) return cached;
        int protocol = -1;
        if (isAvailable()) {
            try {
                Class<?> viaClass = Class.forName("com.viaversion.viaversion.api.Via");
                Object api = viaClass.getMethod("getAPI").invoke(null);
                protocol = (int) api.getClass().getMethod("getPlayerVersion", UUID.class).invoke(api, player.getUniqueId());
            } catch (Exception e) { KryonLogger.staticWarn("ViaVersionUtil", "Error: " + e.getMessage());
                protocol = -1;
            }
        }
        if (protocol < 0) {
            protocol = guessProtocolFromVersion();
        }
        cache.put(player.getUniqueId(), protocol);
        return protocol;
    }

    private static int guessProtocolFromVersion() {
        try {
            String pkg = Bukkit.getBukkitVersion();
            String clean = pkg.split("-")[0];
            String[] parts = clean.split("\\.");
            if (parts.length < 3) return 774;
            int minor = Integer.parseInt(parts[1]);
            int patch = Integer.parseInt(parts[2]);
            if (minor == 21) {
                return switch (patch) {
                    case 11 -> 774;
                    case 10, 9 -> 773;
                    case 8, 7 -> 772;
                    case 6 -> 771;
                    case 5 -> 770;
                    case 4 -> 769;
                    case 3, 2 -> 768;
                    default -> 767;
                };
            } else if (minor == 20) {
                return switch (patch) {
                    case 6, 5 -> 766;
                    case 4, 3 -> 765;
                    case 2 -> 764;
                    default -> 763;
                };
            } else if (minor == 19) {
                return switch (patch) {
                    case 4 -> 762;
                    case 3 -> 761;
                    case 2, 1 -> 760;
                    default -> 759;
                };
            } else if (minor == 18) {
                return patch >= 2 ? 758 : 757;
            } else if (minor == 17) {
                return patch >= 1 ? 756 : 755;
            } else if (minor == 16) {
                return switch (patch) {
                    case 5, 4 -> 754;
                    case 3 -> 753;
                    case 2 -> 751;
                    case 1 -> 736;
                    default -> 735;
                };
            }
            return 774;
        } catch (Exception t) {
            return 774;
        }
    }

    public static boolean isOldProtocol(Player player) {
        return getProtocol(player) <= 47;
    }

    public static void unload(UUID uuid) {
        cache.remove(uuid);
    }
}
