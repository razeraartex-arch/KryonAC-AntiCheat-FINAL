package com.kryonac.kryonAC.prediction;

/**
 * Latest movement state parsed from client packets (authoritative for input intent).
 * Updated on the netty thread — fields are volatile for cross-thread visibility.
 */
public class ClientMovementState {

    public volatile boolean initialized;

    // Previous packet position (for delta / prediction on main thread)
    public volatile boolean hasPreviousPosition;
    public volatile double prevX, prevY, prevZ;

    // Position / rotation from movement packets
    public volatile double x, y, z;
    public volatile float yaw, pitch;
    public volatile boolean onGround;
    public volatile boolean horizontalCollision;
    public volatile long lastMovementPacketMs;

    // WASD input (1.21.2+ PLAYER_INPUT, or ENTITY_ACTION fallback)
    public volatile boolean hasInputPacket;
    public volatile boolean forward, backward, left, right;
    public volatile boolean jump, shift, sprint;
    public volatile long lastInputPacketMs;
    public volatile boolean swingPending, useItemPending;
    /** System.nanoTime() of the previous flying packet, for the trace's packet spacing. */
    public volatile long lastFlyingNanos;

    /** Position packets in arrival order, each with the input held when it was sent (netty -> main thread). */
    public final java.util.concurrent.ConcurrentLinkedQueue<MovementSample> pendingMoves =
            new java.util.concurrent.ConcurrentLinkedQueue<>();

    // Entity action fallback (sprint/sneak before input packet exists)
    public volatile boolean entitySprinting;
    public volatile boolean entitySneaking;

    // Combat — last attack packet
    public volatile int lastAttackEntityId = -1;
    public volatile long lastAttackPacketMs;
    public volatile double lastAttackX, lastAttackY, lastAttackZ;
    public volatile float lastAttackYaw, lastAttackPitch;

    public void reset() {
        initialized = false;
        hasPreviousPosition = false;
        hasInputPacket = false;
        lastAttackEntityId = -1;
        pendingMoves.clear();
    }

    /** Magnitude of WASD vector in [-1,1] per axis, combined 0..~1.414 */
    public double wasdMagnitude() {
        double forwardAxis = (forward ? 1.0 : 0.0) - (backward ? 1.0 : 0.0);
        double strafeAxis = (right ? 1.0 : 0.0) - (left ? 1.0 : 0.0);
        return Math.sqrt(forwardAxis * forwardAxis + strafeAxis * strafeAxis);
    }

    public boolean isSprinting() {
        return sprint || entitySprinting;
    }

    public boolean isSneaking() {
        return shift || entitySneaking;
    }

    public boolean hasRecentInput(long maxAgeMs) {
        return hasInputPacket && System.currentTimeMillis() - lastInputPacketMs < maxAgeMs;
    }

    public boolean hasRecentMovementPacket(long maxAgeMs) {
        return initialized && System.currentTimeMillis() - lastMovementPacketMs < maxAgeMs;
    }
}
