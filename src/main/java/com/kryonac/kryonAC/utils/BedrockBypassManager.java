package com.kryonac.kryonAC.utils;

import com.kryonac.kryonAC.KryonAC;
import org.bukkit.configuration.file.FileConfiguration;

import java.util.HashMap;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Centralized Bedrock player bypass management.
 * Handles check exemptions, threshold multipliers, and platform-specific adjustments
 * for Bedrock/Geyser players who have different client behavior than Java players.
 */
public class BedrockBypassManager {

    private static boolean enabled = true;
    private static boolean verboseLogging = false;

    // Per-check bypass configuration
    private static final Map<String, Boolean> checkBypasses = new ConcurrentHashMap<>();

    // Threshold multipliers for Bedrock players
    private static double speedMultiplier = 1.15;
    private static double jumpMultiplier = 1.05;
    private static double frictionMultiplier = 0.95;
    private static double timerTolerance = 1.25;
    private static double reachMultiplier = 1.30;
    private static double velocityMultiplier = 1.20;
    private static double autoclickerMultiplier = 1.30;

    // Track which checks have been bypassed for metrics
    private static final Map<String, Integer> bypassCounts = new ConcurrentHashMap<>();

    /**
     * Initialize from config
     */
    public static void loadConfig() {
        FileConfiguration config = KryonAC.getInstance().getConfig();
        enabled = config.getBoolean("bedrock.enabled", true);
        verboseLogging = config.getBoolean("bedrock.verbose-logging", false);

        speedMultiplier = config.getDouble("bedrock.multipliers.speed", 1.15);
        jumpMultiplier = config.getDouble("bedrock.multipliers.jump", 1.05);
        frictionMultiplier = config.getDouble("bedrock.multipliers.friction", 0.95);
        timerTolerance = config.getDouble("bedrock.multipliers.timer", 1.25);
        reachMultiplier = config.getDouble("bedrock.multipliers.reach", 1.30);
        velocityMultiplier = config.getDouble("bedrock.multipliers.velocity", 1.20);
        autoclickerMultiplier = config.getDouble("bedrock.multipliers.autoclicker", 1.30);

        // Load per-check bypass settings
        checkBypasses.clear();
        if (config.isConfigurationSection("bedrock.bypass")) {
            for (String key : config.getConfigurationSection("bedrock.bypass").getKeys(false)) {
                checkBypasses.put(key.toLowerCase(), config.getBoolean("bedrock.bypass." + key, true));
            }
        } else {
            // Default bypass set for checks known to false-positive on Bedrock
            setDefaultBypasses();
        }
    }

    /**
     * Set default bypass configuration for all checks that false-positive on Bedrock
     */
    private static void setDefaultBypasses() {
        // Movement checks - Bedrock has different physics
        checkBypasses.put("speed", true);
        checkBypasses.put("fly", true);
        checkBypasses.put("jump", true);
        checkBypasses.put("airjump", true);
        checkBypasses.put("nofall", true);
        checkBypasses.put("jesus", true);
        checkBypasses.put("spider", true);
        checkBypasses.put("longjump", true);
        checkBypasses.put("noslowdown", true);
        checkBypasses.put("fastladder", true);

        // Combat checks - Bedrock has different combat mechanics
        checkBypasses.put("reach", true);
        checkBypasses.put("killaura", true);
        checkBypasses.put("killauraaim", true);
        checkBypasses.put("killauramultitarget", true);
        checkBypasses.put("autoclicker", true);
        checkBypasses.put("aimassist", true);
        checkBypasses.put("criticals", true);
        checkBypasses.put("fastuse", true);
        checkBypasses.put("fastbow", true);
        checkBypasses.put("hitbox", true);
        checkBypasses.put("velocity", true);

        // Packet checks - Bedrock sends packets differently
        checkBypasses.put("weirdpackets", true);
        checkBypasses.put("timer", true);
        checkBypasses.put("phase", true);
        checkBypasses.put("pingspoof", true);
        checkBypasses.put("packetguard", true);
        checkBypasses.put("lagsimulation", true);

        // World checks - Bedrock has different block interaction
        checkBypasses.put("scaffold", true);
        checkBypasses.put("fastbreak", true);
        checkBypasses.put("nuker", true);
        checkBypasses.put("autotool", true);

        // Misc checks
        checkBypasses.put("blatant", false);  // Keep blatant detection
        checkBypasses.put("groundspoof", true);
        checkBypasses.put("invalidsprint", true);
        checkBypasses.put("antifire", true);
        checkBypasses.put("headrotation", true);
        checkBypasses.put("prediction", true);
        checkBypasses.put("tpclick", true);
        checkBypasses.put("botacting", true);
        checkBypasses.put("autoarmor", true);
        checkBypasses.put("autosoup", true);
    }

    /**
     * Check if a specific check should be bypassed for a Bedrock player
     */
    public static boolean shouldBypass(String checkName, UUID playerUuid) {
        if (!enabled) return false;
        if (playerUuid == null) return false;
        if (!GeyserUtils.isBedrockPlayer(playerUuid)) return false;

        String lower = checkName.toLowerCase();
        boolean bypass = checkBypasses.getOrDefault(lower, false);

        if (bypass && verboseLogging) {
            bypassCounts.merge(lower, 1, Integer::sum);
        }

        return bypass;
    }

    /**
     * Check if a specific check should be bypassed for a Bedrock player (by Player)
     */
    public static boolean shouldBypass(String checkName, org.bukkit.entity.Player player) {
        if (player == null) return false;
        return shouldBypass(checkName, player.getUniqueId());
    }

    /**
     * Check if Bedrock bypass is enabled globally
     */
    public static boolean isEnabled() {
        return enabled;
    }

    public static void setEnabled(boolean value) {
        enabled = value;
    }

    // ── Threshold Multipliers ──

    public static double getSpeedMultiplier() {
        return speedMultiplier;
    }

    public static double getJumpMultiplier() {
        return jumpMultiplier;
    }

    public static double getFrictionMultiplier() {
        return frictionMultiplier;
    }

    public static double getTimerTolerance() {
        return timerTolerance;
    }

    public static double getReachMultiplier() {
        return reachMultiplier;
    }

    public static double getVelocityMultiplier() {
        return velocityMultiplier;
    }

    public static double getAutoclickerMultiplier() {
        return autoclickerMultiplier;
    }

    /**
     * Get the threshold multiplier for a specific check type.
     * Returns 1.0 if no multiplier is defined (no adjustment).
     */
    public static double getMultiplierForCheck(String checkName) {
        if (!enabled) return 1.0;

        switch (checkName.toLowerCase()) {
            case "speed":
            case "fly":
            case "jesus":
            case "spider":
            case "longjump":
            case "noslowdown":
            case "fastladder":
                return speedMultiplier;
            case "jump":
            case "airjump":
                return jumpMultiplier;
            case "timer":
                return timerTolerance;
            case "reach":
            case "hitbox":
                return reachMultiplier;
            case "velocity":
                return velocityMultiplier;
            case "autoclicker":
                return autoclickerMultiplier;
            default:
                return 1.0;
        }
    }

    /**
     * Get bypass statistics for metrics/debugging
     */
    public static Map<String, Integer> getBypassCounts() {
        return new HashMap<>(bypassCounts);
    }

    /**
     * Clear all bypass statistics
     */
    public static void clearStats() {
        bypassCounts.clear();
    }

    /**
     * Reset everything
     */
    public static void clearAll() {
        checkBypasses.clear();
        bypassCounts.clear();
        setDefaultBypasses();
    }
}
