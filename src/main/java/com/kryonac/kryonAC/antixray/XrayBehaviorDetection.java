package com.kryonac.kryonAC.antixray;

import com.kryonac.kryonAC.KryonAC;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.block.Block;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.block.BlockBreakEvent;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.inventory.ItemStack;

import java.util.*;
import java.util.concurrent.ConcurrentHashMap;

public class XrayBehaviorDetection implements Listener {

    private final KryonAC plugin;
    private boolean enabled;
    private int suspectThreshold;
    private long alertInterval;
    private long newPlayerWindow;
    private int lookAheadRange;
    private int recentBlocksTrack;

    private final Map<String, XrayData> playerData = new ConcurrentHashMap<>();

    private static final Set<Material> VALUABLE_ORES = new HashSet<>(Arrays.asList(
            Material.DIAMOND_ORE, Material.DEEPSLATE_DIAMOND_ORE,
            Material.EMERALD_ORE, Material.DEEPSLATE_EMERALD_ORE,
            Material.LAPIS_ORE, Material.DEEPSLATE_LAPIS_ORE,
            Material.REDSTONE_ORE, Material.DEEPSLATE_REDSTONE_ORE,
            Material.GOLD_ORE, Material.DEEPSLATE_GOLD_ORE,
            Material.IRON_ORE, Material.DEEPSLATE_IRON_ORE,
            Material.ANCIENT_DEBRIS
    ));

    private static final Set<Material> STONE_BLOCKS = new HashSet<>(Arrays.asList(
            Material.STONE, Material.DEEPSLATE, Material.COBBLESTONE,
            Material.TUFF, Material.GRAVEL, Material.ANDESITE,
            Material.DIORITE, Material.GRANITE, Material.DRIPSTONE_BLOCK,
            Material.CALCITE, Material.SMOOTH_BASALT
    ));

    public XrayBehaviorDetection(KryonAC plugin) {
        this.plugin = plugin;
        reloadConfig();
    }

    public void reloadConfig() {
        this.enabled = plugin.getConfig().getBoolean("xray-behavior.enabled", true);
        this.suspectThreshold = plugin.getConfig().getInt("xray-behavior.suspect-threshold", 3);
        this.alertInterval = plugin.getConfig().getLong("xray-behavior.alert-interval-ms", 8000);
        this.newPlayerWindow = plugin.getConfig().getLong("xray-behavior.new-player-window-ms", 600000);
        this.lookAheadRange = plugin.getConfig().getInt("xray-behavior.look-ahead", 10);
        this.recentBlocksTrack = plugin.getConfig().getInt("xray-behavior.recent-blocks", 15);
    }

    private static class XrayData {
        long joinTime = System.currentTimeMillis();
        Queue<Material> lastMinedBlocks = new ArrayDeque<>();
        int diamondCount = 0;
        int lookAtOreHits = 0;
        long lastAlertTime = 0;
        boolean flagged = false;
        long flagStartTime = 0;
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void onPlayerJoin(PlayerJoinEvent event) {
        if (!enabled) return;
        playerData.computeIfAbsent(event.getPlayer().getName(), k -> new XrayData());
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void onPlayerQuit(PlayerQuitEvent event) {
        playerData.remove(event.getPlayer().getName());
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void onBlockBreak(BlockBreakEvent event) {
        if (!enabled || event.isCancelled()) return;

        Player p = event.getPlayer();
        XrayData xd = playerData.computeIfAbsent(p.getName(), k -> new XrayData());
        Material broken = event.getBlock().getType();

        xd.lastMinedBlocks.offer(broken);
        if (xd.lastMinedBlocks.size() > recentBlocksTrack) xd.lastMinedBlocks.poll();

        if (broken == Material.DIAMOND_ORE || broken == Material.DEEPSLATE_DIAMOND_ORE) {
            xd.diamondCount++;
        }

        if (isLookingAtOre(p, lookAheadRange)) {
            xd.lookAtOreHits++;
        }

        check(p, xd);
    }

    private void check(Player p, XrayData xd) {
        int suspectCount = 0;

        // FIX 1: Skip new players (first minute)
        boolean isNew = System.currentTimeMillis() - xd.joinTime < 60000; // 1 minute buffer
        if (isNew) return;

        // FIX 2: Ore-looking pattern
        if (xd.lookAtOreHits >= 5) suspectCount++;

        // FIX 3: ONLY valuable ores, not stones
        if (xd.lastMinedBlocks.size() >= 10) {
            int valuableOreCount = 0;
            for (Material m : xd.lastMinedBlocks) {
                if (VALUABLE_ORES.contains(m)) {
                    valuableOreCount++;
                }
            }
            // 8+ out of 10 last blocks are valuable ores = suspicious
            if (valuableOreCount >= 8) suspectCount++;
        }

        // FIX 4: Diamonds WITHOUT other materials
        if (xd.diamondCount >= 2) {
            int diamondTotal = countMaterial(p, Material.DIAMOND);
            int otherTotal = countMaterial(p, Material.REDSTONE)
                    + countMaterial(p, Material.LAPIS_LAZULI)
                    + countMaterial(p, Material.GOLD_INGOT)
                    + countMaterial(p, Material.IRON_INGOT)
                    + countMaterial(p, Material.COAL)
                    + countMaterial(p, Material.EMERALD);
            // Diamonds and NOTHING else = suspicious
            if (diamondTotal >= 2 && otherTotal == 0) suspectCount += 2;
        }

        // FIX 5: Higher threshold and better logging
        if (suspectCount >= suspectThreshold) {
            if (!xd.flagged) {
                xd.flagged = true;
                xd.flagStartTime = System.currentTimeMillis();
            }
            if (System.currentTimeMillis() - xd.lastAlertTime >= alertInterval) {
                plugin.alertStaff(p, "XrayBehavior", "B",
                        "XRAY_BEHAVIOR",
                        "XRAY: " + suspectCount + "/" + suspectThreshold + " (ore=" + xd.lookAtOreHits + ", dia=" + xd.diamondCount + ")", 1);
                xd.lastAlertTime = System.currentTimeMillis();
            }
        } else {
            xd.flagged = false;
        }
    }

    private boolean isLookingAtOre(Player p, int range) {
        Location eyeLoc = p.getEyeLocation();
        if (eyeLoc == null) return false;
        for (int i = 1; i <= range; i++) {
            Block block = eyeLoc.clone().add(eyeLoc.getDirection().multiply(i)).getBlock();
            if (VALUABLE_ORES.contains(block.getType())) {
                return true;
            }
        }
        return false;
    }

    private int countMaterial(Player p, Material mat) {
        int count = 0;
        for (ItemStack item : p.getInventory().getContents()) {
            if (item != null && item.getType() == mat) {
                count += item.getAmount();
            }
        }
        return count;
    }

    public boolean isEnabled() { return enabled; }
    public void setEnabled(boolean enabled) { this.enabled = enabled; }
}