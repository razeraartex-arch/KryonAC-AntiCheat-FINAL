package com.kryonac.kryonAC.prediction;

import com.kryonac.kryonAC.checks.DetectionSource;
import org.bukkit.Location;

/**
 * Resolved movement for one tick (from → to) with the detection source that produced it.
 */
public record MovementSnapshot(
        Location from,
        Location to,
        boolean onGround,
        DetectionSource source
) {
    public boolean isPacketDriven() {
        return source == DetectionSource.PACKET_EVENTS;
    }
}
