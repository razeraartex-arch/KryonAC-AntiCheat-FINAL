package com.kryonac.kryonAC.commands;

import com.kryonac.kryonAC.KryonAC;
import com.kryonac.kryonAC.managers.DatabaseManager;
import org.bukkit.BanList;
import org.bukkit.Bukkit;
import org.bukkit.OfflinePlayer;
import org.bukkit.command.Command;
import org.bukkit.command.CommandExecutor;
import org.bukkit.command.CommandSender;
import org.bukkit.entity.Player;

import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.List;
import java.util.Map;
import java.util.UUID;

public class DupeIPCommand implements CommandExecutor {

    private final KryonAC plugin;
    private final SimpleDateFormat dateFormat = new SimpleDateFormat("dd/MM HH:mm");

    public DupeIPCommand(KryonAC plugin) {
        this.plugin = plugin;
    }

    private String msg(Player player, String path) {
        return plugin.getLanguageManager().getMessage(player, path);
    }

    @Override
    public boolean onCommand(CommandSender sender, Command command, String label, String[] args) {
        Player player = (sender instanceof Player) ? (Player) sender : null;

        if (!sender.hasPermission("kryonac.staff")) {
            sender.sendMessage(plugin.getLanguageManager().getMessage(player, "no-permission"));
            return true;
        }

        if (args.length != 1) {
            sender.sendMessage(msg(player, "commands.dupeip.usage"));
            return true;
        }

        String targetName = args[0];
        DatabaseManager db = plugin.getDatabaseManager();

        UUID targetUUID = db.resolveUUIDByName(targetName);
        if (targetUUID == null) {
            sender.sendMessage(plugin.getLanguageManager().getMessage(player, "commands.player-never-seen"));
            return true;
        }

        Map<String, Object> targetRow = db.getPlayer(targetUUID);
        if (targetRow == null) {
            sender.sendMessage(plugin.getLanguageManager().getMessage(player, "commands.player-never-seen"));
            return true;
        }

        String targetIP = (String) targetRow.get("ip");
        if (targetIP == null || targetIP.isEmpty()) {
            sender.sendMessage(plugin.getLanguageManager().getMessage(player, "commands.player-never-seen"));
            return true;
        }

        sender.sendMessage(msg(player, "commands.dupeip.header"));
        sender.sendMessage(msg(player, "commands.dupeip.target")
                .replace("{target}", targetName).replace("{ip}", targetIP));
        sender.sendMessage("");

        sender.sendMessage(msg(player, "commands.dupeip.legend"));
        sender.sendMessage("");

        List<Map<String, Object>> players = db.getPlayersByIP(targetIP);
        for (Map<String, Object> row : players) {
            String name = (String) row.get("name");
            String uuidStr = (String) row.get("uuid");
            if (name == null || uuidStr == null) continue;

            boolean deviceBanned = row.get("device_banned") instanceof Number && ((Number) row.get("device_banned")).intValue() == 1;
            boolean isMuted = row.get("muted") instanceof Number && ((Number) row.get("muted")).intValue() == 1;
            String brand = (String) row.getOrDefault("brand", "Vanilla");
            String locale = (String) row.getOrDefault("locale", "??_??");
            String version = (String) row.getOrDefault("version", "?");

            OfflinePlayer op = Bukkit.getOfflinePlayer(UUID.fromString(uuidStr));

            String color;
            if (deviceBanned) {
                color = msg(player, "commands.dupeip.color-deviceban");
            } else if (Bukkit.getBanList(BanList.Type.NAME).isBanned(op.getName())) {
                color = msg(player, "commands.dupeip.color-banned");
            } else if (Bukkit.getBanList(BanList.Type.IP).isBanned(targetIP)) {
                color = msg(player, "commands.dupeip.color-ipbanned");
            } else if (op.isOnline()) {
                color = isMuted ? msg(player, "commands.dupeip.color-muted") : msg(player, "commands.dupeip.color-online");
            } else {
                color = msg(player, "commands.dupeip.color-offline");
            }

            String lastSeen;
            if (op.isOnline()) {
                lastSeen = msg(player, "commands.dupeip.status-online");
            } else {
                lastSeen = dateFormat.format(new Date(op.getLastPlayed()));
            }

            sender.sendMessage(msg(player, "commands.dupeip.entry")
                    .replace("{color}", color)
                    .replace("{name}", name)
                    .replace("{brand}", brand)
                    .replace("{locale}", locale)
                    .replace("{version}", version)
                    .replace("{lastSeen}", lastSeen));
        }
        return true;
    }
}
