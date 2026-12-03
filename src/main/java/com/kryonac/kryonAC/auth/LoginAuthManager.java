package com.kryonac.kryonAC.auth;

import com.kryonac.kryonAC.KryonAC;
import org.bukkit.Bukkit;
import org.bukkit.configuration.file.FileConfiguration;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.entity.Player;

import java.io.File;
import java.io.IOException;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

public class LoginAuthManager {

    private final KryonAC plugin;
    private final File authFile;
    private FileConfiguration authConfig;
    private final Map<UUID, AuthSession> sessions = new ConcurrentHashMap<>();
    private final Map<UUID, Integer> failedAttempts = new ConcurrentHashMap<>();
    private final Map<UUID, Long> banExpiry = new ConcurrentHashMap<>();

    private static final int MAX_ATTEMPTS = 3;
    private static final int BAN_MIN_MINUTES = 10;
    private static final int BAN_MAX_MINUTES = 30;

    public LoginAuthManager(KryonAC plugin) {
        this.plugin = plugin;
        this.authFile = new File(plugin.getDataFolder(), "logins-pass-pin-staffs.yml");
        loadAuthFile();
    }

    private void loadAuthFile() {
        if (!authFile.exists()) {
            try {
                authFile.getParentFile().mkdirs();
                authFile.createNewFile();
            } catch (IOException e) {
                plugin.getLogger().warning("[KryonAC-Auth] Could not create auth file: " + e.getMessage());
            }
        }
        this.authConfig = YamlConfiguration.loadConfiguration(authFile);

        // Fix legacy plain-text passwords: if password-hash is not a valid 64-char hex, re-hash it
        if (authConfig.getConfigurationSection("staff") != null) {
            boolean changed = false;
            for (String key : authConfig.getConfigurationSection("staff").getKeys(false)) {
                String hash = authConfig.getString("staff." + key + ".password-hash", "");
                if (!hash.isEmpty() && !hash.matches("[0-9a-f]{64}")) {
                    plugin.getLogger().info("[KryonAC-Auth] Re-hashing legacy plain-text password for staff entry: " + key);
                    authConfig.set("staff." + key + ".password-hash", hashPassword(hash));
                    changed = true;
                }
            }
            if (changed) saveAuthFile();
        }
    }

    static String hashPassword(String password) {
        try {
            java.security.MessageDigest md = java.security.MessageDigest.getInstance("SHA-256");
            byte[] hash = md.digest(password.getBytes(java.nio.charset.StandardCharsets.UTF_8));
            StringBuilder hex = new StringBuilder();
            for (byte b : hash) hex.append(String.format("%02x", b));
            return hex.toString();
        } catch (Exception e) {
            throw new RuntimeException("[KryonAC-Auth] SHA-256 unavailable", e);
        }
    }

    public void saveAuthFile() {
        try {
            authConfig.save(authFile);
        } catch (IOException e) {
            plugin.getLogger().warning("[KryonAC-Auth] Could not save auth file: " + e.getMessage());
        }
    }

    public enum LoginResult {
        SUCCESS,
        WRONG_PASSWORD,
        WRONG_PIN,
        NOT_FOUND,
        ALREADY_AUTHENTICATED,
        BANNED
    }

    public LoginResult login(Player player, String username, String password, String pin) {
        UUID uuid = player.getUniqueId();

        if (sessions.containsKey(uuid)) {
            return LoginResult.ALREADY_AUTHENTICATED;
        }

        if (banExpiry.containsKey(uuid)) {
            if (System.currentTimeMillis() < banExpiry.get(uuid)) {
                return LoginResult.BANNED;
            } else {
                banExpiry.remove(uuid);
            }
        }

        String staffUUID = null;
        String storedUsername = null;
        String storedHash = null;
        String storedPin = null;

        if (authConfig.getConfigurationSection("staff") != null) {
            for (String key : authConfig.getConfigurationSection("staff").getKeys(false)) {
                String uName = authConfig.getString("staff." + key + ".username", "");
                if (uName.equalsIgnoreCase(username)) {
                    staffUUID = key;
                    storedUsername = uName;
                    storedHash = authConfig.getString("staff." + key + ".password-hash", "");
                    storedPin = authConfig.getString("staff." + key + ".pin", "");
                    break;
                }
            }
        }

        if (staffUUID == null) {
            plugin.getLogger().info("[KryonAC-Auth] Login attempt for '" + username + "' by " + player.getName() + " - NOT_FOUND (no matching staff entry)");
            return LoginResult.NOT_FOUND;
        }

        String inputHash = hashPassword(password);
        if (!inputHash.equals(storedHash)) {
            plugin.getLogger().info("[KryonAC-Auth] Login attempt for '" + username + "' by " + player.getName() + " - WRONG_PASSWORD (hash mismatch, stored=" + storedHash + ", input=" + inputHash + ")");
            handleFailedAttempt(player);
            return LoginResult.WRONG_PASSWORD;
        }

        if (!pin.equals(storedPin)) {
            plugin.getLogger().info("[KryonAC-Auth] Login attempt for '" + username + "' by " + player.getName() + " - WRONG_PIN");
            handleFailedAttempt(player);
            return LoginResult.WRONG_PIN;
        }

        failedAttempts.remove(uuid);
        String ip = (player.getAddress() != null && player.getAddress().getAddress() != null)
                ? player.getAddress().getAddress().getHostAddress() : "127.0.0.1";
        sessions.put(uuid, new AuthSession(uuid, ip, System.currentTimeMillis()));
        plugin.getLogger().info("[KryonAC-Auth] Login SUCCESS for '" + username + "' by " + player.getName());
        return LoginResult.SUCCESS;
    }

