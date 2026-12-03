package com.kryonac.kryonAC.checks.combat;

import com.kryonac.kryonAC.KryonAC;
import com.kryonac.kryonAC.checks.Check;
import com.kryonac.kryonAC.checks.CheckType;
import com.kryonac.kryonAC.data.PlayerData;
import com.kryonac.kryonAC.utils.CheckUtils;
import com.kryonac.kryonAC.utils.ExemptionUtils;
import com.kryonac.kryonAC.utils.Thresholds;
import com.kryonac.kryonAC.utils.TpsUtil;
import org.bukkit.GameMode;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.block.Block;
import org.bukkit.block.BlockFace;
import org.bukkit.entity.LivingEntity;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.entity.EntityDamageByEntityEvent;
import org.bukkit.event.player.PlayerMoveEvent;
import org.bukkit.potion.PotionEffectType;
import com.github.retrooper.packetevents.event.PacketReceiveEvent;
import com.github.retrooper.packetevents.protocol.packettype.PacketType;
import com.github.retrooper.packetevents.wrapper.play.client.WrapperPlayClientPlayerFlying;
import com.kryonac.kryonAC.checks.PacketCheck;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

public class Criticals implements Check, Listener, PacketCheck {

    private final KryonAC plugin;
    private boolean enabled = true;
    private final Map<UUID, CriticalsData> playerData = new ConcurrentHashMap<>();

    private static final double CRIT_DAMAGE_MULTIPLIER = 1.35;
    private static final long JUMP_AGE_LIMIT_MS = 500;

    public static final Map<UUID, Long> LAST_WURST_PACKET = new ConcurrentHashMap<>();
    private final Map<UUID, Deque<YRecord>> yHist = new ConcurrentHashMap<>();
    private static class YRecord { double y; boolean onGround; long time; YRecord(double y, boolean g, long t){this.y=y;this.onGround=g;this.time=t;} }
    private int historySize;
    private int recentDamagesSize;
    private int fallingRequiredTicks;
    private int groundCritViolations;
    private int nofallCritViolations;
    private int staticCritViolations;

    public Criticals(KryonAC plugin) {
        this.plugin = plugin;
        reloadConfig();
    }

    @Override
    public void reloadConfig() {
        this.historySize = Thresholds.getInt("criticals", "history-size", 15);
        this.recentDamagesSize = Thresholds.getInt("criticals", "recent-damages-size", 20);
        this.fallingRequiredTicks = Thresholds.getInt("criticals", "falling-required-ticks", 1);
        this.groundCritViolations = Thresholds.getInt("criticals", "ground-crit-violations", 2);
        this.nofallCritViolations = Thresholds.getInt("criticals", "nofall-crit-violations", 3);
        this.staticCritViolations = Thresholds.getInt("criticals", "static-crit-violations", 3);
    }

