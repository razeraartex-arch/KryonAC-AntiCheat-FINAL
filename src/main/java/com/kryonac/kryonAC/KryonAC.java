package com.kryonac.kryonAC;

import com.github.retrooper.packetevents.PacketEvents;
import io.github.retrooper.packetevents.factory.spigot.SpigotPacketEventsBuilder;
import com.kryonac.kryonAC.auth.LoginAuthManager;
import com.kryonac.kryonAC.checks.Check;
import com.kryonac.kryonAC.checks.DetectionSource;
import com.kryonac.kryonAC.antixray.XrayBehaviorDetection;
import com.kryonac.kryonAC.commands.NetworkCommands;
import com.kryonac.kryonAC.commands.ReceivePacketsCommand;
import com.kryonac.kryonAC.commands.SetupWizard;
import com.kryonac.kryonAC.data.PlayerDataManager;
import com.kryonac.kryonAC.managers.AlertManager;
import com.kryonac.kryonAC.managers.DatabaseManager;
import com.kryonac.kryonAC.managers.AiReviewManager;
import com.kryonac.kryonAC.managers.ReplayManager;
import com.kryonac.kryonAC.managers.StressTester;
import com.kryonac.kryonAC.managers.screenshare.ScreenshareController;
import com.kryonac.kryonAC.managers.screenshare.ScreensharePositionManager;
import com.kryonac.kryonAC.managers.screenshare.ScreenshareGUI;
import com.kryonac.kryonAC.security.PluginBackdoorScanner;
import com.kryonac.kryonAC.fullplay.FullPlayManager;
import com.kryonac.kryonAC.fullplay.FullPlayWebServer;
import com.kryonac.kryonAC.troubleshoot.TroubleshootEngine;
import com.kryonac.kryonAC.protection.*;
import com.kryonac.kryonAC.utils.LagCompensation;
import com.kryonac.kryonAC.utils.LanguageManager;
import com.kryonac.kryonAC.services.ConfigService;
import com.kryonac.kryonAC.services.ProxyService;
import com.kryonac.kryonAC.services.StaffModeService;
import com.kryonac.kryonAC.services.ScreenshareService;
import com.kryonac.kryonAC.services.PunishmentService;
import com.kryonac.kryonAC.services.RewindService;
import com.kryonac.kryonAC.prediction.MovementPredictionService;
import com.kryonac.kryonAC.prediction.PacketInputTracker;
import com.kryonac.kryonAC.prediction.TransactionPingService;
import com.kryonac.kryonAC.security.AntiTamperManager;
import com.kryonac.kryonAC.security.LicenseManager;
import com.kryonac.kryonAC.security.PluginBackdoorScanner;
import com.kryonac.kryonAC.utils.KryonLogger;
import org.bukkit.Bukkit;
import org.bukkit.entity.Player;
import org.bukkit.plugin.java.JavaPlugin;

import java.util.*;

public class KryonAC extends JavaPlugin {

    EventHub eventHub;
    CheckRegistry checkRegistry;
    PluginBootstrap pluginBootstrap;

    ConfigManager configManager;
    ConfigService configService;
    ProxyService proxyService;
    StaffModeService staffModeService;
    ScreenshareService screenshareService;
    PunishmentService punishmentService;
    RewindService rewindService;
    DatabaseManager databaseManager;
    LanguageManager languageManager;
    AntiBotShield antiBotShield;
    AntiVPNManager antiVPNManager;
    ReplayManager replayManager;
    LagCompensation lagCompensation;
    StressTester stressTester;
    ReceivePacketsCommand receivePacketsCmd;
    TroubleshootEngine troubleshootEngine;
    AlertManager alertManager;
    NetworkCommands networkCommands;
    LoginAuthManager loginAuthManager;
    PlayerDataManager playerDataManager;
    AiReviewManager aiReviewManager;
    FullPlayManager fullPlayManager;
    XrayBehaviorDetection xrayBehaviorDetection;
    FullPlayWebServer fullPlayWebServer;
    SetupWizard setupWizard;
    MovementPredictionService movementPredictionService;
    TransactionPingService transactionPingService;
    PacketInputTracker packetInputTracker;
    AntiTamperManager antiTamperManager;
    LicenseManager licenseManager;
    PluginBackdoorScanner backdoorScanner;

    long maxPPS = 500;
    boolean packetEventsAvailable = false;

