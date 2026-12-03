package com.kryonac.kryonAC.services;

import com.kryonac.kryonAC.KryonAC;
import com.kryonac.kryonAC.managers.ProxyAlertListener;
import com.kryonac.kryonAC.utils.MessageUtil;
import net.md_5.bungee.api.chat.ClickEvent;
import net.md_5.bungee.api.chat.HoverEvent;
import net.md_5.bungee.api.chat.TextComponent;
import org.bukkit.Bukkit;
import org.bukkit.entity.Player;
import org.bukkit.plugin.messaging.PluginMessageListener;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.IOException;
import java.util.UUID;

public class ProxyService {

    private final KryonAC plugin;
    private boolean enabled;
    private String channel;
    private String serverName;
    private ProxyAlertListener alertListener;

    public ProxyService(KryonAC plugin) {
        this.plugin = plugin;
    }

    public void load() {
        this.enabled = plugin.getConfig().getBoolean("proxy.enabled", false);
        this.channel = plugin.getConfig().getString("proxy.channel", "kryonac:alert");
        String configuredName = plugin.getConfig().getString("proxy.server-name", "");
        if (configuredName.isEmpty()) {
            this.serverName = Bukkit.getServer().getName();
        } else {
            this.serverName = configuredName;
        }

        if (enabled) {
            registerChannels();
            this.alertListener = new ProxyAlertListener(plugin);
            plugin.getServer().getMessenger().registerIncomingPluginChannel(plugin, channel, alertListener);
            plugin.getLogger().info("  Proxy alerts enabled on channel: " + channel + " (server: " + serverName + ")");
        }
    }

    public void registerChannels() {
        plugin.getServer().getMessenger().registerOutgoingPluginChannel(plugin, channel);
        plugin.getServer().getMessenger().registerOutgoingPluginChannel(plugin, "BungeeCord");
        plugin.getServer().getMessenger().registerOutgoingPluginChannel(plugin, "kryonac:transfer");
    }

    public void unload() {
        if (!enabled) return;
        plugin.getServer().getMessenger().unregisterOutgoingPluginChannel(plugin);
        plugin.getServer().getMessenger().unregisterIncomingPluginChannel(plugin, channel, alertListener);
    }

    public void sendProxyAlert(byte[] data) {
        if (!enabled) return;
        Player any = Bukkit.getOnlinePlayers().stream().findAny().orElse(null);
        if (any != null) {
            any.sendPluginMessage(plugin, channel, data);
        }
    }

    public void sendAuthTransfer(UUID playerUUID, String ip, long loginTime) {
        if (!enabled) return;
        try (ByteArrayOutputStream byteOut = new ByteArrayOutputStream();
             DataOutputStream out = new DataOutputStream(byteOut)) {
            out.writeUTF("AuthTransfer");
            out.writeUTF(playerUUID.toString());
            out.writeUTF(ip);
            out.writeLong(loginTime);
            Player any = Bukkit.getOnlinePlayers().stream().findAny().orElse(null);
            if (any != null) {
                any.sendPluginMessage(plugin, channel, byteOut.toByteArray());
            }
        } catch (IOException e) {
            plugin.getLogger().warning("Failed to send auth transfer: " + e.getMessage());
        }
    }

    public void sendSpectateRequest(UUID stafferUUID, String targetPlayerName, String targetServer) {
        if (!enabled) return;
        try (ByteArrayOutputStream byteOut = new ByteArrayOutputStream();
             DataOutputStream out = new DataOutputStream(byteOut)) {
            out.writeUTF("SpectateRequest");
            out.writeUTF(stafferUUID.toString());
            out.writeUTF(targetPlayerName);
            out.writeUTF(targetServer);
            Player any = Bukkit.getOnlinePlayers().stream().findAny().orElse(null);
            if (any != null) {
                any.sendPluginMessage(plugin, channel, byteOut.toByteArray());
            }
        } catch (IOException e) {
            plugin.getLogger().warning("Failed to send spectate request: " + e.getMessage());
        }
    }

    public void sendScreenshareRequest(UUID stafferUUID, String targetPlayerName, String targetServer) {
        if (!enabled) return;
        try (ByteArrayOutputStream byteOut = new ByteArrayOutputStream();
             DataOutputStream out = new DataOutputStream(byteOut)) {
            out.writeUTF("ScreenshareRequest");
            out.writeUTF(stafferUUID.toString());
            out.writeUTF(targetPlayerName);
            out.writeUTF(targetServer);
            Player any = Bukkit.getOnlinePlayers().stream().findAny().orElse(null);
            if (any != null) {
                any.sendPluginMessage(plugin, channel, byteOut.toByteArray());
            }
        } catch (IOException e) {
            plugin.getLogger().warning("Failed to send screenshare request: " + e.getMessage());
        }
    }

