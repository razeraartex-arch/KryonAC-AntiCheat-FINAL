package com.kryonac.kryonAC.data;

import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.entity.Player;
import org.bukkit.potion.PotionEffect;
import org.bukkit.potion.PotionEffectType;
import org.bukkit.util.Vector;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

import com.kryonac.kryonAC.prediction.ClientMovementState;

public class PlayerData {

    public final UUID uuid;
    public final String name;

    public double lastX, lastY, lastZ;
    public float lastYaw, lastPitch;
    public boolean lastOnGround;
    public boolean onGround;
    public boolean clientOnGround;

    public int inAirTicks;

    public double fallDistance;
    public double lastFallStartY;
    public boolean wasFalling;
    public long lastFallDamageTime;
    public double lastFallDamageExpected;
    public double lastFallDamageActual;

    public boolean isSprinting;
    public boolean isSneaking;
    public boolean isSwimming;
    public boolean isGliding;
    public boolean isFlying;
    public boolean isRiptiding;
    public boolean isBlocking;
    public boolean isSleeping;
    public boolean isDead;
    public boolean isInsideVehicle;
    public boolean isOnVehicle;
    public boolean allowFlight;

    public Material itemInHand;
    public Material itemInOffHand;
    public boolean usingItem;

    public boolean velocityApplied;
    public long velocityAppliedTime;
    public double velocityX, velocityY, velocityZ;
    public double velocityHoriz;
    public double velocityTotal;

    // Position history ring buffer (last 20+ ticks)
    public final Deque<Location> posHistory = new ArrayDeque<>(20);
    public Vector lastDelta = new Vector();
    public Vector lastLastDelta = new Vector();

    // Rotation history for aim analysis
    public final Deque<Float> yawSamples = new ArrayDeque<>(20);
    public final Deque<Float> pitchSamples = new ArrayDeque<>(20);

    // Ping tracking
    public final Deque<Integer> pingSamples = new ArrayDeque<>(20);

    // Transaction tracking for true ping
    public final Map<Short, Long> pendingTransactions = new ConcurrentHashMap<>();

    // Block state flags
    public boolean onLadder, onSlime, onIce, onSoulSand, inWater, inLava;
    /** Slipperiness of the block that supports the player (vanilla looks 0.500001 below the feet). */
    public double groundFriction = com.kryonac.kryonAC.utils.BlockFriction.DEFAULT;
    /** Walking speed the server gives the player (vanilla 0.1), without the sprint bonus. */
    public double walkSpeed = 0.1;
    /** Debug trace only: id of this player's current trace session (0 until the first row). */
    public long traceSession;
    private double loggedWalkSpeed = 0.1;

    // Tick counters
    public int airTicks, groundTicks, sinceVelocity, sinceTeleport, sinceFlight;

    // Combat tracking
    public long lastAttackTime;
    public UUID lastAttackTarget;
    public UUID lastHitTickTarget;
    public long lastHitTickId;

    /** Packet-derived movement state (see PacketInputTracker). */
    public final ClientMovementState clientMovement = new ClientMovementState();

    public int jumpBoostLevel;
    public int speedLevel;
    public int levitationLevel;
    public int slowFallingLevel;

    public long lastTeleportTime;
    public long joinTime;
    public int ping;
    public int protocolVersion;

    public int timerMoveCount;
    public long timerWindowStart;

    public final Deque<Long> clickTimes = new ArrayDeque<>();
    public final Deque<Long> placementTimes = new ArrayDeque<>();
    public final Deque<Long> velocitySamples = new ArrayDeque<>();

    public boolean groundSpoofSuspicious;
    public int groundSpoofViolations;

    public long lastKnockbackTime;
    public static final long KB_GRACE_MS = 400;
    public static final long TELEPORT_GRACE_MS = 150;
    
    // History buffer sizes
    private static final int POSITION_HISTORY_SIZE = 20;
    private static final int ROTATION_HISTORY_SIZE = 20;
    private static final int PING_HISTORY_SIZE = 20;

