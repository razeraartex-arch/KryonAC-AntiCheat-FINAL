package com.kryonac.kryonAC.utils;

import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.plugin.java.JavaPlugin;

import java.awt.Color;
import java.io.File;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.TimeZone;

public class DiscordWebhook {

    private final JavaPlugin plugin;
    private boolean enabled;
    private String webhookUrl;
    private String botName;
    private String botAvatar;
    private boolean notifyFlag;
    private boolean notifyKick;
    private boolean notifyBan;
    private boolean notifyStaffActions;
    private String flagColorHex;
    private String flagTierAColorHex;
    private String flagTierBColorHex;
    private String flagTierCColorHex;
    private String kickColorHex;
    private String banColorHex;
    private String mentionBan;
    private String mentionFlag;

    public DiscordWebhook(JavaPlugin plugin) {
        this.plugin = plugin;
        loadConfig();
    }

    public void loadConfig() {
        File file = new File(plugin.getDataFolder(), "discord.yml");
        if (!file.exists()) {
            plugin.saveResource("discord.yml", false);
        }
        YamlConfiguration config = YamlConfiguration.loadConfiguration(file);

        this.enabled = config.getBoolean("discord.enabled", false);
        this.webhookUrl = config.getString("discord.webhook-url", "");
        this.botName = config.getString("discord.bot-name", "KryonAC Bot");
        this.botAvatar = config.getString("discord.bot-avatar", "");
        this.notifyFlag = config.getBoolean("discord.notifications.flag", true);
        this.notifyKick = config.getBoolean("discord.notifications.kick", true);
        this.notifyBan = config.getBoolean("discord.notifications.ban", true);
        this.notifyStaffActions = config.getBoolean("discord.notifications.staff-actions", true);
        this.flagColorHex = config.getString("discord.colors.flag", "FFA500");
        this.flagTierAColorHex = config.getString("discord.colors.flag-tier.a", "FF4444");
        this.flagTierBColorHex = config.getString("discord.colors.flag-tier.b", "FFA500");
        this.flagTierCColorHex = config.getString("discord.colors.flag-tier.c", "808080");
        this.kickColorHex = config.getString("discord.colors.kick", "FF0000");
        this.banColorHex = config.getString("discord.colors.ban", "8B0000");
        this.mentionBan = config.getString("discord.mentions.ban", "@here");
        this.mentionFlag = config.getString("discord.mentions.flag", "");
    }

    public void reload() {
        loadConfig();
    }

    public boolean isEnabled() {
        return enabled && webhookUrl != null && !webhookUrl.isEmpty() && !webhookUrl.contains("YOUR_WEBHOOK");
    }

    public void sendAlert(String playerName, String checkName, String type, String info, double vl, int amount, String world) {
        if (!isEnabled() || !notifyFlag) return;

        String colorHex = switch (type == null ? "" : type.toUpperCase()) {
            case "A" -> flagTierAColorHex;
            case "B" -> flagTierBColorHex;
            case "C" -> flagTierCColorHex;
            default -> flagColorHex;
        };
        String mention = mentionFlag;
        String title = "Flag: " + checkName;
        String description = "**" + playerName + "** flagged " + checkName;

        sendEmbed(title, description, colorHex, playerName, checkName, type, info, vl, amount, world, mention);
    }

    public void sendPunishment(String playerName, String action, String reason, String checkName) {
        if (!isEnabled()) return;
        if (action.equalsIgnoreCase("kick") && !notifyKick) return;
        if (action.equalsIgnoreCase("ban") && !notifyBan) return;
        if (action.equalsIgnoreCase("warn") && !notifyStaffActions) return;

        String colorHex = action.equalsIgnoreCase("ban") ? banColorHex : kickColorHex;
        String mention = action.equalsIgnoreCase("ban") ? mentionBan : "";
        String title = action.substring(0, 1).toUpperCase() + action.substring(1) + ": " + playerName;
        String description = "**" + playerName + "** was " + action + "ed";

        sendEmbed(title, description, colorHex, playerName, checkName, action, reason, 0, 0, "", mention);
    }

