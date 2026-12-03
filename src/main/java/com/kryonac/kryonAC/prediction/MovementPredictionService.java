package com.kryonac.kryonAC.prediction;

import com.kryonac.kryonAC.checks.DetectionSource;
import com.kryonac.kryonAC.KryonAC;
import com.kryonac.kryonAC.data.PlayerData;
import com.kryonac.kryonAC.prediction.velocity.VelocityPredictionEngine;
import com.kryonac.kryonAC.prediction.velocity.VelocityState;
import com.kryonac.kryonAC.utils.ExemptionUtils;
import com.kryonac.kryonAC.utils.Thresholds;
import com.kryonac.kryonAC.utils.TpsUtil;
import org.bukkit.Bukkit;
import org.bukkit.GameMode;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.World;
import org.bukkit.Material;
import org.bukkit.block.BlockFace;
import org.bukkit.entity.Player;
import org.bukkit.potion.PotionEffectType;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Per-player movement prediction service used by Fly, Speed, NoFall and future checks.
 */
public class MovementPredictionService {

    private final KryonAC plugin;
    private final Map<UUID, MovementState> states = new ConcurrentHashMap<>();
    private final Map<UUID, PredictionResult> lastResults = new ConcurrentHashMap<>();
    private final Map<UUID, DetectionSource> lastResultSources = new ConcurrentHashMap<>();
    private final Map<UUID, VelocityState> velocityStates = new ConcurrentHashMap<>();

    private double horizontalTolerance;
    private double verticalTolerance;
    private double pingFactor;
    private double velocityHorizontalEps;
    private double velocityVerticalEps;
    private String engineMode;
    private VelocityPredictionEngine velocityEngine;
    /** Debug only: null unless movement-trace.enabled is set. */
    private final MovementTraceRecorder traceRecorder;

    public MovementPredictionService(KryonAC plugin) {
        this.plugin = plugin;
        reloadConfig();
        this.traceRecorder = plugin.getConfig().getBoolean("movement-trace.enabled", false)
                ? new MovementTraceRecorder(plugin) : null;
    }

    public void reloadConfig() {
        this.horizontalTolerance = Thresholds.get("prediction", "horizontal-tolerance", 0.06);
        this.verticalTolerance = Thresholds.get("prediction", "vertical-tolerance", 0.15);
        this.pingFactor = Thresholds.get("prediction", "ping-tolerance-factor", 0.00015);
        this.engineMode = Thresholds.getString("prediction", "engine", "velocity");
        this.velocityHorizontalEps = Thresholds.get("prediction", "velocity-horizontal-eps",
                VelocityPredictionEngine.DEFAULT_HORIZONTAL_EPS);
        this.velocityVerticalEps = Thresholds.get("prediction", "velocity-vertical-eps",
                VelocityPredictionEngine.DEFAULT_VERTICAL_EPS);
        this.velocityEngine = new VelocityPredictionEngine(velocityHorizontalEps, velocityVerticalEps);
    }

    public String getEngineMode() {
        return engineMode;
    }

    public boolean usesVelocityEngine() {
        return "velocity".equalsIgnoreCase(engineMode);
    }

    public MovementState getState(UUID uuid) {
        return states.computeIfAbsent(uuid, k -> new MovementState());
    }

    public VelocityState getVelocityState(UUID uuid) {
        return velocityStates.computeIfAbsent(uuid, k -> new VelocityState());
    }

    public void clearPlayer(UUID uuid) {
        states.remove(uuid);
        velocityStates.remove(uuid);
        lastResults.remove(uuid);
        lastResultSources.remove(uuid);
    }

    public void clearAll() {
        states.clear();
        velocityStates.clear();
        lastResults.clear();
        lastResultSources.clear();
    }

    public PredictionResult getLastResult(UUID uuid) {
        return lastResults.get(uuid);
    }

    public DetectionSource getLastResultSource(UUID uuid) {
        return lastResultSources.getOrDefault(uuid, DetectionSource.BUKKIT_FALLBACK);
    }

    public MovementInput buildInput(Player player, PlayerData data) {
        return buildInput(player, data, null, null, null);
    }

