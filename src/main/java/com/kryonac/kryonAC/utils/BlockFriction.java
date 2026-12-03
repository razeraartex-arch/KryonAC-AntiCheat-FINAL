package com.kryonac.kryonAC.utils;

import org.bukkit.Material;

/** Slipperiness of the block that supports the player, as used by vanilla horizontal movement. */
public final class BlockFriction {

    public static final double DEFAULT = 0.6;

    private BlockFriction() {
    }

    public static double of(Material type) {
        if (type == null) return DEFAULT;
        return switch (type) {
            case ICE, PACKED_ICE, FROSTED_ICE -> 0.98;
            case BLUE_ICE -> 0.989;
            case SLIME_BLOCK -> 0.8;
            default -> DEFAULT;
        };
    }
}
