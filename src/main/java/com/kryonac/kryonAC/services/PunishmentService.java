package com.kryonac.kryonAC.services;

import com.kryonac.kryonAC.KryonAC;
import com.kryonac.kryonAC.managers.AlertManager;
import com.kryonac.kryonAC.utils.DiscordWebhook;
import com.kryonac.kryonAC.utils.MessageUtil;
import org.bukkit.BanList;
import org.bukkit.Bukkit;
import org.bukkit.OfflinePlayer;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.file.FileConfiguration;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.entity.Player;

import java.io.File;
import java.util.Collections;
import java.util.Date;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

public class PunishmentService {

    private final KryonAC plugin;
    private AlertManager alertManager;
    private final DiscordWebhook discord;

    private FileConfiguration punishmentsConfig;
    private int warnThreshold;
    private String warnMessage;
    private int kickThreshold;
    private String kickMessage;
    private int banThreshold;
    private String banMessage;
    private String banDuration;
    private int decayMinutes;
    private int decayAmount;
    private boolean autoPunishEnabled;
    private int vlRateThreshold;
    private long vlRateWindowMs;
    private String blatantDuration;
    private String blatantMessage;

    // Deduplication
    private final Map<UUID, Integer> globalPunishmentLevel = new ConcurrentHashMap<>();
    private final Map<String, Boolean> specificPunishmentFired = new ConcurrentHashMap<>();

    // Rate-based auto-ban: track VL at window start per player
    private final Map<UUID, double[]> vlWindow = new ConcurrentHashMap<>(); // [windowStartMs, vlAtWindowStart]

    public PunishmentService(KryonAC plugin) {
        this.plugin = plugin;
        this.alertManager = plugin.getAlertManager();
        this.discord = new DiscordWebhook(plugin);
        loadConfig();
    }

    private AlertManager am() {
        if (alertManager == null) {
            alertManager = plugin.getAlertManager();
        }
        return alertManager;
    }

    public void loadConfig() {
        ConfigService cfg = plugin.getConfigService();
        File punFile = new File(plugin.getDataFolder(), "punishments.yml");

        this.warnThreshold = cfg.getThresholdInt("punishments", "warn-threshold",
            punFile.exists() ? YamlConfiguration.loadConfiguration(punFile).getInt("punishments.warn-threshold", 30) : 30);
        this.warnMessage = cfg.getThresholdString("punishments", "warn-message",
            punFile.exists() ? YamlConfiguration.loadConfiguration(punFile).getString("punishments.warn-message", "§e[AC] Suspicious activity! Next violation = kick!") : "§e[AC] Suspicious activity! Next violation = kick!");
        this.kickThreshold = cfg.getThresholdInt("punishments", "kick-threshold",
            punFile.exists() ? YamlConfiguration.loadConfiguration(punFile).getInt("punishments.kick-threshold", 70) : 70);
        this.kickMessage = cfg.getThresholdString("punishments", "kick-message",
            punFile.exists() ? YamlConfiguration.loadConfiguration(punFile).getString("punishments.kick-message", "§cYou have been kicked for suspicious activity.") : "§cYou have been kicked for suspicious activity.");
        this.banThreshold = cfg.getThresholdInt("punishments", "ban-threshold",
            punFile.exists() ? YamlConfiguration.loadConfiguration(punFile).getInt("punishments.ban-threshold", 150) : 150);
        this.banMessage = cfg.getThresholdString("punishments", "ban-message",
            punFile.exists() ? YamlConfiguration.loadConfiguration(punFile).getString("punishments.ban-message", "§cYou have been banned! Appeal at discord.gg/example") : "§cYou have been banned! Appeal at discord.gg/example");
        this.banDuration = cfg.getThresholdString("punishments", "ban-duration",
            punFile.exists() ? YamlConfiguration.loadConfiguration(punFile).getString("punishments.ban-duration", "permanent") : "permanent");
        this.decayMinutes = cfg.getThresholdInt("punishments", "score-decay-minutes",
            punFile.exists() ? YamlConfiguration.loadConfiguration(punFile).getInt("punishments.score-decay-minutes", 5) : 5);
        this.decayAmount = cfg.getThresholdInt("punishments", "decay-amount",
            punFile.exists() ? YamlConfiguration.loadConfiguration(punFile).getInt("punishments.decay-amount", 2) : 2);
        this.autoPunishEnabled = plugin.getConfig().getBoolean("auto-punish.enabled", true);
        this.vlRateThreshold = plugin.getConfig().getInt("auto-punish.vl-rate-threshold", 25);
        this.vlRateWindowMs = plugin.getConfig().getLong("auto-punish.vl-rate-window-ms", 3000L);
        this.blatantDuration = plugin.getConfig().getString("auto-punish.blatant-duration", "30d");
        this.blatantMessage = plugin.getConfig().getString("auto-punish.blatant-message",
            "§cYou have been banned for cheating (blatant). Appeal at discord.gg/example");

        this.punishmentsConfig = cfg.getDetectionConfig();
    }

