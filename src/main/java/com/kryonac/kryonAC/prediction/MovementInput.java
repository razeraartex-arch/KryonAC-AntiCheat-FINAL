package com.kryonac.kryonAC.prediction;

/**
 * Movement context for one tick of physics simulation.
 * Immutable snapshot used by {@link MovementSimulator}.
 */
public record MovementInput(
        boolean onGround,
        boolean sprinting,
        boolean sneaking,
        boolean inWater,
        boolean inLava,
        boolean gliding,
        boolean riptiding,
        boolean slowFalling,
        int speedLevel,
        int jumpBoostLevel,
        int levitationLevel,
        boolean recentlyVelocitized,
        boolean onIce,
        boolean onSoulSand,
        double iceMultiplier,
        double tpsScale,
        double pingTolerance,
        PacketInputState packet,
        double blockFriction,
        double walkSpeed
) {
    /** Same context on a normal block (friction 0.6). */
    public MovementInput(boolean onGround, boolean sprinting, boolean sneaking, boolean inWater,
                         boolean inLava, boolean gliding, boolean riptiding, boolean slowFalling,
                         int speedLevel, int jumpBoostLevel, int levitationLevel,
                         boolean recentlyVelocitized, boolean onIce, boolean onSoulSand,
                         double iceMultiplier, double tpsScale, double pingTolerance,
                         PacketInputState packet) {
        this(onGround, sprinting, sneaking, inWater, inLava, gliding, riptiding, slowFalling,
                speedLevel, jumpBoostLevel, levitationLevel, recentlyVelocitized, onIce, onSoulSand,
                iceMultiplier, tpsScale, pingTolerance, packet, 0.6, 0.1);
    }

    /** Same context with the vanilla walking speed of 0.1. */
    public MovementInput(boolean onGround, boolean sprinting, boolean sneaking, boolean inWater,
                         boolean inLava, boolean gliding, boolean riptiding, boolean slowFalling,
                         int speedLevel, int jumpBoostLevel, int levitationLevel,
                         boolean recentlyVelocitized, boolean onIce, boolean onSoulSand,
                         double iceMultiplier, double tpsScale, double pingTolerance,
                         PacketInputState packet, double blockFriction) {
        this(onGround, sprinting, sneaking, inWater, inLava, gliding, riptiding, slowFalling,
                speedLevel, jumpBoostLevel, levitationLevel, recentlyVelocitized, onIce, onSoulSand,
                iceMultiplier, tpsScale, pingTolerance, packet, blockFriction, 0.1);
    }

    public static MovementInput defaults() {
        return new MovementInput(
                true, false, false, false, false, false, false, false,
                0, 0, 0, false, false, false, 1.0, 1.0, 0.0,
                PacketInputState.unavailable()
        );
    }

    public boolean clientClaimsGround() {
        return packet != null && packet.available() ? packet.clientOnGround() : onGround;
    }

    public boolean hasPacketInput() {
        return packet != null && packet.available();
    }
}
