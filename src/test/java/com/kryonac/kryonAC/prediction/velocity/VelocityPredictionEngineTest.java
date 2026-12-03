package com.kryonac.kryonAC.prediction.velocity;

import com.kryonac.kryonAC.prediction.MovementInput;
import com.kryonac.kryonAC.prediction.PacketInputState;
import com.kryonac.kryonAC.prediction.PredictionResult;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Verification for the stateful velocity prediction engine. The horizontal bound is vanilla's own
 * equation (carried velocity x friction + the largest acceleration one tick of input can add), so legal
 * movement is generated here with those equations and must never exceed the bound, while the speed
 * cheats must exceed it within a few ticks.
 */
class VelocityPredictionEngineTest {

    private static final double OFFSET_THRESHOLD = 0.03;
    private static final double STONE = 0.6;
    private static final double ICE = 0.98;

    private final VelocityPredictionEngine engine = new VelocityPredictionEngine();

    // ---- input builders ---------------------------------------------------

    private static MovementInput withPacket(boolean onGround, PacketInputState pkt) {
        return new MovementInput(onGround, false, false, false, false, false, false, false,
                0, 0, 0, false, false, false, 1.0, 1.0, 0.0, pkt);
    }

    private static PacketInputState forwardPkt() {
        return new PacketInputState(true, true, true, false, false, false, false, false, false, 0f, 1.0);
    }

    private static PacketInputState noIntentPkt() {
        return new PacketInputState(true, true, false, false, false, false, false, false, false, 0f, 0.0);
    }

    private static PacketInputState jumpPkt() {
        return new PacketInputState(true, false, false, false, false, false, true, false, false, 0f, 0.0);
    }

    // ---- vanilla physics used to generate legal movement ---------------------

    /** LivingEntity.travel on the ground and in the air. */
    private static final class Vanilla {
        double carried;
        boolean ground = true;
        double baseSpeed = 0.1;

        double tick(boolean sprint, boolean keys, boolean jumpBoost, double blockFriction) {
            double accel = 0.0;
            if (keys) {
                double movementSpeed = baseSpeed * (sprint ? 1.3 : 1.0);
                accel = (ground
                        ? movementSpeed * 0.21600002 / (blockFriction * blockFriction * blockFriction)
                        : (sprint ? 0.026 : 0.02)) * 0.98;
            }
            if (ground && jumpBoost) accel += 0.2;
            double displacement = carried + accel;
            carried = displacement * (ground ? blockFriction * 0.91 : 0.91);
            return displacement;
        }
    }

    /** Feeds the engine one packet per tick and keeps the worst horizontal offset. */
    private static final class Run {
        final VelocityPredictionEngine engine = new VelocityPredictionEngine();
        final VelocityState state = new VelocityState();
        double maxOffset;
        double lastVertical;
        boolean sneak;
        double walkSpeed = 0.1;

        Run() {
            state.reset(0, 64, 0, true);
        }

        double feed(double displacement, boolean groundAfter, boolean sprint, boolean keys,
                    boolean jumpKey, double blockFriction) {
            return feed(displacement, 0.0, groundAfter, sprint, keys, jumpKey, blockFriction);
        }

        double feed(double displacement, double dy, boolean groundAfter, boolean sprint, boolean keys,
                    boolean jumpKey, double blockFriction) {
            PacketInputState pkt = new PacketInputState(true, groundAfter, keys, false, false, false,
                    jumpKey, sneak, sprint, 0f, keys ? 1.0 : 0.0);
            MovementInput in = new MovementInput(groundAfter, sprint, sneak, false, false, false, false, false,
                    0, 0, 0, false, false, false, 1.0, 1.0, 0.0, pkt, blockFriction, walkSpeed);
            PredictionResult result = engine.validate(state, in, displacement, dy, 0);
            engine.advance(state, in, state.x + displacement, state.y + dy, state.z, displacement, dy, 0);
            double offset = result.horizontalOffset();
            lastVertical = result.verticalOffset();
            maxOffset = Math.max(maxOffset, offset);
            return offset;
        }
    }

    // ---- tests ------------------------------------------------------------

