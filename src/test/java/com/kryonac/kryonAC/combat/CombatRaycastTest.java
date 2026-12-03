package com.kryonac.kryonAC.combat;

import org.bukkit.util.BoundingBox;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class CombatRaycastTest {

    @Test
    void rayHitsBoxInFront() {
        BoundingBox box = new BoundingBox(0, 0, 5, 1, 2, 6);
        var hit = CombatRaycast.rayHitDistance(0.5, 1.0, 0, 0, 0, 1, box, 10);
        assertTrue(hit.isPresent());
        assertTrue(hit.get() >= 4.5 && hit.get() <= 5.5);
    }

    @Test
    void rayMissesWhenLookingAway() {
        BoundingBox box = new BoundingBox(0, 0, 5, 1, 2, 6);
        var hit = CombatRaycast.rayHitDistance(0.5, 1.0, 0, 0, 0, -1, box, 10);
        assertTrue(hit.isEmpty());
    }

    @Test
    void distanceToBoxIsZeroInside() {
        BoundingBox box = new BoundingBox(0, 0, 0, 1, 2, 1);
        assertEquals(0.0, CombatRaycast.distanceToBox(0.5, 1.0, 0.5, box), 0.001);
    }

    @Test
    void rayRespectsMaxDistance() {
        BoundingBox box = new BoundingBox(0, 0, 20, 1, 2, 21);
        var hit = CombatRaycast.rayHitDistance(0.5, 1.0, 0, 0, 0, 1, box, 3.0);
        assertTrue(hit.isEmpty());
    }
}
