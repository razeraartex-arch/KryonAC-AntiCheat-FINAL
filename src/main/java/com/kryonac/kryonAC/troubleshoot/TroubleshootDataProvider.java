package com.kryonac.kryonAC.troubleshoot;

import com.kryonac.kryonAC.checks.Check;
import com.kryonac.kryonAC.managers.AlertManager;
import org.bukkit.World;
import org.bukkit.entity.Player;

import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.UUID;

public interface TroubleshootDataProvider {
    // Check data
    List<Check> getRegisteredChecks();
    double getVL(Player player, String check);
    Map<UUID, String> getPlayerBrands();
    AlertManager getAlertManager();
    void reloadPlugin();
    boolean isMainAlive();

    // Bukkit world/player access
    World getWorld(String name);
    Player getPlayerExact(String name);
    Player getPlayer(UUID uuid);
    Collection<? extends Player> getOnlinePlayers();
    List<World> getWorlds();
    String getServerName();
    String getMinecraftVersion();
    boolean isPluginEnabled(String name);

    // Scheduling (run on Bukkit main thread)
    void runSync(Runnable task);

    // Utility
    String color(String text);
    double getTps();
    long getServerStartTime();
    int getTotalChunks();

    // Config (for repair module — reads/writes plugin config.yml)
    String cfgStr(String path, String def);
    int cfgInt(String path, int def);
    boolean cfgBool(String path, boolean def);
    boolean hasCfg(String path);
    void setCfg(String path, Object value);
    void saveCfg();
    void reloadCfg();

    // Resource files (save from plugin JAR)
    void saveDefaultResource(String path);
}
