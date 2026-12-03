package com.kryonac.kryonAC.checks.packets;

import com.github.retrooper.packetevents.event.PacketListenerAbstract;
import com.github.retrooper.packetevents.event.PacketListenerPriority;
import com.github.retrooper.packetevents.event.PacketReceiveEvent;
import com.github.retrooper.packetevents.protocol.packettype.PacketType;
import com.github.retrooper.packetevents.wrapper.play.client.WrapperPlayClientPlayerAbilities;
import com.kryonac.kryonAC.KryonAC;
import com.kryonac.kryonAC.checks.Check;
import com.kryonac.kryonAC.checks.CheckType;
import com.kryonac.kryonAC.utils.CheckUtils;
import com.kryonac.kryonAC.utils.TpsUtil;
import org.bukkit.GameMode;
import org.bukkit.entity.Player;

import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

public class PacketGuard extends PacketListenerAbstract implements Check {

    private final KryonAC plugin;
    private boolean enabled = true;
    private final Map<UUID, PacketData> playerData = new ConcurrentHashMap<>();

    private final int kickThreshold;
    private final boolean kickOnViolation;

    public PacketGuard(KryonAC plugin) {
        super(PacketListenerPriority.NORMAL);
        this.plugin = plugin;
        this.kickThreshold = plugin.getConfig().getInt("packet-guard.kick-threshold", 3);
        this.kickOnViolation = plugin.getConfig().getBoolean("packet-guard.kick-on-violation", true);
    }

    @Override
    public void onPacketReceive(PacketReceiveEvent event) {
        if (!enabled) return;
        if (!(event.getPlayer() instanceof Player player)) return;
        if (TpsUtil.isCriticalTps()) return;
        if (CheckUtils.shouldSkipCombat(player)) return;

        UUID uuid = player.getUniqueId();
        PacketData data = playerData.computeIfAbsent(uuid, k -> new PacketData());

        // 1. Fly hack — client claims flight but server didn't allow it
        if (event.getPacketType() == PacketType.Play.Client.PLAYER_ABILITIES) {
            try {
                WrapperPlayClientPlayerAbilities abilities = new WrapperPlayClientPlayerAbilities(event);
                if (abilities.isFlying() && !player.getAllowFlight() && !player.isFlying()) {
                    incrementAndFlag(player, "Unauthorized flight packet", "A", data);
                }
                if (abilities.isInCreativeMode().orElse(false) && player.getGameMode() != GameMode.CREATIVE) {
                    incrementAndFlag(player, "Creative mode packet in survival", "A", data);
                }
            } catch (Exception ignored) {}
        }

        // 2. Transaction flood (protocol exploit / crash attempt)
        if (event.getPacketType() == PacketType.Play.Client.PONG
                || event.getPacketType() == PacketType.Play.Client.WINDOW_CONFIRMATION) {
            long now = System.currentTimeMillis();
            if (now - data.lastDecay > 1000) {
                data.transactionCount = 0;
                data.lastDecay = now;
            }
            data.transactionCount++;
            if (data.transactionCount > 100) {
                incrementAndFlag(player, "Transaction flood (" + data.transactionCount + "/sec)", "B", data);
                data.transactionCount = 0;
            }
        }

        // 3. Window click flood (inventory exploit)
        if (event.getPacketType() == PacketType.Play.Client.CLICK_WINDOW) {
            long now = System.currentTimeMillis();
            if (now - data.lastDecay > 1000) {
                data.windowClicks = 0;
                data.lastDecay = now;
            }
            data.windowClicks++;
            if (data.windowClicks > 40) {
                incrementAndFlag(player, "Window click flood (" + data.windowClicks + "/sec)", "B", data);
                data.windowClicks = 0;
            }
        }

        // 4. Position outside world border (nuker / fly exploit)
        if (event.getPacketType() == PacketType.Play.Client.PLAYER_POSITION
                || event.getPacketType() == PacketType.Play.Client.PLAYER_POSITION_AND_ROTATION) {
            try {
                com.github.retrooper.packetevents.wrapper.play.client.WrapperPlayClientPlayerPosition pos =
                        new com.github.retrooper.packetevents.wrapper.play.client.WrapperPlayClientPlayerPosition(event);
                double x = pos.getPosition().getX();
                double z = pos.getPosition().getZ();
                if (Math.abs(x) > 3.0E7 || Math.abs(z) > 3.0E7) {
                    incrementAndFlag(player, "Position out of bounds (" + String.format("%.0f", x) + "," + String.format("%.0f", z) + ")", "A", data);
                }
            } catch (Exception ignored) {}
        }

        // Decay violations over time
        long now = System.currentTimeMillis();
        if (now - data.lastDecay > 5000) {
            data.violations = Math.max(0, data.violations - 1);
            data.lastDecay = now;
        }
    }

    private void incrementAndFlag(Player player, String info, String tier, PacketData data) {
        data.violations++;
        flag(player, info, tier);
        if (kickOnViolation && data.violations >= kickThreshold) {
            plugin.getServer().getScheduler().runTask(plugin, () -> {
                if (player.isOnline()) {
                    player.kickPlayer("§c§lKryonAC\n§7Packet violation: §f" + info);
                }
            });
            data.violations = 0;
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
    public CheckType getCheckType() { return CheckType.PACKETGUARD; }

    private static class PacketData {
        int violations = 0;
        int transactionCount = 0;
        int windowClicks = 0;
        long lastDecay = System.currentTimeMillis();
    }
}
