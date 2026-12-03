package com.kryonac.kryonAC.checks.world;

import com.kryonac.kryonAC.KryonAC;
import com.kryonac.kryonAC.checks.Check;
import com.kryonac.kryonAC.checks.CheckType;
import com.kryonac.kryonAC.utils.CheckUtils;
import com.kryonac.kryonAC.utils.Thresholds;
import com.kryonac.kryonAC.utils.TpsUtil;
import org.bukkit.GameMode;
import org.bukkit.Material;
import org.bukkit.block.Block;
import org.bukkit.enchantments.Enchantment;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.block.BlockBreakEvent;
import org.bukkit.inventory.ItemStack;

import java.util.EnumSet;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

public class AutoTool implements Check, Listener {

    private final KryonAC plugin;
    private boolean enabled = true;
    private final Map<UUID, AutoToolData> playerData = new ConcurrentHashMap<>();

    private static final Set<Material> PICKAXE_BLOCKS = Set.of(
            Material.STONE, Material.COBBLESTONE, Material.DEEPSLATE, Material.IRON_ORE,
            Material.DIAMOND_ORE, Material.GOLD_ORE, Material.NETHER_GOLD_ORE,
            Material.COAL_ORE, Material.LAPIS_ORE, Material.REDSTONE_ORE,
            Material.EMERALD_ORE, Material.OBSIDIAN, Material.CRYING_OBSIDIAN,
            Material.ANCIENT_DEBRIS, Material.NETHERITE_BLOCK, Material.IRON_BLOCK,
            Material.DIAMOND_BLOCK, Material.GOLD_BLOCK, Material.EMERALD_BLOCK,
            Material.LAPIS_BLOCK, Material.REDSTONE_BLOCK, Material.COAL_BLOCK,
            Material.COPPER_ORE, Material.DEEPSLATE_COAL_ORE, Material.DEEPSLATE_IRON_ORE,
            Material.DEEPSLATE_GOLD_ORE, Material.DEEPSLATE_DIAMOND_ORE,
            Material.DEEPSLATE_LAPIS_ORE, Material.DEEPSLATE_REDSTONE_ORE,
            Material.DEEPSLATE_EMERALD_ORE, Material.DEEPSLATE_COPPER_ORE,
            Material.RAW_IRON_BLOCK, Material.RAW_GOLD_BLOCK, Material.RAW_COPPER_BLOCK,
            Material.STONE_BRICKS, Material.DEEPSLATE_BRICKS, Material.BRICKS,
            Material.END_STONE, Material.PURPUR_BLOCK, Material.QUARTZ_BLOCK,
            Material.NETHER_BRICKS, Material.RED_NETHER_BRICKS, Material.BASALT,
            Material.BLACKSTONE, Material.GILDED_BLACKSTONE
    );

    private static final Set<Material> AXE_BLOCKS = Set.of(
            Material.OAK_LOG, Material.SPRUCE_LOG, Material.BIRCH_LOG,
            Material.JUNGLE_LOG, Material.ACACIA_LOG, Material.DARK_OAK_LOG,
            Material.MANGROVE_LOG, Material.CHERRY_LOG, Material.CRIMSON_STEM,
            Material.WARPED_STEM,
            Material.OAK_WOOD, Material.SPRUCE_WOOD, Material.BIRCH_WOOD,
            Material.JUNGLE_WOOD, Material.ACACIA_WOOD, Material.DARK_OAK_WOOD,
            Material.MANGROVE_WOOD, Material.CHERRY_WOOD, Material.CRIMSON_HYPHAE, Material.WARPED_HYPHAE,
            Material.OAK_PLANKS, Material.SPRUCE_PLANKS, Material.BIRCH_PLANKS,
            Material.JUNGLE_PLANKS, Material.ACACIA_PLANKS, Material.DARK_OAK_PLANKS,
            Material.MANGROVE_PLANKS, Material.CHERRY_PLANKS, Material.CRIMSON_PLANKS, Material.WARPED_PLANKS,
            Material.CRAFTING_TABLE, Material.NOTE_BLOCK, Material.JUKEBOX,
            Material.OAK_FENCE, Material.SPRUCE_FENCE, Material.BIRCH_FENCE
    );

    private static final Set<Material> SHOVEL_BLOCKS = Set.of(
            Material.DIRT, Material.GRASS_BLOCK, Material.SAND, Material.GRAVEL,
            Material.CLAY, Material.SOUL_SAND, Material.SOUL_SOIL, Material.MUD,
            Material.MYCELIUM, Material.PODZOL, Material.COARSE_DIRT, Material.ROOTED_DIRT
    );

    private int aViolations;
    private int bViolations;
    private int cViolations;
    private long instantSwitchMs;
    private long fastSwitchMs;

    public AutoTool(KryonAC plugin) {
        this.plugin = plugin;
        reloadConfig();
    }

