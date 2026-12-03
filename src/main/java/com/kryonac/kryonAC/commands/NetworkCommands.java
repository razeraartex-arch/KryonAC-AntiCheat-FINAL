package com.kryonac.kryonAC.commands;

import com.kryonac.kryonAC.KryonAC;
import com.kryonac.kryonAC.utils.LanguageManager;
import com.kryonac.kryonAC.utils.MessageUtil;
import org.bukkit.Bukkit;
import org.bukkit.command.CommandSender;
import org.bukkit.command.TabCompleter;
import org.bukkit.entity.Player;
import org.jetbrains.annotations.NotNull;

import java.io.ByteArrayOutputStream;
import java.io.DataOutputStream;
import java.util.*;
import java.util.concurrent.ConcurrentHashMap;

public class NetworkCommands {

    private final KryonAC plugin;
    private final LanguageManager lang;

    private static final String ALERT_CHANNEL = "kryonac:alert";
    private static final String TRANSFER_CHANNEL = "BungeeCord";

    private final Map<String, Long> lastSeenByServer = new ConcurrentHashMap<>();

    public NetworkCommands(KryonAC plugin, LanguageManager lang) {
        this.plugin = plugin;
        this.lang = lang;
    }

    private String prefix() {
        return MessageUtil.translateHexColorCodes(plugin.getConfig().getString("prefix",
                "&#00D6FF&lK&#55E4FF&lr&#AAF1FF&ly&#FFFFFF&lo&#D7FCFF&ln&#AFF8FF&lA&#87F5FF&lC §8» "));
    }

    public void recordAlert(String sourceServer) {
        if (sourceServer == null || sourceServer.isEmpty()) return;
        lastSeenByServer.put(sourceServer, System.currentTimeMillis());
    }

    public boolean handleNetwork(Player p) {
        if (!plugin.isProxyEnabled()) {
            p.sendMessage(prefix() + "§cNetwork commands require proxy mode to be enabled.");
            p.sendMessage(prefix() + "§7Enable it in §fconfig.yml §7→ §fproxy.enabled: true");
            return true;
        }

        String localName = plugin.getProxyServerName();
        p.sendMessage("§8§m                                                  ");
        p.sendMessage("§b§lKryonAC §7» §fNetwork §8(" + localName + ")");
        p.sendMessage("");
        p.sendMessage("§7This server: §f" + localName);
        p.sendMessage("§7Channel: §f" + plugin.getProxyServerName());
        p.sendMessage("§7Connected backend servers (last alert):");

        if (lastSeenByServer.isEmpty()) {
            p.sendMessage("  §8- §7No data yet. Wait for alerts from other servers.");
        } else {
            long now = System.currentTimeMillis();
            for (Map.Entry<String, Long> e : lastSeenByServer.entrySet()) {
                long ago = (now - e.getValue()) / 1000L;
                p.sendMessage("  §8- §a" + e.getKey() + " §7(last alert: §f" + ago + "s ago§7)");
            }
        }
        p.sendMessage("§8§m                                                  ");
        return true;
    }

    public boolean handleNetworkStatus(Player p) {
        if (!plugin.isProxyEnabled()) {
            p.sendMessage(prefix() + "§cNetwork status requires proxy mode to be enabled.");
            return true;
        }

        String localName = plugin.getProxyServerName();
        p.sendMessage("§8§m                                                  ");
        p.sendMessage("§b§lKryonAC §7» §fNetwork Status");
        p.sendMessage("");
        p.sendMessage("§7Local server: §f" + localName);
        p.sendMessage("§7Proxy enabled: §aYes");
        p.sendMessage("§7Alert channel: §f" + ALERT_CHANNEL);
        p.sendMessage("§7Forwarding to proxy: §aYes");
        p.sendMessage("");
        p.sendMessage("§7Backend health:");

        if (lastSeenByServer.isEmpty()) {
            p.sendMessage("  §8- §7No backend servers have reported alerts yet.");
        } else {
            long now = System.currentTimeMillis();
            for (Map.Entry<String, Long> e : lastSeenByServer.entrySet()) {
                long ago = (now - e.getValue()) / 1000L;
                String color = (ago < 60) ? "§a" : (ago < 300) ? "§e" : "§c";
                String status = (ago < 60) ? "§aONLINE" : (ago < 300) ? "§eIDLE" : "§cSTALE";
                p.sendMessage("  §8- §f" + e.getKey() + " " + status + " §8(§7" + ago + "s ago§8)");
            }
        }
        p.sendMessage("§8§m                                                  ");
        return true;
    }

