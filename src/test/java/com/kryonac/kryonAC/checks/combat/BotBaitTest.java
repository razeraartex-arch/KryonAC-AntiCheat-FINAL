package com.kryonac.kryonAC.checks.combat;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class BotBaitTest {

    @Test
    void thirdHitIsTheBan() {
        assertFalse(BotBait.shouldBan(1, 3));
        assertFalse(BotBait.shouldBan(2, 3));
        assertTrue(BotBait.shouldBan(3, 3));
        assertTrue(BotBait.shouldBan(4, 3), "a hit past the third must not undo the ban");
    }

    @Test
    void angleBetweenDirections() {
        assertEquals(0.0, BotBait.angleBetweenDegrees(0, 2, 0, 5), 1.0E-6);
        assertEquals(90.0, BotBait.angleBetweenDegrees(0, 2, 3, 0), 1.0E-6);
        assertEquals(180.0, BotBait.angleBetweenDegrees(0, 2, 0, -1), 1.0E-6);
        assertEquals(45.0, BotBait.angleBetweenDegrees(1, 1, 0, 1), 1.0E-6);
    }

    @Test
    void zeroDirectionCountsAsFarAway() {
        assertEquals(180.0, BotBait.angleBetweenDegrees(0, 0, 1, 1), 1.0E-6);
    }

    @Test
    void alertInfoIsWhatTheAlertLineShows() {
        assertEquals("bot-was-hit", BotBait.ALERT_INFO);
    }
}
