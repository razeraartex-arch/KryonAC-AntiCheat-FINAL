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

import java.util.HashMap;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

public class FastBreak implements Check, Listener {

    private final KryonAC plugin;
    private boolean enabled = true;
    private final Map<UUID, FastBreakData> playerData = new ConcurrentHashMap<>();

    private static final Map<Material, Double> TOOL_SPEEDS;
    static {
        Map<Material, Double> map = new HashMap<>();
        map.put(Material.WOODEN_PICKAXE, 2.0);
        map.put(Material.STONE_PICKAXE, 4.0);
        map.put(Material.IRON_PICKAXE, 6.0);
        map.put(Material.DIAMOND_PICKAXE, 8.0);
        map.put(Material.NETHERITE_PICKAXE, 9.0);
        map.put(Material.GOLDEN_PICKAXE, 12.0);
        map.put(Material.WOODEN_AXE, 2.0);
        map.put(Material.STONE_AXE, 4.0);
        map.put(Material.IRON_AXE, 6.0);
        map.put(Material.DIAMOND_AXE, 8.0);
        map.put(Material.NETHERITE_AXE, 9.0);
        map.put(Material.GOLDEN_AXE, 12.0);
        map.put(Material.WOODEN_SHOVEL, 2.0);
        map.put(Material.STONE_SHOVEL, 4.0);
        map.put(Material.IRON_SHOVEL, 6.0);
        map.put(Material.DIAMOND_SHOVEL, 8.0);
        map.put(Material.NETHERITE_SHOVEL, 9.0);
        map.put(Material.GOLDEN_SHOVEL, 12.0);
        TOOL_SPEEDS = java.util.Collections.unmodifiableMap(map);
    }

    private int aViolations;
    private int bViolations;
    private int cViolations;
    private int pingLimit;
    private long tickMs;

    public FastBreak(KryonAC plugin) {
        this.plugin = plugin;
        reloadConfig();
    }

    @Override
    public void reloadConfig() {
        this.aViolations = Thresholds.getInt("fastbreak", "a-violations", 2);
        this.bViolations = Thresholds.getInt("fastbreak", "b-violations", 4);
        this.cViolations = Thresholds.getInt("fastbreak", "c-violations", 6);
        this.pingLimit = Thresholds.getInt("fastbreak", "ping-limit", 400);
        this.tickMs = Thresholds.getLong("fastbreak", "tick-ms", 50L);
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void onBlockBreak(BlockBreakEvent event) {
        if (!enabled) return;
        if (TpsUtil.isCriticalTps()) return;

        Player player = event.getPlayer();
        if (player.getGameMode() == GameMode.CREATIVE || player.getGameMode() == GameMode.SPECTATOR) return;
        if (player.hasPermission("kryonac.bypass")) return;
        if (player.getPing() > pingLimit) return;

        FastBreakData fd = playerData.computeIfAbsent(player.getUniqueId(), k -> new FastBreakData());

        Block block = event.getBlock();
        Material blockType = block.getType();
        if (blockType == Material.AIR) return;

        double hardness = blockType.getHardness();
        if (hardness < 0) return;

        long now = System.currentTimeMillis();
        long elapsed = fd.lastBreakTime == 0 ? Long.MAX_VALUE : now - fd.lastBreakTime;
        fd.lastBreakTime = now;

        // Blatant: break faster than 1 tick (50ms) for blocks with hardness >= 0.5
        if (hardness >= 0.5 && elapsed < tickMs) {
            fd.blatantBreaks++;
            if (fd.blatantBreaks >= aViolations) {
                flag(player, "Block break faster than tick rate: " + elapsed + "ms (block="
                        + blockType.name() + ", hardness=" + hardness + ")", "A");
                fd.blatantBreaks = 0;
            }
        } else {
            fd.blatantBreaks = Math.max(0, fd.blatantBreaks - 1);
        }

        ItemStack tool = player.getInventory().getItemInMainHand();
        double toolSpeed = TOOL_SPEEDS.getOrDefault(tool.getType(), 1.0);
        if (tool.containsEnchantment(Enchantment.EFFICIENCY)) {
            int level = tool.getEnchantmentLevel(Enchantment.EFFICIENCY);
            toolSpeed += (level * level) + 1;
        }
        if (player.hasPotionEffect(org.bukkit.potion.PotionEffectType.HASTE)) {
            int lvl = player.getPotionEffect(org.bukkit.potion.PotionEffectType.HASTE).getAmplifier() + 1;
            toolSpeed *= (1.0 + (lvl * 0.2));
        }
        if (player.hasPotionEffect(org.bukkit.potion.PotionEffectType.MINING_FATIGUE)) {
            int lvl = player.getPotionEffect(org.bukkit.potion.PotionEffectType.MINING_FATIGUE).getAmplifier() + 1;
            toolSpeed *= Math.pow(0.3, lvl);
        }

        // Vanilla formula: estimatedMs = (hardness * 1000) / toolSpeed
        double estimatedMs = (hardness * 1000.0) / toolSpeed;
        
        // apply 10-15% tolerance for network jitter
        double minTime = estimatedMs * 0.80; 

        if (elapsed < minTime && elapsed > 0) {
            fd.violations++;
            if (fd.violations >= bViolations) {
                flag(player, "Break too fast: " + elapsed + "ms (est min " + (int) minTime
                        + "ms, tool=" + tool.getType().name() + ", block=" + blockType.name() + ")", "B");
                fd.violations = 0;
            }
        } else if (elapsed < estimatedMs * 1.3 && elapsed > 0) {
            fd.mildViolations++;
            if (fd.mildViolations >= cViolations) {
                flag(player, "Break slightly fast: " + elapsed + "ms for " + blockType.name(), "C");
                fd.mildViolations = 0;
            }
        } else {
            fd.violations = Math.max(0, fd.violations - 1);
            fd.mildViolations = Math.max(0, fd.mildViolations - 1);
        }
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
    public CheckType getCheckType() { return CheckType.FASTBREAK; }

    private static class FastBreakData {
        long lastBreakTime = 0;
        int blatantBreaks = 0;
        int violations = 0;
        int mildViolations = 0;
    }
}