    /**
     * @param packetOverride the input the client held when it sent the packet being validated, or null for the latest
     * @param groundOverride the ground claim of that packet, or null for the latest
     * @param frictionOverride the friction of the block under that packet's position, or null for the latest
     */
    public MovementInput buildInput(Player player, PlayerData data, PacketInputState packetOverride,
                                    Boolean groundOverride, Double frictionOverride) {
        boolean onIce = data != null ? data.onIce : isOnIce(player);
        double iceMult = 4.0;
        if (onIce) {
            Material b = player.getLocation().clone().subtract(0, 0.5, 0).getBlock().getType();
            if (b == Material.BLUE_ICE) iceMult = 8.0;
        }

        int ping = data != null ? data.ping : player.getPing();
        double pingTol = Math.min(0.35, ping * pingFactor);

        ClientMovementState cms = data != null ? data.clientMovement : null;
        PacketInputState packet = packetOverride != null ? packetOverride : PacketInputState.from(cms);
        boolean sprinting = packet.available() ? packet.sprint() : player.isSprinting();
        boolean sneaking = packet.available() ? packet.shift() : player.isSneaking();
        boolean onGround = groundOverride != null ? groundOverride
                : cms != null && cms.hasRecentMovementPacket(500) ? cms.onGround : player.isOnGround();

        return new MovementInput(
                onGround,
                sprinting,
                sneaking,
                data != null ? data.inWater : player.isInWater(),
                data != null ? data.inLava : player.isInLava(),
                data != null ? data.isGliding : player.isGliding(),
                data != null ? data.isRiptiding : player.isRiptiding(),
                data != null ? data.slowFallingLevel > 0 : player.hasPotionEffect(PotionEffectType.SLOW_FALLING),
                data != null ? data.speedLevel : 0,
                data != null ? data.jumpBoostLevel : 0,
                data != null ? data.levitationLevel : 0,
                data != null && data.recentlyVelocitized(),
                onIce,
                data != null ? data.onSoulSand : isOnSoulSand(player),
                iceMult,
                TpsUtil.scale(1.0),
                pingTol,
                packet,
                frictionOverride != null ? frictionOverride : data != null ? data.groundFriction : 0.6,
                data != null ? data.walkSpeed : 0.1
        );
    }

    /**
     * Validate movement from {@code from} to {@code to}, then advance tracked state.
     */
    public PredictionResult validateAndAdvance(Player player, Location from, Location to) {
        return validateAndAdvance(player, from, to, DetectionLayer.resolveSource(plugin, player));
    }

    public PredictionResult validateAndAdvance(Player player, Location from, Location to, DetectionSource source) {
        return validateAndAdvance(player, from, to, source, null, null, null);
    }

    /** A move longer than this in one packet is a teleport, not movement. */
    private static final double TELEPORT_DISTANCE = 8.0;

