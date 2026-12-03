package com.kryonac.kryonAC.checks.experimental;

import com.kryonac.kryonAC.KryonAC;
import com.kryonac.kryonAC.checks.Check;
import com.kryonac.kryonAC.checks.CheckType;
import com.kryonac.kryonAC.utils.CheckUtils;
import com.kryonac.kryonAC.utils.Thresholds;
import org.bukkit.GameMode;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.block.Block;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.entity.EntityDamageEvent;
import org.bukkit.potion.PotionEffectType;

import java.util.ArrayDeque;
import java.util.Deque;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

public class AntiFire implements Check, Listener {

    private final KryonAC plugin;
    private boolean enabled = true;
    private final Map<UUID, AntiFireData> playerData = new ConcurrentHashMap<>();

    private static final String EXPERIMENTAL_TAG = "&c&lEXPERIMENTAL CHECKS&f ";
    private long fireDamageWindowMs;
    private int aViolations;
    private int bViolations;
    private int noDamageViolations;
    private int pingLimit;

    public AntiFire(KryonAC plugin) {
        this.plugin = plugin;
        reloadConfig();
    }

    public void reloadConfig() {
        fireDamageWindowMs = Thresholds.getLong("antifire", "fire-damage-window-ms", 5000L);
        aViolations = Thresholds.getInt("antifire", "a-violations", 3);
        bViolations = Thresholds.getInt("antifire", "b-violations", 5);
        noDamageViolations = Thresholds.getInt("antifire", "no-damage-violations", 2);
        pingLimit = Thresholds.getInt("antifire", "ping-limit", 400);
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void onEntityDamage(EntityDamageEvent event) {
        if (!enabled) return;
        if (!(event.getEntity() instanceof Player player)) return;
        if (player.getGameMode() == GameMode.CREATIVE || player.getGameMode() == GameMode.SPECTATOR) return;
        if (player.hasPermission("kryonac.bypass")) return;
        if (player.getPing() > pingLimit) return;

        EntityDamageEvent.DamageCause cause = event.getCause();
        if (cause != EntityDamageEvent.DamageCause.FIRE
                && cause != EntityDamageEvent.DamageCause.FIRE_TICK
                && cause != EntityDamageEvent.DamageCause.LAVA) {
            return;
        }

        if (player.hasPotionEffect(PotionEffectType.FIRE_RESISTANCE)) return;

        Material feet = player.getLocation().getBlock().getType();
        boolean directFire = feet == Material.FIRE || feet == Material.SOUL_FIRE
                || feet == Material.LAVA || feet == Material.MAGMA_BLOCK;

        AntiFireData fd = playerData.computeIfAbsent(player.getUniqueId(), k -> new AntiFireData());
        long now = System.currentTimeMillis();

        if (!directFire && now - fd.lastNearbyCheck > 1000) {
            fd.lastNearbyCheck = now;
            Block above = player.getLocation().getBlock().getRelative(org.bukkit.block.BlockFace.UP);
            Material aboveType = above.getType();
            if (aboveType == Material.FIRE || aboveType == Material.SOUL_FIRE
                    || aboveType == Material.LAVA || aboveType == Material.MAGMA_BLOCK) {
                directFire = true;
            } else {
                Location loc = player.getLocation();
                int bx = loc.getBlockX(), by = loc.getBlockY(), bz = loc.getBlockZ();
                org.bukkit.World w = player.getWorld();
                for (int dx = -2; dx <= 2; dx++) {
                    for (int dy = -2; dy <= 2; dy++) {
                        for (int dz = -2; dz <= 2; dz++) {
                            Material m = w.getBlockAt(bx + dx, by + dy, bz + dz).getType();
                            if (m == Material.FIRE || m == Material.SOUL_FIRE
                                    || m == Material.LAVA || m == Material.MAGMA_BLOCK) {
                                directFire = true;
                                break;
                            }
                        }
                        if (directFire) break;
                    }
                    if (directFire) break;
                }
            }
        }

        if (!directFire) return;

        while (!fd.suppressedTimes.isEmpty() && now - fd.suppressedTimes.peekFirst() > fireDamageWindowMs) {
            fd.suppressedTimes.pollFirst();
        }

        if (event.isCancelled() || event.getFinalDamage() <= 0) {
            fd.suppressedTimes.add(now);
            fd.noDamageVl++;
            if (fd.suppressedTimes.size() >= aViolations) {
                flag(player, EXPERIMENTAL_TAG + "Fire dmg suppressed " + fd.suppressedTimes.size()
                        + "x in " + (fireDamageWindowMs / 1000) + "s while in " + feet.name(), "A");
                fd.suppressedTimes.clear();
                fd.noDamageVl = 0;
            } else if (fd.noDamageVl >= noDamageViolations) {
                flag(player, EXPERIMENTAL_TAG + "Fire damage cancelled in " + feet.name(), "B");
                fd.noDamageVl = 0;
            }
        } else {
            fd.noDamageVl = Math.max(0, fd.noDamageVl - 1);
        }
    }

    @Override
    public void flag(Player player, String info, String tier) {
        plugin.alertStaff(player, getCheckType().getDisplayName(), tier,
                getCheckType().getCheckKind().getDisplayName(),
                () -> CheckUtils.formatAlertInfo(plugin, player, getCheckType().getDisplayName(), info), 2);
    }

    @Override
    public void clearPlayer(UUID uuid) { playerData.remove(uuid); }
    @Override
    public void clearAll() { playerData.clear(); }
    @Override
    public boolean isEnabled() { return enabled; }
    @Override
    public void setEnabled(boolean enabled) { this.enabled = enabled; }
    @Override
    public CheckType getCheckType() { return CheckType.ANTIFIRE; }

    private static class AntiFireData {
        final Deque<Long> suppressedTimes = new ArrayDeque<>();
        int noDamageVl = 0;
        long lastNearbyCheck = 0;
    }
}
