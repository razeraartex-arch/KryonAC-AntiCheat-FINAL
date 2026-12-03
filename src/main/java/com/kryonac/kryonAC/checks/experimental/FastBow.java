package com.kryonac.kryonAC.checks.experimental;

import com.kryonac.kryonAC.KryonAC;
import com.kryonac.kryonAC.checks.Check;
import com.kryonac.kryonAC.checks.CheckType;
import com.kryonac.kryonAC.utils.CheckUtils;
import com.kryonac.kryonAC.utils.Thresholds;
import org.bukkit.GameMode;
import org.bukkit.enchantments.Enchantment;
import org.bukkit.entity.Arrow;
import org.bukkit.entity.Player;
import org.bukkit.entity.Projectile;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.entity.ProjectileLaunchEvent;
import org.bukkit.inventory.ItemStack;

import java.util.ArrayDeque;
import java.util.Deque;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

public class FastBow implements Check, Listener {

    private final KryonAC plugin;
    private boolean enabled = true;
    private final Map<UUID, FastBowData> playerData = new ConcurrentHashMap<>();

    private static final String EXPERIMENTAL_TAG = "&c&lEXPERIMENTAL CHECKS&f ";
    private long fullChargeTime;
    private double velocityDiffMax;
    private int aViolations;
    private int bViolations;
    private int cViolations;
    private int pingLimit;
    private int forceHistory;
    private int gcdViolations;
    private double minForce;

    public FastBow(KryonAC plugin) {
        this.plugin = plugin;
        reloadConfig();
    }

    public void reloadConfig() {
        fullChargeTime = Thresholds.getLong("fastbow", "full-charge-time", 1000L);
        velocityDiffMax = Thresholds.get("fastbow", "velocity-diff-max", 0.15);
        aViolations = Thresholds.getInt("fastbow", "a-violations", 2);
        bViolations = Thresholds.getInt("fastbow", "b-violations", 3);
        cViolations = Thresholds.getInt("fastbow", "c-violations", 5);
        pingLimit = Thresholds.getInt("fastbow", "ping-limit", 400);
        forceHistory = Thresholds.getInt("fastbow", "force-history", 12);
        gcdViolations = Thresholds.getInt("fastbow", "gcd-violations", 6);
        minForce = Thresholds.get("fastbow", "min-force", 0.9);
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void onProjectileLaunch(ProjectileLaunchEvent event) {
        if (!enabled) return;
        Projectile projectile = event.getEntity();
        if (!(projectile instanceof Arrow arrow)) return;
        if (!(projectile.getShooter() instanceof Player player)) return;
        if (player.getGameMode() == GameMode.CREATIVE || player.getGameMode() == GameMode.SPECTATOR) return;
        if (player.hasPermission("kryonac.bypass")) return;
        if (player.getPing() > pingLimit) return;

        FastBowData fd = playerData.computeIfAbsent(player.getUniqueId(), k -> new FastBowData());

        double force = arrow.getVelocity().length() / 3.0;
        if (force < minForce) return;

        ItemStack bow = player.getInventory().getItemInMainHand();
        if (bow.getType() == org.bukkit.Material.CROSSBOW) {
            return;
        }
        double chargeTime = fullChargeTime;
        if (bow.containsEnchantment(Enchantment.QUICK_CHARGE)) {
            int level = bow.getEnchantmentLevel(Enchantment.QUICK_CHARGE);
            chargeTime = Math.max(50, fullChargeTime - (level * 250.0));
        }

        long now = System.currentTimeMillis();
        long lastDraw = fd.lastBowDrawTime;

        if (lastDraw > 0 && now - lastDraw < chargeTime) {
            fd.violations++;
            if (fd.violations >= aViolations) {
                flag(player, EXPERIMENTAL_TAG + "Full-power arrow in " + (now - lastDraw)
                        + "ms (need " + (int) chargeTime + "ms)", "A");
                fd.violations = 0;
            }
        } else if (lastDraw > 0 && now - lastDraw < chargeTime * 1.3) {
            fd.mildViolations++;
            if (fd.mildViolations >= cViolations) {
                flag(player, EXPERIMENTAL_TAG + "Arrow slightly fast: " + (now - lastDraw)
                        + "ms (need " + (int) chargeTime + "ms)", "C");
                fd.mildViolations = 0;
            }
        } else {
            fd.violations = Math.max(0, fd.violations - 1);
            fd.mildViolations = Math.max(0, fd.mildViolations - 1);
        }

        if (fd.lastForce > 0 && Math.abs(force - fd.lastForce) < velocityDiffMax) {
            fd.velocityConsistencyCount++;
            if (fd.velocityConsistencyCount >= bViolations) {
                flag(player, EXPERIMENTAL_TAG + "Suspicious arrow velocity consistency ("
                        + String.format("%.2f", force) + " x" + fd.velocityConsistencyCount + ")", "B");
                fd.velocityConsistencyCount = 0;
            }
        } else {
            fd.velocityConsistencyCount = Math.max(0, fd.velocityConsistencyCount - 1);
        }

        fd.forceHistory.addLast(force);
        if (fd.forceHistory.size() > forceHistory) fd.forceHistory.pollFirst();
        if (fd.forceHistory.size() >= 6) {
            Double[] arr = fd.forceHistory.toArray(new Double[0]);
            double gcd = CheckUtils.gcdOfDeltas(java.util.Arrays.asList(arr));
            if (gcd > 0.0001 && gcd < 0.05) {
                fd.gcdVl++;
                if (fd.gcdVl >= gcdViolations) {
                    flag(player, EXPERIMENTAL_TAG + "Bow force quantized (gcd="
                            + String.format("%.4f", gcd) + " over " + fd.forceHistory.size() + " shots)", "A");
                    fd.gcdVl = 0;
                }
            } else {
                fd.gcdVl = Math.max(0, fd.gcdVl - 1);
            }
        }

        fd.lastBowDrawTime = now;
        fd.lastForce = force;
    }

    @Override
    public void flag(Player player, String info, String tier) {
        plugin.alertStaff(player, getCheckType().getDisplayName(), tier,
                getCheckType().getCheckKind().getDisplayName(),
                () -> CheckUtils.formatAlertInfo(plugin, player, getCheckType().getDisplayName(), info), 1);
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
    public CheckType getCheckType() { return CheckType.FASTBOW; }

    private static class FastBowData {
        long lastBowDrawTime = 0;
        double lastForce = 0;
        int violations = 0;
        int mildViolations = 0;
        int velocityConsistencyCount = 0;
        int gcdVl = 0;
        final Deque<Double> forceHistory = new ArrayDeque<>();
    }
}