    /**
     * Validates every position packet received since the last call, in order, each against the input the client
     * held when it sent it. The result kept for the checks is the worst of them, so a bad tick is not hidden by a
     * good one that arrived in the same server tick.
     */
    public PredictionResult validateQueuedMoves(Player player, PlayerData data) {
        ClientMovementState cms = data.clientMovement;
        List<MovementSample> batch = new ArrayList<>();
        MovementSample polled;
        while ((polled = cms.pendingMoves.poll()) != null) {
            batch.add(polled);
        }
        if (batch.isEmpty()) return null;

        UUID uuid = player.getUniqueId();
        int tick = Bukkit.getCurrentTick();
        long now = System.currentTimeMillis();
        PredictionResult worst = null;
        for (int i = 0; i < batch.size(); i++) {
            MovementSample sample = batch.get(i);
            VelocityState vs = getVelocityState(uuid);
            vs.traceValid = false;
            // Every packet's ground claim, status-only ones included: a client that lies about the ground
            // sends the lie in a packet of its own, ahead of the move that tells the truth.
            if (sample.onGround()) {
                recordGroundClaim(player, data, sample, vs);
            }
            PredictionResult result = null;
            boolean teleport = false;
            double usedFriction = vs.groundFriction;
            if (sample.moved()) {
                Location from = new Location(player.getWorld(), sample.fromX(), sample.fromY(), sample.fromZ());
                Location to = new Location(player.getWorld(), sample.toX(), sample.toY(), sample.toZ());
                if (sample.distanceSquared() > TELEPORT_DISTANCE * TELEPORT_DISTANCE || data.recentlyTeleported()) {
                    vs.reset(to.getX(), to.getY(), to.getZ(), sample.onGround());
                    teleport = true;
                } else {
                    // The friction comes from the blocks under the hitbox at this packet's positions: the
                    // server-side location lags the client, and at an ice edge that lag reads the wrong block.
                    // Where two blocks are under the player the bound allows the best of both: the engine takes the
                    // lowest slipperiness for the acceleration and the highest for the momentum it keeps.
                    double[] frictions = supportFrictions(player.getWorld(), from, to);
                    if (frictions != null) {
                        vs.groundFriction = frictions[1];
                    }
                    Double friction = frictions != null ? frictions[0] : Double.valueOf(vs.groundFriction);
                    usedFriction = friction;
                    result = validateAndAdvance(player, from, to, DetectionSource.PACKET_EVENTS,
                            sample.input(), sample.onGround(), friction);
                    if (result != null && (worst == null || severity(result) > severity(worst))) {
                        worst = result;
                    }
                }
            }
            if (traceRecorder != null) {
                traceRecorder.record(traceRow(player, data, sample, result, vs, teleport, tick, now,
                        i, batch.size(), usedFriction));
            }
        }
        if (worst != null) {
            lastResults.put(player.getUniqueId(), worst);
            lastResultSources.put(player.getUniqueId(), DetectionSource.PACKET_EVENTS);
        }
        return worst;
    }

    /** How many ground claims with no block close below this player has made; a check compares it to its last. */
    public long groundSpoofCount(UUID uuid) {
        VelocityState vs = velocityStates.get(uuid);
        return vs == null ? 0L : vs.groundSpoofCount;
    }

    /** How far above the nearest block the last false ground claim was made. */
    public double lastSpoofDistance(UUID uuid) {
        VelocityState vs = velocityStates.get(uuid);
        return vs == null ? 0.0 : vs.lastSpoofDistance;
    }

    /** How many ticks of this player rose above the physical bound so far; a check compares it to its last. */
    public long upwardExcessCount(UUID uuid) {
        VelocityState vs = velocityStates.get(uuid);
        return vs == null ? 0L : vs.upwardExcessCount;
    }

    /** A legitimate claim of the ground is made on the surface of a block: within a few thousandths of it. */
    private static final double GROUND_CLAIM_TOLERANCE = 0.1;
    private static final int GROUND_CLAIM_SCAN_DEPTH = 2;

    private void recordGroundClaim(Player player, PlayerData data, MovementSample sample, VelocityState vs) {
        if (player.isInsideVehicle() || player.isFlying() || player.getAllowFlight()
                || player.getGameMode() == GameMode.CREATIVE || player.getGameMode() == GameMode.SPECTATOR
                || data.recentlyTeleported()) {
            return;
        }
        double x = sample.toX(), y = sample.toY(), z = sample.toZ();
        double distance;
        if (vs.groundCheckKnown && x == vs.groundCheckX && y == vs.groundCheckY && z == vs.groundCheckZ) {
            distance = vs.groundCheckDistance;
        } else {
            World world = player.getWorld();
            if (!world.isChunkLoaded((int) Math.floor(x) >> 4, (int) Math.floor(z) >> 4)) return;
            var support = com.kryonac.kryonAC.utils.SupportScan.below(world, x, y, z, GROUND_CLAIM_SCAN_DEPTH);
            distance = support == null ? GROUND_CLAIM_SCAN_DEPTH + 1.0 : Math.max(0.0, y - support.topY());
            vs.groundCheckKnown = true;
            vs.groundCheckX = x;
            vs.groundCheckY = y;
            vs.groundCheckZ = z;
            vs.groundCheckDistance = distance;
        }
        if (distance <= GROUND_CLAIM_TOLERANCE) return;
        // Boats, minecarts and shulkers hold a player up with no block under him.
        for (org.bukkit.entity.Entity nearby : player.getNearbyEntities(1.0, 1.5, 1.0)) {
            if (nearby instanceof org.bukkit.entity.Vehicle || nearby.getType() == org.bukkit.entity.EntityType.SHULKER) {
                return;
            }
        }
        vs.groundSpoofCount++;
        vs.lastSpoofDistance = distance;
    }

