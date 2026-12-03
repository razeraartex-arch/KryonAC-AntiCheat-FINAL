package com.kryonac.kryonAC.checks.packets;

import com.github.retrooper.packetevents.event.PacketReceiveEvent;
import com.github.retrooper.packetevents.protocol.packettype.PacketType;
import com.kryonac.kryonAC.KryonAC;
import com.kryonac.kryonAC.checks.Check;
import com.kryonac.kryonAC.checks.CheckType;
import com.kryonac.kryonAC.checks.PacketCheck;
import com.kryonac.kryonAC.utils.CheckUtils;
import org.bukkit.entity.Player;
import org.bukkit.event.Listener;

import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

public class Blink implements Check, Listener, PacketCheck {

    private final KryonAC plugin;
    private boolean enabled = true;
    private final Map<UUID, BlinkData> data = new ConcurrentHashMap<>();

    private static class BlinkData {
        long lastPacket = System.currentTimeMillis();
        long gapStart = 0;
        int burstCount = 0;
        int violations = 0;
        boolean wasMoving = false;
    }

    public Blink(KryonAC plugin) { this.plugin = plugin; }

    @Override
    public void onPacketReceive(PacketReceiveEvent event) {
        if (!enabled) return;
        if (event.getPacketType() != PacketType.Play.Client.PLAYER_POSITION && event.getPacketType() != PacketType.Play.Client.PLAYER_POSITION_AND_ROTATION && event.getPacketType() != PacketType.Play.Client.PLAYER_FLYING) return;
        if (!(event.getPlayer() instanceof Player p)) return;
        if (p.hasPermission("kryonac.bypass")) return;
        long now = System.currentTimeMillis();
        BlinkData d = data.computeIfAbsent(p.getUniqueId(), k -> new BlinkData());
        long gap = now - d.lastPacket;
        if (gap > 1000) {
            d.gapStart = d.lastPacket;
            d.wasMoving = p.getVelocity().lengthSquared() > 0.01 || p.isSprinting();
        } else if (gap < 50 && d.gapStart != 0) {
            long held = now - d.gapStart;
            if (held > 1000 && held < 30000) {
                d.burstCount++;
                if (d.burstCount >= 3 || held > 2000) {
                    flag(p, "Blink held " + held + "ms then burst (" + gap + "ms gap, burst=" + d.burstCount + ")", "A");
                    d.burstCount = 0;
                    d.gapStart = 0;
                }
            } else {
                d.burstCount = 0;
                d.gapStart = 0;
            }
        } else {
            if (gap > 200) d.burstCount = 0;
        }
        if (gap > 2000 && d.wasMoving) {
            d.violations++;
            if (d.violations >= 2) {
                flag(p, "Blink no packets for " + gap + "ms while moving", "A");
                d.violations = 0;
            }
        } else if (gap < 1000) {
            d.violations = Math.max(0, d.violations - 1);
        }
        d.lastPacket = now;
    }

    @Override public void flag(Player p, String info, String tier){ plugin.alertStaff(p, getCheckType().getDisplayName(), tier, getCheckType().getCheckKind().getDisplayName(), () -> CheckUtils.formatAlertInfo(plugin, p, getCheckType().getDisplayName(), info), 1); }
    @Override public void clearPlayer(UUID uuid){ data.remove(uuid); }
    @Override public void clearAll(){ data.clear(); }
    @Override public boolean isEnabled(){ return enabled; }
    @Override public void setEnabled(boolean e){ this.enabled=e; }
    @Override public CheckType getCheckType(){ return CheckType.BLINK; }
}
