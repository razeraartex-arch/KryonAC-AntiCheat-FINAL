package com.kryonac.kryonAC.prediction.velocity;

import com.kryonac.kryonAC.prediction.MovementInput;
import com.kryonac.kryonAC.prediction.PredictionResult;

/**
 * Stateful velocity prediction engine — the "intelligent" core.
 *
 * <p><strong>Why this is stronger than the legacy bounds simulator:</strong>
 * the legacy {@code MovementSimulator} answers "is this tick's speed below some
 * generously-permitted cap?" A cheat that stays under the cap is never flagged.
 * This engine instead answers <em>"is this tick's position the exact output that
 * Minecraft physics produces from the player's stated inputs and carried
 * velocity?"</em> It carries a <strong>predicted</strong> velocity forward
 * (converging toward legal base speed / gravity / drag / friction), so a client
 * that sustains an impossible speed is exposed on the next tick because our
 * prediction has already decayed to the legal value.</p>
 *
 * <p>Techniques reflected here are reimplemented in KryonAC's own style from the
 * general concepts of stateful movement prediction (not copied from any
 * specific project):</p>
 * <ul>
 *   <li>Carry predicted velocity across ticks (position advances with reality,
 *       velocity advances with physics).</li>
 *   <li>Input-driven horizontal target speed (WASD intent tightens the cap).</li>
 *   <li>Airborne decay with gravity + vertical drag; terminal velocity cap.</li>
 *   <li>Ground step-up / landing modeling to avoid false positives.</li>
 *   <li>Grace window for knockback / explosions / riptide so legit momentum is
 *       not misread as cheating.</li>
 * </ul>
 *
 * <p>Pure Java — no Bukkit dependency.</p>
 */
public final class VelocityPredictionEngine {

    // ---- Vanilla physics constants (1.20+ survival) -------------------------
    public static final double GRAVITY = 0.08;
    public static final double AIR_DRAG = 0.98;
    /** Horizontal air friction (x/z decay while airborne). */
    public static final double AIR_FRICTION_FACTOR = 0.91;
    /** Horizontal ground friction (0.6 block friction * 0.91). */
    public static final double GROUND_FRICTION_FACTOR = 0.546;
    public static final double TERMINAL_VELOCITY = -3.92;
    public static final double JUMP_VELOCITY = 0.42;
    public static final double JUMP_BOOST_PER_LEVEL = 0.1;
    public static final double SLOW_FALLING_GRAVITY = 0.01;
    public static final double LEVITATION_PULL = 0.2;

    // ---- Base movement speeds (blocks/tick), matched to legacy simulator ----
    public static final double WALK_BPT = 0.221;
    public static final double SPRINT_BPT = 0.287;
    public static final double SNEAK_BPT = 0.065;
    public static final double SWIM_BPT = 0.155;
    public static final double SPRINT_SWIM_BPT = 0.240;
    public static final double DIAGONAL = Math.sqrt(2.0);

    /** Default per-axis tolerance envelopes (overridable per-instance). */
    public static final double DEFAULT_HORIZONTAL_EPS = 0.02;
    public static final double DEFAULT_VERTICAL_EPS = 0.10;

    /** How many ticks to ignore after a reported external velocity event. */
    public static final int VELOCITY_GRACE_TICKS = 3;

