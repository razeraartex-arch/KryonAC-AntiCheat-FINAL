package com.kryonac.kryonAC.utils;

/**
 * Parses human durations such as "30s", "5m", "2h", "30d" or "permanent".
 */
public final class DurationUtil {

    /** Returned for "permanent" (no expiry). */
    public static final long PERMANENT = 0L;

    /** Returned when the input is not a valid duration. */
    public static final long INVALID = -1L;

    private DurationUtil() {}

    /**
     * @return milliseconds, {@link #PERMANENT} for "permanent", or {@link #INVALID} if unrecognized
     */
    public static long parse(String input) {
        if (input == null) return INVALID;
        String d = input.toLowerCase().trim();
        if (d.equals("permanent") || d.equals("perm")) return PERMANENT;
        if (d.length() < 2) return INVALID;
        long multiplier;
        switch (d.charAt(d.length() - 1)) {
            case 's' -> multiplier = 1000L;
            case 'm' -> multiplier = 60000L;
            case 'h' -> multiplier = 3600000L;
            case 'd' -> multiplier = 86400000L;
            default -> { return INVALID; }
        }
        try {
            long value = Long.parseLong(d.substring(0, d.length() - 1));
            return value > 0 ? value * multiplier : INVALID;
        } catch (NumberFormatException e) {
            return INVALID;
        }
    }
}