    @Override
    public void onLoad() {
        org.bukkit.plugin.Plugin standalonePE = Bukkit.getPluginManager().getPlugin("packetevents");
        if (standalonePE != null) {
            packetEventsAvailable = true;
            getLogger().info("[KryonAC] Detected standalone PacketEvents v" + standalonePE.getDescription().getVersion());
        }
        try {
            PacketEvents.setAPI(SpigotPacketEventsBuilder.build(this));
            PacketEvents.getAPI().getSettings().checkForUpdates(false).bStats(false);
            PacketEvents.getAPI().load();
            packetEventsAvailable = true;
        } catch (Throwable t) {
            packetEventsAvailable = false;
            getLogger().warning("[KryonAC] PacketEvents failed to load: " + t.getMessage());
            getLogger().warning("[KryonAC] Running in Bukkit-only mode (no packet checks)");
        }
    }

    @Override
    public void onEnable() {
        if (packetEventsAvailable) {
            try {
                PacketEvents.getAPI().init();
            } catch (Throwable t) {
                packetEventsAvailable = false;
                getLogger().warning("[KryonAC] PacketEvents failed to init: " + t.getMessage());
                getLogger().warning("[KryonAC] Running in Bukkit-only mode (no packet checks)");
            }
        }

        this.pluginBootstrap = new PluginBootstrap(this);
        pluginBootstrap.initializeManagers();

        // If the plugin disabled itself during bootstrap (e.g. ToS not accepted),
        // its classloader JAR is already closed — continuing would crash on lazy
        // class loading ("zip file closed"). Stop right here.
        if (!isEnabled()) return;

        if (aiReviewManager != null && aiReviewManager.isEnabled() && !aiReviewManager.hasApiKey()) {
            getLogger().warning("========================================");
            getLogger().warning("[KryonAC-AI] AI Review is enabled but no API key is configured!");
            getLogger().warning("[KryonAC-AI] Set 'ai-review.api-key' in config.yml");
            getLogger().warning("[KryonAC-AI] Get a free key at https://aistudio.google.com/apikey");
            getLogger().warning("========================================");
        }

        getLogger().info(configService.getLanguageManager().getMessage("plugin.enabled").replace("{version}", getDescription().getVersion()));
    }

    private void registerProtections() {
        checkRegistry.registerProtections();
    }

    public void reloadPlugin() {
        if (pluginBootstrap != null) pluginBootstrap.reload();
    }

    @Override
    public void onDisable() {
        if (packetEventsAvailable && checkRegistry != null) {
            checkRegistry.unregisterAllPacketListeners();
            if (transactionPingService != null) {
                try { PacketEvents.getAPI().getEventManager().unregisterListener(transactionPingService); } catch (Exception e) {
                    getLogger().warning("[KryonAC] Failed to unregister TransactionPingService: " + e.getMessage());
                }
                transactionPingService.stop();
            }
            if (packetInputTracker != null) {
                try { PacketEvents.getAPI().getEventManager().unregisterListener(packetInputTracker); } catch (Exception e) {
                    getLogger().warning("[KryonAC] Failed to unregister PacketInputTracker: " + e.getMessage());
                }
            }
            try { PacketEvents.getAPI().terminate(); } catch (Exception e) {
                KryonLogger.staticWarn("KryonAC", "Failed to terminate PacketEvents: " + e.getMessage());
            }
        }
        if (proxyService != null) {
            proxyService.unload();
        }
        if (screenshareService != null) {
            screenshareService.cleanup();
        }
        if (replayManager != null) replayManager.stopRecording();
        if (fullPlayManager != null) fullPlayManager.stop();
        if (fullPlayWebServer != null) fullPlayWebServer.stop();
        if (antiBotShield != null) antiBotShield.shutdown();
        if (checkRegistry != null && checkRegistry.getAntiXray() != null && packetEventsAvailable) {
            try { PacketEvents.getAPI().getEventManager().unregisterListener(checkRegistry.getAntiXray()); } catch (Exception e) { getLogger().warning("AntiXray unregister: " + e.getMessage()); }
        }
        if (alertManager != null) { alertManager.clearAll(); alertManager.shutdown(); }
        if (rewindService != null) rewindService.shutdown();
        if (aiReviewManager != null) aiReviewManager.shutdown();
        if (movementPredictionService != null) movementPredictionService.clearAll();
        if (playerDataManager != null) playerDataManager.clear();
        if (databaseManager != null) databaseManager.shutdown();
        if (checkRegistry != null) checkRegistry.clear();
        String msg = configService != null ? configService.getLanguageManager().getMessage("plugin.disabled") : "§cKryonAC disabled.";
        getLogger().info(msg);
    }

