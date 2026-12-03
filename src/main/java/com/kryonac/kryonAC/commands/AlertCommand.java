package com.kryonac.kryonAC.commands;

import com.kryonac.kryonAC.KryonAC;
import com.kryonac.kryonAC.managers.AlertManager;
import com.kryonac.kryonAC.utils.LanguageManager;
import com.kryonac.kryonAC.utils.MessageUtil;
import net.md_5.bungee.api.chat.ClickEvent;
import net.md_5.bungee.api.chat.HoverEvent;
import net.md_5.bungee.api.chat.TextComponent;
import net.md_5.bungee.api.chat.hover.content.Text;
import org.bukkit.Bukkit;
import org.bukkit.entity.Player;
import java.text.SimpleDateFormat;
import java.util.List;
import java.util.UUID;

public class AlertCommand implements CommandHandler {

    private final KryonAC plugin;
    private final LanguageManager lang;

    public AlertCommand(KryonAC plugin, LanguageManager lang) {
        this.plugin = plugin;
        this.lang = lang;
    }

    private String prefix() {
        return MessageUtil.translateHexColorCodes(plugin.getConfig().getString("prefix",
                "&#00D6FF&lK&#55E4FF&lr&#AAF1FF&ly&#FFFFFF&lo&#D7FCFF&ln&#AFF8FF&lA&#87F5FF&lC §8» "));
    }

    private String msg(Player p, String key) {
        return lang.getMessage(p, key);
    }

    @Override
    public boolean handle(Player p, String[] args) {
        return false;
    }

    public boolean handleAlerts(Player p) {
        if (!p.hasPermission("kryonac.alerts")) {
            p.sendMessage(prefix() + msg(p, "no-permission"));
            return true;
        }
        AlertManager am = plugin.getAlertManager();
        UUID uuid = p.getUniqueId();
        if (am.getAlertsEnabled().contains(uuid)) {
            am.getAlertsEnabled().remove(uuid);
            am.setVerboseEnabled(uuid, false);
            p.sendMessage(prefix() + msg(p, "commands.alerts-off"));
        } else {
            am.getAlertsEnabled().add(uuid);
            p.sendMessage(prefix() + msg(p, "commands.alerts-on"));
        }
        return true;
    }

    public boolean handleVerbose(Player p) {
        if (!p.hasPermission("kryonac.alerts")) {
            p.sendMessage(prefix() + msg(p, "no-permission"));
            return true;
        }
        AlertManager am = plugin.getAlertManager();
        boolean on = am.toggleVerbose(p.getUniqueId());
        p.sendMessage(prefix() + (on ? msg(p, "commands.verbose-on") : msg(p, "commands.verbose-off")));
        return true;
    }

    public boolean handleAlertsDelay(Player p, String[] args) {
        AlertManager am = plugin.getAlertManager();
        if (args.length == 0) {
            p.sendMessage(prefix() + "§bCurrent alert delay: §f" + am.getAlertDelay() + "ms");
            return true;
        }
        try {
            long delay = Long.parseLong(args[0]);
            am.setAlertDelay(delay);
            p.sendMessage(prefix() + msg(p, "commands.delay-set").replace("%delay%", String.valueOf(delay)));
        } catch (NumberFormatException e) {
            p.sendMessage(prefix() + msg(p, "commands.invalid-number"));
        }
        return true;
    }

    public boolean handleAllowNoAlerts(Player p, String[] args) {
        if (args.length == 0) {
            p.sendMessage(prefix() + msg(p, "commands.allownoalerts.usage"));
            return true;
        }
        Player target = Bukkit.getPlayer(args[0]);
        if (target == null) {
            p.sendMessage(prefix() + msg(p, "commands.player-not-found"));
            return true;
        }
        plugin.getAlertManager().getExemptPlayers().add(target.getUniqueId());
        p.sendMessage(prefix() + msg(p, "commands.allownoalerts.feedback").replace("%player%", target.getName()));
        return true;
    }

    public boolean handleAllowAlerts(Player p, String[] args) {
        if (args.length == 0) {
            p.sendMessage(prefix() + msg(p, "commands.allowalerts.usage"));
            return true;
        }
        Player target = Bukkit.getPlayer(args[0]);
        if (target == null) {
            p.sendMessage(prefix() + msg(p, "commands.player-not-found"));
            return true;
        }
        plugin.getAlertManager().getExemptPlayers().remove(target.getUniqueId());
        p.sendMessage(prefix() + msg(p, "commands.allowalerts.feedback").replace("%player%", target.getName()));
        return true;
    }

    public boolean handleACLogs(Player p, String[] args) {
        if (args.length == 0) {
            p.sendMessage(prefix() + msg(p, "commands.aclogs.usage"));
            return true;
        }
        String targetName = args[0];
        UUID targetUUID = null;
        Player onlineTarget = Bukkit.getPlayer(targetName);
        if (onlineTarget != null) {
            targetUUID = onlineTarget.getUniqueId();
        } else {
            targetUUID = plugin.getDatabaseManager().resolveUUIDByName(targetName);
        }
        if (targetUUID == null) {
            p.sendMessage(prefix() + msg(p, "commands.player-not-found"));
            return true;
        }
        List<AlertManager.AlertLog> logs = plugin.getAlertManager().getAlertLogs(targetUUID, 86400000);
        String headerFormat = msg(p, "commands.aclogs.header");
        String header = headerFormat.replace("{player}", targetName).replace("{count}", String.valueOf(logs.size()));
        p.sendMessage(prefix() + header);
        if (logs.isEmpty()) {
            p.sendMessage(msg(p, "commands.aclogs.no-alerts"));
        } else {
            SimpleDateFormat sdf = new SimpleDateFormat("HH:mm:ss");
            String formatTemplate = msg(p, "commands.aclogs.format");
            String hoverTemplate = msg(p, "commands.aclogs.hover");
            for (AlertManager.AlertLog log : logs) {
                String time = sdf.format(log.timestamp);
                String lineText = MessageUtil.translateHexColorCodes(
                        formatTemplate.replace("{time}", time).replace("{check}", log.check).replace("{vl}", String.valueOf((int) log.vl)));
                TextComponent msg = new TextComponent(prefix() + lineText);
                if (hoverTemplate != null && !hoverTemplate.isEmpty() && !hoverTemplate.contains("[Missing:")) {
                    String hoverText = hoverTemplate
                            .replace("{check}", log.check).replace("{vl}", String.valueOf((int) log.vl))
                            .replace("{info}", log.info != null ? log.info : "N/A").replace("{time}", time);
                    msg.setHoverEvent(new HoverEvent(HoverEvent.Action.SHOW_TEXT, new Text[]{new Text(hoverText)}));
                }
                msg.setClickEvent(new ClickEvent(ClickEvent.Action.RUN_COMMAND, "/kacspectate " + targetName));
                p.spigot().sendMessage(msg);
            }
        }
        return true;
    }
}
