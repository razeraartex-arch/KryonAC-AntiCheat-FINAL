package com.kryonac.kryonAC.checks;

import com.github.retrooper.packetevents.event.PacketListenerAbstract;
import com.github.retrooper.packetevents.event.PacketReceiveEvent;

import java.util.List;

public class PacketCheckListener extends PacketListenerAbstract {

    private final List<PacketCheck> packetChecks;

    public PacketCheckListener(List<PacketCheck> packetChecks) {
        this.packetChecks = packetChecks;
    }

    @Override
    public void onPacketReceive(PacketReceiveEvent event) {
        for (PacketCheck check : packetChecks) {
            check.onPacketReceive(event);
        }
    }
}
