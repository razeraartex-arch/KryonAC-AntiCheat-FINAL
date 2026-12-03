package com.kryonac.kryonAC.checks;

import com.kryonac.kryonAC.utils.Thresholds;
import org.bukkit.entity.Player;
import java.util.UUID;

/**
 * Core interface every KryonAC detection check must implement.
 *
 * <p>A check receives movement, combat, packet or world events through Bukkit
 * {@link org.bukkit.event.Listener} methods and/or PacketEvents listeners.
 * When a violation is detected the check calls {@link #flag(Player, String, String)}
 * which dispatches an alert to staff via {@code AlertManager}.
 *
 * <p>Detection runs on PacketEvents first ({@link com.kryonac.kryonAC.prediction.DetectionLayer});
 * Bukkit events are fallback when packets are unavailable or stale.
 *
 * <h3>Threshold configuration</h3>
 * All thresholds should be read through {@link Thresholds} instead of
 * {@code config.yml} directly. This guarantees consistent defaults and a
 * single point of access.
 *
 * @see CheckType
 * @see Thresholds
 */
public interface Check {

    /**
     * Called when a violation is detected.
     *
     * @param player the suspected player
     * @param info   human-readable detail about the violation (e.g. "deltaY=1.52")
     * @param tier   severity tier: {@code "A"} (critical), {@code "B"} (moderate), {@code "C"} (minor)
     */
    void flag(Player player, String info, String tier);

    /**
     * Called when a violation is detected. The info string is supplied lazily
     * and only rendered when there is an actual listener (staff alert channel,
     * verbose subscribers, Discord webhook, ...). Prefer this overload in hot
     * paths — building the string eagerly wastes CPU on every flag that gets
     * throttled away.
     *
     * @param player the suspected player
     * @param info   lazily-built human-readable detail about the violation
     * @param tier   severity tier: {@code "A"}, {@code "B"}, or {@code "C"}
     */
    default void flag(Player player, java.util.function.Supplier<String> info, String tier) {
        flag(player, info == null ? "" : info.get(), tier);
    }

    /**
     * Called when a violation is detected, including the detection source.
     *
     * @param player the suspected player
     * @param info   human-readable detail about the violation
     * @param tier   severity tier: {@code "A"}, {@code "B"}, or {@code "C"}
     * @param source the detection source ({@code BUKKIT}, {@code PACKET}, or {@code COMBINED})
     */
    default void flag(Player player, String info, String tier, DetectionSource source) {
        flag(player, info, tier);
    }

    /** Remove all stored data for a specific player (called on quit). */
    void clearPlayer(UUID uuid);

    /** Remove all stored data for every player (called on reload). */
    void clearAll();

    /** @return whether this check is currently active */
    boolean isEnabled();

    /** Enable or disable this check at runtime. */
    void setEnabled(boolean enabled);

    /** @return the {@link CheckType} enum constant identifying this check */
    CheckType getCheckType();

    /**
     * Human-readable display name, defaults to {@link CheckType#getDisplayName()}.
     *
     * @return the check name shown in staff alerts
     */
    default String getName() {
        return getCheckType().getDisplayName();
    }

    /** Reload configuration/threshold values from detections.yml. */
    default void reloadConfig() {}
}