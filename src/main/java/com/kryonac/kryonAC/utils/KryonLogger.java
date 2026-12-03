package com.kryonac.kryonAC.utils;

import com.kryonac.kryonAC.KryonAC;
import org.bukkit.Bukkit;

import java.util.logging.Level;
import java.util.logging.Logger;

/**
 * Centralised logging wrapper for KryonAC.
 *
 * <p>Provides consistent log formatting with optional {@code DEBUG} level
 * (controlled by the {@code debug} config flag). All classes should use
 * this instead of calling {@link Logger} directly.
 *
 * <p>Usage:
 * <pre>{@code
 * private static final KryonLogger LOG = new KryonLogger("CheckRegistry");
 * LOG.info("Checks registered successfully");
 * LOG.debug("Loading thresholds for fly check");
 * LOG.error("Failed to register check", exception);
 * }</pre>
 */
public final class KryonLogger {

    private static KryonAC PLUGIN;
    private static final String PREFIX = "[KryonAC]";

    private static KryonAC getPlugin() {
        if (PLUGIN == null) PLUGIN = KryonAC.getInstance();
        return PLUGIN;
    }

    private final String context;

    /**
     * Create a logger with a contextual prefix.
     *
     * @param context short name describing the calling class/component
     */
    public KryonLogger(String context) {
        this.context = context;
    }

    /** Log a debug message (only shown when {@code debug: true} in config.yml). */
    public void debug(String msg) {
        if (isDebugEnabled()) {
            getPlugin().getLogger().info(PREFIX + " [DEBUG] [" + context + "] " + msg);
        }
    }

    /** Log a debug message with a throwable. */
    public void debug(String msg, Throwable t) {
        if (isDebugEnabled()) {
            getPlugin().getLogger().log(Level.INFO, PREFIX + " [DEBUG] [" + context + "] " + msg, t);
        }
    }

    /** Log an informational message. */
    public void info(String msg) {
        getPlugin().getLogger().info(PREFIX + " [" + context + "] " + msg);
    }

    /** Log a warning message. */
    public void warn(String msg) {
        getPlugin().getLogger().warning(PREFIX + " [" + context + "] " + msg);
    }

    /** Log a warning message with a throwable. */
    public void warn(String msg, Throwable t) {
        getPlugin().getLogger().log(Level.WARNING, PREFIX + " [" + context + "] " + msg, t);
    }

    /** Log a severe error message. */
    public void error(String msg) {
        getPlugin().getLogger().severe(PREFIX + " [" + context + "] " + msg);
    }

    /** Log a severe error message with a throwable. */
    public void error(String msg, Throwable t) {
        getPlugin().getLogger().log(Level.SEVERE, PREFIX + " [" + context + "] " + msg, t);
    }

    /**
     * Convenience: log a caught exception that would previously have been silently ignored.
     * This logs at WARNING level with a descriptive message.
     *
     * @param description what was being attempted when the exception occurred
     * @param t           the caught exception
     */
    public void caught(String description, Throwable t) {
        getPlugin().getLogger().log(Level.WARNING,
                PREFIX + " [" + context + "] Caught exception during: " + description, t);
    }

    private static boolean isDebugEnabled() {
        try {
            return getPlugin().getConfig().getInt("debug-level", 0) > 0;
        } catch (Exception e) {
            return false;
        }
    }

    /**
     * Static fallback for classes that cannot obtain a KryonAC instance.
     * Logs directly to Bukkit logger.
     */
    public static void staticWarn(String context, String msg) {
        Bukkit.getLogger().warning(PREFIX + " [" + context + "] " + msg);
    }

    /**
     * Static fallback for classes that cannot obtain a KryonAC instance.
     */
    public static void staticError(String context, String msg, Throwable t) {
        Bukkit.getLogger().log(Level.SEVERE, PREFIX + " [" + context + "] " + msg, t);
    }
}