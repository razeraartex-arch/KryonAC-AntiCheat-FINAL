package com.kryonac.kryonAC.checks.prediction;

import com.github.retrooper.packetevents.event.PacketListenerAbstract;
import com.github.retrooper.packetevents.event.PacketReceiveEvent;
import com.github.retrooper.packetevents.protocol.packettype.PacketType;
import com.github.retrooper.packetevents.protocol.packettype.PacketTypeCommon;
import com.github.retrooper.packetevents.wrapper.play.client.WrapperPlayClientPlayerFlying;
import com.kryonac.kryonAC.KryonAC;
import com.kryonac.kryonAC.checks.Check;
import com.kryonac.kryonAC.checks.CheckType;
import com.kryonac.kryonAC.checks.DetectionSource;
import com.kryonac.kryonAC.data.PlayerData;
import com.kryonac.kryonAC.prediction.ClientMovementState;
import com.kryonac.kryonAC.prediction.MovementInput;
import com.kryonac.kryonAC.prediction.PacketInputState;
import com.kryonac.kryonAC.prediction.PredictionResult;
import com.kryonac.kryonAC.prediction.velocity.VelocityPredictionEngine;
import com.kryonac.kryonAC.prediction.velocity.VelocityState;
import com.kryonac.kryonAC.utils.Thresholds;
import com.kryonac.kryonAC.utils.TpsUtil;
import org.bukkit.Bukkit;
import org.bukkit.entity.Player;

