package com.kryonac.kryonAC.utils;

import com.kryonac.kryonAC.data.PlayerDataManager;
import org.bukkit.Bukkit;
import org.bukkit.GameMode;
import org.bukkit.Material;
import org.bukkit.block.Block;
import org.bukkit.block.BlockFace;
import org.bukkit.entity.Player;
import org.bukkit.potion.PotionEffectType;

import java.util.EnumSet;
import java.util.Set;

public final class ExemptionUtils {

    public enum CheckGroup {
        ALL,
        MOVEMENT,
        COMBAT,
        PLACE
    }

    private static final Set<Material> GROUND_LIKE = EnumSet.of(
            Material.SLIME_BLOCK,
            Material.HONEY_BLOCK,
            Material.SCAFFOLDING,
            Material.COBWEB,
            Material.POWDER_SNOW,
            Material.BELL,
            Material.LADDER,
            Material.VINE
    );

    private static final Set<Material> SPECIAL_BLOCKS = EnumSet.of(
            Material.BUBBLE_COLUMN,
            Material.WATER,
            Material.LAVA,
            Material.KELP,
            Material.SEAGRASS,
            Material.TALL_SEAGRASS
    );

    private static final Set<Material> ICE = EnumSet.of(
            Material.ICE,
            Material.PACKED_ICE,
            Material.BLUE_ICE,
            Material.FROSTED_ICE
    );

    public static boolean isExempt(Player player, PlayerDataManager manager, CheckGroup group) {
        if (player.hasPermission("kryonac.bypass")) return true;

        GameMode gm = player.getGameMode();
        if (gm == GameMode.CREATIVE || gm == GameMode.SPECTATOR) return true;

        if (player.isGliding()) return true;
        if (player.isFlying()) return true;
        if (player.isDead()) return true;
        if (player.isSleeping()) return true;
        if (player.isInsideVehicle()) return true;

        if (group == CheckGroup.MOVEMENT || group == CheckGroup.ALL) {
            if (player.hasPotionEffect(PotionEffectType.LEVITATION)) return true;
            if (TpsUtil.isCriticalTps()) return true;
        }

        int ping = player.getPing();
        if (group == CheckGroup.COMBAT) {
            if (ping > 400) return true;
        } else if (group == CheckGroup.MOVEMENT) {
            if (ping > 500) return true;
        }

        return false;
    }

    public static boolean hasSpeedBoostingContext(Player player) {
        if (player.hasPotionEffect(PotionEffectType.SPEED)) return true;
        if (player.hasPotionEffect(PotionEffectType.JUMP_BOOST)) return true;
        if (player.isSprinting() && player.hasPotionEffect(PotionEffectType.SPEED)) return true;
        if (player.getLocation().getBlock().getType() == Material.SOUL_SAND) return true;
        if (isOnBlock(player, ICE)) return true;
        return false;
    }

    public static boolean isOnGroundBlock(Player player) {
        Block below = player.getLocation().getBlock().getRelative(BlockFace.DOWN);
        if (below.getType().isSolid()) return true;
        Block at = player.getLocation().getBlock();
        if (at.getType().isSolid()) return true;
        return false;
    }

    public static boolean isOnBlock(Player player, Set<Material> materials) {
        Block below = player.getLocation().getBlock().getRelative(BlockFace.DOWN);
        return materials.contains(below.getType());
    }

    public static boolean isOnIce(Player player) {
        return isOnBlock(player, ICE);
    }

    public static boolean isOnSlime(Player player) {
        Block below = player.getLocation().getBlock().getRelative(BlockFace.DOWN);
        return below.getType() == Material.SLIME_BLOCK;
    }

    public static boolean isGliding(Player player) {
        return player.isGliding();
    }

    public static boolean hasElytra(Player player) {
        org.bukkit.inventory.ItemStack chest = player.getInventory().getChestplate();
        return chest != null && chest.getType() == Material.ELYTRA;
    }

    public static boolean isFlyingLike(Player player) {
        return player.isFlying();
    }

    public static boolean isLevitating(Player player) {
        return player.hasPotionEffect(PotionEffectType.LEVITATION);
    }

    public static boolean hasSlowFalling(Player player) {
        return player.hasPotionEffect(PotionEffectType.SLOW_FALLING);
    }

    public static boolean isClimbing(Player player) {
        Block at = player.getLocation().getBlock();
        Material type = at.getType();
        return type == Material.LADDER || type == Material.VINE
                || type == Material.WEEPING_VINES || type == Material.WEEPING_VINES_PLANT
                || type == Material.TWISTING_VINES || type == Material.TWISTING_VINES_PLANT
                || type == Material.SCAFFOLDING;
    }

    public static boolean isInVehicle(Player player) {
        return player.isInsideVehicle();
    }

    public static boolean hasWindChargeNear(Player player) {
        if (!Bukkit.isPrimaryThread()) return false;
        try {
            for (org.bukkit.entity.Entity entity : player.getNearbyEntities(10, 10, 10)) {
                String n = entity.getType().toString();
                if (n.contains("WIND_CHARGE") || n.contains("PROJECTILE")) return true;
            }
        } catch (Exception e) { KryonLogger.staticWarn("ExemptionUtils", "Error: " + e.getMessage()); }
        return false;
    }

    public static double getBlockYOffset(Block block) {
        if (block == null) return 0.0;
        org.bukkit.block.data.BlockData data = block.getBlockData();
        if (data instanceof org.bukkit.block.data.type.Slab slab) {
            return slab.getType() == org.bukkit.block.data.type.Slab.Type.BOTTOM ? 0.5 : 0.0;
        }
        if (data instanceof org.bukkit.block.data.type.Snow snow) {
            return snow.getLayers() * 0.125;
        }
        if (data instanceof org.bukkit.block.data.type.Cake cake) {
            return 0.5 - (cake.getBites() * 0.0625);
        }
        if (data instanceof org.bukkit.block.data.type.TrapDoor trapdoor) {
            return trapdoor.isOpen() ? 0.0 : 0.1875;
        }
        String n = block.getType().name();
        if (n.contains("BED")) return 0.5625;
        if (block.getType() == Material.ENCHANTING_TABLE) return 0.75;
        if (block.getType() == Material.CHEST || block.getType() == Material.TRAPPED_CHEST || block.getType() == Material.ENDER_CHEST) return 0.875;
        return 0.0;
    }

    public static boolean isIceBlock(Material type) {
        return ICE.contains(type);
    }
}
