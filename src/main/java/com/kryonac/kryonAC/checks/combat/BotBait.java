package com.kryonac.kryonAC.checks.combat;

import com.github.retrooper.packetevents.PacketEvents;
import com.github.retrooper.packetevents.event.PacketListenerAbstract;
import com.github.retrooper.packetevents.event.PacketListenerPriority;
import com.github.retrooper.packetevents.event.PacketReceiveEvent;
import com.github.retrooper.packetevents.protocol.entity.data.EntityData;
import com.github.retrooper.packetevents.protocol.entity.data.EntityDataTypes;
import com.github.retrooper.packetevents.protocol.entity.type.EntityTypes;
import com.github.retrooper.packetevents.protocol.packettype.PacketType;
import com.github.retrooper.packetevents.protocol.player.GameMode;
import com.github.retrooper.packetevents.protocol.player.UserProfile;
import com.github.retrooper.packetevents.protocol.world.Location;
import com.github.retrooper.packetevents.util.Vector3d;
import com.github.retrooper.packetevents.wrapper.PacketWrapper;
import com.github.retrooper.packetevents.wrapper.play.client.WrapperPlayClientAttack;
import com.github.retrooper.packetevents.wrapper.play.client.WrapperPlayClientInteractEntity;
import com.github.retrooper.packetevents.wrapper.play.server.WrapperPlayServerDestroyEntities;
import com.github.retrooper.packetevents.wrapper.play.server.WrapperPlayServerEntityHeadLook;
import com.github.retrooper.packetevents.wrapper.play.server.WrapperPlayServerEntityTeleport;
import com.github.retrooper.packetevents.wrapper.play.server.WrapperPlayServerEntityMetadata;
import com.github.retrooper.packetevents.wrapper.play.server.WrapperPlayServerPlayerInfoRemove;
import com.github.retrooper.packetevents.wrapper.play.server.WrapperPlayServerPlayerInfoUpdate;
import com.github.retrooper.packetevents.wrapper.play.server.WrapperPlayServerSpawnEntity;
import com.github.retrooper.packetevents.wrapper.play.server.WrapperPlayServerTeams;
import com.kryonac.kryonAC.KryonAC;
import com.kryonac.kryonAC.checks.Check;
import com.kryonac.kryonAC.checks.CheckType;
import com.kryonac.kryonAC.utils.CheckUtils;
import com.kryonac.kryonAC.utils.PacketPlayers;
import io.github.retrooper.packetevents.util.SpigotReflectionUtil;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import org.bukkit.Bukkit;
import org.bukkit.entity.ArmorStand;
import org.bukkit.entity.Entity;
import org.bukkit.entity.LivingEntity;
import org.bukkit.entity.Player;
import org.bukkit.event.Listener;
import org.bukkit.scheduler.BukkitTask;

import java.util.ArrayList;
import java.util.EnumSet;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ThreadLocalRandom;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * A bait for killaura: now and then, while a player is in a fight, a fake player is shown to that player alone
 * (to nobody else), invisible, a couple of blocks away on the side he is not looking at. The server never
 * knows the entity; only this check sees the packets that name it.
 *
 * <p>A person cannot hit a thing he cannot see. A hack that attacks whatever is near him will. So an attack on the
 * bait is an alert at once, "bot-was-hit", and the third one is an automatic blatant ban.</p>
 */
public class BotBait extends PacketListenerAbstract implements Check, Listener {

    /** The name the alerts carry, so the bait's evidence stacks with the player's other KillAura flags. */
    private static final String ALERT_NAME = CheckType.KILLAURA.getDisplayName();
    /** The detail an alert of this check starts with; the alert line shows it as its last word. */
    public static final String ALERT_INFO = "bot-was-hit";

    /** Where the bait may stand, tried in turn, as degrees away from the spot straight behind the player. */
    private static final double[] SPOT_OFFSETS = {0, 30, -30, 60, -60, 90, -90, 120, -120, 150, -150, 180};
    /** The bait stays this many degrees (horizontally) away from every other creature near the player. */
    private static final double MIN_ANGLE_TO_OTHERS = 55.0;
    private static final double MIN_DISTANCE_TO_OTHERS = 2.0;
    /** Something living this close to the player makes it a fight. */
    private static final double FIGHT_RANGE = 6.0;
    /** The bait goes away when the player is farther than this: he could not reach it anyway. */
    private static final double MAX_PLAYER_DISTANCE = 5.5;
    /** Attacks on a bait that has just been taken down were already on their way. */
    private static final long RETIRED_GRACE_MS = 1500;
    private static final long TICK_PERIOD = 2L;
    /** The bait follows: it is put back at its spot when the player is farther than this from it, or closer than the minimum. */
    private static final double FOLLOW_SLACK = 1.0;
    private static final double MIN_FOLLOW_DISTANCE = 1.3;
    /** How often a player without a bait is looked at to see whether he is in a fight. */
    private static final long FIGHT_POLL_MS = 500;

