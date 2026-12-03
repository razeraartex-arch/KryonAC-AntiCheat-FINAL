package com.kryonac.kryonAC.checks;

import com.github.retrooper.packetevents.event.PacketReceiveEvent;

public interface PacketCheck {
    void onPacketReceive(PacketReceiveEvent event);
}
