package com.kryonac.kryonAC.checks.combat;

import com.github.retrooper.packetevents.event.PacketListenerAbstract;
import com.github.retrooper.packetevents.event.PacketSendEvent;
import com.github.retrooper.packetevents.protocol.packettype.PacketType;
import com.github.retrooper.packetevents.protocol.player.ClientVersion;
import com.github.retrooper.packetevents.protocol.world.states.WrappedBlockState;
import com.github.retrooper.packetevents.util.Vector3d;
import com.github.retrooper.packetevents.wrapper.play.server.WrapperPlayServerEntityVelocity;
import com.kryonac.kryonAC.KryonAC;
import com.kryonac.kryonAC.checks.Check;
import com.kryonac.kryonAC.checks.CheckType;
import com.kryonac.kryonAC.data.PlayerData;
import com.kryonac.kryonAC.prediction.ClientMovementState;
import com.kryonac.kryonAC.prediction.PacketInputState;
import com.kryonac.kryonAC.utils.PacketPlayers;
import com.kryonac.kryonAC.utils.Thresholds;
import org.bukkit.GameMode;
import org.bukkit.Material;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.entity.EntityDamageByEntityEvent;
import org.bukkit.event.entity.EntityDamageEvent;
import org.bukkit.event.player.PlayerMoveEvent;
import org.bukkit.potion.PotionEffectType;

import java.util.EnumSet;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Knockback validation.
 *
 * <p>A knockback packet that reaches the victim right after a knockback-capable hit opens a window. The first
 * {@code cumulative-ticks} movement ticks are summed along the knockback direction (minus the client input,
 * when keys are held) and compared with what vanilla physics produces: the full knockback on the first
 * tick, then ground friction once if the victim was standing, then air drag while the vertical knockback keeps
 * them airborne. A timer judges the window once the client has had time to apply it, so a victim that never
 * moves (full anti-knockback) is judged too.</p>
 *
 * <p>Only the ratio over several ticks is compared: per-tick values are small enough for any absolute
 * tolerance to hide a 50% reduction.</p>
 */
public class Velocity extends PacketListenerAbstract implements Check, Listener {

    private final KryonAC plugin;
    private boolean enabled = true;

    private final Map<UUID, KnockbackWindow> windows = new ConcurrentHashMap<>();
    private final Map<UUID, Long> lastNonPlayerHit = new ConcurrentHashMap<>();
    private final Map<UUID, Long> lastKnockbackDamage = new ConcurrentHashMap<>();
    private final Map<UUID, long[]> stationaryHits = new ConcurrentHashMap<>();

    private static final Set<EntityDamageEvent.DamageCause> KNOCKBACK_CAUSES = EnumSet.of(
            EntityDamageEvent.DamageCause.ENTITY_ATTACK,
            EntityDamageEvent.DamageCause.ENTITY_SWEEP_ATTACK,
            EntityDamageEvent.DamageCause.PROJECTILE,
            EntityDamageEvent.DamageCause.ENTITY_EXPLOSION,
            EntityDamageEvent.DamageCause.BLOCK_EXPLOSION,
            EntityDamageEvent.DamageCause.SONIC_BOOM);

    private double dragFactor = 0.91;
    private double groundFriction = 0.6;
    private double minKnockback = 0.15;
    private int maxTicks = 10;
    private int cumulativeTicks = 4;
    private double cumulativeLowRatio = 0.75;
    private double cumulativeHighRatio = 1.5;
    private double walkSpeed = 0.221;
    private double sprintSpeed = 0.287;
    private double sneakSpeed = 0.065;
    private long mobWindowMs = 2000;
    private long damageWindowMs = 250;
    private boolean skipMovingVictim = true;
    private int stationaryTicks = 6;
    private int stationaryStrikes = 2;
    private long stationaryWindowMs = 10000;

    private static final double QUANTIZATION = 8000.0;

    public Velocity(KryonAC plugin) {
        super(com.github.retrooper.packetevents.event.PacketListenerPriority.NORMAL);
        this.plugin = plugin;
        reloadConfig();
    }

