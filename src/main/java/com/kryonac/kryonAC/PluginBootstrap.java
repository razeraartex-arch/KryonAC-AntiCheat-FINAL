package com.kryonac.kryonAC;

import com.github.retrooper.packetevents.PacketEvents;
import com.kryonac.kryonAC.prediction.MovementPredictionService;
import com.kryonac.kryonAC.prediction.PacketInputTracker;
import com.kryonac.kryonAC.prediction.TransactionPingService;
import com.kryonac.kryonAC.auth.LoginAuthManager;
import com.kryonac.kryonAC.managers.*;
import com.kryonac.kryonAC.fullplay.FullPlayManager;
import com.kryonac.kryonAC.fullplay.FullPlayWebServer;
import com.kryonac.kryonAC.troubleshoot.TroubleshootEngine;
import com.kryonac.kryonAC.utils.LagCompensation;
import com.kryonac.kryonAC.utils.MessageUtil;
import com.kryonac.kryonAC.protection.AntiBotShield;
import com.kryonac.kryonAC.protection.AntiVPNManager;
import com.kryonac.kryonAC.antixray.XrayBehaviorDetection;
import com.kryonac.kryonAC.commands.*;
import com.kryonac.kryonAC.data.PlayerDataManager;
import com.kryonac.kryonAC.security.AntiTamperManager;
import com.kryonac.kryonAC.security.LicenseManager;
import com.kryonac.kryonAC.services.*;
import com.kryonac.kryonAC.utils.KryonLogger;
import org.bukkit.Bukkit;
import org.bukkit.entity.Player;

import java.io.*;
import java.util.*;

public class PluginBootstrap {

    private final KryonAC plugin;

    public PluginBootstrap(KryonAC plugin) {
        this.plugin = plugin;
    }