    // ---- Vanilla horizontal movement (LivingEntity.travel) ----------------
    private static final double SPRINT_MULTIPLIER = 1.3;
    /** Ground acceleration is movementSpeed * 0.216 / blockFriction^3. */
    private static final double GROUND_ACCEL_CONSTANT = 0.21600002;
    private static final double AIR_ACCEL = 0.02;
    private static final double AIR_SPRINT_ACCEL = 0.026;
    /** Horizontal impulse a sprint-jump adds in the facing direction. */
    private static final double SPRINT_JUMP_BOOST = 0.2;
    /** Vanilla scales the input vector by 0.98, and by 0.3 while sneaking. */
    private static final double INPUT_SCALE = 0.98;
    private static final double SNEAK_INPUT_SCALE = 0.3;
    private static final double MIN_BLOCK_FRICTION = 0.5;
    /**
     * Vanilla waits 10 ticks between jumps while the key stays down, and forgets the wait the moment the key is
     * released. On stairs the arc is cut short by the next step, so a tapped key fires again every second or third
     * tick; a held key cannot.
     */
    private static final int HELD_KEY_JUMP_DELAY = 10;
    /** Without key information a boost still cannot be claimed on consecutive ticks. */
    private static final int MIN_JUMP_INTERVAL = 2;
    /** A jump tick moves the player up by 0.42; holding the key on the ground is not a jump. */
    private static final double JUMP_EVIDENCE_DY = 0.1;
    /** A rise this far above the bound counts as leaving vanilla physics, not as rounding. */
    private static final double UPWARD_EXCESS_TOLERANCE = 0.02;
    /** Vanilla step height: a player on the ground, or landing on an edge, can be lifted by up to this much. */
    private static final double STEP_HEIGHT = 0.6;
    /**
     * Sneaking holds a player back from walking off an edge by shortening the move, not the velocity. That also applies
     * for the first few ticks after leaving the ground, which is what going down stairs on sneak looks like.
     */
    private static final int SNEAK_EDGE_AIR_TICKS = 3;
    /** Liquid drag and currents are not modelled: they keep a permissive bound. */
    private static final double LIQUID_ACCEL = 0.15;

    private final double horizontalEps;
    private final double verticalEps;

    public VelocityPredictionEngine() {
        this(DEFAULT_HORIZONTAL_EPS, DEFAULT_VERTICAL_EPS);
    }

    public VelocityPredictionEngine(double horizontalEps, double verticalEps) {
        this.horizontalEps = horizontalEps;
        this.verticalEps = verticalEps;
    }

    /** A single predicted tick: horizontal & vertical expected deltas plus mode tag. */
    private record PredictedTick(double predictedH, double predictedVy, String mode,
                                 double predictedHWithoutBoost, boolean boostGranted) {}

    // ------------------------------------------------------------------------
    // Public API
    // ------------------------------------------------------------------------

    /**
     * Compare an observed movement delta against this engine's prediction and
     * return a normalized {@link PredictionResult}. Call {@link #advance} after
     * using the result to carry the predicted velocity into the next tick.
     */
    public PredictionResult validate(VelocityState state, MovementInput input,
                                     double dX, double dY, double dZ) {
        if (state != null) state.traceValid = false;
        if (state == null || !state.initialized || input == null) {
            return PredictionResult.skipped("not-initialized");
        }

        // Grace window handles knockback / explosions / riptide — don't flag legit momentum.
        if (state.velocityGraceTicks > 0 || input.recentlyVelocitized()) {
            return PredictionResult.skipped("velocity-grace");
        }

        double actualH = Math.hypot(dX, dZ);
        PredictedTick tick = predict(state, input, dY);
        state.traceValid = true;
        state.traceVhBefore = state.vh;
        state.tracePredH = tick.predictedH();
        state.tracePredVy = tick.predictedVy();
        state.traceMode = tick.mode();
        state.traceBoost = tick.boostGranted();

        boolean loose = input.gliding() || input.riptiding();
        double epsH = loose ? 1.0 : horizontalEps;
        double epsV = loose ? 1.0 : verticalEps;

        // Horizontal: allow slower movement freely, flag faster beyond envelope.
        double horizOffset = Math.max(0, actualH - tick.predictedH() - epsH);
        boolean horizOk = horizOffset <= 1.0E-9;

        // Vertical: symmetric envelope around predicted delta.
        double minDy = tick.predictedVy() - epsV;
        double maxDy = tick.predictedVy() + epsV;
        if ("land".equals(tick.mode())) {
            // The ground ends the fall: the move can be shorter than the fall speed, and an edge can lift it. A jump
            // that a stair absorbed leaves a rise the player never made, so a landing may also come with no rise.
            minDy = Math.min(tick.predictedVy(), 0.0) - epsV;
            maxDy = Math.max(maxDy, STEP_HEIGHT);
        } else if ("ground".equals(tick.mode())) {
            // Stairs and slabs lift a player who stays on the ground.
            maxDy = Math.max(maxDy, STEP_HEIGHT);
        }
        if (dY > maxDy + UPWARD_EXCESS_TOLERANCE && !loose) {
            state.upwardExcessCount++;
        }
        double vertOffset;
        boolean vertOk;
        if (dY < minDy) {
            vertOffset = minDy - dY;
            vertOk = false;
        } else if (dY > maxDy) {
            vertOffset = dY - maxDy;
            vertOk = false;
        } else {
            vertOffset = 0;
            vertOk = true;
        }

        String detail = String.format(
                "vh=%.3f pred=%.3f h=%.3f(%.3f) dy=%.3f predDy=%.3f[%.3f,%.3f] vy=%.3f g=%s mode=%s pkt=%s",
                state.vh, tick.predictedH(), actualH, tick.predictedH() + epsH,
                dY, tick.predictedVy(), minDy, maxDy, state.vy,
                input.onGround(), tick.mode(), input.hasPacketInput());

        return new PredictionResult(
                horizOffset, vertOffset,
                tick.predictedH() + epsH,
                maxDy, minDy,
                horizOk, vertOk, detail);
    }

