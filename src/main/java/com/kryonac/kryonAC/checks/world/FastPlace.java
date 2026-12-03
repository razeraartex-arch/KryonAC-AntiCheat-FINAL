package com.kryonac.kryonAC.checks.world;

import com.kryonac.kryonAC.KryonAC;
import com.kryonac.kryonAC.checks.Check;
import com.kryonac.kryonAC.checks.CheckType;
import com.kryonac.kryonAC.utils.CheckUtils;
import com.kryonac.kryonAC.utils.Thresholds;
import com.kryonac.kryonAC.utils.TpsUtil;
import org.bukkit.GameMode;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.block.BlockPlaceEvent;

import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Detects FastPlace-style cheats (e.g. Wurst FastPlace), which set the client's
 * right-click delay to 0 so a held right-click places a block every tick (~50 ms).
 * <p>
 * Vanilla only enforces the 4-tick delay while the button is held: each fresh
 * click bypasses it, so a legit player spam- or drag-clicking can place faster
 * than 200 ms. To avoid flagging them, this only flags a long unbroken run of
 * placements at tick speed, and only at tier C (watch).
 */
public class FastPlace implements Check, Listener {

    private final KryonAC plugin;
    private boolean enabled = true;
    private final Map<UUID, PlaceData> playerData = new ConcurrentHashMap<>();

    private long minGapMs;
    private int consecutiveThreshold;
    private int pingLimit;

    public FastPlace(KryonAC plugin) {
        this.plugin = plugin;
        reloadConfig();
    }

    @Override
    public void reloadConfig() {
        this.minGapMs = Thresholds.getInt("fastplace", "min-gap-ms", 55);
        this.consecutiveThreshold = Thresholds.getInt("fastplace", "consecutive-threshold", 10);
        this.pingLimit = Thresholds.getInt("fastplace", "ping-limit", 300);
    }

    @EventHandler
    public void onBlockPlace(BlockPlaceEvent event) {
        if (!enabled) return;
        Player player = event.getPlayer();
        if (player.getGameMode() == GameMode.CREATIVE || player.getGameMode() == GameMode.SPECTATOR) return;
        if (CheckUtils.shouldSkipCombat(player)) return;
        if (CheckUtils.shouldSkipBedrock(player, "FastPlace")) return;
        if (TpsUtil.isCriticalTps()) return;
        // Lag bunches packets together, which would look like fast placing
        if (player.getPing() > pingLimit) return;

        long now = System.currentTimeMillis();
        PlaceData data = playerData.computeIfAbsent(player.getUniqueId(), k -> new PlaceData());
        if (data.lastPlaceTime > 0) {
            long gap = now - data.lastPlaceTime;
            if (gap < minGapMs) {
                data.consecutive++;
                if (data.consecutive >= consecutiveThreshold) {
                    flag(player, "Block placed " + data.consecutive + "x in a row, gaps under "
                            + minGapMs + "ms (last " + gap + "ms, held-click vanilla ~200ms)", "C");
                    data.consecutive = 0;
                }
            } else {
                // Any normal gap breaks the run; a human clicker can't keep tick speed unbroken
                data.consecutive = 0;
            }
        }
        data.lastPlaceTime = now;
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
    public CheckType getCheckType() { return CheckType.FASTPLACE; }

    private static class PlaceData {
        long lastPlaceTime = 0L;
        int consecutive = 0;
    }
}
