package com.kryonac.kryonAC.troubleshoot;

import com.kryonac.kryonAC.KryonAC;
import com.kryonac.kryonAC.checks.Check;
import com.kryonac.kryonAC.managers.AlertManager;
import com.kryonac.kryonAC.utils.MessageUtil;
import com.kryonac.kryonAC.utils.TpsUtil;
import org.bukkit.Bukkit;
import org.bukkit.World;
import org.bukkit.configuration.file.FileConfiguration;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.entity.Player;
import org.bukkit.plugin.Plugin;
import org.bukkit.plugin.java.JavaPlugin;

import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.StandardCopyOption;
import java.util.*;
import java.util.logging.Logger;

public class DefaultDataProvider implements TroubleshootDataProvider {

    private final JavaPlugin plugin;
    private final Logger logger;
    private final File dataFolder;
    private FileConfiguration config;

    public DefaultDataProvider(JavaPlugin plugin, Logger logger) {
        this.plugin = plugin;
        this.logger = logger;
        this.dataFolder = plugin.getDataFolder();
        reloadCfg();
    }

    private KryonAC kryonAc() {
        if (plugin instanceof KryonAC) return (KryonAC) plugin;
        Plugin p = Bukkit.getPluginManager().getPlugin("KryonAC");
        return p instanceof KryonAC ? (KryonAC) p : null;
    }

    @Override public List<Check> getRegisteredChecks() {
        KryonAC k = kryonAc();
        return k != null ? k.getRegisteredChecks() : new ArrayList<>();
    }

    @Override public double getVL(Player player, String check) {
        KryonAC k = kryonAc();
        return k != null ? k.getAlertManager().getVL(player, check) : 0;
    }

    @Override public Map<UUID, String> getPlayerBrands() {
        KryonAC k = kryonAc();
        return k != null ? k.getPlayerBrands() : new HashMap<>();
    }

    @Override public AlertManager getAlertManager() {
        KryonAC k = kryonAc();
        return k != null ? k.getAlertManager() : null;
    }

    @Override public void reloadPlugin() {
        KryonAC k = kryonAc();
        if (k != null) {
            k.reloadConfig();
        } else {
            Bukkit.getPluginManager().disablePlugin(plugin);
            Bukkit.getPluginManager().enablePlugin(plugin);
        }
    }

    @Override public World getWorld(String name) { return Bukkit.getWorld(name); }

    @Override public Player getPlayerExact(String name) { return Bukkit.getPlayerExact(name); }

    @Override public Player getPlayer(UUID uuid) { return Bukkit.getPlayer(uuid); }

    @Override public Collection<? extends Player> getOnlinePlayers() { return Bukkit.getOnlinePlayers(); }

    @Override public List<World> getWorlds() { return Bukkit.getWorlds(); }

    @Override public String getServerName() { return Bukkit.getName(); }

    @Override public String getMinecraftVersion() { return Bukkit.getMinecraftVersion(); }

    @Override public boolean isPluginEnabled(String name) { return Bukkit.getPluginManager().isPluginEnabled(name); }

    @Override public void runSync(Runnable task) {
        if (plugin.isEnabled()) {
            Bukkit.getScheduler().runTask(plugin, task);
        } else {
            try { task.run(); }
            catch (Exception e) { logger.warning("[KryonAC-Engine] runSync fallback error: " + e.getMessage()); }
        }
    }

    @Override public boolean isMainAlive() { return plugin.isEnabled(); }

    @Override public String color(String text) { return MessageUtil.translateHexColorCodes(text); }

    @Override public double getTps() { return TpsUtil.getTps(); }

    @Override public long getServerStartTime() { return System.currentTimeMillis(); }

    @Override public int getTotalChunks() {
        return Bukkit.getWorlds().stream().mapToInt(w -> w.getLoadedChunks().length).sum();
    }

    @Override public String cfgStr(String path, String def) { return config.getString(path, def); }

    @Override public int cfgInt(String path, int def) { return config.getInt(path, def); }

    @Override public boolean cfgBool(String path, boolean def) { return config.getBoolean(path, def); }

    @Override public boolean hasCfg(String path) { return config.contains(path); }

    @Override public void setCfg(String path, Object value) { config.set(path, value); }

    @Override public void saveCfg() {
        try {
            config.save(new File(dataFolder, "config.yml"));
        } catch (IOException e) {
            logger.warning("[KryonAC-Engine] Could not save config: " + e.getMessage());
        }
    }

    @Override public void reloadCfg() {
        File configFile = new File(dataFolder, "config.yml");
        this.config = configFile.exists()
                ? YamlConfiguration.loadConfiguration(configFile)
                : new YamlConfiguration();
    }

    @Override public void saveDefaultResource(String path) {
        if (plugin.isEnabled()) {
            try {
                plugin.saveResource(path, false);
            } catch (IllegalArgumentException e) {
                logger.warning("[KryonAC-Engine] Resource not found in JAR: " + path);
            }
        } else {
            try (InputStream in = getClass().getClassLoader().getResourceAsStream(path)) {
                if (in == null) { logger.warning("[KryonAC-Engine] Fallback resource not found: " + path); return; }
                File dest = new File(dataFolder, path.replace("/", File.separator));
                dest.getParentFile().mkdirs();
                if (!dest.exists()) Files.copy(in, dest.toPath(), StandardCopyOption.REPLACE_EXISTING);
                else logger.info("[KryonAC-Engine] Fallback skip (exists): " + path);
            } catch (IOException e) {
                logger.warning("[KryonAC-Engine] Fallback save failed " + path + ": " + e.getMessage());
            }
        }
    }
}