    @Test
    void firstWalkingTickMatchesTheVanillaFigure() {
        VelocityState s = new VelocityState();
        s.reset(0, 64, 0, true);

        PredictionResult legal = engine.validate(s, withPacket(true, forwardPkt()), 0.098, 0, 0);
        assertTrue(legal.withinBounds(), legal.detail());

        // The old per-tick cap of 0.28 from a standstill is not reachable: vanilla adds 0.098.
        PredictionResult cheat = engine.validate(s, withPacket(true, forwardPkt()), 0.28, 0, 0);
        assertFalse(cheat.withinHorizontalBounds(), cheat.detail());
    }

    @Test
    void walkingAndSprintingReachTheVanillaSteadyState() {
        Run walk = new Run();
        Vanilla walker = new Vanilla();
        double displacement = 0;
        for (int i = 0; i < 80; i++) {
            displacement = walker.tick(false, true, false, STONE);
            assertEquals(0.0, walk.feed(displacement, true, false, true, false, STONE), 1.0E-9, "walk tick " + i);
        }
        assertEquals(0.2159, displacement, 0.001, "walking speed on stone (blocks/tick)");

        Run sprint = new Run();
        Vanilla sprinter = new Vanilla();
        for (int i = 0; i < 80; i++) {
            displacement = sprinter.tick(true, true, false, STONE);
            assertEquals(0.0, sprint.feed(displacement, true, true, true, false, STONE), 1.0E-9, "sprint tick " + i);
        }
        assertEquals(0.2806, displacement, 0.001, "sprinting speed on stone (blocks/tick)");
    }

    @Test
    void sprintJumpChainStaysWithinTheBound() {
        Run run = new Run();
        Vanilla v = new Vanilla();
        for (int i = 0; i < 20; i++) {
            run.feed(v.tick(true, true, false, STONE), true, true, true, false, STONE);
        }
        for (int hop = 0; hop < 6; hop++) {
            // jump tick: leaves the ground with the sprint boost
            double jump = v.tick(true, true, true, STONE);
            v.ground = false;
            assertEquals(0.0, run.feed(jump, 0.42, false, true, true, true, STONE), 1.0E-9, "jump tick of hop " + hop);
            // twelve ticks of air, the last one lands
            for (int air = 0; air < 11; air++) {
                boolean lands = air == 10;
                double d = v.tick(true, true, false, STONE);
                if (lands) v.ground = true;
                assertEquals(0.0, run.feed(d, lands, true, true, true, STONE), 1.0E-9, "air tick " + air + " of hop " + hop);
            }
        }
    }

    @Test
    void iceBuildsUpSlowlyAndStaysWithinTheBound() {
        Run run = new Run();
        Vanilla v = new Vanilla();
        Vanilla stone = new Vanilla();
        double iceAfterFive = 0;
        double stoneAfterFive = 0;
        for (int i = 0; i < 100; i++) {
            double d = v.tick(false, true, false, ICE);
            double s = stone.tick(false, true, false, STONE);
            if (i == 4) {
                iceAfterFive = d;
                stoneAfterFive = s;
            }
            assertEquals(0.0, run.feed(d, true, false, true, false, ICE), 1.0E-9, "ice tick " + i);
        }
        assertTrue(iceAfterFive < stoneAfterFive, "ice accelerates more slowly than stone");

        // Releasing the keys on ice keeps sliding (0.98 * 0.91 per tick), still within the bound.
        for (int i = 0; i < 20; i++) {
            double d = v.tick(false, false, false, ICE);
            assertEquals(0.0, run.feed(d, true, false, false, false, ICE), 1.0E-9, "ice slide tick " + i);
        }
    }

    @Test
    void sliding_like_ice_on_stone_is_flagged() {
        // A speed hack that makes the player slide: ice physics fed to an engine that sees stone underfoot.
        Run run = new Run();
        Vanilla slide = new Vanilla();
        double worst = 0;
        for (int i = 0; i < 40; i++) {
            worst = Math.max(worst, run.feed(slide.tick(false, true, false, ICE), true, false, true, false, STONE));
        }
        for (int i = 0; i < 10; i++) {
            worst = Math.max(worst, run.feed(slide.tick(false, false, false, ICE), true, false, false, false, STONE));
        }
        assertTrue(worst > OFFSET_THRESHOLD, "stone friction cannot produce an ice slide, worst offset " + worst);
    }