    public void initializeManagers() {
        if (!checkTosAccepted()) {
            plugin.getLogger().severe("═══════════════════════════════════════════");
            plugin.getLogger().severe("  KryonAC BLOCKED — ToS not accepted!");
            plugin.getLogger().severe("  Set 'terms-of-service-accepted: true'");
            plugin.getLogger().severe("  in tos.yml to enable the plugin.");
            plugin.getLogger().severe("  Full ToS: https://sites.google.com/view/kryonac-anticheat/tos");
            plugin.getLogger().severe("═══════════════════════════════════════════");
            Bukkit.getPluginManager().disablePlugin(plugin);
            return;
        }
        if (plugin.transactionPingService != null) {
            plugin.transactionPingService.stop();
            if (plugin.isPacketEventsAvailable()) {
                try {
                    PacketEvents.getAPI().getEventManager().unregisterListener(plugin.transactionPingService);
                } catch (Exception e) {
                    plugin.getLogger().warning("[KryonAC] Failed to unregister TransactionPingService: " + e.getMessage());
                }
            }
        }
        if (plugin.packetInputTracker != null && plugin.isPacketEventsAvailable()) {
            try {
                PacketEvents.getAPI().getEventManager().unregisterListener(plugin.packetInputTracker);
            } catch (Exception e) {
                plugin.getLogger().warning("[KryonAC] Failed to unregister PacketInputTracker: " + e.getMessage());
            }
        }
        if (plugin.checkRegistry != null) {
            plugin.checkRegistry.unregisterAllPacketListeners();
            plugin.checkRegistry.clear();
        }
        if (plugin.databaseManager != null) plugin.databaseManager.shutdown();

        plugin.configManager = new ConfigManager(plugin);
        plugin.databaseManager = new DatabaseManager(plugin);
        plugin.databaseManager.initialize();

        plugin.configService = new ConfigService(plugin);
        plugin.configService.load();

        // Bedrock bypass manager - must load after config
        com.kryonac.kryonAC.utils.BedrockBypassManager.loadConfig();

        // Anti-tamper integrity check
        plugin.antiTamperManager = new AntiTamperManager(plugin);
        plugin.antiTamperManager.verify();
        if (plugin.antiTamperManager.isBricked()) {
            plugin.getLogger().severe("[KryonAC] Plugin is bricked — checks disabled.");
        }

        // License system
        plugin.licenseManager = new LicenseManager(plugin);
        if (!plugin.licenseManager.initialize()) {
            plugin.getLogger().severe("[KryonAC] License initialization failed!");
        }

        plugin.backdoorScanner = new com.kryonac.kryonAC.security.PluginBackdoorScanner(plugin);
        plugin.backdoorScanner.scanOnStartup();

        plugin.proxyService = new ProxyService(plugin);
        plugin.proxyService.load();

        plugin.staffModeService = new StaffModeService(plugin);
        plugin.staffModeService.loadFromDatabase();

        plugin.screenshareService = new ScreenshareService(plugin);
        plugin.screenshareService.initialize();

        plugin.troubleshootEngine = new TroubleshootEngine(
                plugin,
                plugin.getLogger(),
                plugin.getDataFolder(),
                "https://raw.githubusercontent.com/KryonAC/KryonAC/main",
                "",
                plugin.getConfig().getInt("troubleshoot.backup.keep-last", 5),
                plugin.getConfig().getInt("troubleshoot.snapshots.keep-per-player", 10),
                plugin.getConfig().getBoolean("troubleshoot.backup.notify-staff-on-complete", true),
                plugin.getConfig().getBoolean("troubleshoot.killcb.notify-all-staff", true)
        );
        plugin.troubleshootEngine.init();
        if (plugin.antiBotShield != null) plugin.antiBotShield.shutdown(); // stop old scheduler on reload
        plugin.antiBotShield = new AntiBotShield(plugin);
        plugin.antiVPNManager = new AntiVPNManager(plugin);
        plugin.replayManager = new ReplayManager(plugin);
        plugin.lagCompensation = new LagCompensation();
        plugin.stressTester = new StressTester(plugin);
        plugin.receivePacketsCmd = new ReceivePacketsCommand(plugin);
        plugin.playerDataManager = new PlayerDataManager(plugin);
        plugin.alertManager = new AlertManager(plugin, plugin.configService.getLanguageManager());
        plugin.punishmentService = new PunishmentService(plugin);
        plugin.rewindService = new RewindService(plugin);
        plugin.aiReviewManager = new AiReviewManager(plugin);
        plugin.fullPlayManager = new FullPlayManager(plugin);
        plugin.loginAuthManager = new LoginAuthManager(plugin);
        plugin.movementPredictionService = new MovementPredictionService(plugin);
        plugin.transactionPingService = new TransactionPingService(plugin);
        plugin.packetInputTracker = new PacketInputTracker(plugin);
        plugin.checkRegistry = new CheckRegistry(plugin);
        plugin.xrayBehaviorDetection = new XrayBehaviorDetection(plugin);
        Bukkit.getScheduler().runTaskTimer(plugin, () -> {
            long cutoff = System.currentTimeMillis() - 10000;
            if (plugin.getScreenshareService() != null) {
                plugin.getScreenshareService().getReceivedAuthTransfers().values().removeIf(t -> t.receivedAt < cutoff);
            }
        }, 200L, 200L);
        boolean alertDelayEnabled = plugin.getConfig().getBoolean("alert-delay", false);
        long cooldownMs = 0L;
        if (alertDelayEnabled) {
            String raw = plugin.getConfig().getString("cooldown", "1000");
            try {
                cooldownMs = Long.parseLong(raw.replaceAll("[^0-9]", ""));
            } catch (NumberFormatException e) {
                cooldownMs = 1000L;
            }
        }
        plugin.alertManager.setAlertDelay(cooldownMs);

        plugin.setupWizard = new SetupWizard(plugin);

        plugin.maxPPS = plugin.getConfig().getLong("max-pps", 500);
        if (plugin.antiBotShield != null) plugin.antiBotShield.setMaxPPS((int) plugin.maxPPS);

        MessageUtil.resetCache();

        for (Player online : Bukkit.getOnlinePlayers()) {
            if (online.hasPermission("kryonac.staff") || online.hasPermission("kryonac.admin")) {
                plugin.alertManager.getAlertsEnabled().add(online.getUniqueId());
            }
        }

        plugin.eventHub = new EventHub(plugin);
        plugin.getServer().getPluginManager().registerEvents(plugin.eventHub, plugin);
        if (plugin.isPacketEventsAvailable() && plugin.transactionPingService != null) {
            PacketEvents.getAPI().getEventManager().registerListener(plugin.transactionPingService);
            plugin.getServer().getPluginManager().registerEvents(plugin.transactionPingService, plugin);
            plugin.transactionPingService.start();
            plugin.getLogger().info("[KryonAC] Transaction ping service started");
        }
        if (plugin.isPacketEventsAvailable() && plugin.packetInputTracker != null) {
            PacketEvents.getAPI().getEventManager().registerListener(plugin.packetInputTracker);
            plugin.getServer().getPluginManager().registerEvents(plugin.packetInputTracker, plugin);
            plugin.getLogger().info("[KryonAC] Packet input tracker started (WASD + ground + attack packets)");
            plugin.getLogger().info("[KryonAC] Detection mode: PacketEvents primary, Bukkit fallback");
        }
        // Register protections
        if (!plugin.antiTamperManager.isBricked()) {
            plugin.checkRegistry.registerProtections();
        } else {
            plugin.getLogger().severe("[KryonAC] Skipping check registration (bricked).");
        }

        // ── Startup diagnostic summary ──
        boolean safeMode = plugin.getTroubleshootEngine() != null && plugin.getTroubleshootEngine().isSafeMode();
        plugin.getLogger().info("=== KryonAC Startup Status ===");
        plugin.getLogger().info("  SAFE MODE: " + (safeMode ? "ON (checks DISABLED!)" : "OFF"));
        plugin.getLogger().info("  Checks registered: " + plugin.getRegisteredChecks().size());
        plugin.getLogger().info("  PacketEvents: " + (plugin.isPacketEventsAvailable() ? "AVAILABLE" : "NOT AVAILABLE (Bukkit-only)"));
        plugin.getLogger().info("  debug-level: " + plugin.getConfig().getInt("debug-level", 1));
        plugin.getLogger().info("  staff-notifications: " + plugin.getConfig().getBoolean("staff-notifications", true));
        plugin.getLogger().info("  rewind: " + (plugin.rewindService != null && plugin.rewindService.isEnabled() ? "ON (VL≥" + plugin.rewindService.getVlThreshold() + ")" : "OFF"));
        org.bukkit.configuration.ConfigurationSection detectionSection = plugin.getConfig().getConfigurationSection("detection");
        plugin.getLogger().info("  detection keys in config: " + (detectionSection != null ? detectionSection.getKeys(false).size() : 0));
        if (plugin.replayManager != null) plugin.replayManager.startRecording();
        if (plugin.fullPlayManager != null) {
            plugin.getServer().getPluginManager().registerEvents(plugin.fullPlayManager, plugin);
            plugin.fullPlayManager.start();
            plugin.fullPlayWebServer = new FullPlayWebServer(plugin, plugin.fullPlayManager);
            plugin.fullPlayWebServer.start();
        }
        registerCommands();
    }

