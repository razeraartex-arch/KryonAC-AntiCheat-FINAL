package com.kryonac.kryonAC.utils;

import org.bukkit.Bukkit;

public final class TpsUtil {

    private static double[] recentTps = new double[]{20.0, 20.0, 20.0};
    private static boolean initialized = false;

    private static void refresh() {
        if (initialized) return;
        initialized = true;
        try {
            Object server = Bukkit.getServer().getClass().getMethod("getServer").invoke(Bukkit.getServer());
            if (server == null) return;
            for (String fieldName : new String[]{"recentTps", "tps"}) {
                try {
                    java.lang.reflect.Field f = server.getClass().getDeclaredField(fieldName);
                    f.setAccessible(true);
                    Object val = f.get(server);
                    if (val instanceof double[] tps && tps.length > 0) {
                        recentTps = tps.clone();
                        return;
                    }
                } catch (Exception ignored) {
                }
            }
        } catch (Throwable ignored) {
        }
    }

    public static double getTps() {
        refresh();
        return Math.min(20.0, recentTps[0]);
    }

    public static double get1MinTps() {
        refresh();
        return Math.min(20.0, recentTps[0]);
    }

    public static double get5MinTps() {
        refresh();
        return Math.min(20.0, recentTps[1]);
    }

    public static boolean isLowTps() {
        return get1MinTps() < 18.0;
    }

    public static boolean isCriticalTps() {
        return get1MinTps() < 15.0;
    }

    public static double scale(double threshold) {
        if (isCriticalTps()) return Double.MAX_VALUE;
        if (!isLowTps()) return threshold;
        double tps = get1MinTps();
        return threshold * (20.0 / Math.max(1.0, tps));
    }
}