    @Test
    void wurstSpeedHackFixtureIsFlaggedWithinSixPackets() {
        // First packets of a recorded Wurst SpeedHack run, walking on stone: displacement and the
        // on_ground flag the client claimed.
        double[] displacement = {0.098, 0.224, 0.148, 0.369, 0.227, 0.499};
        boolean[] ground = {true, false, true, false, true, false};

        Run run = new Run();
        int flagged = 0;
        double last = 0;
        for (int i = 0; i < displacement.length; i++) {
            last = run.feed(displacement[i], ground[i], false, true, false, STONE);
            if (last > OFFSET_THRESHOLD) flagged++;
        }
        assertTrue(flagged >= 3, "flagged packets: " + flagged);
        assertTrue(last > 0.2, "last packet must be far outside the bound: " + last);
    }

    @Test
    void aGroundTickWithTheJumpKeyHeldBeforeTheJumpKeepsTheBoost() {
        // Bunny hopping: land, slide one tick with the key already held, then jump. The key alone must not
        // spend the sprint-jump boost, otherwise the real jump tick is judged without it.
        Run run = new Run();
        Vanilla v = new Vanilla();
        for (int i = 0; i < 20; i++) {
            run.feed(v.tick(true, true, false, STONE), true, true, true, false, STONE);
        }
        for (int hop = 0; hop < 5; hop++) {
            double slide = v.tick(true, true, false, STONE);
            assertEquals(0.0, run.feed(slide, true, true, true, true, STONE), 1.0E-9, "ground tick of hop " + hop);
            double jump = v.tick(true, true, true, STONE);
            v.ground = false;
            assertEquals(0.0, run.feed(jump, 0.42, false, true, true, true, STONE), 1.0E-9, "jump tick of hop " + hop);
            for (int air = 0; air < 11; air++) {
                boolean lands = air == 10;
                double d = v.tick(true, true, false, STONE);
                if (lands) v.ground = true;
                assertEquals(0.0, run.feed(d, lands, true, true, true, STONE), 1.0E-9,
                        "air tick " + air + " of hop " + hop);
            }
        }
    }

    @Test
    void stepUpTicksOnSlabsAndStairsDoNotSpendTheJumpBoost() {
        // Climbing a slab staircase while sprinting with the jump key held: auto-steps (up 0.5, still on the
        // ground) a couple of ticks before the jump must not use up the sprint-jump boost.
        Run run = new Run();
        Vanilla v = new Vanilla();
        for (int i = 0; i < 20; i++) {
            run.feed(v.tick(true, true, false, STONE), true, true, true, false, STONE);
        }
        for (int hop = 0; hop < 4; hop++) {
            for (int step = 0; step < 2; step++) {
                double stepTick = v.tick(true, true, false, STONE);
                assertEquals(0.0, run.feed(stepTick, 0.5, true, true, true, true, STONE), 1.0E-9,
                        "step " + step + " of hop " + hop);
            }
            double jump = v.tick(true, true, true, STONE);
            v.ground = false;
            assertEquals(0.0, run.feed(jump, 0.42, false, true, true, true, STONE), 1.0E-9,
                    "jump tick of hop " + hop);
            for (int air = 0; air < 7; air++) {
                boolean lands = air == 6;
                double d = v.tick(true, true, false, STONE);
                if (lands) v.ground = true;
                assertEquals(0.0, run.feed(d, lands, true, true, true, STONE), 1.0E-9,
                        "air tick " + air + " of hop " + hop);
            }
        }
    }

    @Test
    void aBoostedWalkingSpeedFromTheServerRaisesTheBound() {
        // The server gives this player 1.4x walking speed (speed command, effect or enchantment).
        Run run = new Run();
        run.walkSpeed = 0.14;
        Vanilla v = new Vanilla();
        v.baseSpeed = 0.14;
        double displacement = 0;
        for (int i = 0; i < 60; i++) {
            displacement = v.tick(true, true, false, STONE);
            assertEquals(0.0, run.feed(displacement, true, true, true, false, STONE), 1.0E-9, "tick " + i);
        }
        assertEquals(0.2806 * 1.4, displacement, 0.002, "sprint speed with 1.4x walking speed");

        // The same displacements from a player the server did not speed up are an overspeed.
        Run normal = new Run();
        Vanilla fast = new Vanilla();
        fast.baseSpeed = 0.14;
        double worst = 0;
        for (int i = 0; i < 20; i++) {
            worst = Math.max(worst, normal.feed(fast.tick(true, true, false, STONE), true, true, true, false, STONE));
        }
        assertTrue(worst > OFFSET_THRESHOLD, "boosted speed on a normal player, worst offset " + worst);
    }

