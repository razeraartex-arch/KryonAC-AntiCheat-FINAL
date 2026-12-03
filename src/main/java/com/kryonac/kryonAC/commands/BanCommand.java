package com.kryonac.kryonAC.commands;

import com.kryonac.kryonAC.KryonAC;
import com.kryonac.kryonAC.utils.LanguageManager;
import com.kryonac.kryonAC.utils.MessageUtil;
import net.md_5.bungee.api.chat.ClickEvent;
import net.md_5.bungee.api.chat.HoverEvent;
import net.md_5.bungee.api.chat.TextComponent;
import net.md_5.bungee.api.chat.hover.content.Text;
import org.bukkit.Bukkit;
import org.bukkit.entity.Player;
import java.util.List;

public class BanCommand implements CommandHandler {

    private final KryonAC plugin;
    private final LanguageManager lang;

    public BanCommand(KryonAC plugin, LanguageManager lang) {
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
        if (args.length == 0) return false;
        String sub = args[0].toLowerCase();
        if (!sub.equals("ban") && !sub.equals("tempban") && !sub.equals("punish")) return false;
        return handleBan(p, args);
    }

    private boolean handleBan(Player p, String[] args) {
        if (!p.hasPermission("kryonac.ban") && !p.hasPermission("kryonac.admin")) {
            p.sendMessage(prefix() + msg(p, "no-permission"));
            return true;
        }
        if (args.length < 2) {
            p.sendMessage(prefix() + "§cUsage: §f/kryonac ban <player>");
            return true;
        }

        String targetName = args[1];
        String reason = args.length >= 3 ? String.join(" ", java.util.Arrays.copyOfRange(args, 2, args.length)) : "Cheating";

        p.sendMessage("§8§m━━━━━━━━━━━━━━━━━━━━━━");
        p.sendMessage("§8[§bKryonAC§8] §cBan menu for §f" + targetName);
        p.sendMessage("§8  §7Reason: §f" + reason);
        p.sendMessage("§8  §7Player online: " + (Bukkit.getPlayerExact(targetName) != null ? "§aYes" : "§cNo (offline / other server)"));

        TextComponent menu = new TextComponent("§8  §7Duration: §f");
        menu.addExtra(buildBanButton("§e[1d]§7", "Tempban 1 day", "/tempban " + targetName + " 1d " + reason));
        menu.addExtra(buildBanButton(" §e[7d]§7", "Tempban 7 days", "/tempban " + targetName + " 7d " + reason));
        menu.addExtra(buildBanButton(" §6[30d]§7", "Tempban 30 days", "/tempban " + targetName + " 30d " + reason));
        menu.addExtra(buildBanButton(" §c[Perm]§7", "Permanent ban", "/ban " + targetName + " " + reason));
        menu.addExtra(buildBanButton(" §7[Cancel]§7", "Cancel", "§7"));
        p.spigot().sendMessage(menu);

        TextComponent reasons = new TextComponent("§8  §7Quick reasons: §f");
        reasons.addExtra(buildBanButton("§7[Combat]§f", "Combat hacks", "/kryonac ban " + targetName + " CombatHacks"));
        reasons.addExtra(buildBanButton(" §7[Movement]§f", "Movement hacks", "/kryonac ban " + targetName + " MovementHacks"));
        reasons.addExtra(buildBanButton(" §7[Blatant]§f", "Blatant cheating", "/kryonac ban " + targetName + " BlatantCheating"));
        reasons.addExtra(buildBanButton(" §7[Evasion]§f", "Ban evasion", "/kryonac ban " + targetName + " BanEvasion"));
        p.spigot().sendMessage(reasons);

        p.sendMessage("§8§m━━━━━━━━━━━━━━━━━━━━━━");
        return true;
    }

    private TextComponent buildBanButton(String label, String hover, String command) {
        TextComponent btn = new TextComponent(label);
        btn.setHoverEvent(new HoverEvent(HoverEvent.Action.SHOW_TEXT,
                new Text[]{new Text(hover)}));
        if (command != null && !command.equals("§7")) {
            btn.setClickEvent(new ClickEvent(ClickEvent.Action.RUN_COMMAND, command));
        }
        return btn;
    }

    @Override
    public List<String> tabComplete(String[] args) {
        if (args.length == 1) return List.of("ban", "tempban", "punish");
        if (args.length == 2) return Bukkit.getOnlinePlayers().stream().map(Player::getName).toList();
        return List.of();
    }
}
