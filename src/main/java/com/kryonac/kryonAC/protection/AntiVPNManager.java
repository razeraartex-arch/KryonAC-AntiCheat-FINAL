package com.kryonac.kryonAC.protection;

import com.kryonac.kryonAC.KryonAC;
import com.kryonac.kryonAC.utils.KryonLogger;
import org.bukkit.Bukkit;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.player.PlayerJoinEvent;

import java.io.BufferedReader;
import java.io.InputStreamReader;
import java.net.HttpURLConnection;
import java.net.URI;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

public class AntiVPNManager implements Listener {

    private final KryonAC plugin;
    private boolean enabled;
    private String ifDetected;
    private String alertMsg;
    private String kickMsg;
    private String apiUrl;

    private final Map<String, CacheEntry> cache = new ConcurrentHashMap<>();
    private static final long CACHE_TTL = 3600000;

    private static class CacheEntry {
        final boolean isVpn;
        final String name;
        final long expiry;
        CacheEntry(boolean isVpn, String name) {
            this.isVpn = isVpn;
            this.name = name;
            this.expiry = System.currentTimeMillis() + CACHE_TTL;
        }
    }

    public AntiVPNManager(KryonAC plugin) {
        this.plugin = plugin;
        loadConfig();
    }

    public void loadConfig() {
        var section = plugin.getConfig().getConfigurationSection("anti-vpn");
        if (section == null) { enabled = false; return; }
        enabled = section.getBoolean("enabled", false);
        ifDetected = section.getString("if-detected", "none");
        alertMsg = section.getString("alert-msg", "&b&lKryonAC &8» &f{player} &7joined using a VPN! &7Possible VPN: &f{vpn}&7, IP: &f{ip}");
        kickMsg = section.getString("kick-msg", "&b&lKryonAC &8»\n&cIt's not allowed to join the server using a VPN.\n&7If you think this is a mistake, contact our staff via Discord or Teamspeak.");
        apiUrl = section.getString("api-url", "https://proxycheck.io/v2/{ip}?vpn=1");
    }

    public void reload() { loadConfig(); cache.clear(); }

    @EventHandler(priority = EventPriority.MONITOR)
    public void onPlayerJoin(PlayerJoinEvent event) {
        if (!enabled) return;
        Player p = event.getPlayer();
        String ip = (p.getAddress() != null && p.getAddress().getAddress() != null)
                ? p.getAddress().getAddress().getHostAddress() : null;
        if (ip == null || ip.equals("127.0.0.1") || ip.equals("localhost")) return;

        CacheEntry cached = cache.get(ip);
        if (cached != null && System.currentTimeMillis() < cached.expiry) {
            if (cached.isVpn) handleDetected(p, cached.name, ip);
            return;
        }

        Bukkit.getScheduler().runTaskAsynchronously(plugin, () -> {
            HttpURLConnection conn = null;
            try {
                URI uri = new URI(apiUrl.replace("{ip}", ip));
                conn = (HttpURLConnection) uri.toURL().openConnection();
                conn.setRequestMethod("GET");
                conn.setConnectTimeout(5000);
                conn.setReadTimeout(5000);
                conn.connect();

                if (conn.getResponseCode() != 200) return;

                BufferedReader reader = new BufferedReader(new InputStreamReader(conn.getInputStream()));
                StringBuilder raw = new StringBuilder();
                String line;
                while ((line = reader.readLine()) != null) raw.append(line);
                reader.close();

                String resp = raw.toString().trim();
                boolean isVpn = false;
                String vpnName = "Unknown";

                if (resp.startsWith("{")) {
                    String lower = resp.toLowerCase();
                    isVpn = lower.contains("\"proxy\":\"yes\"");
                    if (isVpn && lower.contains("\"organisation\":")) {
                        int s = lower.indexOf("\"organisation\":\"") + 16;
                        int e = lower.indexOf("\"", s);
                        if (s > 15 && e > s) vpnName = resp.substring(s, e);
                    } else if (isVpn && lower.contains("\"type\":")) {
                        int s = lower.indexOf("\"type\":\"") + 8;
                        int e = lower.indexOf("\"", s);
                        if (s > 7 && e > s) vpnName = resp.substring(s, e);
                    }
                } else {
                    isVpn = resp.equals("1");
                    if (isVpn) vpnName = "VPN/Proxy";
                }

                String finalVpnName = vpnName;
                cache.put(ip, new CacheEntry(isVpn, finalVpnName));

                if (isVpn) {
                    Bukkit.getScheduler().runTask(plugin, () -> handleDetected(p, finalVpnName, ip));
                }
            } catch (Exception e) { KryonLogger.staticWarn("AntiVPNManager", "Error: " + e.getMessage()); }
            finally { if (conn != null) conn.disconnect(); }
        });
    }

    private void handleDetected(Player p, String vpnName, String ip) {
        if ("kick".equalsIgnoreCase(ifDetected)) {
            String msg = kickMsg
                    .replace("{player}", p.getName())
                    .replace("{vpn}", vpnName)
                    .replace("{ip}", ip);
            org.bukkit.ChatColor.translateAlternateColorCodes('&', msg);
            p.kickPlayer(org.bukkit.ChatColor.translateAlternateColorCodes('&', msg));
        }

        if ("alert".equalsIgnoreCase(ifDetected) || "kick".equalsIgnoreCase(ifDetected)) {
            String msg = alertMsg
                    .replace("{player}", p.getName())
                    .replace("{vpn}", vpnName)
                    .replace("{ip}", ip);
            String formatted = org.bukkit.ChatColor.translateAlternateColorCodes('&', msg);
            Bukkit.getOnlinePlayers().stream()
                    .filter(staff -> staff.hasPermission("kryonac.staff") || staff.hasPermission("kryonac.admin"))
                    .forEach(staff -> staff.sendMessage(formatted));
            plugin.getLogger().info("[Anti-VPN] " + org.bukkit.ChatColor.stripColor(formatted));
        }
    }
}
