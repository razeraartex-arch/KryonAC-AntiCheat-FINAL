package com.kryonac.kryonAC.managers.screenshare;

import com.kryonac.kryonAC.KryonAC;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.World;
import org.bukkit.configuration.ConfigurationSection;

import java.util.HashMap;
import java.util.Map;

public class ScreensharePositionManager {
    private final KryonAC plugin;
    private final Map<String, WorldPositions> positions = new HashMap<>();

    public ScreensharePositionManager(KryonAC plugin) {
        this.plugin = plugin;
        loadConfig();
    }

    public static class WorldPositions {
        public Location staffStart, staffFallback, victimStart, victimFallback;

        public WorldPositions(Location ss, Location sf, Location vs, Location vf) {
            this.staffStart = ss;
            this.staffFallback = sf;
            this.victimStart = vs;
            this.victimFallback = vf;
        }
    }

    public void loadConfig() {
        positions.clear();
        ConfigurationSection section = plugin.getConfig().getConfigurationSection("screenshare.positions");
        if (section == null) return;

        for (String worldName : section.getKeys(false)) {
            ConfigurationSection ws = section.getConfigurationSection(worldName);
            if (ws == null) continue;

            Location staffStart = readLocation(ws, "StaffStart");
            Location staffFallback = readLocation(ws, "StaffFallback");
            Location victimStart = readLocation(ws, "VictimStart");
            Location victimFallback = readLocation(ws, "VictimFallback");

            positions.put(worldName, new WorldPositions(staffStart, staffFallback, victimStart, victimFallback));
        }
    }

    private Location readLocation(ConfigurationSection section, String key) {
        if (!section.contains(key)) return null;
        ConfigurationSection loc = section.getConfigurationSection(key);
        if (loc == null) return null;

        World world = Bukkit.getWorld(loc.getString("world", "world"));
        if (world == null) return null;

        return new Location(
            world,
            loc.getDouble("x"),
            loc.getDouble("y"),
            loc.getDouble("z"),
            (float) loc.getDouble("yaw"),
            (float) loc.getDouble("pitch")
        );
    }

    public void saveLocation(String worldName, String posType, Location loc) {
        String path = "screenshare.positions." + worldName + "." + posType;
        plugin.getConfig().set(path + ".world", loc.getWorld().getName());
        plugin.getConfig().set(path + ".x", loc.getX());
        plugin.getConfig().set(path + ".y", loc.getY());
        plugin.getConfig().set(path + ".z", loc.getZ());
        plugin.getConfig().set(path + ".yaw", loc.getYaw());
        plugin.getConfig().set(path + ".pitch", loc.getPitch());
        plugin.saveConfig();
        loadConfig();
    }

    public WorldPositions getPositions(String worldName) {
        return positions.getOrDefault(worldName, positions.values().stream().findFirst().orElse(null));
    }
}
