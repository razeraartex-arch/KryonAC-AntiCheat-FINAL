package com.kryonac.kryonAC.prediction;

import com.kryonac.kryonAC.KryonAC;
import com.kryonac.kryonAC.checks.DetectionSource;
import com.kryonac.kryonAC.data.PlayerData;
import org.bukkit.Location;
import org.bukkit.entity.Player;

/**
 * Decides whether PacketEvents or Bukkit is authoritative for a player tick.
 * PacketEvents is always preferred when available; Bukkit is fallback only.
 */
public final class DetectionLayer {

    /** How recent a movement packet must be to trust PacketEvents over Bukkit. */
    public static final long PACKET_AUTHORITY_MS = 750;

    private DetectionLayer() {}

    public static boolean isPacketPrimaryEnabled(KryonAC plugin) {
        return plugin != null
                && plugin.isPacketEventsAvailable()
                && plugin.getConfig().getBoolean("detection.packet-primary", true);
    }

    public static boolean isPacketAuthoritative(KryonAC plugin, Player player) {
        if (!isPacketPrimaryEnabled(plugin) || player == null) return false;
        PlayerData data = plugin.getPlayerDataManager() != null
                ? plugin.getPlayerDataManager().get(player) : null;
        if (data == null) return false;
        ClientMovementState cms = data.clientMovement;
        return cms.initialized
                && cms.hasPreviousPosition
                && cms.hasRecentMovementPacket(PACKET_AUTHORITY_MS);
    }

    public static DetectionSource resolveSource(KryonAC plugin, Player player) {
        return isPacketAuthoritative(plugin, player)
                ? DetectionSource.PACKET_EVENTS
                : DetectionSource.BUKKIT_FALLBACK;
    }

    /**
     * Movement endpoints for checks: packet coordinates when authoritative, otherwise Bukkit event positions.
     */
    public static MovementSnapshot resolveMovement(Player player, PlayerData data,
                                                    Location bukkitFrom, Location bukkitTo) {
        if (player == null || bukkitFrom == null || bukkitTo == null) {
            return new MovementSnapshot(bukkitFrom, bukkitTo, false, DetectionSource.BUKKIT_FALLBACK);
        }

        KryonAC plugin = KryonAC.getInstance();
        if (data != null && isPacketAuthoritative(plugin, player)) {
            ClientMovementState cms = data.clientMovement;
            Location from = new Location(player.getWorld(), cms.prevX, cms.prevY, cms.prevZ);
            Location to = new Location(player.getWorld(), cms.x, cms.y, cms.z);
            return new MovementSnapshot(from, to, cms.onGround, DetectionSource.PACKET_EVENTS);
        }

        boolean ground = player.isOnGround();
        if (data != null && data.clientMovement.hasRecentMovementPacket(PACKET_AUTHORITY_MS)) {
            ground = data.clientMovement.onGround;
        }
        return new MovementSnapshot(bukkitFrom, bukkitTo, ground, DetectionSource.BUKKIT_FALLBACK);
    }

    /**
     * True when a Bukkit listener should not duplicate work already driven by packet data.
     */
    public static boolean shouldDeferBukkitToPacket(KryonAC plugin, Player player) {
        return isPacketAuthoritative(plugin, player);
    }

    public static String modeLabel(KryonAC plugin, Player player) {
        return isPacketAuthoritative(plugin, player) ? "PacketEvents" : "Bukkit-fallback";
    }
}