    @Override
    public void reloadConfig() {
        this.aViolations = Thresholds.getInt("autotool", "a-violations", 1);
        this.bViolations = Thresholds.getInt("autotool", "b-violations", 3);
        this.cViolations = Thresholds.getInt("autotool", "c-violations", 5);
        this.instantSwitchMs = Thresholds.getLong("autotool", "instant-switch-ms", 35L);
        this.fastSwitchMs = Thresholds.getLong("autotool", "fast-switch-ms", 200L);
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void onBlockBreak(BlockBreakEvent event) {
        if (!enabled) return;
        if (TpsUtil.isCriticalTps()) return;
        Player player = event.getPlayer();
        if (player.getGameMode() == GameMode.CREATIVE || player.getGameMode() == GameMode.SPECTATOR) return;
        if (player.hasPermission("kryonac.bypass")) return;

        AutoToolData ad = playerData.computeIfAbsent(player.getUniqueId(), k -> new AutoToolData());

        Block block = event.getBlock();
        Material blockType = block.getType();
        Material bestTool = getBestToolFor(blockType);

        if (bestTool == null) return;

        ItemStack hand = player.getInventory().getItemInMainHand();
        Material handType = hand.getType();

        boolean isCorrectTool = isToolFor(handType, bestTool);

        int currentSlot = player.getInventory().getHeldItemSlot();
        boolean slotChanged = ad.lastHandSlot >= 0 && ad.lastHandSlot != currentSlot;

        if (slotChanged && isCorrectTool && ad.lastBlockType != null && !ad.lastBlockType.equals(blockType)) {
            // Exception: Ignore if the previous tool was ALSO a correct tool for this block
            ItemStack lastTool = player.getInventory().getItem(ad.lastHandSlot);
            if (lastTool != null && isToolFor(lastTool.getType(), bestTool)) {
                ad.lastSwitchTime = System.currentTimeMillis();
                ad.lastHandSlot = currentSlot;
                ad.lastBlockType = blockType;
                return;
            }

            long now = System.currentTimeMillis();
            if (ad.lastSwitchTime > 0) {
                long sinceLastSwitch = now - ad.lastSwitchTime;
                if (sinceLastSwitch < instantSwitchMs) {
                    ad.instantSwitchVl++;
                    if (ad.instantSwitchVl >= aViolations) {
                        flag(player, "AutoTool instant switch: " + sinceLastSwitch + "ms before mining "
                                + blockType.name() + " with " + handType.name(), "A");
                        ad.instantSwitchVl = 0;
                    }
                } else if (sinceLastSwitch < fastSwitchMs) {
                    ad.fastSwitchVl++;
                    if (ad.fastSwitchVl >= bViolations) {
                        flag(player, "AutoTool fast switch: " + sinceLastSwitch + "ms to "
                                + handType.name() + " for " + blockType.name(), "B");
                        ad.fastSwitchVl = 0;
                    }
                } else {
                    ad.instantSwitchVl = Math.max(0, ad.instantSwitchVl - 1);
                    ad.fastSwitchVl = Math.max(0, ad.fastSwitchVl - 1);
                }
            }
            ad.lastSwitchTime = System.currentTimeMillis();
        } else if (slotChanged) {
            ad.lastSwitchTime = System.currentTimeMillis();
            ad.mildSwitchVl = Math.max(0, ad.mildSwitchVl - 1);
        } else if (isCorrectTool && ad.lastBlockType != null && !ad.lastBlockType.equals(blockType)) {
            ad.mildSwitchVl++;
            if (ad.mildSwitchVl >= cViolations) {
                flag(player, "AutoTool pattern: " + ad.mildSwitchVl + " tool switches, last to "
                        + handType.name() + " for " + blockType.name(), "C");
                ad.mildSwitchVl = 0;
            }
        } else {
            ad.instantSwitchVl = Math.max(0, ad.instantSwitchVl - 1);
            ad.fastSwitchVl = Math.max(0, ad.fastSwitchVl - 1);
            ad.mildSwitchVl = Math.max(0, ad.mildSwitchVl - 1);
        }
        ad.lastHandSlot = currentSlot;
        ad.lastBlockType = blockType;
    }

    private Material getBestToolFor(Material block) {
        if (PICKAXE_BLOCKS.contains(block)) return Material.DIAMOND_PICKAXE;
        if (AXE_BLOCKS.contains(block)) return Material.DIAMOND_AXE;
        if (SHOVEL_BLOCKS.contains(block)) return Material.DIAMOND_SHOVEL;
        return null;
    }

    private boolean isToolFor(Material hand, Material best) {
        if (hand == Material.DIAMOND_PICKAXE || hand == Material.IRON_PICKAXE
                || hand == Material.STONE_PICKAXE || hand == Material.WOODEN_PICKAXE
                || hand == Material.NETHERITE_PICKAXE || hand == Material.GOLDEN_PICKAXE) {
            return best == Material.DIAMOND_PICKAXE;
        }
        if (hand == Material.DIAMOND_AXE || hand == Material.IRON_AXE
                || hand == Material.STONE_AXE || hand == Material.WOODEN_AXE
                || hand == Material.NETHERITE_AXE || hand == Material.GOLDEN_AXE) {
            return best == Material.DIAMOND_AXE;
        }
        if (hand == Material.DIAMOND_SHOVEL || hand == Material.IRON_SHOVEL
                || hand == Material.STONE_SHOVEL || hand == Material.WOODEN_SHOVEL
                || hand == Material.NETHERITE_SHOVEL || hand == Material.GOLDEN_SHOVEL) {
            return best == Material.DIAMOND_SHOVEL;
        }
        return false;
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
    public CheckType getCheckType() { return CheckType.AUTOTOOL; }

    private static class AutoToolData {
        Material lastBlockType = null;
        int lastHandSlot = -1;
        long lastSwitchTime = 0;
        int instantSwitchVl = 0;
        int fastSwitchVl = 0;
        int mildSwitchVl = 0;
    }
}
