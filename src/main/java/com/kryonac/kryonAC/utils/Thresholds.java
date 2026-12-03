package com.kryonac.kryonAC.utils;

import com.kryonac.kryonAC.KryonAC;

/**
 * Centralised threshold access for all detection checks.
 *
 * <p>This is the <b>single</b> place where check thresholds are read from
 * {@code detections.yml}. Every check class must call
 * {@link #get(String, String, double)} or {@link #getInt(String, String, int)}
 * instead of reading {@code config.yml} directly.
 *
 * <h3>Usage example</h3>
 * <pre>{@code
 * // In any check constructor / reloadConfig():
 * this.maxThreshold = Thresholds.get("fly", "max-threshold", 2.0);
 * this.bufferSize   = Thresholds.getInt("fly", "ground-ticks-for-reset", 3);
 * }</pre>
 */
public final class Thresholds {

    private Thresholds() {
        throw new UnsupportedOperationException("Utility class - do not instantiate");
    }

    /**
     * Read a {@code double} threshold from {@code detections.yml}.
     *
     * @param check   the check config key (e.g. {@code "fly"}, {@code "reach"})
     * @param key     the threshold key within that check (e.g. {@code "max-threshold"})
     * @param def     the fallback value when the path is missing
     * @return the configured value, or {@code def} if absent
     */
    public static double get(String check, String key, double def) {
        KryonAC plugin = KryonAC.getInstance();
        return plugin.getConfigService() != null
            ? plugin.getConfigService().getThreshold(check, key, def)
            : def;
    }

    /**
     * Read an {@code int} threshold from {@code detections.yml}.
     *
     * @param check   the check config key (e.g. {@code "fly"}, {@code "autoclicker"})
     * @param key     the threshold key within that check
     * @param def     the fallback value when the path is missing
     * @return the configured value, or {@code def} if absent
     */
    public static int getInt(String check, String key, int def) {
        KryonAC plugin = KryonAC.getInstance();
        return plugin.getConfigService() != null
            ? plugin.getConfigService().getThresholdInt(check, key, def)
            : def;
    }

    /**
     * Read a {@code long} threshold from {@code detections.yml}.
     *
     * @param check   the check config key
     * @param key     the threshold key within that check
     * @param def     the fallback value when the path is missing
     * @return the configured value, or {@code def} if absent
     */
    public static long getLong(String check, String key, long def) {
        KryonAC plugin = KryonAC.getInstance();
        return plugin.getConfigService() != null
            ? plugin.getConfigService().getThresholdLong(check, key, def)
            : def;
    }

    /**
     * Read a {@code String} threshold from {@code detections.yml}.
     *
     * @param check   the check config key
     * @param key     the threshold key within that check
     * @param def     the fallback value when the path is missing
     * @return the configured value, or {@code def} if absent
     */
    public static String getString(String check, String key, String def) {
        KryonAC plugin = KryonAC.getInstance();
        return plugin.getConfigService() != null
            ? plugin.getConfigService().getThresholdString(check, key, def)
            : def;
    }
}