    public boolean hasRecentVelocity(UUID uuid, long maxAgeMs) {
        Long t = eventHub != null ? eventHub.getLastVelocityTime(uuid) : null;
        return t != null && System.currentTimeMillis() - t < maxAgeMs;
    }

    public boolean hasFallImmunity(UUID uuid) {
        Long t = eventHub != null ? eventHub.getLastFallImmunity(uuid) : null;
        return t != null && System.currentTimeMillis() - t < 3000;
    }

    // ── Proxy messaging delegates ──

    public void sendProxyAlert(byte[] data) {
        if (proxyService != null) proxyService.sendProxyAlert(data);
    }

    public boolean isProxyEnabled() { return proxyService != null && proxyService.isEnabled(); }
    public String getProxyServerName() { return proxyService != null ? proxyService.getServerName() : ""; }

    public void sendAuthTransfer(UUID playerUUID, String ip, long loginTime) {
        if (proxyService != null) proxyService.sendAuthTransfer(playerUUID, ip, loginTime);
    }

    public void sendSpectateRequest(UUID stafferUUID, String targetPlayerName, String targetServer) {
        if (proxyService != null) proxyService.sendSpectateRequest(stafferUUID, targetPlayerName, targetServer);
    }

    public void sendScreenshareRequest(UUID stafferUUID, String targetPlayerName, String targetServer) {
        if (proxyService != null) proxyService.sendScreenshareRequest(stafferUUID, targetPlayerName, targetServer);
    }

    public void saveReturnPoint(Player p) {
        if (screenshareService != null) screenshareService.saveReturnPoint(p);
    }

    public void sendReturnPoint(UUID stafferUUID, String serverName, String world, double x, double y, double z, float yaw, float pitch) {
        if (proxyService != null) proxyService.sendReturnPoint(stafferUUID, serverName, world, x, y, z, yaw, pitch);
    }

    public void sendStaffChat(String senderName, String message) {
        if (proxyService != null) proxyService.sendStaffChat(senderName, message);
    }

    // ── Getters ──

    public long getMaxPPS() { return maxPPS; }
    public void setMaxPPS(long maxPPS) { this.maxPPS = maxPPS; if (antiBotShield != null) antiBotShield.setMaxPPS((int) maxPPS); }
    public AntiBotShield getAntiBotShield() { return antiBotShield; }
    public AntiVPNManager getAntiVPNManager() { return antiVPNManager; }

    public StaffModeService getStaffModeService() { return staffModeService; }
    public Set<UUID> getStaffModePlayers() { return staffModeService != null ? staffModeService.getStaffModePlayers() : Collections.emptySet(); }

    public void setPersistentStaffMode(UUID uuid, boolean enabled) {
        if (databaseManager != null) databaseManager.updatePlayerField(uuid, "staffmode", enabled ? 1 : 0);
    }

    public boolean isPersistentlyStaffMode(UUID uuid) {
        return staffModeService != null && staffModeService.isPersistentlyStaffMode(uuid);
    }
    public ConfigManager getConfigManager() { return configManager; }
    public ConfigService getConfigService() { return configService; }
    public PunishmentService getPunishmentService() { return punishmentService; }
    public RewindService getRewindService() { return rewindService; }
    public DatabaseManager getDatabaseManager() { return databaseManager; }
    public LanguageManager getLanguageManager() { return configService != null ? configService.getLanguageManager() : null; }
    public ReceivePacketsCommand getReceivePacketsCommand() { return receivePacketsCmd; }
    public PlayerDataManager getPlayerDataManager() { return playerDataManager; }
    public TroubleshootEngine getTroubleshootEngine() { return troubleshootEngine; }
    public CheckRegistry getCheckRegistry() { return checkRegistry; }
    public XrayBehaviorDetection getXrayBehaviorDetection() { return xrayBehaviorDetection; }
    public List<Check> getRegisteredChecks() { return checkRegistry != null ? checkRegistry.getRegisteredChecks() : Collections.emptyList(); }
    public Map<UUID, String> getPlayerBrands() { return eventHub != null ? eventHub.getPlayerBrands() : Collections.emptyMap(); }

