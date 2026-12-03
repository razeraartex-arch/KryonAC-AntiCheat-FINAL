package com.kryonac.kryonAC.checks.combat;

import com.kryonac.kryonAC.KryonAC;
import com.kryonac.kryonAC.checks.Check;
import com.kryonac.kryonAC.checks.CheckType;
import com.kryonac.kryonAC.utils.CheckUtils;
import com.kryonac.kryonAC.utils.Thresholds;
import com.kryonac.kryonAC.utils.TpsUtil;
import org.bukkit.Bukkit;
import org.bukkit.GameMode;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.entity.EntityDamageByEntityEvent;
import org.bukkit.inventory.ItemStack;

import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

public class AutoArmor implements Check, Listener {

    private final KryonAC plugin;
    private boolean enabled = true;
    private final Map<UUID, AutoArmorData> playerData = new ConcurrentHashMap<>();

    private int bufferThreshold;

    public AutoArmor(KryonAC plugin) {
        this.plugin = plugin;
        reloadConfig();
    }

    @Override
    public void reloadConfig() {
        this.bufferThreshold = Thresholds.getInt("autoarmor", "buffer-threshold", 3);
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void onEntityDamage(EntityDamageByEntityEvent event) {
        if (!enabled) return;
        if (TpsUtil.isCriticalTps()) return;
        if (!(event.getEntity() instanceof Player target)) return;
        if (target.getGameMode() == GameMode.CREATIVE || target.getGameMode() == GameMode.SPECTATOR) return;
        if (target.hasPermission("kryonac.bypass")) return;

        AutoArmorData ad = playerData.computeIfAbsent(target.getUniqueId(), k -> new AutoArmorData());
        
        // Capture armor state before damage
        ItemStack[] armorBefore = target.getInventory().getArmorContents();
        
        // Check armor state shortly AFTER the damage event to see if it changed instantly
        Bukkit.getScheduler().runTaskLater(plugin, () -> {
            if (!target.isOnline()) return;
            ItemStack[] armorAfter = target.getInventory().getArmorContents();
            
            if (hasArmorChanged(armorBefore, armorAfter)) {
                ad.buffer++;
                if (ad.buffer >= bufferThreshold) {
                    flag(target, "AutoArmor: armor changed instantly upon taking damage", "A");
                    ad.buffer = 0;
                }
            } else {
                ad.buffer = Math.max(0, ad.buffer - 1);
            }
        }, 1L);
    }

    private boolean hasArmorChanged(ItemStack[] before, ItemStack[] after) {
        if (before == null || after == null) return false;
        for (int i = 0; i < before.length; i++) {
            if (before[i] == null && after[i] != null) return true;
            if (before[i] != null && after[i] == null) return true;
            if (before[i] != null && after[i] != null && !before[i].isSimilar(after[i])) return true;
        }
        return false;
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
    public CheckType getCheckType() { return CheckType.AUTOARMOR; }

    private static class AutoArmorData {
        int buffer = 0;
    }
}
