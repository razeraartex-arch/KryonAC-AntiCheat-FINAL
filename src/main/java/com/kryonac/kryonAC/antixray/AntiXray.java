package com.kryonac.kryonAC.antixray;

import com.github.retrooper.packetevents.event.PacketListenerAbstract;
import com.github.retrooper.packetevents.event.PacketSendEvent;
import com.github.retrooper.packetevents.protocol.packettype.PacketType;
import com.github.retrooper.packetevents.protocol.world.chunk.BaseChunk;
import com.github.retrooper.packetevents.protocol.world.chunk.Column;
import com.github.retrooper.packetevents.protocol.world.states.WrappedBlockState;
import com.github.retrooper.packetevents.PacketEvents;
import com.github.retrooper.packetevents.wrapper.play.server.WrapperPlayServerChunkData;
import com.kryonac.kryonAC.KryonAC;
import com.kryonac.kryonAC.utils.KryonLogger;
import org.bukkit.Bukkit;
import org.bukkit.Chunk;
import org.bukkit.ChunkSnapshot;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.World;
import org.bukkit.block.Block;
import org.bukkit.block.data.BlockData;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.block.BlockBreakEvent;
import org.bukkit.event.block.BlockPlaceEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.event.world.ChunkLoadEvent;
import org.bukkit.event.world.ChunkUnloadEvent;
import org.bukkit.inventory.ItemStack;

import java.util.*;
import java.util.concurrent.ConcurrentHashMap;

public class AntiXray extends PacketListenerAbstract implements Listener {

    private final KryonAC plugin;
    private final boolean enabled;
    private final int maxScanY;
    private final Random random = new Random();
    private final Material[] replacementMaterials;
    private final Set<Material> oreMaterials = new HashSet<>();
    private final boolean packetAvailable;

    private final Map<String, Material> hiddenOres = new ConcurrentHashMap<>();
    private final Set<String> processedChunks = ConcurrentHashMap.newKeySet();

    public AntiXray(KryonAC plugin) {
        this.plugin = plugin;
        this.enabled = plugin.getConfig().getBoolean("anti-xray.enabled", false);
        this.maxScanY = Math.min(320, plugin.getConfig().getInt("anti-xray.max-scan-y", 320));

        this.packetAvailable = plugin.isPacketEventsAvailable();
        if (!packetAvailable) {
            plugin.getLogger().warning("AntiXray: PacketEvents unavailable - ore obfuscation is packet-only and stays disabled");
        }

        List<String> replaceList = plugin.getConfig().getStringList("anti-xray.replacement-blocks");
        List<Material> replacements = new ArrayList<>();
        for (String s : replaceList) {
            try {
                replacements.add(Material.valueOf(s.toUpperCase()));
            } catch (Exception e) {
            KryonLogger.staticWarn("AntiXray", "Exception: " + e.getMessage());
        }
        }
        if (replacements.isEmpty()) {
            replacements.add(Material.STONE);
            replacements.add(Material.COBBLESTONE);
            replacements.add(Material.TUFF);
        }
        this.replacementMaterials = replacements.toArray(new Material[0]);

        oreMaterials.addAll(Arrays.asList(
                Material.COAL_ORE, Material.DEEPSLATE_COAL_ORE,
                Material.IRON_ORE, Material.DEEPSLATE_IRON_ORE,
                Material.GOLD_ORE, Material.DEEPSLATE_GOLD_ORE,
                Material.COPPER_ORE, Material.DEEPSLATE_COPPER_ORE,
                Material.REDSTONE_ORE, Material.DEEPSLATE_REDSTONE_ORE,
                Material.LAPIS_ORE, Material.DEEPSLATE_LAPIS_ORE,
                Material.DIAMOND_ORE, Material.DEEPSLATE_DIAMOND_ORE,
                Material.EMERALD_ORE, Material.DEEPSLATE_EMERALD_ORE,
                Material.NETHER_GOLD_ORE, Material.NETHER_QUARTZ_ORE, Material.ANCIENT_DEBRIS
        ));

        plugin.getLogger().info("AntiXray " + (enabled ? "enabled" : "disabled")
                + " (packet=" + packetAvailable + ", scan y=" + maxScanY + ")");
    }