    @Test
    void theJumpBoostNeedsAnUpwardTick() {
        Run run = new Run();
        Vanilla v = new Vanilla();
        for (int i = 0; i < 20; i++) {
            run.feed(v.tick(true, true, false, STONE), true, true, true, false, STONE);
        }
        // The boost without any vertical movement: claiming the ground while sliding 0.2 faster.
        double offset = run.feed(v.tick(true, true, true, STONE), 0.0, true, true, true, true, STONE);
        assertTrue(offset > OFFSET_THRESHOLD, "a boost on a flat tick, offset " + offset);
    }

    @Test
    void aLandingShorterThanTheFallIsLegal() {
        // The ground ends the fall early: stepping off a ledge and landing on a block that is closer than the free fall.
        Run run = new Run();
        run.feed(0, 0.0, true, false, false, false, STONE);
        run.feed(0, -0.0784, false, false, false, false, STONE);
        run.feed(0, -0.1552, false, false, false, false, STONE);
        run.feed(0, -0.2313, false, false, false, false, STONE);
        run.feed(0, -0.121, true, false, false, false, STONE);
        assertEquals(0.0, run.lastVertical, 1.0E-9, "a landing that is shorter than the fall speed");
    }

    @Test
    void aLandingCannotFallFartherThanThePhysicsAllow() {
        Run run = new Run();
        run.feed(0, 0.0, true, false, false, false, STONE);
        run.feed(0, -0.0784, false, false, false, false, STONE);
        run.feed(0, -0.1552, false, false, false, false, STONE);
        run.feed(0, -1.5, true, false, false, false, STONE);
        assertTrue(run.lastVertical > 0.0, "falling much faster than gravity is still flagged");
    }

    @Test
    void stairsAndSlabsLiftAWalkingPlayer() {
        Run run = new Run();
        run.feed(0.098, 0.0, true, false, true, false, STONE);
        run.feed(0.1, 0.5, true, false, true, false, STONE);
        assertEquals(0.0, run.lastVertical, 1.0E-9, "a half-block step on the ground");
    }

    @Test
    void aJumpTheStairAbsorbedLandsWithNoRise() {
        Run run = new Run();
        run.feed(0.098, 0.0, true, true, true, false, STONE);
        run.feed(0.3, 0.42, false, true, true, true, STONE);
        run.feed(0.2, 0.0, true, true, true, true, STONE);
        assertEquals(0.0, run.lastVertical, 1.0E-9, "the jump never lifted the player, the next tick is a landing");
    }

    @Test
    void pressingSneakDoesNotSlowTheTickItIsPressedOn() {
        // The pose follows the key a tick later: the move of the tick the key goes down still runs at full speed.
        Run run = new Run();
        Vanilla v = new Vanilla();
        for (int i = 0; i < 30; i++) {
            run.feed(v.tick(true, true, false, STONE), true, true, true, false, STONE);
        }
        run.sneak = true;
        double offset = run.feed(v.tick(true, true, false, STONE), true, true, true, false, STONE);
        assertEquals(0.0, offset, 1.0E-9, "the tick sneak was pressed");
    }

    @Test
    void sneakingKeptDownStillLimitsTheSpeed() {
        Run run = new Run();
        Vanilla v = new Vanilla();
        for (int i = 0; i < 30; i++) {
            run.feed(v.tick(true, true, false, STONE), true, true, true, false, STONE);
        }
        run.sneak = true;
        double worst = 0;
        for (int i = 0; i < 10; i++) {
            worst = Math.max(worst, run.feed(v.tick(true, true, false, STONE), true, true, true, false, STONE));
        }
        assertTrue(worst > OFFSET_THRESHOLD, "sprint speed while holding sneak, worst offset " + worst);
    }

    @Test
    void sneakingAtAnEdgeShortensTheMoveNotTheVelocity() {
        // Sneaking holds a player back from the edge: one tick moves almost nothing, the next goes on at speed.
        Run run = new Run();
        run.sneak = true;
        double worst = 0;
        double[] moves = {0.06, 0.063, 0.0645, 0.003, 0.06, 0.0645};
        for (double move : moves) {
            worst = Math.max(worst, run.feed(move, true, false, true, false, STONE));
        }
        assertTrue(worst <= OFFSET_THRESHOLD, "an edge-held move followed by a normal one, worst offset " + worst);
    }

