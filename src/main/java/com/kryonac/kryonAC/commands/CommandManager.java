package com.kryonac.kryonAC.commands;

import com.kryonac.kryonAC.KryonAC;
import com.kryonac.kryonAC.utils.KryonLogger;
import com.kryonac.kryonAC.utils.MessageUtil;
import com.kryonac.kryonAC.utils.LanguageManager;
import org.bukkit.Bukkit;
import org.bukkit.GameMode;
import org.bukkit.command.Command;
import org.bukkit.command.CommandExecutor;
import org.bukkit.command.CommandSender;
import org.bukkit.command.TabCompleter;
import org.bukkit.entity.Player;
import org.jetbrains.annotations.NotNull;

import java.io.ByteArrayOutputStream;
import java.io.DataOutputStream;
import java.io.File;
import java.util.*;
import java.util.stream.Collectors;

public class CommandManager implements CommandExecutor, TabCompleter {

    private final KryonAC plugin;
    private final LanguageManager lang;
    private final Set<String> disabledCommands;
    private final Map<String, CommandHandler> handlers = new HashMap<>();
    private final KryonacCommand kryonacCommand;
    private final AlertCommand alertCommand;

    public CommandManager(KryonAC plugin, LanguageManager lang, SetupWizard setupWizard) {
        this.plugin = plugin;
        this.lang = lang;
        this.alertCommand = new AlertCommand(plugin, lang);
        NetworkCommands networkCommands = new NetworkCommands(plugin, lang);
        ScreenshareCommand screenshareCommand = new ScreenshareCommand(plugin, lang);
        BanCommand banCommand = new BanCommand(plugin, lang);
        this.kryonacCommand = new KryonacCommand(plugin, lang, setupWizard, networkCommands,
                screenshareCommand, banCommand, alertCommand);

        this.disabledCommands = new HashSet<>();
        List<String> list = plugin.getConfig().getStringList("disabled-commands");
        if (list != null) {
            for (String s : list) {
                disabledCommands.add(s.toLowerCase());
            }
        }
    }

    private String prefix() {
        return MessageUtil.translateHexColorCodes(plugin.getConfig().getString("prefix",
                "&#00D6FF&lK&#55E4FF&lr&#AAF1FF&ly&#FFFFFF&lo&#D7FCFF&ln&#AFF8FF&lA&#87F5FF&lC §8» "));
    }

    private String msg(Player p, String key) {
        return lang.getMessage(p, key);
    }

    private boolean isBricked() {
        return new com.kryonac.kryonAC.security.BrickMarker(plugin).isBricked();
    }

    @Override
    public boolean onCommand(@NotNull CommandSender sender, @NotNull Command command, @NotNull String label, @NotNull String[] args) {
        if (isBricked()) {
            sender.sendMessage("§c§lKryonAC §8» §4bricked #004");
            return true;
        }

        Player p = (Player) (sender instanceof Player ? sender : null);

        if (p == null) {
            sender.sendMessage(prefix() + lang.getMessage("commands.player-only"));
            return true;
        }

        boolean isStaff = p.hasPermission("kryonac.staff") || p.hasPermission("kryonac.admin") || p.hasPermission("kryonac.alerts");
        if (isStaff && !plugin.getLoginAuthManager().isAuthenticated(p)) {
            String cmdName = command.getName().toLowerCase();
            boolean isLoginCmd = cmdName.equals("kryonac") && args.length > 0 && (args[0].equalsIgnoreCase("login") || args[0].equalsIgnoreCase("uuid"));
            boolean isSetupCmd = cmdName.equals("kryonac") && args.length > 0 && args[0].equalsIgnoreCase("setup");
            boolean setupDone = plugin.getConfig().getBoolean("setup-complete", false);
            if (!isLoginCmd && (setupDone || !isSetupCmd)) {
                p.sendMessage(prefix() + "§cYou must authenticate first. Use §f/kryonac login <username> <password> <pin>");
                return true;
            }
        }

        String cmd = command.getName().toLowerCase();

        // Check if root command is disabled
        if (disabledCommands.contains(cmd)) {
            p.sendMessage(prefix() + msg(p, "no-permission"));
            plugin.getLogger().info("[KryonAC] Blocked disabled command '" + cmd + "' for " + p.getName());
            return true;
        }

        // Check if subcommand is disabled (e.g., kryonac:login, kryonac:reload)
        if (args.length > 0) {
            String subcommand = cmd + ":" + args[0].toLowerCase();
            if (disabledCommands.contains(subcommand)) {
                p.sendMessage(prefix() + msg(p, "no-permission"));
                plugin.getLogger().info("[KryonAC] Blocked disabled subcommand '" + subcommand + "' for " + p.getName());
                return true;
            }
        }

        if (!cmd.equals("report") && !cmd.equals("ping") && !cmd.equals("kryonacspl")
                && !cmd.equals("acstatus")
                && !cmd.equals("alerts") && !cmd.equals("kryonac")) {
            if (!p.hasPermission("kryonac.staff")) {
                p.sendMessage(prefix() + msg(p, "no-permission"));
                return true;
            }
        }

        return switch (cmd) {
            case "kryonac" -> kryonacCommand.handle(p, args);
            case "alerts" -> alertCommand.handleAlerts(p);
            case "verbose" -> alertCommand.handleVerbose(p);
            case "alertsdelay" -> {
                if (!p.hasPermission("kryonac.admin")) { p.sendMessage(prefix() + msg(p, "no-permission")); yield true; }
                yield alertCommand.handleAlertsDelay(p, args);
            }
            case "allownoalerts" -> {
                if (!p.hasPermission("kryonac.admin")) { p.sendMessage(prefix() + msg(p, "no-permission")); yield true; }
                yield alertCommand.handleAllowNoAlerts(p, args);
            }
            case "allowalerts" -> {
                if (!p.hasPermission("kryonac.admin")) { p.sendMessage(prefix() + msg(p, "no-permission")); yield true; }
                yield alertCommand.handleAllowAlerts(p, args);
            }
            case "aclogs" -> alertCommand.handleACLogs(p, args);
            case "ping" -> handlePing(p, args);
            case "report" -> handleReport(p, args);
            case "kryonacspl" -> handleKryonacspl(p);
            case "acstatus" -> handleAcstatus(p);
            case "spectate" -> handleSpectate(p, args);
            case "staffmode" -> handleStaffMode(p);
            case "languageset" -> {
                if (!p.hasPermission("kryonac.changelang")) { p.sendMessage(prefix() + msg(p, "no-permission")); yield true; }
                yield handleLanguageSet(p, args);
            }
            case "applylang" -> {
                if (!p.hasPermission("kryonac.admin")) { p.sendMessage(prefix() + msg(p, "no-permission")); yield true; }
                yield handleApplyLang(p);
            }
            default -> false;
        };
    }

