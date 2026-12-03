package com.kryonac.kryonAC.checks.movement;

import com.github.retrooper.packetevents.event.PacketReceiveEvent;
import com.github.retrooper.packetevents.protocol.packettype.PacketType;
import com.github.retrooper.packetevents.wrapper.play.client.WrapperPlayClientPlayerFlying;
import com.kryonac.kryonAC.KryonAC;
import com.kryonac.kryonAC.checks.Check;
import com.kryonac.kryonAC.checks.CheckType;
import com.kryonac.kryonAC.checks.PacketCheck;
import com.kryonac.kryonAC.utils.CheckUtils;
import com.kryonac.kryonAC.utils.Thresholds;
import com.kryonac.kryonAC.utils.TpsUtil;
import org.bukkit.GameMode;
import org.bukkit.Location;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.player.PlayerMoveEvent;

import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.ArrayDeque;
import java.util.Deque;

public class Step implements Check, Listener, PacketCheck {

    private final KryonAC plugin;
    private boolean enabled = true;
    private final Map<UUID, StepData> data = new ConcurrentHashMap<>();
    private final Map<UUID, Deque<YPos>> yPackets = new ConcurrentHashMap<>();

    private static class YPos { double y; long time; YPos(double y, long t){this.y=y;this.time=t;} }
    private static class StepData { int buffer=0; long lastFlag=0; double lastY=0; boolean lastOnGround=true; }

    public Step(KryonAC plugin) { this.plugin = plugin; }

    @Override
    public void onPacketReceive(PacketReceiveEvent event) {
        if (!enabled) return;
        if (event.getPacketType() != PacketType.Play.Client.PLAYER_POSITION && event.getPacketType() != PacketType.Play.Client.PLAYER_POSITION_AND_ROTATION) return;
        if (!(event.getPlayer() instanceof Player p)) return;
        var pd = plugin.getPlayerDataManager() != null ? plugin.getPlayerDataManager().get(p) : null;
        if (pd != null && (pd.recentlyJoined() || System.currentTimeMillis() - pd.joinTime < 8000)) return;
        if (p.hasPermission("kryonac.bypass")) return;
        try {
            WrapperPlayClientPlayerFlying f = new WrapperPlayClientPlayerFlying(event);
            if (!f.hasPositionChanged()) return;
            var loc = f.getLocation(); if (loc == null) return;
            Deque<YPos> q = yPackets.computeIfAbsent(p.getUniqueId(), k -> new ArrayDeque<>());
            q.addLast(new YPos(loc.getY(), System.currentTimeMillis()));
            while (q.size() > 6) q.pollFirst();
            if (q.size() >= 3) {
                YPos[] arr = q.toArray(new YPos[0]);
                long dt1 = arr[arr.length-1].time - arr[arr.length-2].time;
                long dt2 = arr[arr.length-2].time - arr[arr.length-3].time;
                double dy1 = arr[arr.length-2].y - arr[arr.length-3].y;
                double dy2 = arr[arr.length-1].y - arr[arr.length-2].y;
                if (dt1 < 55 && dt2 < 55 && Math.abs(dy1 - 0.42) < 0.03 && Math.abs(dy2 - 0.333) < 0.03) {
                    if (!p.isOnGround() || p.getLocation().clone().subtract(0,0.1,0).getBlock().getType().isAir()) {
                        flag(p, "Legit Step packet 0.42->0.753 dy1=" + String.format("%.3f", dy1) + " dy2=" + String.format("%.3f", dy2), "A");
                        q.clear();
                    }
                }
            }
        } catch (Exception ignored) {}
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void onMove(PlayerMoveEvent event) {
        if (!enabled) return;
        if (TpsUtil.isCriticalTps()) return;
        Player p = event.getPlayer();
        if (p.getGameMode() == GameMode.CREATIVE || p.getGameMode() == GameMode.SPECTATOR) return;
        if (p.isGliding() || p.isFlying() || p.isInsideVehicle()) return;
        if (CheckUtils.shouldSkipBedrock(p, "Step")) return;
        if (p.hasPermission("kryonac.bypass")) return;
        var pd2 = plugin.getPlayerDataManager() != null ? plugin.getPlayerDataManager().get(p) : null;
        if (pd2 != null && (pd2.recentlyJoined() || System.currentTimeMillis() - pd2.joinTime < 8000)) return;
        Location from = event.getFrom(); Location to = event.getTo();
        if (from.getWorld() == null || !from.getWorld().equals(to.getWorld())) return;
        double dy = to.getY() - from.getY();
        double dx = to.getX() - from.getX(); double dz = to.getZ() - from.getZ();
        double horiz = Math.sqrt(dx*dx+dz*dz);
        boolean onGround = p.isOnGround();
        StepData sd = data.computeIfAbsent(p.getUniqueId(), k -> new StepData());
        if (dy > 0.6 && dy <= 10 && horiz > 0.05 && horiz < 0.8 && onGround && sd.lastOnGround) {
            if (p.getLocation().getBlock().getType().isSolid() || to.getBlock().getType().isSolid()) { sd.lastOnGround = onGround; sd.lastY = to.getY(); return; }
            org.bukkit.block.Block below = p.getLocation().clone().subtract(0,1,0).getBlock();
            if (below.getType().name().contains("STAIRS") || below.getType().name().contains("SLAB")) { sd.lastOnGround = onGround; sd.lastY = to.getY(); return; }
            long now = System.currentTimeMillis();
            if (now - sd.lastFlag < 800) { sd.lastOnGround = onGround; sd.lastY = to.getY(); return; }
            sd.buffer++;
            if (sd.buffer >= 2) {
                flag(p, "Step " + String.format("%.2f", dy) + " blocks (vanilla 0.6) h=" + String.format("%.2f", horiz), "A");
                sd.buffer = 0; sd.lastFlag = now;
            }
        } else {
            sd.buffer = Math.max(0, sd.buffer - 1);
        }
        sd.lastOnGround = onGround; sd.lastY = to.getY();
    }

    @Override public void flag(Player p, String info, String tier){ plugin.alertStaff(p, getCheckType().getDisplayName(), tier, getCheckType().getCheckKind().getDisplayName(), () -> CheckUtils.formatAlertInfo(plugin, p, getCheckType().getDisplayName(), info), 1); }
    @Override public void clearPlayer(UUID uuid){ data.remove(uuid); yPackets.remove(uuid); }
    @Override public void clearAll(){ data.clear(); yPackets.clear(); }
    @Override public boolean isEnabled(){ return enabled; }
    @Override public void setEnabled(boolean e){ this.enabled=e; }
    @Override public CheckType getCheckType(){ return CheckType.STEP; }
}