    private final KryonAC plugin;
    private boolean enabled = true;
    private final Map<UUID, State> states = new ConcurrentHashMap<>();
    private BukkitTask task;

    private boolean baitEnabled;
    private boolean invisible;
    private double distance;
    private long lifetimeMinMs;
    private long lifetimeMaxMs;
    private long intervalMinMs;
    private long intervalMaxMs;
    private int banAfterHits;
    private boolean debug;

    public BotBait(KryonAC plugin) {
        super(PacketListenerPriority.LOW);
        this.plugin = plugin;
        reloadConfig();
        this.task = Bukkit.getScheduler().runTaskTimer(plugin, this::tick, 40L, TICK_PERIOD);
    }

    @Override
    public void reloadConfig() {
        var cfg = plugin.getConfig();
        this.baitEnabled = cfg.getBoolean("bait.enabled", true);
        this.invisible = cfg.getBoolean("bait.invisible", true);
        this.distance = Math.max(1.5, Math.min(3.0, cfg.getDouble("bait.distance", 2.4)));
        this.lifetimeMinMs = Math.max(1000L, cfg.getLong("bait.lifetime-min-ms", 3000L));
        this.lifetimeMaxMs = Math.max(lifetimeMinMs, cfg.getLong("bait.lifetime-max-ms", 5000L));
        this.intervalMinMs = Math.max(2000L, cfg.getLong("bait.interval-min-ms", 15000L));
        this.intervalMaxMs = Math.max(intervalMinMs, cfg.getLong("bait.interval-max-ms", 35000L));
        this.banAfterHits = Math.max(1, cfg.getInt("bait.ban-after-hits", 3));
        this.debug = cfg.getBoolean("bait.debug", false);
    }

    // ---------------------------------------------------------------- the packets

    @Override
    public void onPacketReceive(PacketReceiveEvent event) {
        // Current clients attack with a packet of their own; older ones (through ViaVersion) with an interact packet.
        var type = event.getPacketType();
        if (type != PacketType.Play.Client.INTERACT_ENTITY && type != PacketType.Play.Client.ATTACK) return;
        // The Bukkit player, as the other packet checks resolve him: the packet user's own id is not always set.
        Player player = PacketPlayers.resolve(event);
        if (player == null) return;
        UUID uuid = player.getUniqueId();
        State state = states.get(uuid);
        if (state == null) return;

        int entityId;
        boolean attack;
        if (type == PacketType.Play.Client.ATTACK) {
            entityId = new WrapperPlayClientAttack(event).getEntityId();
            attack = true;
        } else {
            WrapperPlayClientInteractEntity wrapper = new WrapperPlayClientInteractEntity(event);
            entityId = wrapper.getEntityId();
            attack = wrapper.getAction() == WrapperPlayClientInteractEntity.InteractAction.ATTACK;
        }
        boolean owned = attack && state.owns(entityId, System.currentTimeMillis());
        if (debug && state.bait != null) {
            plugin.getLogger().info("[Bait] " + type + " from " + player.getName() + " on entity " + entityId
                    + " (attack: " + attack + ", bait is " + state.bait.entityId + ", ours: " + owned + ")");
        }
        if (!owned) return;

        // The server has no such entity; nothing else may see this attack.
        event.setCancelled(true);

        int hits = state.hits.incrementAndGet();
        Bukkit.getScheduler().runTask(plugin, () -> onHit(uuid, hits));
    }

    private void onHit(UUID uuid, int hits) {
        Player player = Bukkit.getPlayer(uuid);
        State state = states.get(uuid);
        if (player == null || state == null || !player.isOnline()) return;

        flag(player, CheckUtils.formatAlertInfo(plugin, player, ALERT_NAME, ALERT_INFO + " hits=" + hits), "A");

        if (shouldBan(hits, banAfterHits) && state.banned.compareAndSet(false, true)) {
            if (plugin.getPunishmentService() == null || !plugin.getPunishmentService().banBlatant(player)) {
                // Auto-punish is off: the alerts stand, the ban does not happen.
                state.banned.set(false);
            }
        }
    }

