package com.kryonac.kryonAC.protection;

import com.github.retrooper.packetevents.event.PacketListenerAbstract;
import com.github.retrooper.packetevents.event.PacketReceiveEvent;
import com.github.retrooper.packetevents.protocol.packettype.PacketType;
import com.github.retrooper.packetevents.wrapper.play.client.WrapperPlayClientPlayerPosition;
import com.github.retrooper.packetevents.wrapper.play.client.WrapperPlayClientPlayerPositionAndRotation;
import com.kryonac.kryonAC.KryonAC;
import org.bukkit.Bukkit;
import org.bukkit.entity.Player;

public class CrashShield extends PacketListenerAbstract {

    private final KryonAC plugin;

    public CrashShield(KryonAC plugin) {
        this.plugin = plugin;
    }

    @Override
    public void onPacketReceive(PacketReceiveEvent event) {
        if (!(event.getPlayer() instanceof Player player)) return;
        if (player == null) return;

        // 1. Intercept position movement packets
        if (event.getPacketType() == PacketType.Play.Client.PLAYER_POSITION) {
            WrapperPlayClientPlayerPosition packet = new WrapperPlayClientPlayerPosition(event);
            double x = packet.getPosition().getX();
            double y = packet.getPosition().getY();
            double z = packet.getPosition().getZ();

            if (isInvalid(x) || isInvalid(y) || isInvalid(z) || Math.abs(x) > 3.0E7 || Math.abs(z) > 3.0E7) {
                event.setCancelled(true); // Cut the packet before the crash
                kickCrasher(player, "Position Exploit (NaN/Infinity)");
            }
        }
        // 2. Intercept position + rotation packets
        else if (event.getPacketType() == PacketType.Play.Client.PLAYER_POSITION_AND_ROTATION) {
            WrapperPlayClientPlayerPositionAndRotation packet = new WrapperPlayClientPlayerPositionAndRotation(event);
            double x = packet.getPosition().getX();
            double y = packet.getPosition().getY();
            double z = packet.getPosition().getZ();
            float yaw = packet.getYaw();
            float pitch = packet.getPitch();

            if (isInvalid(x) || isInvalid(y) || isInvalid(z) || isInvalid(yaw) || isInvalid(pitch) || Math.abs(x) > 3.0E7 || Math.abs(z) > 3.0E7) {
                event.setCancelled(true); // Immediate block
                kickCrasher(player, "Rotation/Position Exploit (NaN/Infinity)");
            }
        }
    }

    // Checks if the number is broken (NaN or Infinity)
    private boolean isInvalid(double value) {
        return Double.isNaN(value) || Double.isInfinite(value);
    }

    private boolean isInvalid(float value) {
        return Float.isNaN(value) || Float.isInfinite(value);
    }

    // Kick the fake player instantly and safely
    private void kickCrasher(Player player, String reason) {
        Bukkit.getScheduler().runTask(plugin, () -> {
            player.kickPlayer(plugin.getLanguageManager().getMessage(player, "security.crash.kick-message")
                    .replace("{reason}", reason));
        });
    }
}