    public void reloadConfig() {
        dragFactor = Thresholds.get("velocity", "velocity-decay-factor", 0.91);
        groundFriction = Thresholds.get("velocity", "ground-friction", 0.6);
        minKnockback = Thresholds.get("velocity", "min-knockback", 0.15);
        maxTicks = Thresholds.getInt("velocity", "max-ticks", 10);
        cumulativeTicks = Thresholds.getInt("velocity", "cumulative-ticks", 4);
        cumulativeLowRatio = Thresholds.get("velocity", "cumulative-low-ratio", 0.75);
        cumulativeHighRatio = Thresholds.get("velocity", "cumulative-high-ratio", 1.5);
        walkSpeed = Thresholds.get("velocity", "walk-speed", 0.221);
        sprintSpeed = Thresholds.get("velocity", "sprint-speed", 0.287);
        sneakSpeed = Thresholds.get("velocity", "sneak-speed", 0.065);
        mobWindowMs = Thresholds.getLong("velocity", "mob-window-ms", 2000L);
        damageWindowMs = Thresholds.getLong("velocity", "damage-window-ms", 250L);
        skipMovingVictim = Thresholds.getInt("velocity", "skip-moving-victim", 1) != 0;
        stationaryTicks = Thresholds.getInt("velocity", "stationary-ticks", 6);
        stationaryStrikes = Thresholds.getInt("velocity", "stationary-strikes", 2);
        stationaryWindowMs = Thresholds.getLong("velocity", "stationary-window-ms", 10000L);
    }