    /** The hit that is the {@code threshold}-th, or any after it, earns the ban. */
    static boolean shouldBan(int hits, int threshold) {
        return hits >= threshold;
    }

    // ---------------------------------------------------------------- the schedule

    private void tick() {
        if (!enabled || !baitEnabled || !plugin.isPacketEventsAvailable()) return;
        long now = System.currentTimeMillis();
        for (Player player : Bukkit.getOnlinePlayers()) {
            try {
                step(player, now);
            } catch (Exception e) {
                plugin.getLogger().fine("Bait step failed for " + player.getName() + ": " + e.getMessage());
            }
        }
    }

    private void step(Player player, long now) {
        State state = states.computeIfAbsent(player.getUniqueId(),
                k -> new State(now + randomBetween(intervalMinMs / 2, intervalMinMs)));
        Bait bait = state.bait;
        if (bait != null) {
            if (shouldTakeDown(player, bait, now)) {
                takeDown(player, state, now);
            } else {
                follow(player, bait);
            }
            return;
        }
        if (now < state.nextSpawnAt || now < state.nextPollAt) return;
        state.nextPollAt = now + FIGHT_POLL_MS;
        if (!eligible(player)) return;
        List<LivingEntity> others = fightersNear(player);
        if (others.isEmpty()) return;
        spawn(player, state, others, now);
    }

    private boolean eligible(Player player) {
        if (!player.isOnline() || player.isDead()) return false;
        if (player.isInsideVehicle() || player.isSleeping()) return false;
        if (CheckUtils.shouldSkipCombat(player)) return false;
        return !CheckUtils.shouldSkipBedrock(player, ALERT_NAME);
    }

    /** Creatures that make the player's surroundings a fight; the bait keeps clear of every one of them. */
    private static List<LivingEntity> fightersNear(Player player) {
        List<LivingEntity> out = new ArrayList<>();
        for (Entity e : player.getNearbyEntities(FIGHT_RANGE, 3.0, FIGHT_RANGE)) {
            if (e instanceof LivingEntity living && !(e instanceof ArmorStand)) {
                out.add(living);
            }
        }
        return out;
    }

    private boolean shouldTakeDown(Player player, Bait bait, long now) {
        if (now >= bait.expiresAt) return true;
        if (!player.isOnline() || player.isDead() || !player.getWorld().getUID().equals(bait.worldId)) return true;
        double dx = player.getLocation().getX() - bait.x;
        double dz = player.getLocation().getZ() - bait.z;
        if (dx * dx + dz * dz > MAX_PLAYER_DISTANCE * MAX_PLAYER_DISTANCE) return true;
        // Somebody walked up to the bait: a real fight must never be hindered by it.
        for (Entity e : player.getNearbyEntities(FIGHT_RANGE, 3.0, FIGHT_RANGE)) {
            if (!(e instanceof LivingEntity) || e instanceof ArmorStand) continue;
            double ex = e.getLocation().getX() - bait.x;
            double ez = e.getLocation().getZ() - bait.z;
            if (ex * ex + ez * ez < MIN_DISTANCE_TO_OTHERS * MIN_DISTANCE_TO_OTHERS) return true;
        }
        return false;
    }

    // ---------------------------------------------------------------- the bait itself

    /** Keeps the bait near the player as he moves: put back behind him once he has gone too far from it or too close. */
    private void follow(Player player, Bait bait) {
        double dx = player.getLocation().getX() - bait.x;
        double dz = player.getLocation().getZ() - bait.z;
        double horizontal = Math.hypot(dx, dz);
        if (horizontal <= distance + FOLLOW_SLACK && horizontal >= MIN_FOLLOW_DISTANCE
                && Math.abs(player.getLocation().getY() - bait.y) <= 2.0) {
            return;
        }
        org.bukkit.Location spot = chooseSpot(player, fightersNear(player));
        if (spot == null) return;
        bait.x = spot.getX();
        bait.y = spot.getY();
        bait.z = spot.getZ();
        float yaw = facing(player, spot);
        send(player, new WrapperPlayServerEntityTeleport(bait.entityId, new Vector3d(bait.x, bait.y, bait.z), yaw, 0f, true));
        send(player, new WrapperPlayServerEntityHeadLook(bait.entityId, yaw));
    }

    private static float facing(Player player, org.bukkit.Location spot) {
        return (float) Math.toDegrees(Math.atan2(-(player.getLocation().getX() - spot.getX()),
                player.getLocation().getZ() - spot.getZ()));
    }