    private static double severity(PredictionResult result) {
        return result.horizontalOffset() + result.verticalOffset();
    }

    // ------------------------------------------------------------------------
    // Debug trace (main thread, so the blocks and the player state can be read safely)
    // ------------------------------------------------------------------------

    private MovementTraceRow traceRow(Player player, PlayerData data, MovementSample sample,
                                      PredictionResult result, VelocityState vs, boolean teleport,
                                      int tick, long now, int index, int size, double usedFriction) {
        MovementTraceRow r = new MovementTraceRow();
        World world = player.getWorld();
        r.uuid = player.getUniqueId().toString();
        r.name = player.getName();
        r.world = world.getName();
        r.sessionId = traceSession(player, data, now);
        r.timestamp = sample.timeMs();
        r.tick = tick;
        r.dtMs = sample.dtMs();
        r.batchIndex = index;
        r.batchSize = size;
        r.packetType = sample.packetType();
        r.ping = data.ping;
        r.tps = Math.min(20.0, Bukkit.getTPS()[0]);

        r.x = sample.toX();
        r.y = sample.toY();
        r.z = sample.toZ();
        r.yaw = sample.yaw();
        r.pitch = sample.pitch();
        if (sample.moved()) {
            r.dx = sample.toX() - sample.fromX();
            r.dy = sample.toY() - sample.fromY();
            r.dz = sample.toZ() - sample.fromZ();
            r.h = Math.hypot(r.dx, r.dz);
        }

        PacketInputState in = sample.input();
        r.onGround = sample.onGround();
        r.serverGround = player.isOnGround();
        r.forward = in.forward();
        r.left = in.left();
        r.backward = in.backward();
        r.right = in.right();
        r.jump = in.jump();
        r.sneak = in.shift();
        r.sprint = in.sprint();
        r.sprintKey = sample.sprintKey();
        r.sprintEntity = sample.sprintEntity();
        r.swing = sample.swing();
        r.useItem = sample.useItem();

        r.friction = usedFriction;
        var support = com.kryonac.kryonAC.utils.SupportScan.below(world, sample.toX(), sample.toY(), sample.toZ(),
                plugin.getConfig().getInt("movement-trace.ground-scan-depth", 64));
        if (support != null) {
            r.belowBlock = support.material().name();
            r.belowDistance = Math.max(0.0, sample.toY() - support.topY());
        }
        double feetY = sample.toY() + 0.001;
        r.feetBlock = blockName(world, sample.toX(), feetY, sample.toZ());
        r.headBlock = blockName(world, sample.toX(), sample.toY() + (in.shift() ? 1.27 : 1.62), sample.toZ());
        r.aheadBlock = "NONE";
        r.aheadUpBlock = "NONE";
        if (r.h > 1.0E-4) {
            // Half a block along the direction of travel: what the player is about to walk into.
            double ax = sample.toX() + r.dx / r.h * 0.5;
            double az = sample.toZ() + r.dz / r.h * 0.5;
            r.aheadBlock = blockName(world, ax, feetY, az);
            r.aheadUpBlock = blockName(world, ax, feetY + 1.0, az);
        }
        r.horizontalCollision = sample.horizontalCollision();

        r.gamemode = player.getGameMode().name();
        r.flying = player.isFlying();
        r.allowFlight = player.getAllowFlight();
        r.gliding = data.isGliding;
        r.swimming = player.isSwimming();
        r.inWater = data.inWater;
        r.inLava = data.inLava;
        r.riptide = data.isRiptiding;
        r.vehicle = player.isInsideVehicle();
        r.speedLevel = data.speedLevel;
        r.jumpLevel = data.jumpBoostLevel;
        r.walkSpeed = data.walkSpeed;
        r.fallDistance = player.getFallDistance();
        r.sinceKnockback = data.sinceVelocity;
        r.sinceTeleport = data.sinceTeleport;
        r.noDamageTicks = player.getNoDamageTicks();

        if (teleport) {
            r.verdict = "teleport";
        } else if (!sample.moved()) {
            r.verdict = "no-move";
        } else if (result == null) {
            r.verdict = "none";
        } else if (!vs.traceValid) {
            r.verdict = "skip:" + result.detail();
        } else {
            r.verdict = result.withinBounds() ? "ok" : "over";
            r.vh = vs.traceVhBefore;
            r.predictedH = vs.tracePredH;
            r.offsetH = result.horizontalOffset();
            r.predictedDy = vs.tracePredVy;
            r.offsetV = result.verticalOffset();
            r.mode = vs.traceMode;
            r.boost = vs.traceBoost;
        }
        return r;
    }

