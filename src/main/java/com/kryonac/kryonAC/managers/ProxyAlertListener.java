package com.kryonac.kryonAC.managers;

import com.kryonac.kryonAC.KryonAC;
import com.kryonac.kryonAC.utils.MessageUtil;
import net.md_5.bungee.api.chat.ClickEvent;
import net.md_5.bungee.api.chat.HoverEvent;
import net.md_5.bungee.api.chat.TextComponent;
import org.bukkit.Bukkit;
import org.bukkit.entity.Player;
import org.bukkit.plugin.messaging.PluginMessageListener;

import java.io.ByteArrayInputStream;
import java.io.DataInputStream;
import java.util.UUID;

public class ProxyAlertListener implements PluginMessageListener {

    private final KryonAC plugin;

    public ProxyAlertListener(KryonAC plugin) {
        this.plugin = plugin;
    }

    @Override
    public void onPluginMessageReceived(String channel, Player player, byte[] message) {
        if (!channel.equals("kryonac:alert")) return;

        try (DataInputStream in = new DataInputStream(new ByteArrayInputStream(message))) {
            String action = in.readUTF();

            if ("NetworkAlert".equals(action)) {
                String sourceServer = in.readUTF();
                String senderName = in.readUTF();
                String content = in.readUTF();

                if (plugin.getNetworkCommands() != null) {
                    plugin.getNetworkCommands().recordAlert(sourceServer);
                }

                Bukkit.getScheduler().runTask(plugin, () -> {
                    String formatted = "§b[§f" + sourceServer + "§b] §7[§fNetwork§7] §f" + senderName + "§7: §f" + content;
                    for (UUID staffUUID : plugin.getAlertManager().getAlertsEnabled()) {
                        Player staff = Bukkit.getPlayer(staffUUID);
                        if (staff != null && (staff.hasPermission("kryonac.alerts") || staff.hasPermission("kryonac.admin"))) {
                            staff.sendMessage(formatted);
                        }
                    }
                });
                return;
            }

            if ("StaffChat".equals(action)) {
                String senderName = in.readUTF();
                String content = in.readUTF();
                String sourceServer = in.readUTF();

                Bukkit.getScheduler().runTask(plugin, () -> {
                    String formatted = "§b[§f" + sourceServer + "§b] §7[§fStaff§7] §f" + senderName + "§7: §f" + content;
                    for (UUID staffUUID : plugin.getStaffModePlayers()) {
                        Player staff = Bukkit.getPlayer(staffUUID);
                        if (staff != null && (staff.hasPermission("kryonac.staff") || staff.hasPermission("kryonac.admin"))) {
                            staff.sendMessage(formatted);
                        }
                    }
                });
                return;
            }

            if ("ScreenshareRequest".equals(action)) {
                String stafferUUID = in.readUTF();
                String targetName = in.readUTF();
                String sourceServer = in.readUTF();
                UUID sUuid = UUID.fromString(stafferUUID);
                Bukkit.getScheduler().runTask(plugin, () -> {
                    Player target = Bukkit.getPlayer(targetName);
                    if (target == null) {
                        plugin.getLogger().warning("ScreenshareRequest: target " + targetName + " not found");
                        return;
                    }
                    Player staffer = Bukkit.getPlayer(sUuid);
                    if (staffer != null) {
                        plugin.getScreenshareController().startScreenshare(sUuid, target.getUniqueId());
                        staffer.sendMessage("§8[§bKryonAC§8] §aFrozen §f" + target.getName() + " §afor screenshare.");
                    } else {
                        // Staffer not on this server yet — freeze target anyway
                        plugin.getScreenshareController().freezePlayer(target.getUniqueId());
                        plugin.getLogger().info("Pre-froze " + targetName + " via cross-server request");
                    }
                });
                return;
            }

            if ("Report".equals(action)) {
                String reporterName = in.readUTF();
                String targetName = in.readUTF();
                String reason = in.readUTF();
                String sourceServer = in.readUTF();

                Bukkit.getScheduler().runTask(plugin, () -> {
                    String formatted = MessageUtil.translateHexColorCodes(
                        "&#00D6FF&lK&#55E4FF&lr&#AAF1FF&ly&#FFFFFF&lo&#D7FCFF&ln&#AFF8FF&lA&#87F5FF&lC §8» §b[Report] §f" + reporterName + " §7reported §f" + targetName + " §7on §f" + sourceServer + " §7for: §f" + reason);
                    for (Player staff : Bukkit.getOnlinePlayers()) {
                        if (staff.hasPermission("kryonac.staff") || staff.hasPermission("kryonac.alerts") || staff.hasPermission("kryonac.admin")) {
                            staff.sendMessage(formatted);
                        }
                    }
                });
                return;
            }

            if (!"Alert".equals(action)) return;

            String sourceServer = in.readUTF();
            String playerName = in.readUTF();
            String checkName = in.readUTF();
            String type = in.readUTF();
            String checkKind = in.readUTF();
            String info = in.readUTF();
            double vl = in.readDouble();
            int alertCount = in.readInt();
            String world = in.readUTF();
            String detectionSource = in.readUTF();

            if (plugin.getNetworkCommands() != null) {
                plugin.getNetworkCommands().recordAlert(sourceServer);
            }

            String coloredType = switch (type) {
                case "A" -> "§cA";
                case "B" -> "§eB";
                case "C" -> "§7C";
                default -> "§f" + type;
            };

            String shortInfo = extractShortInfo(info);

            String format = plugin.getLanguageManager().getMessage("security.alerts.format");
            if (format == null || format.isEmpty() || format.contains("[Missing:")) {
                format = "§b[{server}/{world}] §f{player} §8> §f{check} §c{type} §8(VL: §f{total_vl}§8) §7{short_info}";
            } else {
                format = format.replace("{world}", "{server}/{world}");
            }

            String alertText = MessageUtil.translateHexColorCodes(
                    format
                            .replace("{prefix}", "")
                            .replace("{world}", world)
                            .replace("{player}", playerName)
                            .replace("{check}", checkName)
                            .replace("{type}", coloredType)
                            .replace("{check_kind}", checkKind)
                            .replace("{total_vl}", String.valueOf((int) vl))
                            .replace("{amount}", String.valueOf(alertCount))
                            .replace("{short_info}", shortInfo)
                            .replace("{source}", detectionSource)
                            .replace("{server}", sourceServer)
            );

            Bukkit.getScheduler().runTask(plugin, () -> {
                String hoverTemplate = plugin.getLanguageManager().getMessage("security.alerts.hover");
                String hoverText;
                if (hoverTemplate != null && !hoverTemplate.isEmpty() && !hoverTemplate.contains("[Missing:")) {
                    hoverText = hoverTemplate
                            .replace("{ping}", "?")
                            .replace("{info}", info)
                            .replace("{check_kind}", checkKind)
                            .replace("{total_vl}", String.valueOf((int) vl));
                } else {
                    hoverText = "§bServer: §f" + sourceServer + "\n" +
                            "§bInfo: §f" + info + "\n" +
                            "§bDetection: §f" + checkKind + "\n" +
                            "§bVL: §c" + (int) vl;
                }

                TextComponent alertMsg = new TextComponent(alertText);
                alertMsg.setHoverEvent(new HoverEvent(HoverEvent.Action.SHOW_TEXT,
                        new TextComponent[]{new TextComponent(hoverText)}));
                alertMsg.setClickEvent(new ClickEvent(ClickEvent.Action.RUN_COMMAND,
                        "/kryonac follow " + sourceServer + " " + playerName));

                for (UUID staffUUID : plugin.getAlertManager().getAlertsEnabled()) {
                    Player staff = Bukkit.getPlayer(staffUUID);
                    if (staff != null && (staff.hasPermission("kryonac.alerts") || staff.hasPermission("kryonac.admin"))) {
                        staff.spigot().sendMessage(alertMsg);
                    }
                }
            });

        } catch (Exception e) {
            plugin.getLogger().warning("Failed to process proxy alert: " + e.getMessage());
        }
    }

    private String extractShortInfo(String info) {
        if (info == null || info.isEmpty()) return "";
        java.util.regex.Matcher m = java.util.regex.Pattern.compile("([a-zA-Z]+)=\\s*(-?\\d+\\.?\\d*)").matcher(info);
        if (m.find()) {
            return "§7" + m.group(1) + "=" + m.group(2);
        }
        m = java.util.regex.Pattern.compile("\\d+\\.\\d+").matcher(info);
        if (m.find()) {
            return "§7\u0394 " + m.group();
        }
        m = java.util.regex.Pattern.compile("\\d+").matcher(info);
        if (m.find()) {
            return "§7\u0394 " + m.group();
        }
        String shortText = info.length() > 30 ? info.substring(0, 30) + ".." : info;
        return "§7" + shortText;
    }
}