    @Override
    public void onPacketReceive(PacketReceiveEvent event) {
        if (!enabled) return;
        if (event.getPacketType() != PacketType.Play.Client.PLAYER_POSITION && event.getPacketType() != PacketType.Play.Client.PLAYER_POSITION_AND_ROTATION && event.getPacketType() != PacketType.Play.Client.PLAYER_FLYING) return;
        if (!(event.getPlayer() instanceof Player p)) return;
        try {
            WrapperPlayClientPlayerFlying f = new WrapperPlayClientPlayerFlying(event);
            if (!f.hasPositionChanged()) return;
            var loc = f.getLocation(); if (loc == null) return;
            Deque<YRecord> q = yHist.computeIfAbsent(p.getUniqueId(), k -> new ArrayDeque<>());
            q.addLast(new YRecord(loc.getY(), f.isOnGround(), System.currentTimeMillis()));
            while (q.size() > 8) q.pollFirst();
        } catch (Exception ignored) {}
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void onPlayerMove(PlayerMoveEvent event) {
        if (!enabled) return;
        Player player = event.getPlayer();
        if (player.getGameMode() == GameMode.CREATIVE || player.getGameMode() == GameMode.SPECTATOR) return;
        if (CheckUtils.shouldSkipCombat(player)) return;
        if (CheckUtils.shouldSkipBedrock(player, "Criticals")) return;
        if (ExemptionUtils.isLevitating(player) || ExemptionUtils.isGliding(player)
                || ExemptionUtils.hasElytra(player) || ExemptionUtils.isClimbing(player)
                || player.isInsideVehicle()) return;

        UUID uuid = player.getUniqueId();
        CriticalsData cd = playerData.computeIfAbsent(uuid, k -> new CriticalsData());

        double deltaY = event.getTo().getY() - event.getFrom().getY();
        boolean onGround = player.isOnGround();

        cd.lastOnGround.add(onGround);
        if (cd.lastOnGround.size() > historySize) cd.lastOnGround.removeFirst();

        cd.lastDeltaY.add(deltaY);
        if (cd.lastDeltaY.size() > historySize) cd.lastDeltaY.removeFirst();

        if (cd.wasOnGround && !onGround) {
            cd.lastJumpTime = System.currentTimeMillis();
        }
        cd.wasOnGround = onGround;
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void onEntityDamage(EntityDamageByEntityEvent event) {
        if (!enabled) return;
        if (!(event.getDamager() instanceof Player attacker)) return;
        if (!(event.getEntity() instanceof LivingEntity)) return;
        if (attacker.getGameMode() == GameMode.CREATIVE || attacker.getGameMode() == GameMode.SPECTATOR) return;
        if (CheckUtils.shouldSkipCombat(attacker)) return;
        if (CheckUtils.shouldSkipBedrock(attacker, "Criticals")) return;

        CriticalsData cd = playerData.get(attacker.getUniqueId());
        if (cd == null) return;

        try {
            Deque<YRecord> yq = yHist.get(attacker.getUniqueId());
            if (yq != null && yq.size() >= 4) {
                YRecord[] arr = yq.toArray(new YRecord[0]);
                long now = System.currentTimeMillis();
                if (now - arr[arr.length-1].time < 200) {
                    double d1 = arr[arr.length-4].y - arr[arr.length-3].y;
                    double d2 = arr[arr.length-3].y - arr[arr.length-2].y;
                    double d3 = Math.abs(arr[arr.length-2].y - arr[arr.length-1].y);
                    if (Math.abs(d1 - 0.0625) < 0.005 && Math.abs(d2 + 0.0625) < 0.005 && d3 < 0.02) {
                        LAST_WURST_PACKET.put(attacker.getUniqueId(), now);
                        flag(attacker, "Wurst Packet Criticals 0.0625/0.0/1.1e-5 (4 Pos)", "A");
                        yq.clear(); return;
                    }
                }
            }
            cd.recentDamages.add(event.getDamage());
            if (cd.recentDamages.size() > recentDamagesSize) cd.recentDamages.remove(0);
            if (cd.recentDamages.size() < 4) return;
            List<Double> baseList = cd.recentDamages.subList(0, cd.recentDamages.size()-1);
            double baseline = baseList.stream().mapToDouble(Double::doubleValue).average().orElse(0);
            if (baseline <= 0) return;
            boolean isCrit = event.getDamage() > baseline * CRIT_DAMAGE_MULTIPLIER;
            if (!isCrit && event.getDamage() > 7.5 && baseline < 6) isCrit = true;
            if (!isCrit) return;

            int groundTicksBefore = countConsecutiveGroundFromEnd(cd.lastOnGround);
            int fallingTicksBefore = countFallingTicks(cd.lastDeltaY);
            long timeSinceJump = System.currentTimeMillis() - cd.lastJumpTime;

            // Critical while standing on ground for 3+ ticks
            // Exception: Slime block or bounce pad (check if block below is slime)
            Material below = attacker.getLocation().getBlock().getRelative(BlockFace.DOWN).getType();
            if (below == Material.SLIME_BLOCK || below == Material.HONEY_BLOCK) {
                // Allow crits on slime/honey as they can bounce
            } else if (groundTicksBefore >= 3) {
                cd.groundCrits++;
                if (cd.groundCrits > groundCritViolations) {
                    flag(attacker, "Crit while on ground (" + groundTicksBefore
                            + " ground ticks before hit, baseline=" + String.format("%.1f", baseline)
                            + ", dmg=" + String.format("%.1f", event.getDamage()) + ")", "A");
                    cd.groundCrits = 0;
                }
            } else {
                cd.groundCrits = Math.max(0, cd.groundCrits - 1);
            }

            // Critical without any fall motion and long time since jump
            // Tolerance: ±2 tick window around jump
            boolean inJumpWindow = (System.currentTimeMillis() - cd.lastJumpTime) < 100; // ~2 ticks
            if (fallingTicksBefore < fallingRequiredTicks && timeSinceJump > JUMP_AGE_LIMIT_MS && !inJumpWindow) {
                cd.noFallCrits++;
                if (cd.noFallCrits > nofallCritViolations) {
                    flag(attacker, "Crit without fall motion (jump was " + timeSinceJump
                            + "ms ago, falling ticks=" + fallingTicksBefore + ")", "C");
                    cd.noFallCrits = 0;
                }
            } else {
                cd.noFallCrits = Math.max(0, cd.noFallCrits - 1);
            }

            // Static crit pattern: no Y variance, all deltas near 0
            double yVariance = CheckUtils.stdDev(new ArrayList<>(cd.lastDeltaY));
            if (yVariance < 0.001 && fallingTicksBefore == 0) {
                cd.staticCrits++;
                if (cd.staticCrits > staticCritViolations) {
                    flag(attacker, "Static-Y critical (no vertical motion, yStdDev="
                            + String.format("%.4f", yVariance) + ")", "A");
                    cd.staticCrits = 0;
                }
            } else {
                cd.staticCrits = Math.max(0, cd.staticCrits - 1);
            }

        } catch (Exception e) {
            plugin.getLogger().warning("[KryonAC] Criticals error for " + attacker.getName() + ": " + e.getMessage());
        }
    }

    private int countConsecutiveGroundFromEnd(Deque<Boolean> deque) {
        int count = 0;
        // iterate from most recent backwards
        Boolean[] arr = deque.toArray(new Boolean[0]);
        for (int i = arr.length - 1; i >= 0; i--) {
            if (arr[i]) count++;
            else break;
        }
        return count;
    }

    private int countFallingTicks(Deque<Double> deque) {
        int count = 0;
        Double[] arr = deque.toArray(new Double[0]);
        for (int i = arr.length - 1; i >= 0; i--) {
            if (arr[i] < -0.01) count++;
            else break;
        }
        return count;
    }

    @Override
    public void flag(Player player, String info, String tier) {
        plugin.alertStaff(player, getCheckType().getDisplayName(), tier,
                getCheckType().getCheckKind().getDisplayName(),
                () -> CheckUtils.formatAlertInfo(plugin, player, getCheckType().getDisplayName(), info), 2);
    }

    @Override
    public void clearPlayer(UUID uuid) { playerData.remove(uuid); yHist.remove(uuid); LAST_WURST_PACKET.remove(uuid); }
    @Override
    public void clearAll() { playerData.clear(); yHist.clear(); LAST_WURST_PACKET.clear(); }
    @Override
    public boolean isEnabled() { return enabled; }
    @Override
    public void setEnabled(boolean enabled) { this.enabled = enabled; }
    @Override
    public CheckType getCheckType() { return CheckType.CRITICALS; }

    private static class CriticalsData {
        Deque<Boolean> lastOnGround = new ArrayDeque<>();
        Deque<Double> lastDeltaY = new ArrayDeque<>();
        boolean wasOnGround = true;
        long lastJumpTime = 0;
        int groundCrits = 0;
        int noFallCrits = 0;
        int staticCrits = 0;
        List<Double> recentDamages = new ArrayList<>();
    }
}