    private static final double[][] HITBOX_COLUMNS = {
            {0.0, 0.0}, {-0.3, -0.3}, {-0.3, 0.3}, {0.3, -0.3}, {0.3, 0.3}
    };

    /**
     * The lowest and highest friction of the blocks under the hitbox at the start and the end of a move, as
     * {lowest, highest}, or null when there is no block under it (airborne, void, unloaded chunk).
     */
    private static double[] supportFrictions(World world, Location from, Location to) {
        double lowest = Double.MAX_VALUE;
        double highest = -Double.MAX_VALUE;
        boolean found = false;
        for (Location at : new Location[]{from, to}) {
            for (double[] column : HITBOX_COLUMNS) {
                Material block = blockTypeAt(world, at.getX() + column[0], at.getY() - 0.500001, at.getZ() + column[1]);
                if (block == null || block.isAir()) continue;
                double friction = com.kryonac.kryonAC.utils.BlockFriction.of(block);
                lowest = Math.min(lowest, friction);
                highest = Math.max(highest, friction);
                found = true;
            }
        }
        return found ? new double[]{lowest, highest} : null;
    }

    /** The block at a position, or null for the void and for a chunk that is not loaded. */
    private static Material blockTypeAt(World world, double x, double y, double z) {
        int bx = (int) Math.floor(x);
        int by = (int) Math.floor(y);
        int bz = (int) Math.floor(z);
        if (by < world.getMinHeight() || by >= world.getMaxHeight()) return null;
        if (!world.isChunkLoaded(bx >> 4, bz >> 4)) return null;
        return world.getBlockAt(bx, by, bz).getType();
    }

    private static String blockName(World world, double x, double y, double z) {
        int bx = (int) Math.floor(x);
        int by = (int) Math.floor(y);
        int bz = (int) Math.floor(z);
        if (by < world.getMinHeight() || by >= world.getMaxHeight()) return "VOID";
        if (!world.isChunkLoaded(bx >> 4, bz >> 4)) return "UNLOADED";
        return world.getBlockAt(bx, by, bz).getType().name();
    }

    /** The first row of a player's trace opens a session: who they are and how the plugin was set up. */
    private long traceSession(Player player, PlayerData data, long now) {
        if (data.traceSession != 0) return data.traceSession;
        data.traceSession = now;
        String clientVersion = "?";
        try {
            clientVersion = String.valueOf(com.github.retrooper.packetevents.PacketEvents.getAPI()
                    .getPlayerManager().getClientVersion(player));
        } catch (Throwable ignored) {
            // PacketEvents not available for this player
        }
        String settings = String.format(java.util.Locale.ROOT,
                "engine=%s;h-eps=%.3f;v-eps=%.3f;h-tolerance=%.3f;v-tolerance=%.3f;ping-factor=%.5f;auto-punish=%s",
                engineMode, velocityHorizontalEps, velocityVerticalEps, horizontalTolerance, verticalTolerance,
                pingFactor, plugin.getConfig().getBoolean("auto-punish.enabled", false));
        traceRecorder.session(now, player.getUniqueId().toString(), player.getName(),
                String.valueOf(plugin.getPlayerBrand(player.getUniqueId())), clientVersion,
                plugin.getDescription().getVersion(), settings);
        return now;
    }