import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Packet-primary, prediction-first movement guard — the "PacketEvents → Grim-style
 * physics → Bukkit fallback" pipeline.
 *
 * <p>Unlike the existing {@code MovementPredictionService} (which is fed from the
 * Bukkit {@code PlayerMoveEvent} in {@code EventHub}), this check runs <strong>directly
 * on the PacketEvents receive path</strong> every time a client sends a movement
 * packet. It feeds the Grim-style {@link VelocityPredictionEngine} and flags when the
 * observed tick falls outside the physics envelope, so a cheat that sustains an
 * impossible speed is exposed on the very next tick.</p>
 *
 * <p>It keeps its <strong>own</strong> per-player {@link VelocityState} so it never
 * double-advances (or double-alerts) the shared service — the existing Bukkit
 * movement checks remain active as the second alerter. Detection source is always
 * {@link DetectionSource#PACKET_EVENTS} here because this path only runs when
 * PacketEvents is available.</p>
 *
 * <p>Thread-safety: this runs on the Netty thread, so it reads only already-cached,
 * main-thread-refreshed {@link PlayerData} fields (never raw world lookups or Bukkit
 * potion APIs). All alert dispatch is scheduled back onto the main thread.</p>
 */
public class PredictionGuard extends PacketListenerAbstract implements Check {

    private final KryonAC plugin;
    private final VelocityPredictionEngine engine;
    private boolean enabled = true;

    /** Independent per-player prediction state (not shared with MovementPredictionService). */
    private final Map<UUID, VelocityState> states = new ConcurrentHashMap<>();
    private final Map<UUID, PlayerBuffer> buffers = new ConcurrentHashMap<>();

    private double horizontalThreshold;
    private double verticalThreshold;
    private double pingFactor;
    private int flagBuffer;
    private long flagCooldownMs;

    public PredictionGuard(KryonAC plugin) {
        this.plugin = plugin;
        reloadConfig();
        this.engine = new VelocityPredictionEngine(
                Thresholds.get("predictionguard", "horizontal-eps",
                        VelocityPredictionEngine.DEFAULT_HORIZONTAL_EPS),
                Thresholds.get("predictionguard", "vertical-eps",
                        VelocityPredictionEngine.DEFAULT_VERTICAL_EPS)
        );
    }

    @Override
    public void reloadConfig() {
        this.horizontalThreshold = Thresholds.get("predictionguard", "horizontal-threshold", 0.04);
        this.verticalThreshold = Thresholds.get("predictionguard", "vertical-threshold", 0.30);
        this.pingFactor = Thresholds.get("predictionguard", "ping-tolerance-factor", 0.00006);
        this.flagBuffer = Thresholds.getInt("predictionguard", "flag-buffer", 4);
        this.flagCooldownMs = Thresholds.getLong("predictionguard", "flag-cooldown-ms", 1200L);
    }

    @Override
    public void onPacketReceive(PacketReceiveEvent event) {
        if (!enabled || !plugin.isPacketEventsAvailable()) return;
        if (TpsUtil.isCriticalTps()) return;
        if (!isMovementPacket(event.getPacketType())) return;
        if (!(event.getPlayer() instanceof Player player)) return;

        try {
            if (player.hasPermission("kryonac.bypass")) return;
        } catch (Exception ignored) {
            // Permission lookup must never take down the packet path.
        }

        PlayerData data = plugin.getPlayerDataManager() != null
                ? plugin.getPlayerDataManager().get(player) : null;
        if (data == null) return;

        // Skip legitimate flight contexts using main-thread-cached flags (never do a
        // Bukkit world/entity lookup on the Netty thread).
        if (data.isFlying || data.allowFlight || data.isGliding || data.isInsideVehicle) return;
        if (data.recentlyJoined() || data.recentlyTeleported()) return;

        WrapperPlayClientPlayerFlying flying = new WrapperPlayClientPlayerFlying(event);
        if (!flying.hasPositionChanged()) return;
        var loc = flying.getLocation();
        if (loc == null) return;

        UUID uuid = player.getUniqueId();
        VelocityState vs = states.computeIfAbsent(uuid, k -> new VelocityState());
        double x = loc.getX();
        double y = loc.getY();
        double z = loc.getZ();

        if (!vs.initialized) {
            vs.reset(x, y, z, data.clientMovement.onGround);
            return;
        }

        double dx = x - vs.x;
        double dy = y - vs.y;
        double dz = z - vs.z;
        if (Math.abs(dx) < 1.0E-9 && Math.abs(dy) < 1.0E-9 && Math.abs(dz) < 1.0E-9) return;

        MovementInput input = buildInput(data);
        PredictionResult result = engine.validate(vs, input, dx, dy, dz);
        engine.advance(vs, input, x, y, z, dx, dy, dz);

        boolean within = result.withinBounds();
        boolean vertBad = result.verticalOffset() > verticalThreshold;
        boolean horizBad = result.horizontalOffset() > horizontalThreshold;

        PlayerBuffer buf = buffers.computeIfAbsent(uuid, k -> new PlayerBuffer());
        if (within || (!vertBad && !horizBad)) {
            if (buf.buffer > 0) buf.buffer--;
            return;
        }

        buf.buffer++;
        if (buf.buffer >= flagBuffer && System.currentTimeMillis() - buf.lastFlag > flagCooldownMs) {
            buf.lastFlag = System.currentTimeMillis();
            buf.buffer = 0;
            scheduleAlert(player, result.detail());
        }
    }

    /**
     * Builds physics context using only thread-safe, cached {@link PlayerData} fields.
     * Ice multiplier is a conservative 4.0 (blue-ice lookup would require a world read
     * that is unsafe off the main thread; the 4.0 bound stays lenient to avoid falses).
     */
    private MovementInput buildInput(PlayerData data) {
        ClientMovementState cms = data.clientMovement;
        PacketInputState packet = PacketInputState.from(cms);
        boolean sprinting = packet.available() ? packet.sprint() : data.isSprinting;
        boolean sneaking = packet.available() ? packet.shift() : data.isSneaking;
        boolean onGround = cms != null && cms.hasRecentMovementPacket(500)
                ? cms.onGround : data.onGround;
        double pingTol = Math.min(0.35, Math.max(0, data.ping) * pingFactor);

        return new MovementInput(
                onGround,
                sprinting,
                sneaking,
                data.inWater,
                data.inLava,
                data.isGliding,
                data.isRiptiding,
                data.slowFallingLevel > 0,
                data.speedLevel,
                data.jumpBoostLevel,
                data.levitationLevel,
                data.recentlyVelocitized(),
                data.onIce,
                data.onSoulSand,
                4.0,
                TpsUtil.scale(1.0),
                pingTol,
                packet,
                data.groundFriction,
                data.walkSpeed
        );
    }

    private void scheduleAlert(Player player, String info) {
        final Player target = player;
        Bukkit.getScheduler().runTask(plugin, () -> {
            if (!target.isOnline()) return;
            plugin.alertStaff(target, getCheckType().getDisplayName(), "A",
                    getCheckType().getCheckKind().getDisplayName(), info, flagBuffer,
                    DetectionSource.PACKET_EVENTS);
        });
    }

    private static boolean isMovementPacket(PacketTypeCommon type) {
        return type == PacketType.Play.Client.PLAYER_FLYING
                || type == PacketType.Play.Client.PLAYER_POSITION
                || type == PacketType.Play.Client.PLAYER_ROTATION
                || type == PacketType.Play.Client.PLAYER_POSITION_AND_ROTATION;
    }

    // ---------------------------------------------------------------- Check API

    @Override
    public void flag(Player player, String info, String tier) {
        scheduleAlert(player, info);
    }

    @Override
    public void clearPlayer(UUID uuid) {
        states.remove(uuid);
        buffers.remove(uuid);
    }

    @Override
    public void clearAll() {
        states.clear();
        buffers.clear();
    }

    @Override
    public boolean isEnabled() {
        return enabled;
    }

    @Override
    public void setEnabled(boolean enabled) {
        this.enabled = enabled;
    }

    @Override
    public CheckType getCheckType() {
        return CheckType.PREDICTION;
    }

    private static final class PlayerBuffer {
        int buffer = 0;
        long lastFlag = 0;
    }
}