    public void sendReturnPoint(UUID stafferUUID, String serverName, String world, double x, double y, double z, float yaw, float pitch) {
        if (!enabled) return;
        try (ByteArrayOutputStream byteOut = new ByteArrayOutputStream();
             DataOutputStream out = new DataOutputStream(byteOut)) {
            out.writeUTF("ReturnPoint");
            out.writeUTF(stafferUUID.toString());
            out.writeUTF(serverName);
            out.writeUTF(world);
            out.writeDouble(x);
            out.writeDouble(y);
            out.writeDouble(z);
            out.writeFloat(yaw);
            out.writeFloat(pitch);
            Player any = Bukkit.getOnlinePlayers().stream().findAny().orElse(null);
            if (any != null) {
                any.sendPluginMessage(plugin, channel, byteOut.toByteArray());
            }
        } catch (IOException e) {
            plugin.getLogger().warning("Failed to send return point: " + e.getMessage());
        }
    }

    public void sendStaffChat(String senderName, String message) {
        if (!enabled) return;
        try (ByteArrayOutputStream byteOut = new ByteArrayOutputStream();
             DataOutputStream out = new DataOutputStream(byteOut)) {
            out.writeUTF("StaffChat");
            out.writeUTF(senderName);
            out.writeUTF(message);
            out.writeUTF(serverName);
            Player any = Bukkit.getOnlinePlayers().stream().findAny().orElse(null);
            if (any != null) {
                any.sendPluginMessage(plugin, channel, byteOut.toByteArray());
            }
        } catch (IOException e) {
            plugin.getLogger().warning("Failed to send staff chat: " + e.getMessage());
        }
    }

    public boolean isEnabled() {
        return enabled;
    }

    public String getChannel() {
        return channel;
    }

    public String getServerName() {
        return serverName;
    }

    public void sendNetworkAlert(String sourceServer, String senderName, String content) {
        if (!enabled) return;
        try (ByteArrayOutputStream byteOut = new ByteArrayOutputStream();
             DataOutputStream out = new DataOutputStream(byteOut)) {
            out.writeUTF("NetworkAlert");
            out.writeUTF(sourceServer);
            out.writeUTF(senderName);
            out.writeUTF(content);
            Player any = Bukkit.getOnlinePlayers().stream().findAny().orElse(null);
            if (any != null) {
                any.sendPluginMessage(plugin, channel, byteOut.toByteArray());
            }
        } catch (IOException e) {
            plugin.getLogger().warning("Failed to send network alert: " + e.getMessage());
        }
    }

    public void sendReport(String reporterName, String targetName, String reason, String sourceServer) {
        if (!enabled) return;
        try (ByteArrayOutputStream byteOut = new ByteArrayOutputStream();
             DataOutputStream out = new DataOutputStream(byteOut)) {
            out.writeUTF("Report");
            out.writeUTF(reporterName);
            out.writeUTF(targetName);
            out.writeUTF(reason);
            out.writeUTF(sourceServer);
            Player any = Bukkit.getOnlinePlayers().stream().findAny().orElse(null);
            if (any != null) {
                any.sendPluginMessage(plugin, channel, byteOut.toByteArray());
            }
        } catch (IOException e) {
            plugin.getLogger().warning("Failed to send report: " + e.getMessage());
        }
    }

    public void sendCheckAlert(String sourceServer, String playerName, String checkName, String type, String checkKind,
                                String info, double vl, int alertCount, String world, String detectionSource) {
        if (!enabled) return;
        try (ByteArrayOutputStream byteOut = new ByteArrayOutputStream();
             DataOutputStream out = new DataOutputStream(byteOut)) {
            out.writeUTF("Alert");
            out.writeUTF(sourceServer);
            out.writeUTF(playerName);
            out.writeUTF(checkName);
            out.writeUTF(type);
            out.writeUTF(checkKind);
            out.writeUTF(info);
            out.writeDouble(vl);
            out.writeInt(alertCount);
            out.writeUTF(world);
            out.writeUTF(detectionSource);
            Player any = Bukkit.getOnlinePlayers().stream().findAny().orElse(null);
            if (any != null) {
                any.sendPluginMessage(plugin, channel, byteOut.toByteArray());
            }
        } catch (IOException e) {
            plugin.getLogger().warning("Failed to send check alert: " + e.getMessage());
        }
    }
}