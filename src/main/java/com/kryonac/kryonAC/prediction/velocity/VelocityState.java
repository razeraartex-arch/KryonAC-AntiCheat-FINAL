package com.kryonac.kryonAC.prediction.velocity;

/**
 * Per-player velocity state for stateful movement prediction.
 *
 * <p>This is the heart of the "intelligent" (Grim-style) approach: instead of
 * storing only loose bounds, we carry a <em>predicted</em> velocity forward
 * from tick to tick. The predicted velocity converges toward the legal value
 * (base speed, gravity, drag, friction) regardless of what the client actually
 * reports, so a cheat that sustains an impossible speed is exposed on the very
 * next tick — sustained overspeed cannot masquerade as momentum.</p>
 *
 * <p>Pure Java — no Bukkit dependency — for testability and reuse across checks.</p>
 */
public final class VelocityState {

    /** Observed position (advanced using the actual incoming location). */
    public double x, y, z;

    /**
     * Predicted horizontal velocity magnitude (blocks/tick). This is the value
     * the simulation produces, NOT the observed velocity — that is what makes
     * sustained-speed cheats detectable.
     */
    public double vh;

    /** Predicted vertical velocity (blocks/tick, +up). Same principle as {@link #vh}. */
    public double vy;

    /** Grounded state as of the end of the previous tick. */
    public boolean onGround;

    /** Grounded state as of two ticks ago (used to detect "just left ground" for jumps). */
    public boolean prevOnGround;

    public int airborneTicks;
    public int groundTicks;

    /** Ticks since the player last left the ground: a sprint-jump boost needs a real jump arc in between. */
    public int sinceJumpBoost = 99;

    /** The jump key was let go after the last boost: vanilla resets its jump delay when the key is released. */
    public boolean jumpReleasedSinceBoost = true;

    /** Friction of the block the player last stood on: a jump starts from it, whatever is below mid-air. */
    public double groundFriction = 0.6;
    public boolean initialized;

    /**
     * The keys of the previous tick. The client reports a key change in the packet of the tick it happens, but the
     * movement of that tick still ran on the old state (the pose lags the sneak key by a tick), so a bound that
     * trusted only the current keys would be too tight on every change.
     */
    public boolean prevIntent, prevSneak, prevSprint;

    // ---- Debug trace only: what the last validate() predicted ----
    public boolean traceValid;
    public double traceVhBefore, tracePredH, tracePredVy;
    public String traceMode = "";
    public boolean traceBoost;

    /**
     * How many ticks rose above the physical bound. Each check remembers the count it saw last, so any number
     * of checks can ask whether a rise left vanilla physics since they last looked.
     */
    public long upwardExcessCount;

    /** Ground claims made with no block close below, counted over the whole session (a NoFall check follows it). */
    public long groundSpoofCount;
    public double lastSpoofDistance;
    /** The last position whose distance to the ground was measured, so a player standing still costs nothing. */
    public boolean groundCheckKnown;
    public double groundCheckX, groundCheckY, groundCheckZ, groundCheckDistance;

    /**
     * Recent large velocity (knockback, explosion, riptide) reset window markers.
     * Reset to false after a configured grace period so legit momentum isn't flagged.
     */
    public int velocityGraceTicks;

    /**
     * Initialize state for a newly seen player. The first movement tick is always
     * "warmed up" at the observed position so prediction has a sane starting point.
     */
    public void reset(double x, double y, double z, boolean onGround) {
        this.x = x;
        this.y = y;
        this.z = z;
        this.vh = 0;
        this.vy = 0;
        this.onGround = onGround;
        this.prevOnGround = onGround;
        this.airborneTicks = onGround ? 0 : 1;
        this.groundTicks = onGround ? 1 : 0;
        this.velocityGraceTicks = 0;
        this.sinceJumpBoost = 99;
        this.jumpReleasedSinceBoost = true;
        this.prevIntent = false;
        this.prevSneak = false;
        this.prevSprint = false;
        this.groundFriction = 0.6;
        this.initialized = true;
    }

    public void advancePosition(double nx, double ny, double nz) {
        this.x = nx;
        this.y = ny;
        this.z = nz;
    }
}
