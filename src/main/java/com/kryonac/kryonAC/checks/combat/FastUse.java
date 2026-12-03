package com.kryonac.kryonAC.checks.combat;

import com.kryonac.kryonAC.KryonAC;
import com.kryonac.kryonAC.checks.Check;
import com.kryonac.kryonAC.checks.CheckType;
import com.kryonac.kryonAC.utils.CheckUtils;
import com.kryonac.kryonAC.utils.Thresholds;
import com.kryonac.kryonAC.utils.TpsUtil;
import org.bukkit.GameMode;
import org.bukkit.Material;
import org.bukkit.entity.EnderPearl;
import org.bukkit.entity.Firework;
import org.bukkit.entity.Player;
import org.bukkit.entity.Projectile;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.entity.ProjectileLaunchEvent;
import org.bukkit.event.player.PlayerInteractEvent;
import org.bukkit.event.player.PlayerItemConsumeEvent;
import org.bukkit.inventory.ItemStack;

import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

public class FastUse implements Check, Listener {

    private final KryonAC plugin;
    private boolean enabled = true;
    private final Map<UUID, FastUseData> playerData = new ConcurrentHashMap<>();

    private static final Map<Material, Long> VANILLA_COOLDOWNS = Map.of(
            Material.ENDER_PEARL, 1000L,
            Material.CHORUS_FRUIT, 1000L,
            Material.SHIELD, 250L,
            Material.FIREWORK_ROCKET, 200L,
            Material.SNOWBALL, 250L,
            Material.EGG, 250L,
            Material.ENDER_EYE, 1000L,
            Material.WIND_CHARGE, 500L
    );

    private int violationsAThreshold;
    private int violationsBThreshold;
    private int violationsCThreshold;
    private double ratioA;
    private double ratioB;
    private double ratioC;
    private int pingLimit;

    public FastUse(KryonAC plugin) {
        this.plugin = plugin;
        reloadConfig();
    }

    @Override
    public void reloadConfig() {
        this.violationsAThreshold = Thresholds.getInt("fastuse", "violations-a", 2);
        this.violationsBThreshold = Thresholds.getInt("fastuse", "violations-b", 3);
        this.violationsCThreshold = Thresholds.getInt("fastuse", "violations-c", 5);
        this.ratioA = Thresholds.get("fastuse", "ratio-a", 0.5);
        this.ratioB = Thresholds.get("fastuse", "ratio-b", 0.7);
        this.ratioC = Thresholds.get("fastuse", "ratio-c", 0.8);
        this.pingLimit = Thresholds.getInt("fastuse", "ping-limit", 300);
    }

    @EventHandler
    public void onItemConsume(PlayerItemConsumeEvent event) {
        checkFastUse(event.getPlayer(), event.getItem().getType());
    }

    @EventHandler
    public void onInteract(PlayerInteractEvent event) {
        Player p = event.getPlayer();
        ItemStack item = event.getItem();
        if (item == null) return;
        Material type = item.getType();
        if (type == Material.SHIELD) {
            checkFastUse(p, type);
        }
    }

    @EventHandler
    public void onProjectileLaunch(ProjectileLaunchEvent event) {
        Projectile projectile = event.getEntity();
        if (!(projectile.getShooter() instanceof Player p)) return;

        if (projectile instanceof EnderPearl) {
            checkFastUse(p, Material.ENDER_PEARL);
        } else if (projectile instanceof Firework) {
            checkFastUse(p, Material.FIREWORK_ROCKET);
        } else if (projectile.getType().toString().contains("WIND_CHARGE")) {
            checkFastUse(p, Material.WIND_CHARGE);
        } else if (projectile.getType().toString().contains("SNOWBALL")) {
            checkFastUse(p, Material.SNOWBALL);
        } else if (projectile.getType().toString().contains("EGG")) {
            checkFastUse(p, Material.EGG);
        }
    }

    private void checkFastUse(Player player, Material type) {
        if (!enabled) return;
        if (player.getGameMode() == GameMode.CREATIVE || player.getGameMode() == GameMode.SPECTATOR) return;
        if (CheckUtils.shouldSkipCombat(player)) return;
        if (CheckUtils.shouldSkipBedrock(player, "FastUse")) return;
        if (TpsUtil.isCriticalTps()) return;
        if (player.getPing() > pingLimit) return;

        // Exception: Exclude Chorus Fruit and Ender Pearl (they have different timing logic)
        if (type == Material.CHORUS_FRUIT || type == Material.ENDER_PEARL) return;

        UUID uuid = player.getUniqueId();
        FastUseData fd = playerData.computeIfAbsent(uuid, k -> new FastUseData());

        Long cooldown = VANILLA_COOLDOWNS.get(type);
        if (cooldown == null) return;

        long now = System.currentTimeMillis();
        long lastUse = fd.lastUseTimes.getOrDefault(type, 0L);
        long elapsed = now - lastUse;

        if (lastUse > 0) {
            double ratio = (double) elapsed / cooldown;
            int ping = player.getPing();
            
            double lagCompMs = ping / 2.0;
            double adjustedElapsed = Math.max(0, elapsed - lagCompMs);
            double adjustedRatio = adjustedElapsed / cooldown;

            if (adjustedRatio < ratioA) {
                fd.violationsA++;
                if (fd.violationsA > violationsAThreshold) {
                    flag(player, type.name() + " used at " + Math.round(ratio * 100)
                            + "% of cooldown (" + elapsed + "ms / " + cooldown
                            + "ms, ping=" + ping + "ms)", "A");
                    fd.violationsA = 0;
                }
            } else if (adjustedRatio < ratioB) {
                fd.violationsB++;
                if (fd.violationsB > violationsBThreshold) {
                    flag(player, type.name() + " used at " + Math.round(ratio * 100)
                            + "% of cooldown (" + elapsed + "ms / " + cooldown + "ms)", "B");
                    fd.violationsB = 0;
                }
            } else if (adjustedRatio < ratioC) {
                fd.violationsC++;
                if (fd.violationsC > violationsCThreshold) {
                    flag(player, type.name() + " consistently at " + Math.round(ratio * 100)
                            + "% of cooldown (suspicious pattern)", "C");
                    fd.violationsC = 0;
                }
            } else {
                fd.violationsA = Math.max(0, fd.violationsA - 1);
                fd.violationsB = Math.max(0, fd.violationsB - 1);
                fd.violationsC = Math.max(0, fd.violationsC - 1);
            }
        }

        fd.lastUseTimes.put(type, now);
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
    public CheckType getCheckType() { return CheckType.FASTUSE; }

    private static class FastUseData {
        Map<Material, Long> lastUseTimes = new ConcurrentHashMap<>();
        int violationsA = 0;
        int violationsB = 0;
        int violationsC = 0;
    }
}
