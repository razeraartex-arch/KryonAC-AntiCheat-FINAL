package com.kryonac.kryonAC.prediction;

/**
 * Tracked movement state for prediction. Updated after each validated tick.
 */
public final class MovementState {

    public double x, y, z;
    public double lastDeltaX, lastDeltaY, lastDeltaZ;
    public double velocityY;
    public boolean onGround;
    public boolean initialized;
    public int airborneTicks;
    public int groundTicks;

    public void reset(double x, double y, double z, boolean onGround) {
        this.x = x;
        this.y = y;
        this.z = z;
        this.onGround = onGround;
        this.lastDeltaX = 0;
        this.lastDeltaY = 0;
        this.lastDeltaZ = 0;
        this.velocityY = 0;
        this.airborneTicks = 0;
        this.groundTicks = 0;
        this.initialized = true;
    }

    public void applyMove(double nx, double ny, double nz, boolean ground) {
        lastDeltaX = nx - x;
        lastDeltaY = ny - y;
        lastDeltaZ = nz - z;
        velocityY = lastDeltaY;
        x = nx;
        y = ny;
        z = nz;
        onGround = ground;
        if (ground) {
            groundTicks++;
            airborneTicks = 0;
        } else {
            airborneTicks++;
            groundTicks = 0;
        }
        initialized = true;
    }
}
