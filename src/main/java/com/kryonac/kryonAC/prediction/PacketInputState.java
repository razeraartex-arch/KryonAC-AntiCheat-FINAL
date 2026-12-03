package com.kryonac.kryonAC.prediction;

/**
 * Parsed client input flags attached to {@link MovementInput}.
 */
public record PacketInputState(
        boolean available,
        boolean clientOnGround,
        boolean forward,
        boolean backward,
        boolean left,
        boolean right,
        boolean jump,
        boolean shift,
        boolean sprint,
        float yaw,
        double wasdMagnitude
) {
    public static PacketInputState unavailable() {
        return new PacketInputState(false, false, false, false, false, false, false, false, false, 0f, -1);
    }

    public static PacketInputState from(ClientMovementState state) {
        if (state == null || !state.hasInputPacket) {
            return unavailable();
        }
        return new PacketInputState(
                true,
                state.onGround,
                state.forward,
                state.backward,
                state.left,
                state.right,
                state.jump,
                state.shift,
                state.isSprinting(),
                state.yaw,
                state.wasdMagnitude()
        );
    }

    public boolean hasMovementIntent() {
        return wasdMagnitude > 0.01 || jump || sprint;
    }
}