    /**
     * Initialize player data from a Bukkit player.
     * Records initial position, rotation, and game state.
     * @param player The player to track
     */
    public PlayerData(Player player) {
        this.uuid = player.getUniqueId();
        this.name = player.getName();
        Location loc = player.getLocation();
        this.lastX = loc.getX();
        this.lastY = loc.getY();
        this.lastZ = loc.getZ();
        this.lastYaw = loc.getYaw();
        this.lastPitch = loc.getPitch();
        this.lastOnGround = player.isOnGround();
        this.onGround = player.isOnGround();
        this.joinTime = System.currentTimeMillis();
        this.ping = player.getPing();
    }

    /**
     * Update player data from their current state.
     * Calculates movement deltas, manages position history, and updates rotations.
     * @param player The player whose data to update
     */
    public void update(Player player) {
        Location loc = player.getLocation();
        double x = loc.getX();
        double y = loc.getY();
        double z = loc.getZ();
        float yaw = loc.getYaw();
        float pitch = loc.getPitch();

        // Calculate deltas before updating last position
        double deltaX = x - this.lastX;
        double deltaY = y - this.lastY;
        double deltaZ = z - this.lastZ;
        this.lastLastDelta.setX(this.lastDelta.getX());
        this.lastLastDelta.setY(this.lastDelta.getY());
        this.lastLastDelta.setZ(this.lastDelta.getZ());
        this.lastDelta.setX(deltaX);
        this.lastDelta.setY(deltaY);
        this.lastDelta.setZ(deltaZ);

        // Position history ring buffer
        this.posHistory.addLast(loc.clone());
        while (this.posHistory.size() > POSITION_HISTORY_SIZE) {
            this.posHistory.pollFirst();
        }

        // Rotation history
        this.yawSamples.addLast(yaw);
        this.pitchSamples.addLast(pitch);
        while (this.yawSamples.size() > ROTATION_HISTORY_SIZE) {
            this.yawSamples.pollFirst();
            this.pitchSamples.pollFirst();
        }

        // Ping samples
        this.pingSamples.addLast(player.getPing());
        while (this.pingSamples.size() > PING_HISTORY_SIZE) {
            this.pingSamples.pollFirst();
        }

        // Update state
        this.lastX = x;
        this.lastY = y;
        this.lastZ = z;
        this.lastYaw = yaw;
        this.lastPitch = pitch;
        this.lastOnGround = this.onGround;
        this.onGround = player.isOnGround();
        if (clientMovement.initialized && clientMovement.hasRecentMovementPacket(500)) {
            this.clientOnGround = clientMovement.onGround;
        } else {
            this.clientOnGround = player.isOnGround();
        }

        this.isSprinting = player.isSprinting();
        this.isSneaking = player.isSneaking();
        this.isSwimming = player.isSwimming();
        this.isGliding = player.isGliding();
        this.isFlying = player.isFlying();
        this.isRiptiding = player.isRiptiding();
        this.isBlocking = player.isBlocking();
        this.isSleeping = player.isSleeping();
        this.isDead = player.isDead();
        this.isInsideVehicle = player.isInsideVehicle();
        this.allowFlight = player.getAllowFlight();
        this.itemInHand = player.getInventory().getItemInMainHand().getType();
        this.itemInOffHand = player.getInventory().getItemInOffHand().getType();
        this.usingItem = player.isHandRaised();
        this.ping = player.getPing();

        Material feetMat = loc.getBlock().getType();
        Location belowLoc = loc.clone().subtract(0, 0.01, 0);
        Material below = belowLoc.getBlock().getType();
        this.onLadder = feetMat == Material.LADDER || feetMat == Material.VINE;
        this.onSlime = below == Material.SLIME_BLOCK || below == Material.HONEY_BLOCK;
        this.onIce = below == Material.ICE || below == Material.PACKED_ICE || below == Material.BLUE_ICE || below == Material.FROSTED_ICE;
        this.onSoulSand = below == Material.SOUL_SAND || below == Material.SOUL_SOIL;
        // Airborne there is no supporting block: keep the friction of the block the player left behind.
        Material support = loc.clone().subtract(0, 0.500001, 0).getBlock().getType();
        if (!support.isAir()) {
            this.groundFriction = com.kryonac.kryonAC.utils.BlockFriction.of(support);
        }
        org.bukkit.attribute.AttributeInstance speedAttribute =
                player.getAttribute(org.bukkit.attribute.Attribute.MOVEMENT_SPEED);
        if (speedAttribute != null) {
            double value = speedAttribute.getValue();
            this.walkSpeed = player.isSprinting() ? value / 1.3 : value;
            if (Math.abs(this.walkSpeed - loggedWalkSpeed) > 1.0E-4) {
                loggedWalkSpeed = this.walkSpeed;
                com.kryonac.kryonAC.KryonAC.getInstance().getLogger().info("[KryonAC] " + player.getName()
                        + " walking speed is now " + String.format("%.3f", this.walkSpeed)
                        + " (x" + String.format("%.2f", this.walkSpeed / 0.1) + " of vanilla)");
            }
        }
        this.inWater = player.isInWater() || feetMat == Material.WATER || below == Material.WATER;
        this.inLava = feetMat == Material.LAVA || below == Material.LAVA;

        // Tick counters
        if (this.onGround) {
            this.groundTicks++;
            this.airTicks = 0;
        } else {
            this.airTicks++;
            this.groundTicks = 0;
        }
        this.sinceVelocity++;
        this.sinceTeleport++;
        this.sinceFlight++;

        PotionEffect jumpBoost = player.getPotionEffect(PotionEffectType.JUMP_BOOST);
        this.jumpBoostLevel = (jumpBoost != null) ? jumpBoost.getAmplifier() + 1 : 0;
        PotionEffect speed = player.getPotionEffect(PotionEffectType.SPEED);
        this.speedLevel = (speed != null) ? speed.getAmplifier() + 1 : 0;
        PotionEffect lev = player.getPotionEffect(PotionEffectType.LEVITATION);
        this.levitationLevel = (lev != null) ? lev.getAmplifier() + 1 : 0;
        PotionEffect sf = player.getPotionEffect(PotionEffectType.SLOW_FALLING);
        this.slowFallingLevel = (sf != null) ? sf.getAmplifier() + 1 : 0;
    }

