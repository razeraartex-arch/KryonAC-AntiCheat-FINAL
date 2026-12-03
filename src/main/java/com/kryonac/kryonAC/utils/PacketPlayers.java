package com.kryonac.kryonAC.utils;

import com.github.retrooper.packetevents.event.ProtocolPacketEvent;
import com.github.retrooper.packetevents.protocol.player.User;
import org.bukkit.Bukkit;
import org.bukkit.entity.Player;

public final class PacketPlayers {

    private PacketPlayers() {
    }

    /** Resolves the Bukkit player of a packet event, falling back to the event's user when getPlayer() is not a Player. */
    public static Player resolve(ProtocolPacketEvent event) {
        Object direct = event.getPlayer();
        if (direct instanceof Player player) {
            return player;
        }
        User user = event.getUser();
        if (user == null || user.getUUID() == null) {
            return null;
        }
        return Bukkit.getPlayer(user.getUUID());
    }
}