    private PredictionResult validateAndAdvance(Player player, Location from, Location to, DetectionSource source,
                                                PacketInputState packetOverride, Boolean groundOverride,
                                                Double frictionOverride) {
        if (from == null || to == null) {
            return PredictionResult.skipped("null-location");
        }
        if (from.getWorld() == null || to.getWorld() == null || !from.getWorld().equals(to.getWorld())) {
            return PredictionResult.skipped("world-change");
        }

        PlayerData data = plugin.getPlayerDataManager() != null
                ? plugin.getPlayerDataManager().get(player) : null;
        MovementState state = getState(player.getUniqueId());
        MovementInput input = buildInput(player, data, packetOverride, groundOverride, frictionOverride);

        if (!state.initialized) {
            boolean ground = source == DetectionSource.PACKET_EVENTS && data != null
                    ? data.clientMovement.onGround : player.isOnGround();
            state.reset(from.getX(), from.getY(), from.getZ(), ground);
            return PredictionResult.skipped("first-tick");
        }

        double dx = to.getX() - from.getX();
        double dy = to.getY() - from.getY();
        double dz = to.getZ() - from.getZ();

        if (Math.abs(dx) < 1.0E-9 && Math.abs(dy) < 1.0E-9 && Math.abs(dz) < 1.0E-9) {
            return PredictionResult.skipped("no-move");
        }

        if (usesVelocityEngine()) {
            return validateVelocity(player, from, to, source, input, dx, dy, dz);
        }

        PredictionResult result = MovementSimulator.validate(state, input, dx, dy, dz);

        // Apply configurable tolerance bands
        boolean horizOk = result.horizontalOffset() <= horizontalTolerance;
        boolean vertOk = result.verticalOffset() <= verticalTolerance;
        PredictionResult adjusted = new PredictionResult(
                result.horizontalOffset(),
                result.verticalOffset(),
                result.maxHorizontalAllowed(),
                result.maxVerticalUpAllowed(),
                result.maxVerticalDownAllowed(),
                horizOk,
                vertOk,
                result.detail()
        );

        MovementSimulator.advance(state, to.getX(), to.getY(), to.getZ(),
                input.clientClaimsGround());
        lastResults.put(player.getUniqueId(), adjusted);
        lastResultSources.put(player.getUniqueId(), source);
        return adjusted;
    }

    /**
     * Velocity-engine path: stateful prediction that carries predicted velocity
     * forward and compares the actual delta to the physics-derived delta.
     */
    private PredictionResult validateVelocity(Player player, Location from, Location to,
                                              DetectionSource source, MovementInput input,
                                              double dx, double dy, double dz) {
        UUID uuid = player.getUniqueId();
        VelocityState vs = getVelocityState(uuid);

        if (!vs.initialized) {
            boolean ground = source == DetectionSource.PACKET_EVENTS && plugin.getPlayerDataManager() != null
                    ? plugin.getPlayerDataManager().get(player).clientMovement.onGround
                    : player.isOnGround();
            vs.reset(from.getX(), from.getY(), from.getZ(), ground);
            return PredictionResult.skipped("first-tick");
        }

        PredictionResult result = velocityEngine.validate(vs, input, dx, dy, dz);
        velocityEngine.advance(vs, input, to.getX(), to.getY(), to.getZ(), dx, dy, dz);

        lastResults.put(uuid, result);
        lastResultSources.put(uuid, source);
        return result;
    }

    /**
     * Run prediction from the resolved movement snapshot (packet-primary or bukkit fallback).
     */
    public PredictionResult validateSnapshot(Player player, MovementSnapshot snapshot) {
        if (snapshot == null || snapshot.from() == null || snapshot.to() == null) {
            return PredictionResult.skipped("null-snapshot");
        }
        return validateAndAdvance(player, snapshot.from(), snapshot.to(), snapshot.source());
    }

    public void reset(Player player) {
        states.remove(player.getUniqueId());
        velocityStates.remove(player.getUniqueId());
        lastResults.remove(player.getUniqueId());
        lastResultSources.remove(player.getUniqueId());
    }

    private boolean isOnIce(Player player) {
        Material below = player.getLocation().getBlock().getRelative(BlockFace.DOWN).getType();
        return ExemptionUtils.isIceBlock(below);
    }

    private boolean isOnSoulSand(Player player) {
        return player.getLocation().getBlock().getRelative(BlockFace.DOWN).getType() == Material.SOUL_SAND;
    }
}