    private void spawn(Player player, State state, List<LivingEntity> others, long now) {
        org.bukkit.Location spot = chooseSpot(player, others);
        if (spot == null) return;

        int entityId = SpigotReflectionUtil.generateEntityId();
        UUID fakeId = UUID.randomUUID();
        String name = randomName();
        String team = "kb" + Integer.toHexString(entityId);
        Bait bait = new Bait(entityId, fakeId, name, team, spot.getWorld().getUID(),
                spot.getX(), spot.getY(), spot.getZ(), now + randomBetween(lifetimeMinMs, lifetimeMaxMs));

        float yaw = facing(player, spot);

        UserProfile profile = new UserProfile(fakeId, name);
        var info = new WrapperPlayServerPlayerInfoUpdate.PlayerInfo(profile, false, 0, GameMode.SURVIVAL, null, null);
        send(player, new WrapperPlayServerPlayerInfoUpdate(
                EnumSet.of(WrapperPlayServerPlayerInfoUpdate.Action.ADD_PLAYER,
                        WrapperPlayServerPlayerInfoUpdate.Action.UPDATE_LISTED),
                List.of(info)));
        send(player, new WrapperPlayServerTeams(team, WrapperPlayServerTeams.TeamMode.CREATE,
                new WrapperPlayServerTeams.ScoreBoardTeamInfo(Component.empty(), Component.empty(), Component.empty(),
                        WrapperPlayServerTeams.NameTagVisibility.NEVER, WrapperPlayServerTeams.CollisionRule.NEVER,
                        NamedTextColor.WHITE, WrapperPlayServerTeams.OptionData.NONE),
                name));
        send(player, new WrapperPlayServerSpawnEntity(entityId, fakeId, EntityTypes.PLAYER,
                new Location(spot.getX(), spot.getY(), spot.getZ(), yaw, 0f), yaw, 0, new Vector3d(0, 0, 0)));
        if (invisible) {
            send(player, new WrapperPlayServerEntityMetadata(entityId,
                    List.of(new EntityData<>(0, EntityDataTypes.BYTE, (byte) 0x20))));
        }

        state.bait = bait;
        if (debug) {
            plugin.getLogger().info("[Bait] shown to " + player.getName() + " as entity " + entityId + " at "
                    + String.format("%.1f %.1f %.1f", bait.x, bait.y, bait.z) + ", invisible=" + invisible);
        }
    }

    private void takeDown(Player player, State state, long now) {
        Bait bait = state.bait;
        if (bait == null) return;
        state.retiredId = bait.entityId;
        state.retiredUntil = now + RETIRED_GRACE_MS;
        state.bait = null;
        state.nextSpawnAt = now + randomBetween(intervalMinMs, intervalMaxMs);
        if (player.isOnline()) {
            send(player, new WrapperPlayServerDestroyEntities(bait.entityId));
            send(player, new WrapperPlayServerPlayerInfoRemove(bait.fakeId));
            send(player, new WrapperPlayServerTeams(bait.team, WrapperPlayServerTeams.TeamMode.REMOVE,
                    (WrapperPlayServerTeams.ScoreBoardTeamInfo) null));
        }
    }

    /**
     * A spot about {@link #distance} blocks from the player, as far behind him as can be found, on a floor, with room
     * for a body, and clear of every other creature near him. Null when there is none.
     */
    private org.bukkit.Location chooseSpot(Player player, List<LivingEntity> others) {
        org.bukkit.Location base = player.getLocation();
        double behind = Math.toRadians(base.getYaw() + 180.0);
        for (double offset : SPOT_OFFSETS) {
            double angle = behind + Math.toRadians(offset);
            double dx = -Math.sin(angle) * distance;
            double dz = Math.cos(angle) * distance;
            if (!clearOfOthers(base, dx, dz, others)) continue;
            org.bukkit.Location spot = base.clone().add(dx, 0, dz);
            if (!hasRoomAndFloor(spot) || !hasRoomAndFloor(base.clone().add(dx / 2, 0, dz / 2))) continue;
            return spot;
        }
        return null;
    }

    private static boolean clearOfOthers(org.bukkit.Location base, double dx, double dz, List<LivingEntity> others) {
        for (LivingEntity other : others) {
            double ex = other.getLocation().getX() - base.getX();
            double ez = other.getLocation().getZ() - base.getZ();
            if (angleBetweenDegrees(dx, dz, ex, ez) < MIN_ANGLE_TO_OTHERS) return false;
            double sx = other.getLocation().getX() - (base.getX() + dx);
            double sz = other.getLocation().getZ() - (base.getZ() + dz);
            if (sx * sx + sz * sz < MIN_DISTANCE_TO_OTHERS * MIN_DISTANCE_TO_OTHERS) return false;
        }
        return true;
    }