    /**
     * Advance the state after a validated/observed tick: update observed position
     * and <strong>predicted</strong> velocity (NOT observed velocity), ground flags
     * and the airborne/ground tick counters.
     */
    public void advance(VelocityState state, MovementInput input,
                        double nx, double ny, double nz, double dX, double dY, double dZ) {
        if (state == null || !state.initialized || input == null) {
            return;
        }

        PredictedTick tick = predict(state, input, dY);
        boolean startGround = state.onGround;

        state.advancePosition(nx, ny, nz);
        state.vh = carriedVelocity(state, input, tick, startGround, Math.hypot(dX, dZ));
        // The boost is spent only when the move really needed it: an auto-step up a slab or stair stays within
        // the bound without it, a jump does not, and claiming it on every tick spends it on every tick.
        boolean boostUsed = tick.boostGranted() && Math.hypot(dX, dZ) > tick.predictedHWithoutBoost();
        state.sinceJumpBoost = boostUsed ? 0 : state.sinceJumpBoost + 1;
        state.prevIntent = rawIntent(input);
        state.prevSneak = input.sneaking();
        state.prevSprint = input.sprinting();
        if (boostUsed) {
            state.jumpReleasedSinceBoost = false;
        } else if (input.hasPacketInput() && !input.packet().jump()) {
            state.jumpReleasedSinceBoost = true;
        }
        if (input.onGround()) state.groundFriction = input.blockFriction();

        // Vertical carry (match validate's vertical branch).
        boolean prevGround = state.onGround;
        boolean curGround = input.onGround();
        if (curGround) {
            state.vy = 0;
        } else if (prevGround) {
            boolean jumped = jumpIntended(input);
            state.vy = jumped
                    ? JUMP_VELOCITY + input.jumpBoostLevel() * JUMP_BOOST_PER_LEVEL
                    : gravityRecurrence(0, input);
        } else {
            state.vy = tick.predictedVy();
        }

        state.prevOnGround = prevGround;
        state.onGround = curGround;
        if (curGround) {
            state.groundTicks++;
            state.airborneTicks = 0;
        } else {
            state.airborneTicks++;
            state.groundTicks = 0;
        }

        // Grace handling: a reported external velocity event opens a short window.
        if (input.recentlyVelocitized()) {
            state.velocityGraceTicks = VELOCITY_GRACE_TICKS;
        } else if (state.velocityGraceTicks > 0) {
            state.velocityGraceTicks--;
        }
    }

