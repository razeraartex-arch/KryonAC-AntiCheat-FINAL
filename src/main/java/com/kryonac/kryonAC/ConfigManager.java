package com.kryonac.kryonAC;

import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.file.FileConfiguration;
import org.bukkit.configuration.file.YamlConfiguration;
import java.io.File;
import com.kryonac.kryonAC.utils.KryonLogger;
import java.io.IOException;
import java.util.*;

public class ConfigManager {

    private final KryonAC plugin;
    private FileConfiguration filterConfig;
    private FileConfiguration playerDataConfig;
    private FileConfiguration alertLogsConfig;
    private File filterFile;
    private File playerDataFile;
    private File alertLogsFile;

    private FileConfiguration whitelistConfig;
    private File whitelistFile;

    // Cached whitelist state
    private Set<String> bypassAll = new HashSet<>();
    private Map<String, Set<String>> bypassSpecific = new HashMap<>();

    public ConfigManager(KryonAC plugin) {
        this.plugin = plugin;
        setup();
        setupFilter();
        setupPlayerData();
        setupAlertLogs();
        setupWhitelist();
    }

    public void setup() {
        if (!plugin.getDataFolder().exists()) {
            plugin.getDataFolder().mkdir();
        }
        plugin.saveDefaultConfig();
    }

    public void setupFilter() {
        filterFile = new File(plugin.getDataFolder(), "filter.yml");
        if (!filterFile.exists()) {
            plugin.saveResource("filter.yml", false);
        }
        filterConfig = YamlConfiguration.loadConfiguration(filterFile);
    }

    public void setupPlayerData() {
        playerDataFile = new File(plugin.getDataFolder(), "playerdata.yml");
        if (!playerDataFile.exists()) {
            try {
                playerDataFile.createNewFile();
            } catch (IOException e) {
                plugin.getLogger().severe("Failed to create playerdata.yml!");
            }
        }
        playerDataConfig = YamlConfiguration.loadConfiguration(playerDataFile);
    }

    public void setupAlertLogs() {
        alertLogsFile = new File(plugin.getDataFolder(), "alertlogs.yml");
        if (!alertLogsFile.exists()) {
            try {
                alertLogsFile.createNewFile();
            } catch (IOException e) {
                plugin.getLogger().severe("Error creating alertlogs.yml!");
            }
        }
        alertLogsConfig = YamlConfiguration.loadConfiguration(alertLogsFile);
    }

    public void setupWhitelist() {
        whitelistFile = new File(plugin.getDataFolder(), "whitelist.yml");
        if (!whitelistFile.exists()) {
            plugin.saveResource("whitelist.yml", false);
        }
        whitelistConfig = YamlConfiguration.loadConfiguration(whitelistFile);
        cacheWhitelist();
    }

    private void cacheWhitelist() {
        bypassAll.clear();
        bypassSpecific.clear();
        bypassAll.addAll(whitelistConfig.getStringList("bypass-all"));
        ConfigurationSection specific = whitelistConfig.getConfigurationSection("bypass-specific");
        if (specific != null) {
            for (String check : specific.getKeys(false)) {
                bypassSpecific.put(check.toLowerCase(), new HashSet<>(specific.getStringList(check)));
            }
        }
    }

    private static final Map<String, List<String>> GROUP_TO_CHECKS = Map.of(
            "MOVEMENT", List.of("fly", "speed", "jump", "nofall", "noslowdown", "timer", "phase", "airjump", "jesus", "spider", "longjump"),
            "COMBAT", List.of("killaura", "reach", "velocity", "autoclicker", "aimassist", "criticals", "fastuse", "hitbox", "autoarmor", "autosoup"),
            "WORLD", List.of("scaffold", "fastbreak", "nuker", "autotool"),
            "PACKETS", List.of("weirdpackets", "pingspoof", "lagsimulation")
    );

    public boolean isBypassAll(String playerName) {
        return bypassAll.contains(playerName);
    }

    public boolean isBypassCheck(String playerName, String checkName) {
        // Direct check
        Set<String> names = bypassSpecific.get(checkName.toLowerCase());
        if (names != null && names.contains(playerName)) return true;
        // Group alias check: "MOVEMENT" → ["fly", "speed", ...]
        List<String> aliases = GROUP_TO_CHECKS.get(checkName.toUpperCase());
        if (aliases != null) {
            for (String alias : aliases) {
                names = bypassSpecific.get(alias);
                if (names != null && names.contains(playerName)) return true;
            }
        }
        return false;
    }

    public FileConfiguration getFilterConfig() { return filterConfig; }
    public FileConfiguration getPlayerDataConfig() { return playerDataConfig; }
    public FileConfiguration getAlertLogsConfig() { return alertLogsConfig; }
    public FileConfiguration getWhitelistConfig() { return whitelistConfig; }

    public void savePlayerData() {
        try { playerDataConfig.save(playerDataFile); }
        catch (IOException e) { plugin.getLogger().severe("Error saving playerdata.yml!"); }
    }

    public void saveAlertLogs() {
        try { alertLogsConfig.save(alertLogsFile); }
        catch (IOException e) { plugin.getLogger().severe("Error saving alertlogs.yml!"); }
    }

    public void reloadConfigs() {
        plugin.reloadConfig();
        filterConfig = YamlConfiguration.loadConfiguration(filterFile);
        playerDataConfig = YamlConfiguration.loadConfiguration(playerDataFile);
        alertLogsConfig = YamlConfiguration.loadConfiguration(alertLogsFile);
        whitelistConfig = YamlConfiguration.loadConfiguration(whitelistFile);
        cacheWhitelist();
    }

    public UUID resolveUUIDByName(String name) {
        ConfigurationSection playersSection = playerDataConfig.getConfigurationSection("players");
        if (playersSection == null) return null;
        for (String uuidStr : playersSection.getKeys(false)) {
            String storedName = playersSection.getString(uuidStr + ".name", "");
            if (storedName.equalsIgnoreCase(name)) {
                try { return UUID.fromString(uuidStr); }
                catch (IllegalArgumentException e) {
                    KryonLogger.staticWarn("ConfigManager", "Failed to parse UUID: " + e.getMessage());
                }
            }
        }
        return null;
    }
}
