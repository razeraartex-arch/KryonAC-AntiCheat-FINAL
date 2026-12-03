package com.kryonac.kryonAC.checks.experimental;

import com.kryonac.kryonAC.KryonAC;
import com.kryonac.kryonAC.checks.Check;
import com.kryonac.kryonAC.checks.CheckType;
import com.kryonac.kryonAC.utils.CheckUtils;
import com.kryonac.kryonAC.utils.Thresholds;
import org.bukkit.GameMode;
import org.bukkit.Material;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.player.PlayerMoveEvent;
import org.bukkit.event.player.PlayerToggleSprintEvent;

import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

public class InvalidSprint implements Check, Listener {

    private final KryonAC plugin;
    private boolean enabled = false;
    private final Map<UUID, InvalidSprintData> playerData = new ConcurrentHashMap<>();

    private static final String EXPERIMENTAL_TAG = "&c&lEXPERIMENTAL CHECKS&f ";
    private int aViolations;
    private int bViolations;
    private int cViolations;
    private double walkBpt;
    private double sprintBpt;

    public InvalidSprint(KryonAC plugin) {
        this.plugin = plugin;
        reloadConfig();
    }

    public void reloadConfig() {
        aViolations = Thresholds.getInt("invalidsprint", "a-violations", 10);
        bViolations = Thresholds.getInt("invalidsprint", "b-violations", 15);
        cViolations = Thresholds.getInt("invalidsprint", "c-violations", 20);
        walkBpt = Thresholds.get("invalidsprint", "walk-bpt", 0.221);
        sprintBpt = Thresholds.get("invalidsprint", "sprint-bpt", 0.286);
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void onPlayerMove(PlayerMoveEvent event) {
        if (!enabled) return;
        Player player = event.getPlayer();
        if (player.getGameMode() == GameMode.CREATIVE || player.getGameMode() == GameMode.SPECTATOR) return;
        if (player.hasPermission("kryonac.bypass")) return;
        if (player.isFlying() || player.isGliding() || player.isInsideVehicle()) return;

        InvalidSprintData d = playerData.computeIfAbsent(player.getUniqueId(), k -> new InvalidSprintData());

        boolean currentlySprinting = player.isSprinting();
        if (!currentlySprinting) {
            d.violations = 0;
            d.moderateViolations = 0;
            return;
        }

        double speedAmplifier = 0.0;
        for (org.bukkit.potion.PotionEffect effect : player.getActivePotionEffects()) {
            if (effect.getType().getName().equals("SPEED")) {
                speedAmplifier += (effect.getAmplifier() + 1) * 0.20;
            }
        }
        double adjustedSprintBpt = sprintBpt + speedAmplifier;

        if (player.isSneaking()) {
            d.violations++;
            if (d.violations >= aViolations) {
                flag(player, EXPERIMENTAL_TAG + "Sprinting while sneaking (client spoofed flag)", "A");
                d.violations = 0;
            }
            return;
        }

        if (player.isHandRaised()) {
            Material hand = player.getInventory().getItemInMainHand().getType();
            if (hand == Material.SHIELD || hand == Material.BOW || hand == Material.CROSSBOW
                    || hand.isEdible() || hand == Material.SPYGLASS) {
                d.violations++;
                if (d.violations >= aViolations) {
                    flag(player, EXPERIMENTAL_TAG + "Sprinting while using " + hand.name() + " (impossible)", "A");
                    d.violations = 0;
                }
                return;
            }
        }

        // Sprint + insufficient forward movement
        double dx = event.getTo().getX() - event.getFrom().getX();
        double dz = event.getTo().getZ() - event.getFrom().getZ();
        double horizontal = Math.sqrt(dx * dx + dz * dz);
        if (horizontal < walkBpt * 0.5 && horizontal > 0.001) {
            d.moderateViolations++;
            if (d.moderateViolations >= bViolations) {
                flag(player, EXPERIMENTAL_TAG + "Sprint flag set but moving slowly (" + String.format("%.3f", horizontal) + " b/t)", "B");
                d.moderateViolations = 0;
            }
        } else if (horizontal > adjustedSprintBpt * 1.5) {
            d.moderateViolations++;
            if (d.moderateViolations >= cViolations) {
                flag(player, EXPERIMENTAL_TAG + "Sprint flag with suspicious speed (" + String.format("%.3f", horizontal) + " b/t)", "C");
                d.moderateViolations = 0;
            }
        } else {
            d.violations = Math.max(0, d.violations - 1);
            d.moderateViolations = Math.max(0, d.moderateViolations - 1);
        }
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
    public CheckType getCheckType() { return CheckType.INVALIDSPRINT; }

    private static class InvalidSprintData {
        boolean sprinting = false;
        int violations = 0;
        int moderateViolations = 0;
    }
}