    // ------------------------------------------------------------------------
    // Prediction model
    // ------------------------------------------------------------------------

    private PredictedTick predict(VelocityState state, MovementInput input, double dY) {
        boolean prevGround = state.onGround;
        boolean curGround = input.onGround();

        // ---- Vertical ----
        double predVy;
        String mode;
        if (input.levitationLevel() > 0) {
            double target = 0.05 * (input.levitationLevel() + 1);
            predVy = state.vy + (target - state.vy) * LEVITATION_PULL;
            mode = "levitation";
        } else if (input.gliding()) {
            predVy = 0;
            mode = "elytra";
        } else if (input.riptiding()) {
            predVy = 0;
            mode = "riptide";
        } else if (curGround) {
            if (prevGround) {
                // stayed grounded: small sink / step-up band
                predVy = clamp(state.vy, -0.9, 0.5);
                mode = "ground";
            } else {
                // landing tick: delta can be the full falling velocity (down only)
                predVy = Math.max(state.vy, TERMINAL_VELOCITY);
                mode = "land";
            }
        } else if (prevGround) {
            if (jumpIntended(input)) {
                predVy = JUMP_VELOCITY + input.jumpBoostLevel() * JUMP_BOOST_PER_LEVEL;
                mode = "jump";
            } else {
                predVy = gravityRecurrence(0, input);
                mode = "air-from-ground";
            }
        } else {
            predVy = gravityRecurrence(state.vy, input);
            mode = input.inWater() || input.inLava() ? "swim" : "air";
        }

        // ---- Horizontal ----
        double predH;
        double predHWithoutBoost;
        boolean boostGranted = false;
        boolean hasIntent = movementIntent(state, input);
        if (input.gliding() || input.riptiding()) {
            predH = 1.2;
            predHWithoutBoost = predH;
        } else if (input.inWater() || input.inLava()) {
            predH = Math.max(state.vh + LIQUID_ACCEL,
                    hasIntent ? inputSpeed(input) * intentMagnitude(input) : 0.0);
            predHWithoutBoost = predH;
        } else {
            predHWithoutBoost = state.vh + accelerationBound(state, input, hasIntent);
            boostGranted = jumpBoostAllowed(state, input, dY);
            predH = predHWithoutBoost + (boostGranted ? SPRINT_JUMP_BOOST : 0.0);
        }

        return new PredictedTick(predH, predVy, mode, predHWithoutBoost, boostGranted);
    }

    private double gravityRecurrence(double baseVy, MovementInput input) {
        if (input.inWater() || input.inLava()) {
            return (baseVy - GRAVITY * 0.5) * AIR_DRAG;
        }
        double g = input.slowFalling() ? SLOW_FALLING_GRAVITY : GRAVITY;
        return Math.max((baseVy - g) * AIR_DRAG, TERMINAL_VELOCITY);
    }

    /** Base horizontal speed implied by the current movement context. */
    public double inputSpeed(MovementInput input) {
        double base;
        if (input.inWater() || input.inLava()) {
            base = input.sprinting() ? SPRINT_SWIM_BPT : SWIM_BPT;
        } else if (input.sneaking()) {
            base = SNEAK_BPT;
        } else if (input.sprinting()) {
            base = SPRINT_BPT;
        } else {
            base = WALK_BPT;
        }
        if (input.speedLevel() > 0) {
            base *= 1.0 + input.speedLevel() * 0.2;
        }
        if (input.jumpBoostLevel() > 0) {
            base += input.jumpBoostLevel() * 0.02;
        }
        if (input.onIce()) {
            base *= input.iceMultiplier();
        }
        if (input.onSoulSand()) {
            base *= 0.4;
        }
        base *= input.tpsScale();
        base += input.pingTolerance();
        return base;
    }