    public void checkAndPunish(Player player, String checkName) {
        UUID uuid = player.getUniqueId();

        // --- Per-check specific-punishments (deduplicated) ---
        Map<String, Object> specific = punishmentsConfig.getConfigurationSection("punishments.specific-punishments") != null
                ? punishmentsConfig.getConfigurationSection("punishments.specific-punishments").getValues(false)
                : Collections.emptyMap();

        Object raw = specific.get(checkName.toLowerCase());
        if (raw instanceof Map) {
            @SuppressWarnings("unchecked")
            Map<String, Object> checkConfig = (Map<String, Object>) raw;
            String action = checkConfig.get("action") instanceof String ? (String) checkConfig.get("action") : null;
            Object thr = checkConfig.get("threshold");
            int threshold = thr instanceof Number ? ((Number) thr).intValue() : 3;
            int checkViolations = am().getViolationCount(uuid, checkName);
            String specificKey = uuid + ":" + checkName.toLowerCase();
            if (checkViolations >= threshold && action != null && !specificPunishmentFired.containsKey(specificKey)) {
                specificPunishmentFired.put(specificKey, true);
                executeAction(player, action, checkName);
                return;
            }
        }

        // --- Auto-ban blatant: rate-based detection ---
        // If VL rises too fast → cheater. If it rises slowly → probably lag/ping.
        int currentLevel = globalPunishmentLevel.getOrDefault(uuid, 0);
        if (autoPunishEnabled && currentLevel < 4) {
            double currentVL = am().getTotalScore(uuid);
            double[] window = vlWindow.get(uuid);
            long now = System.currentTimeMillis();

            if (window == null || (now - window[0]) > vlRateWindowMs) {
                // Start new window: record current VL and timestamp
                vlWindow.put(uuid, new double[]{now, currentVL});
            } else {
                // Inside window: check how much VL was gained
                double vlGained = currentVL - window[1];
                if (vlGained >= vlRateThreshold) {
                    globalPunishmentLevel.put(uuid, 4);
                    executeBlatantBan(player);
                    return;
                }
            }
        }

        // --- Global threshold (deduplicated) ---
        int totalAlerts = am().getTotalAlerts(uuid);

        if (totalAlerts >= banThreshold && currentLevel < 3) {
            globalPunishmentLevel.put(uuid, 3);
            executeAction(player, "ban", "global threshold");
        } else if (totalAlerts >= kickThreshold && currentLevel < 2) {
            globalPunishmentLevel.put(uuid, 2);
            executeAction(player, "kick", "global threshold");
        } else if (totalAlerts >= warnThreshold && currentLevel < 1) {
            globalPunishmentLevel.put(uuid, 1);
            executeAction(player, "warn", "global threshold");
        }
    }

    /**
     * Bans a player for blatant cheating at once, for evidence that needs no rate to confirm it (a bait that was hit).
     * Honours {@code auto-punish.enabled} and uses {@code auto-punish.blatant-duration}. Call it on the main thread.
     *
     * @return whether the player was banned
     */
    public boolean banBlatant(Player player) {
        if (!autoPunishEnabled || player == null || !player.isOnline()) return false;
        if (globalPunishmentLevel.getOrDefault(player.getUniqueId(), 0) >= 4) return false;
        globalPunishmentLevel.put(player.getUniqueId(), 4);
        executeBlatantBan(player);
        return true;
    }