    public boolean recentlyTeleported() {
        return System.currentTimeMillis() - lastTeleportTime < TELEPORT_GRACE_MS;
    }

    public boolean recentlyJoined() {
        return System.currentTimeMillis() - joinTime < 2000;
    }

    public boolean recentlyVelocitized() {
        return System.currentTimeMillis() - velocityAppliedTime < 1000;
    }

    public boolean recentlyKb() {
        return System.currentTimeMillis() - lastKnockbackTime < KB_GRACE_MS;
    }

    public void markKb() {
        lastKnockbackTime = System.currentTimeMillis();
    }

    public void markTeleport() {
        lastTeleportTime = System.currentTimeMillis();
        this.sinceTeleport = 0;
    }

    public void markVelocity() {
        velocityAppliedTime = System.currentTimeMillis();
        this.sinceVelocity = 0;
    }

    public void markFlight() {
        this.sinceFlight = 0;
    }

    public int getMedianPing() {
        if (pingSamples.isEmpty()) return ping;
        int[] sorted = pingSamples.stream().mapToInt(i -> i).sorted().toArray();
        return sorted[sorted.length / 2];
    }

    public double getAverageYawDelta() {
        if (yawSamples.size() < 2) return 0;
        double sum = 0;
        Float prev = null;
        for (Float curr : yawSamples) {
            if (prev != null) {
                double delta = Math.abs(curr - prev);
                if (delta > 180) delta = 360 - delta;
                sum += delta;
            }
            prev = curr;
        }
        return sum / (yawSamples.size() - 1);
    }

    public double getYawVariance() {
        if (yawSamples.size() < 2) return 0;
        double mean = getAverageYawDelta();
        double sum = 0;
        Float prev = null;
        for (Float curr : yawSamples) {
            if (prev != null) {
                double delta = Math.abs(curr - prev);
                if (delta > 180) delta = 360 - delta;
                sum += Math.pow(delta - mean, 2);
            }
            prev = curr;
        }
        return sum / (yawSamples.size() - 1);
    }
}