    private void sendEmbed(String title, String description, String colorHex,
                           String playerName, String checkName, String type,
                           String info, double vl, int amount, String world,
                           String mention) {
        try {
            int color;
            try {
                color = Integer.parseInt(colorHex.replace("#", ""), 16);
            } catch (NumberFormatException e) {
                color = 0xFFA500;
            }
            SimpleDateFormat sdf = new SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss.SSS'Z'");
            sdf.setTimeZone(TimeZone.getTimeZone("UTC"));
            String timestamp = sdf.format(new Date());

            String avatarField = "";
            if (botAvatar != null && !botAvatar.isEmpty() && !botAvatar.contains("example.com")) {
                avatarField = "\"avatar_url\": \"" + escapeJson(botAvatar) + "\",";
            }

            String mentionText = "";
            if (mention != null && !mention.isEmpty()) {
                mentionText = escapeJson(mention);
            }

            String json = "{" + avatarField + "\"username\": \"" + escapeJson(botName) + "\",\"content\": \"" + escapeJson(mentionText) + "\",\"embeds\": [{" +
                    "\"title\": \"" + escapeJson(title) + "\"," +
                    "\"description\": \"" + escapeJson(description) + "\"," +
                    "\"color\": " + color + "," +
                    "\"fields\": [" +
                    "{\"name\": \"Player\",\"value\": \"" + escapeJson(playerName) + "\",\"inline\": true}," +
                    "{\"name\": \"Check\",\"value\": \"" + escapeJson(checkName) + "\",\"inline\": true}," +
                    "{\"name\": \"Severity\",\"value\": \"" + escapeJson(type) + "\",\"inline\": true}," +
                    "{\"name\": \"World\",\"value\": \"" + escapeJson(world.isEmpty() ? "N/A" : world) + "\",\"inline\": true}," +
                    "{\"name\": \"VL\",\"value\": \"" + (int) vl + "\",\"inline\": true}," +
                    "{\"name\": \"Info\",\"value\": \"" + escapeJson(info) + "\",\"inline\": false}" +
                    "]," +
                    "\"footer\": {\"text\": \"KryonAC AntiCheat\"}," +
                    "\"timestamp\": \"" + timestamp + "\"" +
                    "}]}";

            byte[] payload = json.getBytes(StandardCharsets.UTF_8);

            plugin.getServer().getScheduler().runTaskAsynchronously(plugin, () -> {
                try {
                    HttpURLConnection conn = (HttpURLConnection) URI.create(webhookUrl).toURL().openConnection();
                    conn.setRequestMethod("POST");
                    conn.setRequestProperty("Content-Type", "application/json");
                    conn.setRequestProperty("User-Agent", "KryonAC");
                    conn.setDoOutput(true);
                    conn.setConnectTimeout(5000);
                    conn.setReadTimeout(5000);

                    try (OutputStream os = conn.getOutputStream()) {
                        os.write(payload);
                        os.flush();
                    }

                    int responseCode = conn.getResponseCode();
                    if (responseCode != 204) {
                        plugin.getLogger().warning("[KryonAC] Discord webhook returned " + responseCode);
                    }
                    conn.disconnect();
                } catch (Exception e) {
                    plugin.getLogger().warning("[KryonAC] Discord webhook error: " + e.getMessage());
                }
            });
        } catch (Exception e) {
            plugin.getLogger().warning("[KryonAC] Discord webhook build error: " + e.getMessage());
        }
    }

    private String escapeJson(String s) {
        if (s == null) return "";
        return s.replace("\\", "\\\\")
                .replace("\"", "\\\"")
                .replace("\n", "\\n")
                .replace("\r", "\\r")
                .replace("\t", "\\t");
    }
}
