package com.kryonac.kryonAC.prediction;

import com.github.retrooper.packetevents.event.PacketListenerAbstract;
import com.github.retrooper.packetevents.event.PacketReceiveEvent;
import com.github.retrooper.packetevents.protocol.packettype.PacketType;
import com.github.retrooper.packetevents.wrapper.play.client.WrapperPlayClientEntityAction;
import com.github.retrooper.packetevents.wrapper.play.client.WrapperPlayClientInteractEntity;
import com.github.retrooper.packetevents.wrapper.play.client.WrapperPlayClientPlayerFlying;
import com.github.retrooper.packetevents.wrapper.play.client.WrapperPlayClientPlayerInput;
import com.kryonac.kryonAC.KryonAC;
import com.kryonac.kryonAC.data.PlayerData;
import com.kryonac.kryonAC.utils.PacketPlayers;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.player.PlayerQuitEvent;

/**
 * Parses client movement packets (position, ground, WASD, sprint/sneak) into {@link ClientMovementState}.
 * This is the authoritative input layer for the prediction engine.
 */
public class PacketInputTracker extends PacketListenerAbstract implements Listener {

    private final KryonAC plugin;
    private final boolean traceEnabled;

    public PacketInputTracker(KryonAC plugin) {
        this.plugin = plugin;
        this.traceEnabled = plugin.getConfig().getBoolean("movement-trace.enabled", false);
    }

    /** More than this means the main thread stopped draining (lag, vehicle): the oldest moves are dropped. */
    private static final int MAX_PENDING_MOVES = 40;
    /** While tracing, status-only packets are queued too, so the queue holds a few seconds of them. */
    private static final int MAX_PENDING_TRACED = 400;

    @Override
    public void onPacketReceive(PacketReceiveEvent event) {
        Player player = PacketPlayers.resolve(event);
        if (player == null) return;
        PlayerData data = plugin.getPlayerDataManager() != null
                ? plugin.getPlayerDataManager().get(player) : null;
        if (data == null) return;

        ClientMovementState cms = data.clientMovement;
        var type = event.getPacketType();

        if (isFlyingPacket(type)) {
            handleFlying(event, cms);
            return;
        }

        if (type == PacketType.Play.Client.ANIMATION) {
            cms.swingPending = true;
            return;
        }
        if (type == PacketType.Play.Client.PLAYER_BLOCK_PLACEMENT || type == PacketType.Play.Client.USE_ITEM) {
            cms.useItemPending = true;
            return;
        }
        if (type == PacketType.Play.Client.PLAYER_INPUT) {
            handlePlayerInput(event, cms);
            return;
        }

        if (type == PacketType.Play.Client.ENTITY_ACTION) {
            handleEntityAction(event, cms);
            return;
        }

        if (type == PacketType.Play.Client.INTERACT_ENTITY) {
            handleInteractEntity(event, player, cms);
        }
    }

    private void handleFlying(PacketReceiveEvent event, ClientMovementState cms) {
        WrapperPlayClientPlayerFlying flying = new WrapperPlayClientPlayerFlying(event);
        cms.onGround = flying.isOnGround();
        cms.horizontalCollision = flying.isHorizontalCollision();
        cms.lastMovementPacketMs = System.currentTimeMillis();

        boolean moved = false;
        if (flying.hasPositionChanged()) {
            var loc = flying.getLocation();
            if (loc != null) {
                boolean hadPosition = cms.initialized;
                if (hadPosition) {
                    cms.prevX = cms.x;
                    cms.prevY = cms.y;
                    cms.prevZ = cms.z;
                    cms.hasPreviousPosition = true;
                }
                cms.x = loc.getX();
                cms.y = loc.getY();
                cms.z = loc.getZ();
                moved = hadPosition;
            }
        }
        if (flying.hasRotationChanged() && flying.getLocation() != null) {
            cms.yaw = flying.getLocation().getYaw();
            cms.pitch = flying.getLocation().getPitch();
        }
        cms.initialized = true;
        queue(event, cms, moved);
    }

