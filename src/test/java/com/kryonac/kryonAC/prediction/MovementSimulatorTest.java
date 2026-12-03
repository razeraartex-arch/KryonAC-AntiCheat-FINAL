package com.kryonac.kryonAC.prediction;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class MovementSimulatorTest {

    @Test
    void sprintingAllowsHigherHorizontalThanWalking() {
        MovementInput walk = new MovementInput(true, false, false, false, false, false, false, false,
                0, 0, 0, false, false, false, 1.0, 1.0, 0.0, PacketInputState.unavailable());
        MovementInput sprint = new MovementInput(true, true, false, false, false, false, false, false,
                0, 0, 0, false, false, false, 1.0, 1.0, 0.0, PacketInputState.unavailable());
        assertTrue(MovementSimulator.maxHorizontalBlocksPerTick(sprint)
                > MovementSimulator.maxHorizontalBlocksPerTick(walk));
    }

    @Test
    void airborneGravityBoundsRejectImpossibleAscent() {
        MovementState state = new MovementState();
        state.reset(0, 10, 0, false);
        state.velocityY = -0.2;

        MovementInput air = new MovementInput(false, false, false, false, false, false, false, false,
                0, 0, 0, false, false, false, 1.0, 1.0, 0.0, PacketInputState.unavailable());

        PredictionResult result = MovementSimulator.validate(state, air, 0, 0.5, 0);
        assertFalse(result.withinVerticalBounds());
        assertTrue(result.verticalOffset() > 0);
    }

    @Test
    void legalWalkPassesValidation() {
        MovementState state = new MovementState();
        state.reset(0, 64, 0, true);

        MovementInput ground = new MovementInput(true, false, false, false, false, false, false, false,
                0, 0, 0, false, false, false, 1.0, 1.0, 0.0, PacketInputState.unavailable());

        PredictionResult result = MovementSimulator.validate(state, ground, 0.15, 0, 0.1);
        assertTrue(result.withinBounds(), result.detail());
    }

    @Test
    void speedPotionIncreasesHorizontalCap() {
        MovementInput noSpeed = new MovementInput(true, true, false, false, false, false, false, false,
                0, 0, 0, false, false, false, 1.0, 1.0, 0.0, PacketInputState.unavailable());
        MovementInput withSpeed = new MovementInput(true, true, false, false, false, false, false, false,
                2, 0, 0, false, false, false, 1.0, 1.0, 0.0, PacketInputState.unavailable());
        assertTrue(MovementSimulator.maxHorizontalBlocksPerTick(withSpeed)
                > MovementSimulator.maxHorizontalBlocksPerTick(noSpeed));
    }
}
