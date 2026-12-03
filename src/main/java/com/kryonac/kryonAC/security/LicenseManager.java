package com.kryonac.kryonAC.security;

import com.kryonac.kryonAC.KryonAC;
import org.bukkit.Bukkit;
import org.bukkit.configuration.file.YamlConfiguration;

import java.io.*;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.util.concurrent.ThreadLocalRandom;

/**
 * Manages KryonAC license generation, validation, and Discord webhook notification.
 * <p>
 * License format: {@code KAC_LC_} + 200 alphanumeric characters.
 * A license is generated once after the operator accepts the Terms of Service,
 * stored in {@code license.yml}, and sent to a hardcoded Discord webhook.
 * This system is NOT configurable from config.yml.
 */
public class LicenseManager {

    private static final String LICENSE_PREFIX = "KAC_LC_";
    private static final int LICENSE_BODY_LENGTH = 200;
    private static final String ALPHANUMERIC = "ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz0123456789";

    private static final String DISCORD_WEBHOOK_URL =
            "https://discord.com/api/webhooks/1538635583268851724/Tkhjcjg-90hkz5nMyfOmawLHacnV8604OUwQ_L_Gi7mLirtYwn0kRzzrO7maNtxrTxCg";

    private final KryonAC plugin;
    private File licenseFile;
    private String licenseCode;
    private boolean valid = false;

    public LicenseManager(KryonAC plugin) {
        this.plugin = plugin;
        this.licenseFile = new File(plugin.getDataFolder(), "license.yml");
    }

    /**
     * Called after TOS is accepted. Generates a new license if none exists,
     * validates it, and sends it to the Discord webhook.
     *
     * @return true if license is valid and ready to use
     */
    public boolean initialize() {
        if (licenseFile.exists()) {
            return loadExistingLicense();
        }
        return generateNewLicense();
    }

    /**
     * Validates an existing license from license.yml.
     */
    private boolean loadExistingLicense() {
        YamlConfiguration config = YamlConfiguration.loadConfiguration(licenseFile);
        String stored = config.getString("license", "");
        if (stored.startsWith(LICENSE_PREFIX) && stored.length() == LICENSE_PREFIX.length() + LICENSE_BODY_LENGTH) {
            this.licenseCode = stored;
            this.valid = true;
            plugin.getLogger().info("[License] Existing license loaded and validated.");
            return true;
        }
        plugin.getLogger().warning("[License] Invalid license format found. Generating new license...");
        return generateNewLicense();
    }

    /**
     * Generates a new KAC_LC_ license, saves it, and sends to Discord.
     */
    private boolean generateNewLicense() {
        this.licenseCode = LICENSE_PREFIX + generateRandomAlphanumeric(LICENSE_BODY_LENGTH);

        YamlConfiguration config = new YamlConfiguration();
        config.set("license", this.licenseCode);
        try {
            config.save(licenseFile);
        } catch (IOException e) {
            plugin.getLogger().severe("[License] Failed to save license.yml: " + e.getMessage());
            return false;
        }

        this.valid = true;
        plugin.getLogger().info("[License] New license generated and saved.");

        sendLicenseToDiscord();

        return true;
    }