    private void executeBlatantBan(Player player) {
        discord.sendPunishment(player.getName(), "ban", "Cheating Blatant (auto)", "blatant");
        long millis = parseDuration(blatantDuration);
        String reasonMsg = blatantMessage.replace("{player}", player.getName());
        if (millis > 0) {
            Bukkit.getBanList(BanList.Type.NAME).addBan(player.getName(),
                    MessageUtil.translateHexColorCodes(reasonMsg),
                    new Date(System.currentTimeMillis() + millis), "KryonAC");
        } else {
            Bukkit.getBanList(BanList.Type.NAME).addBan(player.getName(),
                    MessageUtil.translateHexColorCodes(reasonMsg), (Date) null, "KryonAC");
        }
        player.kickPlayer(MessageUtil.translateHexColorCodes(reasonMsg));
    }

    private void executeAction(Player player, String action, String reason) {
        discord.sendPunishment(player.getName(), action, action + " — " + reason, reason);
        String prefix = plugin.getConfigService().getLanguageManager().getMessage("security.prefix");

        switch (action.toLowerCase()) {
            case "warn" -> {
                String msg = warnMessage
                        .replace("{player}", player.getName())
                        .replace("{check}", reason)
                        .replace("{score}", String.valueOf(am().getTotalAlerts(player.getUniqueId())));
                player.sendMessage(MessageUtil.translateHexColorCodes(prefix + msg));
            }
            case "kick" -> {
                String msg = kickMessage
                        .replace("{player}", player.getName())
                        .replace("{check}", reason)
                        .replace("{score}", String.valueOf(am().getTotalAlerts(player.getUniqueId())));
                player.kickPlayer(MessageUtil.translateHexColorCodes(msg));
            }
            case "ban" -> {
                String duration = banDuration;
                String reasonMsg = banMessage
                        .replace("{player}", player.getName())
                        .replace("{check}", reason)
                        .replace("{score}", String.valueOf(am().getTotalAlerts(player.getUniqueId())));

                long millis = duration.equalsIgnoreCase("permanent") ? -1L : parseDuration(duration);
                if (millis > 0) {
                    Bukkit.getBanList(BanList.Type.NAME).addBan(player.getName(), MessageUtil.translateHexColorCodes(reasonMsg), new Date(System.currentTimeMillis() + millis), "KryonAC");
                } else {
                    // Unparseable or permanent duration: ban permanently rather than an instant (0ms) ban
                    Bukkit.getBanList(BanList.Type.NAME).addBan(player.getName(), MessageUtil.translateHexColorCodes(reasonMsg), (Date) null, "KryonAC");
                }
                player.kickPlayer(MessageUtil.translateHexColorCodes(reasonMsg));
            }
        }
    }

    /**
     * Parses durations like "30s", "5m", "2h", "30d".
     * Returns -1 when the format is not recognized, so callers can treat it as permanent.
     */
    private long parseDuration(String duration) {
        duration = duration.toLowerCase().trim();
        if (duration.length() < 2) return -1;
        long multiplier;
        switch (duration.charAt(duration.length() - 1)) {
            case 's' -> multiplier = 1000L;
            case 'm' -> multiplier = 60000L;
            case 'h' -> multiplier = 3600000L;
            case 'd' -> multiplier = 86400000L;
            default -> { return -1; }
        }
        try {
            return Long.parseLong(duration.substring(0, duration.length() - 1)) * multiplier;
        } catch (NumberFormatException e) {
            return -1;
        }
    }

    public void reload() {
        loadConfig();
    }

    public void reloadDiscord() {
        discord.reload();
    }

    public void clearPlayer(UUID uuid) {
        globalPunishmentLevel.remove(uuid);
        vlWindow.remove(uuid);
        specificPunishmentFired.entrySet().removeIf(e -> e.getKey().startsWith(uuid.toString()));
    }
}