    /**
     * Keeps the packet with the input of this very packet; the main thread may run several ticks behind. Packets
     * without a movement are only queued while tracing.
     */
    private void queue(PacketReceiveEvent event, ClientMovementState cms, boolean moved) {
        boolean swing = cms.swingPending;
        boolean useItem = cms.useItemPending;
        cms.swingPending = false;
        cms.useItemPending = false;
        long nanos = System.nanoTime();
        double dtMs = cms.lastFlyingNanos == 0 ? 0.0 : (nanos - cms.lastFlyingNanos) / 1.0E6;
        cms.lastFlyingNanos = nanos;
        if (!moved && !traceEnabled) return;

        double fromX = moved ? cms.prevX : cms.x, fromY = moved ? cms.prevY : cms.y, fromZ = moved ? cms.prevZ : cms.z;
        var queue = cms.pendingMoves;
        queue.add(new MovementSample(moved, packetName(event.getPacketType()),
                fromX, fromY, fromZ, cms.x, cms.y, cms.z, cms.yaw, cms.pitch,
                cms.onGround, cms.horizontalCollision, PacketInputState.from(cms),
                cms.sprint, cms.entitySprinting, swing, useItem, dtMs, System.currentTimeMillis()));
        int cap = traceEnabled ? MAX_PENDING_TRACED : MAX_PENDING_MOVES;
        while (queue.size() > cap) {
            queue.poll();
        }
    }

    private static String packetName(com.github.retrooper.packetevents.protocol.packettype.PacketTypeCommon type) {
        if (type == PacketType.Play.Client.PLAYER_POSITION) return "POS";
        if (type == PacketType.Play.Client.PLAYER_ROTATION) return "ROT";
        if (type == PacketType.Play.Client.PLAYER_POSITION_AND_ROTATION) return "POS_ROT";
        return "STATUS";
    }

    private void handlePlayerInput(PacketReceiveEvent event, ClientMovementState cms) {
        WrapperPlayClientPlayerInput input = new WrapperPlayClientPlayerInput(event);
        cms.forward = input.isForward();
        cms.backward = input.isBackward();
        cms.left = input.isLeft();
        cms.right = input.isRight();
        cms.jump = input.isJump();
        cms.shift = input.isShift();
        cms.sprint = input.isSprint();
        cms.hasInputPacket = true;
        cms.lastInputPacketMs = System.currentTimeMillis();
    }

    private void handleEntityAction(PacketReceiveEvent event, ClientMovementState cms) {
        WrapperPlayClientEntityAction action = new WrapperPlayClientEntityAction(event);
        switch (action.getAction()) {
            case START_SPRINTING -> cms.entitySprinting = true;
            case STOP_SPRINTING -> cms.entitySprinting = false;
            case START_SNEAKING -> cms.entitySneaking = true;
            case STOP_SNEAKING -> cms.entitySneaking = false;
            default -> { }
        }
    }

    private void handleInteractEntity(PacketReceiveEvent event, Player player, ClientMovementState cms) {
        WrapperPlayClientInteractEntity packet = new WrapperPlayClientInteractEntity(event);
        cms.lastAttackEntityId = packet.getEntityId();
        cms.lastAttackPacketMs = System.currentTimeMillis();
        cms.lastAttackX = cms.initialized ? cms.x : player.getX();
        cms.lastAttackY = cms.initialized ? cms.y + 1.62 : player.getEyeLocation().getY();
        cms.lastAttackZ = cms.initialized ? cms.z : player.getZ();
        cms.lastAttackYaw = cms.initialized ? cms.yaw : player.getLocation().getYaw();
        cms.lastAttackPitch = cms.initialized ? cms.pitch : player.getLocation().getPitch();
    }

    private static boolean isFlyingPacket(com.github.retrooper.packetevents.protocol.packettype.PacketTypeCommon type) {
        return type == PacketType.Play.Client.PLAYER_FLYING
                || type == PacketType.Play.Client.PLAYER_POSITION
                || type == PacketType.Play.Client.PLAYER_ROTATION
                || type == PacketType.Play.Client.PLAYER_POSITION_AND_ROTATION;
    }

    @EventHandler
    public void onQuit(PlayerQuitEvent event) {
        PlayerData data = plugin.getPlayerDataManager() != null
                ? plugin.getPlayerDataManager().get(event.getPlayer()) : null;
        if (data != null) data.clientMovement.reset();
    }
}
