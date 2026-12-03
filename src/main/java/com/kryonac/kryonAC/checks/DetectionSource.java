package com.kryonac.kryonAC.checks;

public enum DetectionSource {
    /** Primary — raw client packets via PacketEvents (authoritative). */
    PACKET_EVENTS("§b§lPacketEvents"),
    /** Fallback — Bukkit events when packets are unavailable or stale. */
    BUKKIT_FALLBACK("§eBukkit §7(fallback)"),
    /** @deprecated use {@link #BUKKIT_FALLBACK} */
    @Deprecated
    BUKKIT_EVENTS("§eBukkitEvents"),
    /** Both sources agreed on the same violation. */
    COMBINED("§dPacket+Bukkit");

    private final String display;

    DetectionSource(String display) {
        this.display = display;
    }

    public String getDisplay() {
        return display;
    }

    public boolean isPacketDriven() {
        return this == PACKET_EVENTS || this == COMBINED;
    }
}
