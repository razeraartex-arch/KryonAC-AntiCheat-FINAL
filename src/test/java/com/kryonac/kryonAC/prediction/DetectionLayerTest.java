package com.kryonac.kryonAC.prediction;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class DetectionLayerTest {

    @Test
    void movementSnapshotPacketDriven() {
        MovementSnapshot snap = new MovementSnapshot(null, null, true, com.kryonac.kryonAC.checks.DetectionSource.PACKET_EVENTS);
        assertTrue(snap.isPacketDriven());
    }

    @Test
    void movementSnapshotBukkitFallback() {
        MovementSnapshot snap = new MovementSnapshot(null, null, false, com.kryonac.kryonAC.checks.DetectionSource.BUKKIT_FALLBACK);
        assertFalse(snap.isPacketDriven());
    }
}