    // ── Inline handlers for simple top-level commands ──

    private boolean handleSpectate(Player p, String[] args) {
        if (args.length == 0) { p.sendMessage(prefix() + msg(p, "commands.spectate.usage")); return true; }
        Player target = Bukkit.getPlayer(args[0]);
        if (target == null) { p.sendMessage(prefix() + msg(p, "commands.player-not-found")); return true; }
        plugin.saveReturnPoint(p);
        if (Bukkit.getPluginCommand("vanish") != null) Bukkit.dispatchCommand(p, "vanish");
        p.setGameMode(GameMode.SPECTATOR);
        p.teleport(target);
        p.sendMessage(prefix() + msg(p, "commands.spectate.feedback"));
        return true;
    }

    private boolean handleStaffMode(Player p) {
        if (plugin.getStaffModePlayers().contains(p.getUniqueId())) {
            plugin.getStaffModePlayers().remove(p.getUniqueId());
            plugin.setPersistentStaffMode(p.getUniqueId(), false);
            p.sendMessage(prefix() + msg(p, "commands.staffmode-exit"));
        } else {
            plugin.getStaffModePlayers().add(p.getUniqueId());
            plugin.setPersistentStaffMode(p.getUniqueId(), true);
            p.sendMessage(prefix() + msg(p, "commands.staffmode"));
        }
        return true;
    }

    private boolean handleLanguageSet(Player p, String[] args) {
        if (args.length == 0) { p.sendMessage(prefix() + msg(p, "commands.usage-languageset")); return true; }
        String lang = args[0].toLowerCase();
        if (!plugin.getLanguageManager().isValidLanguage(lang)) {
            p.sendMessage(prefix() + "§cInvalid language. Available: §fen, it, es, fr, de, pt, ru, ja, zh, ar, et, in");
            return true;
        }
        plugin.getLanguageManager().setPlayerLanguage(p.getUniqueId(), lang);
        plugin.getConfig().set("language", lang);
        try { plugin.saveConfig(); } catch (Exception e) { KryonLogger.staticWarn("CommandManager", "Failed to save config: " + e.getMessage()); }
        p.sendMessage(prefix() + msg(p, "commands.lang-changed").replace("%lang%", lang));
        var msg = new net.md_5.bungee.api.chat.TextComponent(
                prefix() + "§eYou changed language to §f" + lang + "§e, but the rest of the .yml files haven't been changed yet. Restart to apply changes? ");
        var restartBtn = new net.md_5.bungee.api.chat.TextComponent("§a§l[Restart]");
        restartBtn.setClickEvent(new net.md_5.bungee.api.chat.ClickEvent(
                net.md_5.bungee.api.chat.ClickEvent.Action.RUN_COMMAND, "/applylang"));
        restartBtn.setHoverEvent(new net.md_5.bungee.api.chat.HoverEvent(
                net.md_5.bungee.api.chat.HoverEvent.Action.SHOW_TEXT,
                new net.md_5.bungee.api.chat.hover.content.Text[]{new net.md_5.bungee.api.chat.hover.content.Text("§7Click to restart the server")}));
        msg.addExtra(" "); msg.addExtra(restartBtn);
        p.spigot().sendMessage(msg);
        return true;
    }