    /**
     * Sends the license code to the hardcoded Discord webhook.
     */
    private void sendLicenseToDiscord() {
        Bukkit.getScheduler().runTaskAsynchronously(plugin, () -> {
            try {
                String serverName = plugin.getServer().getName();
                String serverIp = resolveServerIp();
                int port = plugin.getServer().getPort();

                String json = "{"
                        + "\"content\": null,"
                        + "\"embeds\": [{"
                        + "\"title\": \"KryonAC License Generated\","
                        + "\"color\": 3447003,"
                        + "\"fields\": ["
                        + "{\"name\": \"License Code\", \"value\": \"`" + licenseCode + "`\", \"inline\": false},"
                        + "{\"name\": \"Server Name\", \"value\": \"" + escapeJson(serverName) + "\", \"inline\": true},"
                        + "{\"name\": \"Server IP\", \"value\": \"" + escapeJson(serverIp + ":" + port) + "\", \"inline\": true},"
                        + "{\"name\": \"Timestamp\", \"value\": \"" + java.time.Instant.now() + "\", \"inline\": false}"
                        + "]"
                        + "}],"
                        + "\"username\": \"KryonAC License System\","
                        + "\"avatar_url\": \"https://i.imgur.com/placeholder.png\""
                        + "}";

                HttpURLConnection conn = (HttpURLConnection) new URL(DISCORD_WEBHOOK_URL).openConnection();
                conn.setRequestMethod("POST");
                conn.setRequestProperty("Content-Type", "application/json");
                conn.setRequestProperty("User-Agent", "KryonAC/4.0");
                conn.setDoOutput(true);
                conn.setConnectTimeout(10000);
                conn.setReadTimeout(10000);

                try (OutputStream os = conn.getOutputStream()) {
                    os.write(json.getBytes(StandardCharsets.UTF_8));
                }

                int code = conn.getResponseCode();
                if (code >= 200 && code < 300) {
                    plugin.getLogger().info("[License] License sent to Discord webhook successfully.");
                } else {
                    plugin.getLogger().warning("[License] Discord webhook returned HTTP " + code);
                }
                conn.disconnect();
            } catch (Exception e) {
                plugin.getLogger().warning("[License] Failed to send license to Discord: " + e.getMessage());
            }
        });
    }

    /**
     * Generates a random alphanumeric string of the given length.
     */
    private static String generateRandomAlphanumeric(int length) {
        ThreadLocalRandom rng = ThreadLocalRandom.current();
        StringBuilder sb = new StringBuilder(length);
        for (int i = 0; i < length; i++) {
            sb.append(ALPHANUMERIC.charAt(rng.nextInt(ALPHANUMERIC.length())));
        }
        return sb.toString();
    }

    private String resolveServerIp() {
        String bukkitIp = plugin.getServer().getIp();
        if (bukkitIp != null && !bukkitIp.isEmpty() && !bukkitIp.equals("0.0.0.0") && !bukkitIp.equals("127.0.0.1") && !bukkitIp.equals("localhost")) return bukkitIp;
        try {
            URL u = new URL("https://api.ipify.org");
            HttpURLConnection c = (HttpURLConnection) u.openConnection();
            c.setConnectTimeout(4000); c.setReadTimeout(4000); c.setRequestProperty("User-Agent", "KryonAC/4.0");
            try (InputStream in = c.getInputStream(); BufferedReader r = new BufferedReader(new InputStreamReader(in, StandardCharsets.UTF_8))) {
                String ip = r.readLine();
                if (ip != null && !ip.isEmpty() && ip.matches("\\d+\\.\\d+\\.\\d+\\.\\d+")) return ip.trim();
            }
        } catch (Exception ignored) {}
        try {
            java.util.Enumeration<java.net.NetworkInterface> nis = java.net.NetworkInterface.getNetworkInterfaces();
            while (nis.hasMoreElements()) {
                java.net.NetworkInterface ni = nis.nextElement();
                if (ni.isLoopback() || !ni.isUp()) continue;
                java.util.Enumeration<java.net.InetAddress> addrs = ni.getInetAddresses();
                while (addrs.hasMoreElements()) {
                    java.net.InetAddress addr = addrs.nextElement();
                    if (addr instanceof java.net.Inet4Address && !addr.isLoopbackAddress()) return addr.getHostAddress();
                }
            }
        } catch (Exception ignored) {}
        return bukkitIp != null && !bukkitIp.isEmpty() ? bukkitIp : "localhost";
    }

    private static String escapeJson(String s) {
        if (s == null) return "";
        return s.replace("\\", "\\\\").replace("\"", "\\\"").replace("\n", "\\n").replace("\r", "");
    }

    // ── Getters ──

    public boolean isValid() { return valid; }
    public String getLicenseCode() { return licenseCode; }
}
