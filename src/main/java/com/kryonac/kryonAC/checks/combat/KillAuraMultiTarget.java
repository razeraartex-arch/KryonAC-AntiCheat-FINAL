package com.kryonac.kryonAC.checks.combat;

import com.kryonac.kryonAC.KryonAC;
import com.kryonac.kryonAC.checks.Check;
import com.kryonac.kryonAC.checks.CheckType;
import com.kryonac.kryonAC.checks.DetectionSource;
import com.kryonac.kryonAC.utils.CheckUtils;
import com.kryonac.kryonAC.utils.Thresholds;
import com.kryonac.kryonAC.utils.TpsUtil;
import org.bukkit.GameMode;
import org.bukkit.Location;
import org.bukkit.entity.LivingEntity;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.entity.EntityDamageByEntityEvent;

import java.util.*;
import java.util.concurrent.ConcurrentHashMap;

public class KillAuraMultiTarget implements Check, Listener {

    private final KryonAC plugin;
    private boolean enabled = true;
    private final Map<UUID, MultiTargetData> playerData = new ConcurrentHashMap<>();

    public KillAuraMultiTarget(KryonAC plugin) {
        this.plugin = plugin;
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void onEntityDamage(EntityDamageByEntityEvent event) {
        if (!enabled) return;
        if (TpsUtil.isCriticalTps()) return;
        if (!(event.getDamager() instanceof Player attacker)) return;
        if (!(event.getEntity() instanceof LivingEntity target)) return;
        if (attacker.getGameMode() == GameMode.CREATIVE || attacker.getGameMode() == GameMode.SPECTATOR) return;
        if (CheckUtils.shouldSkipCombat(attacker)) return;
        if (CheckUtils.shouldSkipBedrock(attacker, "KillAuraMultiTarget")) return;
        if (isAoEDamage(event)) return;

        UUID uuid = attacker.getUniqueId();
        MultiTargetData data = playerData.computeIfAbsent(uuid, k -> new MultiTargetData());

        try {
            long now = System.currentTimeMillis();
            long currentTick = now / 50;

            double distance = Thresholds.get("killauramultitarget", "multi-target-distance", 5.0);
            int violations = (int) Thresholds.get("killauramultitarget", "multi-target-violations", 4);

            if (currentTick == data.lastHitTick && data.lastHitTarget != null && !data.lastHitTarget.equals(target.getUniqueId())) {
                Location prevTargetLoc = data.lastTargetLocation;
                if (prevTargetLoc != null && prevTargetLoc.getWorld() != null
                        && prevTargetLoc.getWorld().equals(target.getWorld())
                        && prevTargetLoc.distance(target.getLocation()) > distance) {
                    data.multiTargetHits++;
                    if (data.multiTargetHits > violations) {
                        flag(attacker, "Multi-target: hit 2 entities in same tick (" + String.format("%.1f", prevTargetLoc.distance(target.getLocation())) + " blocks apart)", "A");
                        data.multiTargetHits = 0;
                    }
                }
            } else {
                data.multiTargetHits = Math.max(0, data.multiTargetHits - 1);
            }
            data.lastHitTick = currentTick;
            data.lastHitTarget = target.getUniqueId();
            data.lastTargetLocation = target.getLocation();

        } catch (Exception e) {
            plugin.getLogger().warning("[KillAuraMultiTarget] Error: " + e.getMessage());
        }
    }

    private boolean isAoEDamage(EntityDamageByEntityEvent event) {
        return event.getCause() == org.bukkit.event.entity.EntityDamageEvent.DamageCause.ENTITY_EXPLOSION
                || event.getCause() == org.bukkit.event.entity.EntityDamageEvent.DamageCause.BLOCK_EXPLOSION
                || event.getCause() == org.bukkit.event.entity.EntityDamageEvent.DamageCause.MAGIC
                || event.getCause() == org.bukkit.event.entity.EntityDamageEvent.DamageCause.DRAGON_BREATH;
    }

    public void flag(Player player, String info, String tier) {
        plugin.alertStaff(player, getCheckType().getDisplayName(), tier,
                getCheckType().getCheckKind().getDisplayName(),
                () -> CheckUtils.formatAlertInfo(plugin, player, getCheckType().getDisplayName(), info), 1);
    }

@Override
    public CheckType getCheckType() {
        return CheckType.KILLAURA_MULTITARGET;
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

    public static class MultiTargetData {
        long lastHitTick = 0;
        UUID lastHitTarget = null;
        Location lastTargetLocation = null;
        int multiTargetHits = 0;
    }
}