    public String getPlayerBrand(UUID uuid) {
        return eventHub != null ? eventHub.getPlayerBrand(uuid) : null;
    }

    public static KryonAC getInstance() {
        return getPlugin(KryonAC.class);
    }
    public AlertManager getAlertManager() { return alertManager; }
    public SetupWizard getSetupWizard() { return setupWizard; }
    public NetworkCommands getNetworkCommands() { return networkCommands; }
    public void alertStaff(Player target, String checkName, String type, String checkKind, String info, int buffer) { alertManager.alertStaff(target, checkName, type, checkKind, info, buffer); }
    public void alertStaff(Player target, String checkName, String type, String checkKind, String info, int buffer, DetectionSource source) { alertManager.alertStaff(target, checkName, type, checkKind, info, buffer, source); }
    public void alertStaff(Player target, String checkName, String type, String checkKind, java.util.function.Supplier<String> info, int buffer) { alertManager.alertStaff(target, checkName, type, checkKind, info, buffer); }
    public void alertStaff(Player target, String checkName, String type, String checkKind, java.util.function.Supplier<String> info, int buffer, DetectionSource source) { alertManager.alertStaff(target, checkName, type, checkKind, info, buffer, source); }
    public ReplayManager getReplayManager() { return replayManager; }
    public LagCompensation getLagCompensation() { return lagCompensation; }
    public StressTester getStressTester() { return stressTester; }
    public ScreenshareController getScreenshareController() { return screenshareService != null ? screenshareService.getController() : null; }
    public ScreensharePositionManager getScreensharePositionManager() { return screenshareService != null ? screenshareService.getPositionManager() : null; }
    public ScreenshareGUI getScreenshareGUI() { return screenshareService != null ? screenshareService.getGUI() : null; }
    public void saveReplay(Player target, String checkName) { if (replayManager != null) replayManager.saveReplay(target, checkName); }
    public double addVL(Player p, String check, double amount) { return alertManager.addVL(p, check, amount); }
    public AiReviewManager getAiReviewManager() { return aiReviewManager; }
    public FullPlayManager getFullPlayManager() { return fullPlayManager; }
    public FullPlayWebServer getFullPlayWebServer() { return fullPlayWebServer; }

    public int getCheckInterval(String group) {
        return configService != null ? configService.getCheckInterval(group) : getConfig().getInt("check-intervals." + group, 0);
    }

    public LoginAuthManager getLoginAuthManager() { return loginAuthManager; }
    public boolean isPacketEventsAvailable() { return packetEventsAvailable; }
    public Set<String> getFilteredWords() { return configService != null ? configService.getFilteredWords() : Collections.emptySet(); }
    public EventHub getEventHub() { return eventHub; }
    public ProxyService getProxyService() { return proxyService; }
    public ScreenshareService getScreenshareService() { return screenshareService; }
    public MovementPredictionService getMovementPredictionService() { return movementPredictionService; }
    public AntiTamperManager getAntiTamperManager() { return antiTamperManager; }
    public LicenseManager getLicenseManager() { return licenseManager; }
    public com.kryonac.kryonAC.security.PluginBackdoorScanner getBackdoorScanner() { return backdoorScanner; }
    public TransactionPingService getTransactionPingService() { return transactionPingService; }
    public PacketInputTracker getPacketInputTracker() { return packetInputTracker; }

    public void saveDiscordWebhook(String webhookUrl) {
        java.io.File file = new java.io.File(getDataFolder(), "discord.yml");
        if (!file.exists()) saveResource("discord.yml", false);
        org.bukkit.configuration.file.YamlConfiguration config =
                org.bukkit.configuration.file.YamlConfiguration.loadConfiguration(file);
        config.set("discord.enabled", true);
        config.set("discord.webhook-url", webhookUrl);
        try { config.save(file); } catch (java.io.IOException e) {
            getLogger().warning("[KryonAC] Could not save Discord webhook: " + e.getMessage());
        }
        if (alertManager != null) alertManager.reloadDiscord();
        if (punishmentService != null) punishmentService.reloadDiscord();
    }

    public String protocolToVersion(int protocol) {
        return configService != null ? configService.protocolToVersion(protocol) : "Protocol " + protocol;
    }
}