    @EventHandler(priority = EventPriority.HIGHEST)
    public void onChunkLoadBukkit(ChunkLoadEvent event) {
        if (!enabled) return;
        if (packetAvailable) return;
        plugin.getLogger().fine("AntiXray Bukkit fallback disabled to prevent world corruption - use PacketEvents");
        return;
    }


    @EventHandler(priority = EventPriority.HIGHEST)
    public void onBlockBreak(BlockBreakEvent event) {
        if (!enabled || packetAvailable) return;
        Block block = event.getBlock();
        Player player = event.getPlayer();
        String key = locKey(block.getX(), block.getY(), block.getZ(), block.getWorld().getName());
        Material original = hiddenOres.remove(key);
        if (original == null) return;

        event.setCancelled(true);
        block.setType(original, false);
        ItemStack tool = player.getInventory().getItemInMainHand();
        Collection<ItemStack> drops = block.getDrops(tool);
        block.setType(Material.AIR);
        for (ItemStack drop : drops) {
            block.getWorld().dropItemNaturally(block.getLocation(), drop);
        }
        if (!drops.isEmpty()) {
            block.getWorld().playEffect(block.getLocation(), org.bukkit.Effect.STEP_SOUND, original);
        }
    }

    @EventHandler(priority = EventPriority.HIGHEST)
    public void onBlockPlace(BlockPlaceEvent event) {
        if (!enabled || packetAvailable) return;
        Block block = event.getBlock();
        hiddenOres.remove(locKey(block.getX(), block.getY(), block.getZ(), block.getWorld().getName()));
    }

    @EventHandler(priority = EventPriority.HIGHEST)
    public void onChunkUnloadBukkit(ChunkUnloadEvent event) {
        if (!enabled) return;
        if (packetAvailable) {
            String w = event.getChunk().getWorld().getName();
            String k = w + "," + event.getChunk().getX() + "," + event.getChunk().getZ();
            processedChunks.remove(k);
            return;
        }
        Chunk chunk = event.getChunk();
        World world = chunk.getWorld();
        int chunkX = chunk.getX();
        int chunkZ = chunk.getZ();
        String worldName = world.getName();
        processedChunks.remove(worldName + "," + chunkX + "," + chunkZ);

        List<String> toRemove = new ArrayList<>();
        String prefix = worldName + ",";
        for (String key : hiddenOres.keySet()) {
            if (!key.startsWith(prefix)) continue;
            String[] parts = key.split(",");
            if (parts.length < 4) continue;
            try {
                int x = Integer.parseInt(parts[1]);
                int z = Integer.parseInt(parts[3]);
                if (x / 16 == chunkX && z / 16 == chunkZ) {
                    toRemove.add(key);
                }
            } catch (NumberFormatException e) {
            KryonLogger.staticWarn("AntiXray", "Number format exception: " + e.getMessage());
        }
        }
        for (String key : toRemove) {
            Material original = hiddenOres.remove(key);
            if (original == null) continue;
            String[] parts = key.split(",");
            int x = Integer.parseInt(parts[1]);
            int y = Integer.parseInt(parts[2]);
            int z = Integer.parseInt(parts[3]);
            Block block = world.getBlockAt(x, y, z);
            Material type = block.getType();
            if (type == Material.STONE || type == Material.COBBLESTONE
                || type == Material.DEEPSLATE || type == Material.TUFF
                || type == Material.GRAVEL || type == Material.DIRT) {
                block.setType(original, false);
            }
        }
    }

    public void restoreAll() {
        if (packetAvailable) return;
        for (Map.Entry<String, Material> entry : hiddenOres.entrySet()) {
            String key = entry.getKey();
            Material original = entry.getValue();
            String[] parts = key.split(",");
            if (parts.length < 4) continue;
            try {
                String worldName = parts[0];
                int x = Integer.parseInt(parts[1]);
                int y = Integer.parseInt(parts[2]);
                int z = Integer.parseInt(parts[3]);
                World world = Bukkit.getWorld(worldName);
                if (world == null) continue;
                Block block = world.getBlockAt(x, y, z);
                Material type = block.getType();
                if (type == Material.STONE || type == Material.COBBLESTONE
                    || type == Material.DEEPSLATE || type == Material.TUFF
                    || type == Material.GRAVEL || type == Material.DIRT) {
                    block.setType(original, false);
                }
            } catch (Exception e) {
            KryonLogger.staticWarn("AntiXray", "Exception: " + e.getMessage());
        }
        }
        hiddenOres.clear();
        processedChunks.clear();
        plugin.getLogger().info("AntiXray: Restored all hidden ores");
    }