    @EventHandler
    public void onEntityDamageByEntity(EntityDamageByEntityEvent event) {
        if (!(event.getEntity() instanceof Player player)) return;
        if (event.getDamager() instanceof Player) return;
        lastNonPlayerHit.put(player.getUniqueId(), System.currentTimeMillis());
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onEntityDamage(EntityDamageEvent event) {
        if (!(event.getEntity() instanceof Player player)) return;
        if (!KNOCKBACK_CAUSES.contains(event.getCause())) return;
        lastKnockbackDamage.put(player.getUniqueId(), System.currentTimeMillis());
    }

    public void markKnockback(UUID uuid) {
        lastKnockbackDamage.put(uuid, System.currentTimeMillis());
    }

    private boolean hasRecentKnockbackDamage(UUID uuid) {
        Long hit = lastKnockbackDamage.get(uuid);
        return hit != null && System.currentTimeMillis() - hit <= damageWindowMs;
    }

    @Override
    public void onPacketSend(PacketSendEvent event) {
        if (!enabled) return;
        if (event.getPacketType() != PacketType.Play.Server.ENTITY_VELOCITY) return;

        try {
            WrapperPlayServerEntityVelocity wrapper = new WrapperPlayServerEntityVelocity(event);
            Player player = resolvePlayer(wrapper.getEntityId());
            if (player == null || player.hasPermission("kryonac.bypass")) return;

            // The server also sends a player's motion to every observer tracking it; only the packet
            // delivered to the player itself is knockback.
            Player recipient = PacketPlayers.resolve(event);
            if (recipient == null || !recipient.getUniqueId().equals(player.getUniqueId())) return;

            Vector3d raw = wrapper.getVelocity();
            if (raw.getY() == -0.04) {
                raw = new Vector3d(raw.getX(), raw.getY() + 1 / QUANTIZATION, raw.getZ());
                wrapper.setVelocity(raw);
                event.markForReEncode(true);
            }
            raw = quantize(raw);

            double kbX = raw.getX();
            double kbZ = raw.getZ();
            double magnitude = Math.sqrt(kbX * kbX + kbZ * kbZ);

            PlayerData data = plugin.getPlayerDataManager() != null
                    ? plugin.getPlayerDataManager().get(player) : null;

            if (magnitude < minKnockback) {
                windows.remove(player.getUniqueId());
                return;
            }

            // The server also sends a player its own motion for non-knockback damage (fall, fire, ...)
            // and for plugin setVelocity calls: only knockback-capable damage opens a window.
            if (!hasRecentKnockbackDamage(player.getUniqueId())) {
                windows.remove(player.getUniqueId());
                return;
            }

            UUID uuid = player.getUniqueId();
            ClientMovementState state = data != null ? data.clientMovement : null;
            boolean groundAtHit = state != null && state.hasRecentMovementPacket(500)
                    ? state.onGround : data != null && data.onGround;
            // Clients from 1.21.2 on send an input packet only when a key changes: none yet means no key is held.
            ClientVersion version = event.getUser() != null ? event.getUser().getClientVersion() : null;
            boolean inputAware = version != null && version.isNewerThanOrEquals(ClientVersion.V_1_21_2);
            KnockbackWindow created = new KnockbackWindow(kbX, kbZ, magnitude, mobHit(data, uuid),
                    groundAtHit, raw.getY() > 0.1, inputAware);
            windows.put(uuid, created);

            // Knockback that is cancelled client-side leaves the player standing still, so no move
            // event ever evaluates the window: check it again on a timer.
            int delay = Math.min(12, stationaryTicks + Math.max(0, player.getPing()) / 50);
            plugin.getServer().getScheduler().runTaskLater(plugin, () -> checkWindow(uuid, created, delay), delay);
        } catch (Exception e) {
            plugin.getLogger().fine("Velocity packet error: " + e.getMessage());
        }
    }

    /** Judges the first {@code cumulativeTicks} ticks of a window once the client has had time to apply it. */
    private void checkWindow(UUID uuid, KnockbackWindow window, int waitedTicks) {
        if (!enabled || windows.get(uuid) != window) return;
        windows.remove(uuid, window);

        Player player = plugin.getServer().getPlayer(uuid);
        if (player == null) return;
        if (excluded(player) || player.isBlocking()) return;

        PlayerData data = plugin.getPlayerDataManager() != null
                ? plugin.getPlayerDataManager().get(player) : null;
        if (data == null || data.recentlyTeleported() || data.recentlyJoined()
                || data.inWater || data.inLava) {
            return;
        }

        // No input requirement: a client that has not pressed a key since joining never sends an input
        // packet, and held keys only ever add to or subtract from the knockback, never cancel it.
        double dirX = window.kbX / window.magnitude;
        double dirZ = window.kbZ / window.magnitude;
        if (blockedAhead(player, dirX, dirZ)) return;

        double expected = expectedDisplacement(window, cumulativeTicks);
        double ratio = window.observedSum / expected;
        if (ratio >= cumulativeLowRatio && ratio <= cumulativeHighRatio) {
            stationaryHits.remove(uuid);
            return;
        }

        long now = System.currentTimeMillis();
        long[] strikes = stationaryHits.compute(uuid, (key, old) ->
                old == null || now - old[1] > stationaryWindowMs
                        ? new long[]{1, now}
                        : new long[]{old[0] + 1, now});
        if (strikes[0] < stationaryStrikes) return;

        flag(player, String.format("ratio=%.0f%% expected=%.3f observed=%.3f waited=%d ticks%s",
                ratio * 100, expected, window.observedSum, waitedTicks, window.mobHit ? " mob" : ""), "A");
    }

    /** Vanilla: the knockback in full on the first tick, then ground friction once if standing, then air drag. */
    private double expectedDisplacement(KnockbackWindow window, int ticks) {
        double groundStep = groundFriction * dragFactor;
        double step = window.magnitude;
        double sum = step;
        for (int tick = 2; tick <= ticks; tick++) {
            step = tick == 2
                    ? window.magnitude * (window.groundAtHit ? groundStep : dragFactor)
                    : step * (window.liftsOff ? dragFactor : groundStep);
            sum += step;
        }
        return sum;
    }

    /** A wall, a cobweb or a ladder legitimately stops or slows knockback. */
    private boolean blockedAhead(Player player, double dirX, double dirZ) {
        org.bukkit.Location base = player.getLocation();
        for (double height : new double[]{0.1, 1.0}) {
            if (base.clone().add(dirX * 0.7, height, dirZ * 0.7).getBlock().getType().isSolid()) {
                return true;
            }
        }
        Material feet = base.getBlock().getType();
        return feet == Material.COBWEB || feet == Material.LADDER || feet == Material.VINE;
    }

    private boolean mobHit(PlayerData data, UUID uuid) {
        // Only a non-player attacker earns the mob tolerance. PlayerData.recentlyKb() is
        // true for PvP knockback too, which would hand the bonus to every duel hit.
        Long hit = lastNonPlayerHit.get(uuid);
        return hit != null && System.currentTimeMillis() - hit < mobWindowMs;
    }

    private static String fmt(double value) {
        return String.format("%.3f", value);
    }

    @EventHandler
    public void onPlayerMove(PlayerMoveEvent event) {
        Player player = event.getPlayer();
        if (!enabled) return;

        KnockbackWindow window = windows.get(player.getUniqueId());
        if (window == null) return;
        if (System.currentTimeMillis() - window.createdMs > 1500) {
            windows.remove(player.getUniqueId());
            return;
        }

        if (excluded(player)) {
            windows.remove(player.getUniqueId());
            return;
        }

        PlayerData data = plugin.getPlayerDataManager() != null
                ? plugin.getPlayerDataManager().get(player) : null;
        if (data == null) {
            windows.remove(player.getUniqueId());
            return;
        }
        if (data.recentlyTeleported() || data.recentlyJoined()) {
            windows.remove(player.getUniqueId());
            return;
        }

        ClientMovementState cms = data.clientMovement;

        // Held keys change how far the knockback carries the player, and the input model cannot tell the two
        // apart (a sprint-jumping victim hit by a mob reads as +89%), so only idle victims are judged.
        if (skipMovingVictim) {
            PacketInputState held = PacketInputState.from(cms);
            boolean keysUnknown = !held.available() && !window.inputAware;
            if (keysUnknown || held.hasMovementIntent()) {
                windows.remove(player.getUniqueId());
                return;
            }
        }

        // The client reports its own collision: a wall legitimately shortens the knockback.
        if (cms != null && cms.hasRecentMovementPacket(500) && cms.horizontalCollision) {
            windows.remove(player.getUniqueId());
            return;
        }

        double dx = event.getTo().getX() - event.getFrom().getX();
        double dz = event.getTo().getZ() - event.getFrom().getZ();
        if (dx * dx + dz * dz < 1e-8) return;

        window.ticks++;
        if (window.ticks > maxTicks) {
            windows.remove(player.getUniqueId());
            return;
        }

        // Physics the client cannot fake: friction depends on the block it stands on.
        if (data.inWater || data.inLava) {
            windows.remove(player.getUniqueId());
            return;
        }
        double dirX = window.kbX / window.magnitude;
        double dirZ = window.kbZ / window.magnitude;

        double inputX = 0;
        double inputZ = 0;
        double perTick = inputSpeed(player, data);
        if (perTick > 0) {
            double[] input = inputVector(cms, data);
            inputX = input[0];
            inputZ = input[1];
        }

        double inputAlongKb = (inputX * dirX + inputZ * dirZ) * perTick;

        double actualAlongKb = dx * dirX + dz * dirZ;
        double observed = actualAlongKb - inputAlongKb;

        if (window.ticks <= cumulativeTicks) {
            window.observedSum += observed;
        }

        if (plugin.getConfig().getInt("debug-level", 0) >= 2) {
            plugin.getLogger().info("[vel] " + player.getName()
                    + " kb=" + fmt(window.magnitude)
                    + " obs=" + fmt(observed)
                    + " in=" + fmt(inputAlongKb)
                    + " t=" + window.ticks + (window.mobHit ? " mob" : ""));
        }
    }

    /** Vanilla per-tick walking contribution for the player's current input state. */
    private double inputSpeed(Player player, PlayerData data) {
        ClientMovementState cms = data.clientMovement;
        PacketInputState input = PacketInputState.from(cms);
        if (!input.available() || !input.hasMovementIntent()) return 0;

        boolean sneaking = input.shift() || data.isSneaking;
        boolean sprinting = input.sprint() && input.forward() && !sneaking;

        double speed = sneaking ? sneakSpeed : (sprinting ? sprintSpeed : walkSpeed);
        if (data.speedLevel > 0) speed *= 1.0 + 0.2 * data.speedLevel;
        if (data.inWater) speed *= 0.5;
        return speed;
    }

    /** Unit-length horizontal input direction from the client's yaw and WASD flags. */
    private double[] inputVector(ClientMovementState cms, PlayerData data) {
        PacketInputState input = PacketInputState.from(cms);
        float yaw = input.available() ? input.yaw() : data.lastYaw;

        double yawRad = Math.toRadians(yaw);
        double forwardX = -Math.sin(yawRad);
        double forwardZ = Math.cos(yawRad);
        double rightX = -Math.cos(yawRad);
        double rightZ = -Math.sin(yawRad);

        double forwardAxis = (input.forward() ? 1.0 : 0.0) - (input.backward() ? 1.0 : 0.0);
        double strafeAxis = (input.right() ? 1.0 : 0.0) - (input.left() ? 1.0 : 0.0);

        double x = forwardX * forwardAxis + rightX * strafeAxis;
        double z = forwardZ * forwardAxis + rightZ * strafeAxis;

        double length = Math.sqrt(x * x + z * z);
        if (length < 1e-6) return new double[]{0, 0};
        if (length > 1.0) {
            x /= length;
            z /= length;
        }
        return new double[]{x, z};
    }

    private boolean excluded(Player player) {
        GameMode mode = player.getGameMode();
        if (mode == GameMode.CREATIVE || mode == GameMode.SPECTATOR || mode == GameMode.ADVENTURE) return true;
        return player.isDead()
                || player.isSleeping()
                || player.isGliding()
                || player.isFlying()
                || player.isInsideVehicle()
                || player.hasPotionEffect(PotionEffectType.LEVITATION)
                || player.hasPotionEffect(PotionEffectType.SLOW_FALLING);
    }

    private Player resolvePlayer(int entityId) {
        for (Player player : plugin.getServer().getOnlinePlayers()) {
            if (player.getEntityId() == entityId) return player;
        }
        return null;
    }

    private static Vector3d quantize(Vector3d v) {
        return new Vector3d(
                (int) (v.getX() * QUANTIZATION) / QUANTIZATION,
                (int) (v.getY() * QUANTIZATION) / QUANTIZATION,
                (int) (v.getZ() * QUANTIZATION) / QUANTIZATION);
    }

    private static final class KnockbackWindow {
        final double kbX;
        final double kbZ;
        final double magnitude;
        final boolean mobHit;
        final boolean groundAtHit;
        final boolean liftsOff;
        final boolean inputAware;
        final long createdMs = System.currentTimeMillis();
        int ticks;
        double observedSum;

        KnockbackWindow(double kbX, double kbZ, double magnitude, boolean mobHit,
                        boolean groundAtHit, boolean liftsOff, boolean inputAware) {
            this.kbX = kbX;
            this.kbZ = kbZ;
            this.magnitude = magnitude;
            this.mobHit = mobHit;
            this.groundAtHit = groundAtHit;
            this.liftsOff = liftsOff;
            this.inputAware = inputAware;
        }
    }

    @Override
    public void flag(Player player, String info, String tier) {
        plugin.alertStaff(player, getCheckType().getDisplayName(), tier,
                getCheckType().getCheckKind().getDisplayName(),
                () -> "Velocity: " + info, 1);
    }

    @Override
    public void clearPlayer(UUID uuid) {
        windows.remove(uuid);
        lastNonPlayerHit.remove(uuid);
        lastKnockbackDamage.remove(uuid);
        stationaryHits.remove(uuid);
    }

    @Override
    public void clearAll() {
        windows.clear();
        lastNonPlayerHit.clear();
        lastKnockbackDamage.clear();
        stationaryHits.clear();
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
        return CheckType.VELOCITY;
    }
}