    /**
     * Velocity carried into the next tick: this tick's displacement (never credited beyond what was legal)
     * after the friction vanilla applies from the ground state at the start of the tick.
     */
    private double carriedVelocity(VelocityState state, MovementInput input, PredictedTick tick,
                                   boolean startGround, double actualH) {
        boolean trusted = state.velocityGraceTicks > 0 || input.recentlyVelocitized()
                || input.gliding() || input.riptiding() || input.inWater() || input.inLava();
        boolean edgeHeldBack = input.sneaking() && (startGround || state.airborneTicks <= SNEAK_EDGE_AIR_TICKS);
        double displacement = trusted ? actualH
                : edgeHeldBack ? tick.predictedH()
                : Math.min(actualH, tick.predictedH());
        double friction = startGround
                ? Math.max(MIN_BLOCK_FRICTION, Math.max(state.groundFriction, input.blockFriction()))
                        * AIR_FRICTION_FACTOR
                : AIR_FRICTION_FACTOR;
        return displacement * friction;
    }

    /**
     * Largest horizontal speed gain one tick of input can add on top of the carried velocity.
     * Ground: movementSpeed * 0.216 / blockFriction^3. Air: a flat 0.02 (0.026 sprinting).
     */
    private double accelerationBound(VelocityState state, MovementInput input, boolean hasIntent) {
        double accel = 0.0;
        if (hasIntent) {
            // Sprinting counts if it was on this tick or the last; sneaking only if it was on for both.
            boolean sprinting = input.sprinting() || state.prevSprint;
            boolean sneaking = input.sneaking() && state.prevSneak;
            if (state.onGround) {
                double friction = Math.max(MIN_BLOCK_FRICTION,
                        Math.min(state.groundFriction, input.blockFriction()));
                accel = movementSpeed(input, sprinting) * GROUND_ACCEL_CONSTANT / (friction * friction * friction);
            } else {
                accel = sprinting ? AIR_SPRINT_ACCEL : AIR_ACCEL;
            }
            accel *= INPUT_SCALE;
            if (sneaking) accel *= SNEAK_INPUT_SCALE;
        }
        return accel + input.pingTolerance();
    }

    /** A sprint-jump adds 0.2 on the tick the player leaves the ground, at most once per jump arc. */
    private boolean jumpBoostAllowed(VelocityState state, MovementInput input, double dY) {
        boolean mayJump = !input.hasPacketInput() || input.packet().jump();
        boolean delayOver = input.hasPacketInput()
                ? state.jumpReleasedSinceBoost || state.sinceJumpBoost >= HELD_KEY_JUMP_DELAY - 1
                : state.sinceJumpBoost >= MIN_JUMP_INTERVAL;
        return state.onGround && (input.sprinting() || state.prevSprint) && mayJump && dY > JUMP_EVIDENCE_DY
                && delayOver;
    }

    /** The server-side movement speed already includes potion effects, speed commands and enchantments. */
    private double movementSpeed(MovementInput input, boolean sprinting) {
        double speed = input.walkSpeed();
        if (sprinting) speed *= SPRINT_MULTIPLIER;
        return speed;
    }

    /** Intent on this tick or the last: a key released this tick still drove the movement of this tick. */
    private boolean movementIntent(VelocityState state, MovementInput input) {
        return rawIntent(input) || state.prevIntent;
    }

    private boolean rawIntent(MovementInput input) {
        if (input.hasPacketInput()) {
            return input.packet().hasMovementIntent();
        }
        // No packet input available: assume the player has movement intent.
        // This avoids false positives for airborne players when we can't observe
        // their WASD state — being permissive here is safer than flagging legit movement.
        return true;
    }

    private double intentMagnitude(MovementInput input) {
        if (!input.hasPacketInput()) {
            return 1.0;
        }
        double mag = input.packet().wasdMagnitude();
        if (mag < 0) {
            return 1.0;
        }
        return Math.max(1.0, Math.min(DIAGONAL, mag));
    }

    private boolean jumpIntended(MovementInput input) {
        return input.hasPacketInput() && input.packet().jump();
    }

    private static double clamp(double v, double lo, double hi) {
        return Math.max(lo, Math.min(hi, v));
    }
}