    private void handleFailedAttempt(Player player) {
        UUID uuid = player.getUniqueId();
        int attempts = failedAttempts.getOrDefault(uuid, 0) + 1;
        failedAttempts.put(uuid, attempts);

        if (attempts >= MAX_ATTEMPTS) {
            int banMinutes = BAN_MIN_MINUTES + (int) (Math.random() * (BAN_MAX_MINUTES - BAN_MIN_MINUTES + 1));
            long expiry = System.currentTimeMillis() + (banMinutes * 60_000L);
            banExpiry.put(uuid, expiry);
            failedAttempts.remove(uuid);

            String reason = "§cToo many failed login attempts. Banned for " + banMinutes + " minutes.";
            Bukkit.getScheduler().runTask(plugin, () -> {
                player.kickPlayer(reason);
            });

            plugin.getAlertManager().sendDiscordPunishment(player.getName(), "ban",
                    "Auth: too many failed login attempts (" + MAX_ATTEMPTS + " strikes) - " + banMinutes + "min ban", "AuthSystem");

            String alertMsg = "§c[KryonAC-Auth] §f" + player.getName()
                    + " §cbanned for §f" + banMinutes + "m §c(auth failed x" + MAX_ATTEMPTS + ")";
            for (Player online : Bukkit.getOnlinePlayers()) {
                if (online.hasPermission("kryonac.admin") || online.hasPermission("kryonac.alerts")) {
                    online.sendMessage(alertMsg);
                }
            }
        }
    }

    public void logout(Player player) {
        sessions.remove(player.getUniqueId());
    }

    public boolean isAuthenticated(Player player) {
        UUID uuid = player.getUniqueId();
        AuthSession session = sessions.get(uuid);
        if (session == null) {
            var screenshareService = plugin.getScreenshareService();
            if (screenshareService == null) return false;
            com.kryonac.kryonAC.services.ScreenshareService.AuthTransfer transfer = screenshareService.getReceivedAuthTransfers().remove(uuid);
            if (transfer != null && System.currentTimeMillis() - transfer.receivedAt < 10000) {
                String currentIp = (player.getAddress() != null && player.getAddress().getAddress() != null)
                        ? player.getAddress().getAddress().getHostAddress() : "127.0.0.1";
                if (transfer.ip.equals(currentIp)) {
                    sessions.put(uuid, new AuthSession(uuid, currentIp, transfer.loginTime));
                    return true;
                }
            }
            return false;
        }

        String currentIp = (player.getAddress() != null && player.getAddress().getAddress() != null)
                ? player.getAddress().getAddress().getHostAddress() : "127.0.0.1";

        if (!session.ip.equals(currentIp)) {
            sessions.remove(uuid);
            return false;
        }

        return true;
    }

    public int getFailedAttempts(Player player) {
        return failedAttempts.getOrDefault(player.getUniqueId(), 0);
    }

    public int getRemainingAttempts(Player player) {
        return MAX_ATTEMPTS - getFailedAttempts(player);
    }

    public long getBanTimeRemaining(Player player) {
        Long expiry = banExpiry.get(player.getUniqueId());
        if (expiry == null) return 0;
        long remaining = expiry - System.currentTimeMillis();
        return Math.max(0, remaining);
    }

    public void forceAuthenticate(Player player, String ip, long loginTime) {
        sessions.put(player.getUniqueId(), new AuthSession(player.getUniqueId(), ip, loginTime));
    }

    public void handleQuit(Player player) {
        UUID uuid = player.getUniqueId();
        AuthSession session = sessions.get(uuid);
        if (session != null && plugin.isProxyEnabled()) {
            String ip = (player.getAddress() != null && player.getAddress().getAddress() != null)
                    ? player.getAddress().getAddress().getHostAddress() : "127.0.0.1";
            plugin.sendAuthTransfer(uuid, ip, session.loginTime);
            Bukkit.getScheduler().runTaskLater(plugin, () -> sessions.remove(uuid), 1200L);
        } else {
            sessions.remove(uuid);
        }
    }

    public boolean hasCredentials(UUID uuid) {
        return authConfig.getConfigurationSection("staff") != null
                && authConfig.getConfigurationSection("staff").getKeys(false).stream()
                        .anyMatch(k -> k.equals(uuid.toString()));
    }

    public void registerCredentials(UUID uuid, String username, String password, String pin) {
        String key = "staff." + uuid.toString();
        authConfig.set(key + ".username", username);
        authConfig.set(key + ".password-hash", hashPassword(password));
        authConfig.set(key + ".pin", pin);
        saveAuthFile();
    }

    public void reload() {
        loadAuthFile();
    }

    private static class AuthSession {
        final UUID uuid;
        final String ip;
        final long loginTime;

        AuthSession(UUID uuid, String ip, long loginTime) {
            this.uuid = uuid;
            this.ip = ip;
            this.loginTime = loginTime;
        }
    }
}
