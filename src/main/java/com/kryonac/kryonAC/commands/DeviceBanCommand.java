package com.kryonac.kryonAC.commands;

import com.kryonac.kryonAC.KryonAC;
import com.kryonac.kryonAC.managers.DatabaseManager;
import com.kryonac.kryonAC.utils.DurationUtil;
import org.bukkit.Bukkit;
import org.bukkit.command.Command;
import org.bukkit.command.CommandExecutor;
import org.bukkit.command.CommandSender;
import org.bukkit.entity.Player;

import java.util.Map;
import java.util.UUID;

public class DeviceBanCommand implements CommandExecutor {
    private final KryonAC plugin;

    public DeviceBanCommand(KryonAC plugin) {
        this.plugin = plugin;
    }

    @Override
    public boolean onCommand(CommandSender sender, Command command, String label, String[] args) {
        Player player = (sender instanceof Player) ? (Player) sender : null;

        if (!sender.hasPermission("kryonac.staff")) {
            sender.sendMessage(plugin.getLanguageManager().getMessage(player, "no-permission"));
            return true;
        }

        if (args.length < 1) {
            sender.sendMessage(plugin.getLanguageManager().getMessage(player, "commands.deviceban.usage"));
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
        String playerIp = targetRow != null ? (String) targetRow.getOrDefault("ip", "0.0.0.0") : "0.0.0.0";

        if (args.length > 1 && args[1].equalsIgnoreCase("unban")) {
            db.unbanDevice(targetUUID);
            db.updatePlayerField(targetUUID, "device_banned", 0);
            sender.sendMessage(plugin.getLanguageManager().getMessage(player, "commands.deviceban.unbanned"));
            return true;
        }

        String reason = (args.length > 1) ? args[1]
                : plugin.getLanguageManager().getMessage(player, "commands.deviceban.default-reason");
        // No duration given = permanent. A given duration must be valid (e.g. 30m, 2h, 30d, permanent).
        String duration = (args.length > 2) ? args[2] : "permanent";
        long durationMillis = DurationUtil.parse(duration);
        if (durationMillis == DurationUtil.INVALID) {
            sender.sendMessage(plugin.getLanguageManager().getMessage(player, "commands.deviceban.usage"));
            return true;
        }
        long expiresAt = durationMillis == DurationUtil.PERMANENT
                ? 0L
                : System.currentTimeMillis() + durationMillis;

        String brand = targetRow != null ? (String) targetRow.getOrDefault("brand", "Unknown") : "Unknown";
        String locale = targetRow != null ? (String) targetRow.getOrDefault("locale", "Unknown") : "Unknown";

        db.banDevice(targetUUID, targetName, playerIp, reason, brand, locale, expiresAt);
        db.updatePlayerField(targetUUID, "device_banned", 1);

        Player t = Bukkit.getPlayer(targetName);
        if (t != null) {
            t.kickPlayer(plugin.getLanguageManager().getMessage(t, "security.deviceban.kick-message")
                    .replace("{reason}", reason));
        }

        String durationLabel = expiresAt == 0L
                ? plugin.getLanguageManager().getMessage(player, "commands.deviceban.default-duration")
                : duration;
        sender.sendMessage(plugin.getLanguageManager().getMessage(player, "commands.deviceban.saved")
                .replace("{player}", targetName)
                .replace("{duration}", durationLabel));
        return true;
    }
}