    @Override
    public void onPacketSend(PacketSendEvent event) {
        if (!enabled || !packetAvailable) return;
        if (event.getPacketType() != PacketType.Play.Server.CHUNK_DATA) return;
        try {
            WrapperPlayServerChunkData wrapper = new WrapperPlayServerChunkData(event);
            Column column = wrapper.getColumn();
            if (column == null) return;
            int chunkX = column.getX();
            int chunkZ = column.getZ();
            String worldName = event.getUser() != null && event.getUser().getName() != null ? "world" : "world";
            if (event.getUser().getChannel() != null) {
                Object pl = PacketEvents.getAPI().getPlayerManager().getUser(event.getUser().getUUID());
                if (pl instanceof Player p) worldName = p.getWorld().getName();
            }
            String chunkKey = worldName + "," + chunkX + "," + chunkZ;
            BaseChunk[] sections = column.getChunks();
            if (sections == null) return;
            int totalSections = sections.length;
            int minSection = -4;
            boolean modified = false;
            for (int sy = 0; sy < totalSections; sy++) {
                BaseChunk section = sections[sy];
                if (section == null || section.isEmpty()) continue;
                int sectionY = minSection + sy;
                int baseY = sectionY * 16;
                if (baseY > maxScanY || baseY + 16 <= -64) continue;
                int minY = Math.max(-64, baseY);
                int maxY = Math.min(maxScanY, baseY + 16);
                if (minY >= maxY) continue;
                for (int x = 0; x < 16; x++) {
                    for (int z = 0; z < 16; z++) {
                        for (int y = minY; y < maxY; y++) {
                            int localY = y - baseY;
                            if (localY < 0 || localY >= 16) continue;
                            int blockId = 0;
                            WrappedBlockState state = null;
                            try { blockId = section.getBlockId(x, localY, z); } catch (Exception ex) { continue; }
                            if (blockId == 0) continue;
                            try { state = WrappedBlockState.getByGlobalId(blockId); } catch (Exception ex) { state = null; }
                            if (state == null) continue;
                            if (state == null || state.getType() == null) continue;
                            String typeName = state.getType().getName();
                            if (typeName == null) continue;
                            String simpleName = typeName.contains(":") ? typeName.split(":")[1] : typeName;
                            Material mat = Material.getMaterial(simpleName.toUpperCase());
                            if (mat == null || !oreMaterials.contains(mat)) continue;
                            String replacementName = pickReplacement(simpleName);
                            WrappedBlockState replacement = null;
                            try { replacement = WrappedBlockState.getByString(replacementName); } catch (Exception ex) { continue; }
                            if (replacement != null) {
                                try { section.set(x, localY, z, replacement.getGlobalId()); modified = true; } catch (Exception ex) {
                                    try { section.set(x, localY, z, replacement.getGlobalId()); modified = true; } catch (Exception ex2) {}
                                }
                            }
                        }
                    }
                }
            }
            if (modified) {
                wrapper.setColumn(column);
                wrapper.write();
            }
            processedChunks.add(chunkKey);
        } catch (Exception e) {
            plugin.getLogger().fine("AntiXray packet error: " + e.getMessage());
        }
    }

    private String pickReplacement(String oreName) {
        boolean deepslate = oreName.startsWith("deepslate_");
        Material[] pool = replacementMaterials;
        if (deepslate) {
            // Prefer deepslate-like replacements for deepslate ores
            for (int i = 0; i < 3; i++) {
                Material m = pool[random.nextInt(pool.length)];
                if (m == Material.DEEPSLATE || m == Material.TUFF) {
                    return "minecraft:" + m.name().toLowerCase();
                }
            }
        }
        return "minecraft:" + pool[random.nextInt(pool.length)].name().toLowerCase();
    }

    public boolean isEnabled() { return enabled; }

    private static String locKey(int x, int y, int z, String world) {
        return world + "," + x + "," + y + "," + z;
    }
}