    @Test
    void aVanillaJumpLeavesNoUpwardExcess() {
        Run run = new Run();
        run.feed(0, 0.0, true, false, false, false, STONE);
        double[] rises = {0.42, 0.3332, 0.2481, 0.1655, 0.0834, 0.0030};
        for (double rise : rises) {
            run.feed(0, rise, false, false, false, true, STONE);
        }
        assertEquals(0L, run.state.upwardExcessCount, "a normal jump rises exactly as far as physics allows");
    }

    @Test
    void aHigherThanVanillaJumpLeavesUpwardExcess() {
        Run run = new Run();
        run.feed(0, 0.0, true, false, false, false, STONE);
        double[] rises = {0.62, 0.5, 0.43, 0.36, 0.3, 0.24};
        for (double rise : rises) {
            run.feed(0, rise, false, false, false, true, STONE);
        }
        assertTrue(run.state.upwardExcessCount > 0, "a jump 0.2 stronger than vanilla must leave evidence");
    }

    @Test
    void aTappedJumpKeyRepeatsTheBoostOnStairs() {
        // Climbing stairs the arc is cut short by the next step, so a player tapping the key (down, down, up)
        // or (down, up) jumps again every third or second tick. Vanilla forgets the jump delay on release.
        for (int spacing = 2; spacing <= 3; spacing++) {
            Run run = new Run();
            Vanilla v = new Vanilla();
            for (int i = 0; i < 20; i++) {
                run.feed(v.tick(true, true, false, STONE), true, true, true, false, STONE);
            }
            double worst = 0;
            for (int cycle = 0; cycle < 8; cycle++) {
                for (int i = 0; i < spacing; i++) {
                    boolean fires = i == 0;
                    boolean keyDown = i < spacing - 1 || spacing == 2 && fires;
                    worst = Math.max(worst, run.feed(v.tick(true, true, fires, STONE),
                            fires ? 0.5 : 0.0, true, true, true, keyDown, STONE));
                }
            }
            assertTrue(worst <= OFFSET_THRESHOLD, "tapped key, spacing " + spacing + ", worst offset " + worst);
        }
    }

    @Test
    void aHeldJumpKeyCannotRepeatTheBoostEveryThirdTick() {
        Run run = new Run();
        Vanilla v = new Vanilla();
        for (int i = 0; i < 20; i++) {
            run.feed(v.tick(true, true, false, STONE), true, true, true, false, STONE);
        }
        double worst = 0;
        for (int cycle = 0; cycle < 8; cycle++) {
            for (int i = 0; i < 3; i++) {
                boolean fires = i == 0;
                worst = Math.max(worst, run.feed(v.tick(true, true, fires, STONE),
                        fires ? 0.5 : 0.0, true, true, true, true, STONE));
            }
        }
        assertTrue(worst > OFFSET_THRESHOLD, "vanilla waits ten ticks while the key stays down, worst offset " + worst);
    }

    @Test
    void claimingTheJumpBoostEveryTickIsFlagged() {
        Run run = new Run();
        Vanilla boosted = new Vanilla();
        double worst = 0;
        for (int i = 0; i < 10; i++) {
            worst = Math.max(worst,
                    run.feed(boosted.tick(true, true, true, STONE), 0.42, true, true, true, true, STONE));
        }
        assertTrue(worst > OFFSET_THRESHOLD, "a real jump arc separates two boosts, worst offset " + worst);
    }

    @Test
    void jumpingFromIceOntoStoneStaysWithinTheBound() {
        // The player builds speed on ice, jumps off it and lands on stone. Mid-air the server reads the
        // friction below as 0.6, so the jump tick must use the ice the player left behind.
        Run run = new Run();
        Vanilla v = new Vanilla();
        for (int i = 0; i < 60; i++) {
            run.feed(v.tick(true, true, false, ICE), true, true, true, false, ICE);
        }
        for (int hop = 0; hop < 3; hop++) {
            double jump = v.tick(true, true, true, hop == 0 ? ICE : STONE);
            v.ground = false;
            assertEquals(0.0, run.feed(jump, 0.42, false, true, true, true, STONE), 1.0E-9, "jump tick of hop " + hop);
            for (int air = 0; air < 11; air++) {
                boolean lands = air == 10;
                double d = v.tick(true, true, false, STONE);
                if (lands) v.ground = true;
                assertEquals(0.0, run.feed(d, lands, true, true, true, STONE), 1.0E-9,
                        "air tick " + air + " of hop " + hop);
            }
        }
    }