    public boolean handleSend(Player p, String[] args) {
        if (!plugin.isProxyEnabled()) {
            p.sendMessage(prefix() + "§cNetwork commands require proxy mode to be enabled.");
            return true;
        }

        if (args.length < 2) {
            p.sendMessage(prefix() + "§cUsage: /kryonac send <player> <server>");
            return true;
        }

        Player target = Bukkit.getPlayerExact(args[0]);
        if (target == null) {
            p.sendMessage(prefix() + "§cPlayer §f" + args[0] + " §cis not on this server.");
            p.sendMessage(prefix() + "§7Note: you can only send players that are currently on §f" + plugin.getProxyServerName());
            return true;
        }

        String targetServer = args[1];
        if (targetServer.equalsIgnoreCase(plugin.getProxyServerName())) {
            p.sendMessage(prefix() + "§cPlayer §f" + target.getName() + " §cis already on §f" + targetServer);
            return true;
        }

        try {
            ByteArrayOutputStream b = new ByteArrayOutputStream();
            DataOutputStream out = new DataOutputStream(b);
            out.writeUTF(target.getName());
            out.writeUTF(targetServer);
            target.sendPluginMessage(plugin, "velocity:connect_player", b.toByteArray());
            p.sendMessage(prefix() + "§aSent §f" + target.getName() + " §ato server §f" + targetServer);
            plugin.getLogger().info("[KryonAC] " + p.getName() + " sent " + target.getName() + " to " + targetServer);
        } catch (Exception e) {
            try {
                ByteArrayOutputStream b2 = new ByteArrayOutputStream();
                DataOutputStream out2 = new DataOutputStream(b2);
                out2.writeUTF("Connect");
                out2.writeUTF(targetServer);
                target.sendPluginMessage(plugin, "BungeeCord", b2.toByteArray());
                p.sendMessage(prefix() + "§aSent §f" + target.getName() + " §ato server §f" + targetServer);
                plugin.getLogger().info("[KryonAC] " + p.getName() + " sent " + target.getName() + " to " + targetServer);
            } catch (Exception e2) {
                p.sendMessage(prefix() + "§cFailed to send player: §f" + e2.getMessage());
                plugin.getLogger().warning("Failed to send player: " + e2.getMessage());
            }
        }
        return true;
    }

    public boolean handleAlertNetwork(Player p, String[] args) {
        if (!plugin.isProxyEnabled()) {
            p.sendMessage(prefix() + "§cNetwork commands require proxy mode to be enabled.");
            return true;
        }

        if (args.length < 2) {
            p.sendMessage(prefix() + "§cUsage: /kryonac alertnetwork <server> <message>");
            return true;
        }

        // First arg is the target server, everything after is the message
        String targetServer = args[0];
        StringBuilder messageBuilder = new StringBuilder();
        for (int i = 1; i < args.length; i++) {
            if (i > 1) messageBuilder.append(" ");
            messageBuilder.append(args[i]);
        }
        String message = messageBuilder.toString();

        String title = "§b§lKryonAC";
        String subtitle = "§n" + message;

        for (Player online : Bukkit.getOnlinePlayers()) {
            online.sendTitle(title, subtitle, 10, 60, 20);
            online.sendMessage(prefix() + "§f" + message);
        }

        try {
            ByteArrayOutputStream b = new ByteArrayOutputStream();
            DataOutputStream out = new DataOutputStream(b);
            out.writeUTF("NetworkAlert");
            out.writeUTF(plugin.getProxyServerName());
            out.writeUTF(message);
            out.writeUTF(targetServer);

            for (Player online : Bukkit.getOnlinePlayers()) {
                online.sendPluginMessage(plugin, ALERT_CHANNEL, b.toByteArray());
            }

            p.sendMessage(prefix() + "§aNetwork alert sent to §f" + targetServer);
            plugin.getLogger().info("[KryonAC] " + p.getName() + " sent network alert to " + targetServer + ": " + message);
        } catch (Exception e) {
            p.sendMessage(prefix() + "§cFailed to send network alert: §f" + e.getMessage());
        }
        return true;
    }

    public boolean handleBroadcast(Player p, String[] args) {
        if (args.length < 2) {
            p.sendMessage(prefix() + "§cUsage: /kryonac broadcast <message>");
            return true;
        }

        StringBuilder sb = new StringBuilder();
        for (int i = 1; i < args.length; i++) {
            if (i > 1) sb.append(" ");
            sb.append(args[i]);
        }
        String message = MessageUtil.translateHexColorCodes(sb.toString());

        String title = "§b§lKryonAC";
        String subtitle = "§n" + message;

        for (Player online : Bukkit.getOnlinePlayers()) {
            online.sendTitle(title, subtitle, 10, 60, 20);
            online.sendMessage(prefix() + "§f" + message);
        }
        return true;
    }

    public List<String> getKnownServers() {
        return new ArrayList<>(lastSeenByServer.keySet());
    }

    public List<String> tabCompleteNetwork(String[] args) {
        List<String> out = new ArrayList<>();
        if (args.length == 1) {
            out.add("network");
            out.add("send");
            out.add("alertnetwork");
            out.add("broadcast");
            out.add("networkstatus");
        } else if (args.length == 2) {
            String sub = args[0].toLowerCase();
            if (sub.equals("send")) {
                for (Player p : Bukkit.getOnlinePlayers()) {
                    out.add(p.getName());
                }
            }
        } else if (args.length == 3 && args[0].equalsIgnoreCase("send")) {
            for (String name : lastSeenByServer.keySet()) {
                out.add(name);
            }
        }
        return out;
    }
}
