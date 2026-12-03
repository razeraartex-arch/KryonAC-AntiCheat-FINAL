package com.kryonac.kryonAC.checks.world;

import com.kryonac.kryonAC.KryonAC;
import com.kryonac.kryonAC.checks.Check;
import com.kryonac.kryonAC.checks.CheckType;
import com.kryonac.kryonAC.utils.CheckUtils;
import com.kryonac.kryonAC.utils.Thresholds;
import com.kryonac.kryonAC.utils.TpsUtil;
import org.bukkit.GameMode;
import org.bukkit.Material;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.player.PlayerItemConsumeEvent;

import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

public class AutoSoup implements Check, Listener {

    private final KryonAC plugin;
    private boolean enabled = true;
    private final Map<UUID, AutoSoupData> playerData = new ConcurrentHashMap<>();

    private long minConsumeTimeMs;
    private int bufferThreshold;

    public AutoSoup(KryonAC plugin) {
        this.plugin = plugin;
        reloadConfig();
    }

    @Override
    public void reloadConfig() {
        this.minConsumeTimeMs = Thresholds.getLong("autosoup", "min-consume-time-ms", 1200L);
        this.bufferThreshold = Thresholds.getInt("autosoup", "buffer-threshold", 2);
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void onConsume(PlayerItemConsumeEvent event) {
        if (!enabled) return;
        if (TpsUtil.isCriticalTps()) return;
        Player player = event.getPlayer();
        if (player.getGameMode() == GameMode.CREATIVE || player.getGameMode() == GameMode.SPECTATOR) return;
        if (player.hasPermission("kryonac.bypass")) return;

        Material item = event.getItem().getType();
        if (item != Material.MUSHROOM_STEW) return;

        AutoSoupData as = playerData.computeIfAbsent(player.getUniqueId(), k -> new AutoSoupData());
        long now = System.currentTimeMillis();
        long diff = now - as.lastConsumeTime;
        as.lastConsumeTime = now;

        if (as.firstConsumeTime == 0) {
            as.firstConsumeTime = now;
            return;
        }

        if (diff < minConsumeTimeMs) {
            as.buffer++;
            if (as.buffer >= bufferThreshold) {
                flag(player, "AutoSoup: consumed soup too fast (" + diff + "ms)", "A");
                as.buffer = 0;
            }
        } else {
            as.buffer = Math.max(0, as.buffer - 1);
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
    public CheckType getCheckType() { return CheckType.AUTOSOUP; }

    private static class AutoSoupData {
        long lastConsumeTime = 0;
        long firstConsumeTime = 0;
        int buffer = 0;
    }
}