    @Test
    void legalSprintThenExplosiveOverspeedFlagged() {
        Run run = new Run();
        Vanilla v = new Vanilla();
        for (int i = 0; i < 15; i++) {
            assertEquals(0.0, run.feed(v.tick(true, true, false, STONE), true, true, true, false, STONE), 1.0E-9);
        }
        double offset = run.feed(1.0, true, true, true, false, STONE);
        assertTrue(offset > OFFSET_THRESHOLD, "overspeed after a legal sprint, offset " + offset);
    }

    @Test
    void impossibleAirborneAscentWithoutJumpFlagged() {
        VelocityState s = new VelocityState();
        s.reset(0, 64, 0, true);

        // Player claims airborne with no jump intent but rises sharply -> impossible.
        MovementInput in = withPacket(false, noIntentPkt());
        PredictionResult r = engine.validate(s, in, 0, 0.5, 0);
        assertFalse(r.withinVerticalBounds(), r.detail());
    }

    @Test
    void legitJumpBurstPasses() {
        VelocityState s = new VelocityState();
        s.reset(0, 64, 0, true);

        MovementInput in = withPacket(false, jumpPkt());
        PredictionResult r = engine.validate(s, in, 0, 0.40, 0);
        assertTrue(r.withinVerticalBounds(), r.detail());
    }

    @Test
    void fallingGravityMatchesLegalDescent() {
        VelocityState s = new VelocityState();
        s.reset(0, 100, 0, false);
        s.vy = -0.5;

        MovementInput in = withPacket(false, noIntentPkt());
        PredictionResult r = engine.validate(s, in, 0, -0.56, 0);
        assertTrue(r.withinVerticalBounds(), r.detail());
    }

    @Test
    void noWasmovementOnGroundFlagged() {
        VelocityState s = new VelocityState();
        s.reset(0, 64, 0, true);

        // zero WASD intent but still moving horizontally 0.2 b/t -> impossible drift.
        MovementInput in = withPacket(true, noIntentPkt());
        PredictionResult r = engine.validate(s, in, 0.2, 0, 0);
        assertFalse(r.withinHorizontalBounds(), r.detail());
    }

    @Test
    void knockbackGraceDoesNotFlag() {
        VelocityState s = new VelocityState();
        s.reset(0, 64, 0, true);

        MovementInput in = new MovementInput(true, false, false, false, false, false, false, false,
                0, 0, 0, true, false, false, 1.0, 1.0, 0.0, PacketInputState.unavailable());
        PredictionResult r = engine.validate(s, in, 2.0, 2.0, 0.5);
        assertTrue(r.withinBounds(), r.detail());
    }

    @Test
    void knockbackMomentumDecaysWithoutFlagging() {
        // After the grace window the observed knockback velocity keeps decaying by friction, never flagged.
        Run run = new Run();
        VelocityState s = run.state;
        MovementInput hit = new MovementInput(true, false, false, false, false, false, false, false,
                0, 0, 0, true, false, false, 1.0, 1.0, 0.0, PacketInputState.unavailable());
        engine.advance(s, hit, 0.4, 64, 0, 0.4, 0, 0);

        double d = 0.4;
        boolean ground = true;
        double worst = 0;
        for (int i = 0; i < 8; i++) {
            d *= ground ? 0.546 : 0.91;
            ground = false;
            worst = Math.max(worst, run.feed(d, false, false, false, false, STONE));
        }
        assertEquals(0.0, worst, 1.0E-9);
    }

    @Test
    void speedPotionRaisesPredictedSpeed() {
        MovementInput noSpeed = withPacket(true, forwardPkt());
        MovementInput withSpeed = new MovementInput(true, true, false, false, false, false, false, false,
                2, 0, 0, false, false, false, 1.0, 1.0, 0.0, forwardPkt());
        assertTrue(engine.inputSpeed(withSpeed) > engine.inputSpeed(noSpeed));
    }
}