    private boolean checkTosAccepted() {
        File tosFile = new File(plugin.getDataFolder(), "tos.yml");
        if (!tosFile.exists()) {
            plugin.saveResource("tos.yml", false);
        }
        org.bukkit.configuration.file.YamlConfiguration tosConfig = org.bukkit.configuration.file.YamlConfiguration.loadConfiguration(tosFile);
        return tosConfig.getBoolean("terms-of-service-accepted?", false);
    }

    public void cacheFilteredWords() {
        plugin.configService.cacheFilteredWords();
    }

    public void registerCommands() {
        plugin.networkCommands = new NetworkCommands(plugin, plugin.configService.getLanguageManager());
        CommandManager commandManager = new CommandManager(plugin, plugin.configService.getLanguageManager(), plugin.setupWizard);
        String[] allCommands = { "kryonac", "alerts", "verbose", "alertsdelay", "allownoalerts", "allowalerts", "aclogs", "kryonacspl", "testkb", "report", "spectate", "debug", "staffmode", "ping", "entity", "maxpps", "acstatus", "languageset", "applylang" };
        for (String cmd : allCommands) {
            if (plugin.getCommand(cmd) != null) {
                plugin.getCommand(cmd).setExecutor(commandManager);
                plugin.getCommand(cmd).setTabCompleter(commandManager);
            } else plugin.getLogger().warning("Command /" + cmd + " not registered in plugin.yml!");
        }

        if (plugin.getCommand("dupeip") != null) plugin.getCommand("dupeip").setExecutor(new DupeIPCommand(plugin));
        else plugin.getLogger().warning("Command /dupeip not registered in plugin.yml!");
        if (plugin.getCommand("deviceban") != null) plugin.getCommand("deviceban").setExecutor(new DeviceBanCommand(plugin));
        else plugin.getLogger().warning("Command /deviceban not registered in plugin.yml!");

        if (plugin.getCommand("achallucination") != null) plugin.getCommand("achallucination").setExecutor(new AchallCommand(plugin));
        else plugin.getLogger().warning("Command /achallucination not registered in plugin.yml!");
        if (plugin.getCommand("receivepackets") != null) plugin.getCommand("receivepackets").setExecutor(plugin.receivePacketsCmd);
        else plugin.getLogger().warning("Command /receivepackets not registered in plugin.yml!");
    }
    public void reload() {
        plugin.reloadConfig();
        cacheFilteredWords();
        initializeManagers();
        MessageUtil.resetCache();
        plugin.getLogger().info(plugin.configService.getLanguageManager().getMessage("plugin.reloaded"));
    }
}
