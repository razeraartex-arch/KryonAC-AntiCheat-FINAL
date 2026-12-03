package com.kryonac.kryonAC.prediction;

/**
 * One flying/position packet as the client sent it, with everything it held at that moment. The netty thread queues
 * these in arrival order and the main thread validates and traces them in the same order, so a tick is never judged
 * against the keys of a later one.
 *
 * @param moved      the packet carried a position and a previous position was known; false for status-only and
 *                   rotation-only packets, which are only traced
 * @param packetType STATUS, POS, ROT or POS_ROT
 * @param dtMs       milliseconds since the previous flying packet of this player
 */
public record MovementSample(
        boolean moved,
        String packetType,
        double fromX, double fromY, double fromZ,
        double toX, double toY, double toZ,
        float yaw, float pitch,
        boolean onGround,
        boolean horizontalCollision,
        PacketInputState input,
        boolean sprintKey, boolean sprintEntity,
        boolean swing, boolean useItem,
        double dtMs,
        long timeMs
) {
    public double distanceSquared() {
        double dx = toX - fromX, dy = toY - fromY, dz = toZ - fromZ;
        return dx * dx + dy * dy + dz * dz;
    }
}
