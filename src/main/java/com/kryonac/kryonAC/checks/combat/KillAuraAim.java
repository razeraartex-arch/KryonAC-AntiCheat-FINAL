package com.kryonac.kryonAC.checks.combat;

import com.kryonac.kryonAC.KryonAC;
import com.kryonac.kryonAC.checks.Check;
import com.kryonac.kryonAC.checks.CheckType;
import com.kryonac.kryonAC.checks.DetectionSource;
import com.kryonac.kryonAC.utils.CheckUtils;
import com.kryonac.kryonAC.utils.Thresholds;
import com.kryonac.kryonAC.utils.TpsUtil;
import org.bukkit.GameMode;
import org.bukkit.entity.LivingEntity;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.entity.EntityDamageByEntityEvent;

import java.util.*;
import java.util.concurrent.ConcurrentHashMap;

public class KillAuraAim implements Check, Listener {

    private final KryonAC plugin;
    private boolean enabled = true;
    private final Map<UUID, AimData> playerData = new ConcurrentHashMap<>();

    private int angleDiffHistory;
    private int perfectAimViolations;
    private int consistentAimViolations;
    private double perfectAimThreshold;
    private double consistentAimThreshold;

    public KillAuraAim(KryonAC plugin) {
        this.plugin = plugin;
        reloadConfig();
    }

    public void reloadConfig() {
        this.angleDiffHistory = Thresholds.getInt("killauraaim", "angle-diff-history", 30);
        this.perfectAimViolations = Thresholds.getInt("killauraaim", "perfect-aim-violations", 5);
        this.consistentAimViolations = Thresholds.getInt("killauraaim", "consistent-aim-violations", 5);
        this.perfectAimThreshold = Thresholds.get("killauraaim", "perfect-aim-threshold", 3.0);
        this.consistentAimThreshold = Thresholds.get("killauraaim", "consistent-aim-threshold", 6.0);
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void onEntityDamage(EntityDamageByEntityEvent event) {
        if (!enabled) return;
        if (TpsUtil.isCriticalTps()) return;
        if (!(event.getDamager() instanceof Player attacker)) return;
        if (!(event.getEntity() instanceof LivingEntity target)) return;
        if (attacker.getGameMode() == GameMode.CREATIVE || attacker.getGameMode() == GameMode.SPECTATOR) return;
        if (CheckUtils.shouldSkipCombat(attacker)) return;
        if (CheckUtils.shouldSkipBedrock(attacker, "KillAuraAim")) return;
        if (isAoEDamage(event)) return;
        if (plugin.hasRecentVelocity(attacker.getUniqueId(), 500)) return;

        boolean isNotPlayer = !(target instanceof Player);

        UUID uuid = attacker.getUniqueId();
        AimData data = playerData.computeIfAbsent(uuid, k -> new AimData());

        try {
            double yawToTarget = CheckUtils.getYawToTarget(attacker, target);
            double pitchToTarget = CheckUtils.getPitchToTarget(attacker, target);
            double yawDiff = Math.abs(CheckUtils.getAngleDifference(attacker.getLocation().getYaw(), (float) yawToTarget));
            double pitchDiff = Math.abs(CheckUtils.getAngleDifference(attacker.getLocation().getPitch(), (float) pitchToTarget));

            if (yawDiff < perfectAimThreshold && pitchDiff < perfectAimThreshold) {
                data.perfectAimHits++;
                if (data.perfectAimHits > perfectAimViolations) {
                    flag(attacker, "Perfect Aim: yaw=" + String.format("%.2f", yawDiff) + " pitch=" + String.format("%.2f", pitchDiff), "A");
                    data.perfectAimHits = 0;
                }
            } else {
                data.perfectAimHits = Math.max(0, data.perfectAimHits - 1);
            }

            data.hitYawDiffs.addLast(yawDiff);
            data.hitPitchDiffs.addLast(pitchDiff);
            while (data.hitYawDiffs.size() > angleDiffHistory) data.hitYawDiffs.removeFirst();
            while (data.hitPitchDiffs.size() > angleDiffHistory) data.hitPitchDiffs.removeFirst();

            if (!isNotPlayer && data.hitYawDiffs.size() >= 30) {
                double avgYawDiff = CheckUtils.mean(data.hitYawDiffs);
                double avgPitchDiff = CheckUtils.mean(data.hitPitchDiffs);
                if (avgYawDiff < consistentAimThreshold && avgPitchDiff < consistentAimThreshold) {
                    data.consistentAimHits++;
                    if (data.consistentAimHits > consistentAimViolations) {
                        flag(attacker, "Consistent Aim: avg yaw=" + String.format("%.2f", avgYawDiff) + " avg pitch=" + String.format("%.2f", avgPitchDiff), "B");
                        data.consistentAimHits = 0;
                        data.hitYawDiffs.clear();
                        data.hitPitchDiffs.clear();
                    }
                } else {
                    data.consistentAimHits = 0;
                }
            }

        } catch (Exception e) {
            plugin.getLogger().warning("[KillAuraAim] Error: " + e.getMessage());
        }
    }

    private boolean isAoEDamage(EntityDamageByEntityEvent event) {
        return event.getCause() == org.bukkit.event.entity.EntityDamageEvent.DamageCause.ENTITY_EXPLOSION
                || event.getCause() == org.bukkit.event.entity.EntityDamageEvent.DamageCause.BLOCK_EXPLOSION
                || event.getCause() == org.bukkit.event.entity.EntityDamageEvent.DamageCause.MAGIC
                || event.getCause() == org.bukkit.event.entity.EntityDamageEvent.DamageCause.DRAGON_BREATH;
    }

    @Override
    public void flag(Player player, String info, String tier) {
        plugin.alertStaff(player, getCheckType().getDisplayName(), tier,
                getCheckType().getCheckKind().getDisplayName(),
                () -> CheckUtils.formatAlertInfo(plugin, player, getCheckType().getDisplayName(), info), 1);
    }

@Override
    public CheckType getCheckType() {
        return CheckType.KILLAURA_AIM;
    }

    @Override
    public void setEnabled(boolean enabled) {
        this.enabled = enabled;
    }

    @Override
    public boolean isEnabled() {
        return enabled;
    }

    public Map<UUID, ?> getPlayerData() {
        return playerData;
    }

    @Override
    public void clearPlayer(UUID uuid) {
        playerData.remove(uuid);
    }

    @Override
    public void clearAll() {
        playerData.clear();
    }

    public static class AimData {
        int perfectAimHits = 0;
        int consistentAimHits = 0;
        ArrayDeque<Double> hitYawDiffs = new ArrayDeque<>();
        ArrayDeque<Double> hitPitchDiffs = new ArrayDeque<>();
    }
}