    private static boolean hasRoomAndFloor(org.bukkit.Location at) {
        var world = at.getWorld();
        if (world == null || !world.isChunkLoaded(at.getBlockX() >> 4, at.getBlockZ() >> 4)) return false;
        var feet = new org.bukkit.Location(world, at.getX(), at.getY() + 0.001, at.getZ()).getBlock();
        var head = feet.getRelative(0, 1, 0);
        var floor = feet.getRelative(0, -1, 0);
        return feet.isPassable() && !feet.isLiquid() && head.isPassable() && !head.isLiquid()
                && !floor.isPassable() && !floor.isLiquid();
    }

    /** The angle in degrees, 0 to 180, between two horizontal directions. A zero direction counts as far away. */
    static double angleBetweenDegrees(double ax, double az, double bx, double bz) {
        double la = Math.hypot(ax, az);
        double lb = Math.hypot(bx, bz);
        if (la < 1.0E-9 || lb < 1.0E-9) return 180.0;
        double cos = (ax * bx + az * bz) / (la * lb);
        return Math.toDegrees(Math.acos(Math.max(-1.0, Math.min(1.0, cos))));
    }

    private static void send(Player player, PacketWrapper<?> wrapper) {
        PacketEvents.getAPI().getPlayerManager().sendPacket(player, wrapper);
    }

    private static long randomBetween(long min, long max) {
        return max <= min ? min : ThreadLocalRandom.current().nextLong(min, max + 1);
    }

    private static String randomName() {
        String alphabet = "abcdefghijklmnopqrstuvwxyz0123456789";
        StringBuilder sb = new StringBuilder();
        ThreadLocalRandom random = ThreadLocalRandom.current();
        for (int i = 0; i < 10; i++) sb.append(alphabet.charAt(random.nextInt(alphabet.length())));
        return sb.toString();
    }

    // ---------------------------------------------------------------- Check

    @Override
    public void flag(Player player, String info, String tier) {
        plugin.alertStaff(player, ALERT_NAME, tier, CheckType.CheckKind.LOGIC.getDisplayName(), () -> info, 5);
    }

    @Override
    public void clearPlayer(UUID uuid) {
        states.remove(uuid);
    }

    @Override
    public void clearAll() {
        long now = System.currentTimeMillis();
        for (Map.Entry<UUID, State> entry : states.entrySet()) {
            Player player = Bukkit.getPlayer(entry.getKey());
            if (player != null && entry.getValue().bait != null) takeDown(player, entry.getValue(), now);
        }
        states.clear();
        // A reload builds a new check; this one must stop spawning.
        if (task != null) {
            task.cancel();
            task = null;
        }
        enabled = false;
    }

    @Override
    public boolean isEnabled() { return enabled; }

    @Override
    public void setEnabled(boolean enabled) { this.enabled = enabled; }

    @Override
    public CheckType getCheckType() { return CheckType.KILLAURA; }

    // ---------------------------------------------------------------- state

    private static final class Bait {
        final int entityId;
        final UUID fakeId;
        final String name;
        final String team;
        final UUID worldId;
        volatile double x, y, z;
        final long expiresAt;

        Bait(int entityId, UUID fakeId, String name, String team, UUID worldId,
             double x, double y, double z, long expiresAt) {
            this.entityId = entityId;
            this.fakeId = fakeId;
            this.name = name;
            this.team = team;
            this.worldId = worldId;
            this.x = x;
            this.y = y;
            this.z = z;
            this.expiresAt = expiresAt;
        }
    }

    private static final class State {
        volatile Bait bait;
        volatile int retiredId = -1;
        volatile long retiredUntil;
        volatile long nextSpawnAt;
        volatile long nextPollAt;
        final AtomicInteger hits = new AtomicInteger();
        final java.util.concurrent.atomic.AtomicBoolean banned = new java.util.concurrent.atomic.AtomicBoolean();

        State(long nextSpawnAt) {
            this.nextSpawnAt = nextSpawnAt;
        }

        /** Whether an attack on this entity id is an attack on this player's bait, the one just taken down included. */
        boolean owns(int entityId, long now) {
            Bait current = bait;
            if (current != null && current.entityId == entityId) return true;
            return entityId == retiredId && now <= retiredUntil;
        }
    }
}
