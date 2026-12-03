package com.kryonac.kryonAC.prediction;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class PacketInputValidationTest {

    private static MovementInput inputWithPacket(PacketInputState packet) {
        return new MovementInput(
                true, false, false, false, false, false, false, false,
                0, 0, 0, false, false, false, 1.0, 1.0, 0.0, packet
        );
    }

    @Test
    void movementWithoutWasdInputIsFlagged() {
        MovementState state = new MovementState();
        state.reset(0, 64, 0, true);
        state.airborneTicks = 0;

        PacketInputState pkt = new PacketInputState(
                true, true, false, false, false, false, false, false, false, 0f, 0.0
        );
        MovementInput input = inputWithPacket(pkt);

        PredictionResult result = MovementSimulator.validate(state, input, 0.2, 0, 0);
        assertFalse(result.withinHorizontalBounds());
    }

    @Test
    void forwardInputAllowsMovement() {
        MovementState state = new MovementState();
        state.reset(0, 64, 0, true);

        PacketInputState pkt = new PacketInputState(
                true, true, true, false, false, false, false, false, false, 0f, 1.0
        );
        MovementInput input = inputWithPacket(pkt);

        PredictionResult result = MovementSimulator.validate(state, input, 0.18, 0, 0);
        assertTrue(result.withinHorizontalBounds(), result.detail());
    }

    @Test
    void packetGroundSpoofWhileFalling() {
        MovementState state = new MovementState();
        state.reset(0, 70, 0, false);
        state.airborneTicks = 5;
        state.velocityY = -0.3;

        PacketInputState pkt = new PacketInputState(
                true, true, false, false, false, false, false, false, false, 0f, 0.0
        );
        MovementInput input = inputWithPacket(pkt);

        PredictionResult result = MovementSimulator.validate(state, input, 0, -0.35, 0);
        assertFalse(result.withinVerticalBounds());
        assertTrue(result.detail().contains("packet-ground-spoof"));
    }

    @Test
    void wasdMagnitudeFromClientState() {
        ClientMovementState cms = new ClientMovementState();
        cms.forward = true;
        cms.right = true;
        assertEquals(Math.sqrt(2), cms.wasdMagnitude(), 0.001);
    }
}
