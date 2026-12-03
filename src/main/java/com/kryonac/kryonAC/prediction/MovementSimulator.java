package com.kryonac.kryonAC.prediction;

/**
 * Minecraft movement physics simulator (1.20+ constants).
 * Pure Java — no Bukkit dependency — for testability and reuse across checks.
 */
public final class MovementSimulator {

    public static final double GRAVITY = 0.08;
    public static final double AIR_DRAG = 0.98;
    public static final double GROUND_FRICTION = 0.6;
    public static final double GROUND_FRICTION_MODIFIER = 0.91;
    public static final double JUMP_VELOCITY = 0.42;
    public static final double TERMINAL_VELOCITY = -3.92;
    public static final double SLOW_FALLING_GRAVITY = 0.01;
    public static final double WALK_BPT = 0.221;
    public static final double SPRINT_BPT = 0.287;
    public static final double SNEAK_BPT = 0.065;
    public static final double SWIM_BPT = 0.155;
    public static final double SPRINT_SWIM_BPT = 0.240;
    public static final double DIAGONAL = Math.sqrt(2.0);

    private MovementSimulator() {}

    /**
     * Maximum horizontal blocks-per-tick for the given movement context.
     */
    public static double maxHorizontalBlocksPerTick(MovementInput input) {
        if (input.gliding() || input.riptiding()) {
            return 1.2;
        }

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
            base *= 1.0 + (input.speedLevel() * 0.2);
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

        // Worst-case diagonal strafe
        base *= DIAGONAL;
        base *= input.tpsScale();
        base += input.pingTolerance();
        return base;
    }

    /**
     * Predict vertical delta bounds for the next tick from current state.
     *
     * @return double[2] = { minDy, maxDy }
     */
    public static double[] verticalBounds(MovementState state, MovementInput input) {
        if (input.recentlyVelocitized()) {
            return new double[]{-4.0, 4.0};
        }
        if (input.levitationLevel() > 0) {
            double up = 0.05 * (input.levitationLevel() + 1);
            return new double[]{-0.1, up + 0.15};
        }
        if (input.gliding()) {
            return new double[]{-0.6, 0.1};
        }
        if (input.riptiding()) {
            return new double[]{-1.5, 1.5};
        }
        if (input.inWater() || input.inLava()) {
            double vy = state.velocityY * AIR_DRAG;
            if (!input.onGround()) {
                vy -= input.slowFalling() ? SLOW_FALLING_GRAVITY : GRAVITY * 0.5;
            }
            return band(vy, 0.12);
        }

        if (state.onGround && input.onGround()) {
            // Ground: small step-up allowance, slight sink on edges
            double jumpCap = JUMP_VELOCITY + (input.jumpBoostLevel() * 0.1);
            return new double[]{-0.42, jumpCap};
        }

        // Airborne — apply gravity to prior vertical velocity
        double vy = state.velocityY;
        if (vy == 0 && !state.onGround) {
            vy = state.lastDeltaY;
        }
        if (input.slowFalling()) {
            vy = Math.max(vy - SLOW_FALLING_GRAVITY, TERMINAL_VELOCITY);
        } else {
            vy = vy * AIR_DRAG - GRAVITY;
        }
        vy = Math.max(vy, TERMINAL_VELOCITY);

        // Generous band for knockback / pistons / chunk borders
        return band(vy, 0.08 + input.pingTolerance());
    }

    private static double[] band(double center, double tolerance) {
        return new double[]{center - tolerance - 0.08, center + tolerance + 0.08};
    }

    /**
     * Compare an actual movement delta against simulator bounds.
     */
    public static PredictionResult validate(
            MovementState state,
            MovementInput input,
            double deltaX,
            double deltaY,
            double deltaZ
    ) {
        if (!state.initialized) {
            return PredictionResult.skipped("uninitialized");
        }

        double horizontal = Math.sqrt(deltaX * deltaX + deltaZ * deltaZ);
        double maxHoriz = maxHorizontalBlocksPerTick(input);

        // Packet input: tighten cap to WASD intent (Grim-style)
        if (input.hasPacketInput()) {
            PacketInputState pkt = input.packet();
            double inputMag = pkt.wasdMagnitude();
            if (inputMag < 0.01 && horizontal > 0.06 && !input.recentlyVelocitized()) {
                maxHoriz = Math.min(maxHoriz, 0.04);
            } else if (inputMag >= 0) {
                double inputCap = maxHoriz * Math.min(1.414, inputMag + 0.06);
                maxHoriz = Math.min(maxHoriz, inputCap);
            }
            // Client ground spoof: claims on ground while falling fast
            if (pkt.clientOnGround() && deltaY < -0.2 && state.airborneTicks > 2) {
                return fail(horizontal, maxHoriz, deltaY, state, input,
                        "packet-ground-spoof");
            }
        }

        double horizOffset = Math.max(0, horizontal - maxHoriz);
        boolean horizOk = horizOffset <= 0.001;

        double[] vBounds = verticalBounds(state, input);
        double minDy = vBounds[0];
        double maxDy = vBounds[1];

        // Packet jump validation
        if (input.hasPacketInput() && input.packet().jump() && state.onGround && deltaY > maxDy + 0.05) {
            return fail(horizontal, maxHoriz, deltaY, state, input, "packet-jump-excess");
        }
        if (input.hasPacketInput() && !input.packet().jump() && state.onGround && deltaY > JUMP_VELOCITY + 0.15
                && input.jumpBoostLevel() == 0) {
            return fail(horizontal, maxHoriz, deltaY, state, input, "jump-without-input");
        }

        double vertOffset;
        boolean vertOk;

        if (deltaY < minDy) {
            vertOffset = minDy - deltaY;
            vertOk = vertOffset <= 0.001;
        } else if (deltaY > maxDy) {
            vertOffset = deltaY - maxDy;
            vertOk = vertOffset <= 0.001;
        } else {
            vertOffset = 0;
            vertOk = true;
        }

        String detail = String.format(
                "h=%.3f/%.3f dy=%.3f [%.3f,%.3f] vy=%.3f ground=%s pkt=%s wasd=%.2f",
                horizontal, maxHoriz, deltaY, minDy, maxDy, state.velocityY, input.onGround(),
                input.hasPacketInput(), input.hasPacketInput() ? input.packet().wasdMagnitude() : -1
        );

        return new PredictionResult(
                horizOffset,
                vertOffset,
                maxHoriz,
                maxDy,
                minDy,
                horizOk,
                vertOk,
                detail
        );
    }

    private static PredictionResult fail(double horizontal, double maxHoriz, double deltaY,
                                          MovementState state, MovementInput input, String reason) {
        return new PredictionResult(
                Math.max(0, horizontal - maxHoriz),
                Math.abs(deltaY),
                maxHoriz,
                0,
                0,
                false,
                false,
                reason + " " + String.format("dy=%.3f vy=%.3f", deltaY, state.velocityY)
        );
    }

    /**
     * Advance internal state after a validated (or observed) tick.
     */
    public static void advance(MovementState state, double nx, double ny, double nz, boolean onGround) {
        state.applyMove(nx, ny, nz, onGround);
    }
}