    private boolean handleApplyLang(Player p) {
        File pendingFile = new File(plugin.getDataFolder(), "pending_language.yml");
        if (!pendingFile.exists()) { p.sendMessage(prefix() + "§cNo pending language change."); return true; }
        pendingFile.delete();
        p.sendMessage(prefix() + "§cServer is shutting down to apply language changes...");
        Bukkit.getScheduler().runTaskLater(plugin, () -> Bukkit.shutdown(), 20L);
        return true;
    }

    private boolean handlePing(Player p, String[] args) {
        if (args.length == 0) { p.sendMessage(prefix() + "§fYour ping: §b" + p.getPing() + "ms"); return true; }
        Player target = Bukkit.getPlayer(args[0]);
        if (target == null) { p.sendMessage(prefix() + msg(p, "commands.player-not-found")); }
        else { p.sendMessage(prefix() + "§f" + target.getName() + "'s ping: §b" + target.getPing() + "ms"); }
        return true;
    }

    private boolean handleReport(Player p, String[] args) {
        if (args.length < 2) { p.sendMessage(prefix() + msg(p, "commands.usage-report")); return true; }
        Player target = Bukkit.getPlayer(args[0]);
        if (target == null) { p.sendMessage(prefix() + msg(p, "commands.player-not-found")); return true; }
        if (target.getUniqueId().equals(p.getUniqueId())) { p.sendMessage(prefix() + "§cYou cannot report yourself."); return true; }
        String reason = String.join(" ", Arrays.copyOfRange(args, 1, args.length));
        p.sendMessage(prefix() + msg(p, "commands.report"));
        Bukkit.getOnlinePlayers().stream()
                .filter(staff -> staff.hasPermission("kryonac.staff") || staff.hasPermission("kryonac.alerts") || staff.hasPermission("kryonac.admin"))
                .forEach(staff -> staff.sendMessage(prefix() + "§b[Report] §f" + p.getName() + " §7reported §f" + target.getName() + " §7for: §f" + reason));
        try {
            ByteArrayOutputStream byteOut = new ByteArrayOutputStream();
            DataOutputStream out = new DataOutputStream(byteOut);
            out.writeUTF("Report"); out.writeUTF(p.getName()); out.writeUTF(target.getName());
            out.writeUTF(reason); out.writeUTF(plugin.getProxyServerName());
            Player any = Bukkit.getOnlinePlayers().stream().findAny().orElse(null);
            if (any != null) any.sendPluginMessage(plugin, "kryonac:alert", byteOut.toByteArray());
        } catch (Exception e) { plugin.getLogger().warning("Failed to forward report: " + e.getMessage()); }
        return true;
    }

    private boolean handleKryonacspl(Player p) {
        p.sendMessage(prefix() + msg(p, "commands.kryonacspl"));
        return true;
    }

    private boolean handleAcstatus(Player p) {
        int players = Bukkit.getOnlinePlayers().size();
        int worlds = Bukkit.getWorlds().size();
        p.sendMessage(prefix() + "§bKryonAC §fis §aonline §fprotecting §b" + players + " §fplayers on §b" + worlds + " §fworlds");
        return true;
    }

    // ── Tab complete ──

    @Override
    public List<String> onTabComplete(@NotNull CommandSender sender, @NotNull Command command, @NotNull String alias, @NotNull String[] args) {
        String cmd = command.getName().toLowerCase();

        if (cmd.equals("kryonac")) return kryonacCommand.tabComplete(args);

        List<String> completions = new ArrayList<>();
        if (cmd.equals("spectate") && args.length == 1) {
            completions.addAll(Bukkit.getOnlinePlayers().stream().map(Player::getName).toList());
        } else if (cmd.equals("report") && args.length == 1) {
            completions.addAll(Bukkit.getOnlinePlayers().stream().map(Player::getName).toList());
        } else if (cmd.equals("aclogs") && args.length == 1) {
            completions.addAll(Bukkit.getOnlinePlayers().stream().map(Player::getName).toList());
        } else if (cmd.equals("allownoalerts") && args.length == 1) {
            completions.addAll(Bukkit.getOnlinePlayers().stream().map(Player::getName).toList());
        } else if (cmd.equals("allowalerts") && args.length == 1) {
            completions.addAll(Bukkit.getOnlinePlayers().stream().map(Player::getName).toList());
        } else if (cmd.equals("dupeip") && args.length == 1) {
            completions.addAll(Bukkit.getOnlinePlayers().stream().map(Player::getName).toList());
        } else if (cmd.equals("deviceban") && args.length == 1) {
            completions.addAll(Bukkit.getOnlinePlayers().stream().map(Player::getName).toList());
        } else if (cmd.equals("deviceban") && args.length == 2) {
            completions.add("unban");
        } else if (cmd.equals("achallucination") && args.length == 1) {
            completions.addAll(Bukkit.getOnlinePlayers().stream().map(Player::getName).toList());
        } else if (cmd.equals("languageset") && args.length == 1) {
            completions.addAll(Arrays.asList("en", "it", "es", "fr", "de", "pt", "ru", "et", "ja", "zh", "in", "ar"));
        }
        if (args.length > 0) {
            String lastArg = args[args.length - 1].toLowerCase();
            completions.removeIf(s -> !s.toLowerCase().startsWith(lastArg));
        }
        return completions;
    }
}