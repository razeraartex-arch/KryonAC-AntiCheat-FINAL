package com.kryonac.kryonAC.commands;

import com.kryonac.kryonAC.KryonAC;
import com.kryonac.kryonAC.managers.AlertManager;
import com.kryonac.kryonAC.utils.KryonLogger;
import com.kryonac.kryonAC.utils.LanguageManager;
import com.kryonac.kryonAC.utils.MessageUtil;
import net.md_5.bungee.api.chat.ClickEvent;
import net.md_5.bungee.api.chat.HoverEvent;
import net.md_5.bungee.api.chat.TextComponent;
import net.md_5.bungee.api.chat.hover.content.Text;
import org.bukkit.Bukkit;
import org.bukkit.GameMode;
import org.bukkit.Location;
import org.bukkit.entity.Player;
import java.io.ByteArrayOutputStream;
import java.io.DataOutputStream;
import java.util.*;

public class KryonacCommand implements CommandHandler {

    private final KryonAC plugin;
    private final LanguageManager lang;
    private final Set<String> disabledCommands;
    private final ScreenshareCommand screenshareCommand;
    private final BanCommand banCommand;
    private final AlertCommand alertCommand;
    private final NetworkCommands networkCommands;
    private final SetupWizard setupWizard;
    private final Map<String, RunnableOnPlayer> simpleHandlers = new HashMap<>();

    private interface RunnableOnPlayer {
        void run(Player p);
    }

    public KryonacCommand(KryonAC plugin, LanguageManager lang, SetupWizard setupWizard, NetworkCommands networkCommands,
                          ScreenshareCommand screenshareCommand, BanCommand banCommand, AlertCommand alertCommand) {
        this.plugin = plugin;
        this.lang = lang;
        this.setupWizard = setupWizard;
        this.networkCommands = networkCommands;
        this.screenshareCommand = screenshareCommand;
        this.banCommand = banCommand;
        this.alertCommand = alertCommand;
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

    @Override
    public boolean handle(Player p, String[] args) {
        if (args.length == 0) {
            p.sendMessage("§8§m━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━");
            p.sendMessage("               §b§lKryonAC");
            p.sendMessage("§8§m━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━");
            p.sendMessage(" §7General:");
            p.sendMessage("  §8┃ §f/help            §7Command aliases");
            p.sendMessage("  §8┃ §f/alerts          §7Toggle notifications");
            p.sendMessage("  §8┃ §f/verbose         §7Toggle full flag feed");
            p.sendMessage("  §8┃ §f/aclogs <player> §7Flag history");
            p.sendMessage("  §8┃ §f/ping [player]   §7Ping player");
            p.sendMessage("  §8┃ §f/report <p> <r>  §7Report a player");
            p.sendMessage("  §8┃ §f/languageset     §7Change language");
            p.sendMessage("  §8┃ §f/kryonac checks  §7Check status");
            p.sendMessage("  §8┃ §f/kryonac top     §7Top flagged");
            p.sendMessage("  §8┃ §f/kryonac uuid    §7UUID player");
            p.sendMessage(" §7Staff:");
            p.sendMessage("  §8┃ §f/kryonac ss <p>  §7Start screenshare");
            p.sendMessage("  §8┃ §f/spectate <p>    §7Spectate player");
            p.sendMessage("  §8┃ §f/staffmode       §7Staff mode");
            p.sendMessage("  §8┃ §f/kryonac freeze  §7Freeze player");
            p.sendMessage("  §8┃ §f/kryonac ban <p> §7Ban player");
            p.sendMessage("  §8┃ §f/kryonac lag <p> §7Stress test");
            p.sendMessage("  §8┃ §f/kryonac inject  §7Test packet");
            p.sendMessage("  §8┃ §f/kryonac replay  §7Movement replay");
            p.sendMessage("  §8┃ §f/kryonac average §7Score flag");
            p.sendMessage("  §8┃ §f/kryonac invsee  §7View inventory");
            p.sendMessage("  §8┃ §f/kryonac follow  §7Follow on proxy");
            p.sendMessage(" §7Admin:");
            p.sendMessage("  §8┃ §f/kryonac setup   §7Plugin setup");
            p.sendMessage("  §8┃ §f/kryonac reload  §7Reload config");
            p.sendMessage("  §8┃ §f/debug           §7Debug mode");
            p.sendMessage("  §8┃ §f/maxpps [n]      §7Packet limit");
            p.sendMessage("  §8┃ §f/kryonac send    §7Send on proxy");
            p.sendMessage("  §8┃ §f/kryonac network §7Network status");
            p.sendMessage("  §8┃ §f/kryonac lag <p> §7Stress test");
            p.sendMessage("  §8┃ §f/kryonac troubleshoot §7Diagnostics");
            p.sendMessage("§8§m━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━");
            return true;
        }

        String sub = args[0].toLowerCase();

        if (disabledCommands.contains("kryonac:" + sub)
                || (sub.equals("ss") && disabledCommands.contains("kryonac:screenshare"))
                || (sub.equals("screenshare") && disabledCommands.contains("kryonac:ss"))
                || ((sub.equals("ban") || sub.equals("tempban") || sub.equals("punish"))
                    && (disabledCommands.contains("kryonac:ban") || disabledCommands.contains("kryonac:tempban") || disabledCommands.contains("kryonac:punish")))) {
            p.sendMessage(prefix() + msg(p, "no-permission"));
            plugin.getLogger().info("[KryonAC] Blocked disabled subcommand 'kryonac:" + sub + "' for " + p.getName());
            return true;
        }

        return switch (sub) {
            case "verbose" -> {
                if (!p.hasPermission("kryonac.alerts") && !p.hasPermission("kryonac.staff")) { p.sendMessage(prefix() + msg(p, "no-permission")); yield true; }
                boolean on = plugin.getAlertManager().toggleVerbose(p.getUniqueId());
                p.sendMessage(prefix() + (on ? msg(p, "commands.verbose-on") : msg(p, "commands.verbose-off")));
                yield true;
            }
            case "verboseconsole" -> {
                if (!p.hasPermission("kryonac.admin")) { p.sendMessage(prefix() + msg(p, "no-permission")); yield true; }
                plugin.getAlertManager().setVerboseConsole(!plugin.getAlertManager().isVerboseConsole());
                p.sendMessage(prefix() + (plugin.getAlertManager().isVerboseConsole() ? "§bVerbose console §aON" : "§bVerbose console §cOFF"));
                yield true;
            }
            case "help", "?" -> handleHelp(p);

            case "setup" -> {
                if (!p.hasPermission("kryonac.admin")) { p.sendMessage(prefix() + msg(p, "no-permission")); yield true; }
                yield handleSetup(p, args);
            }
            case "checks" -> handleChecks(p);
            case "top" -> handleTop(p);

            case "login" -> handleLogin(p, args);
            case "uuid" -> handleUuid(p, args);

            case "follow" -> {
                if (!p.hasPermission("kryonac.staff")) { p.sendMessage(prefix() + msg(p, "no-permission")); yield true; }
                yield handleFollow(p, args);
            }
            case "return" -> {
                if (!p.hasPermission("kryonac.staff")) { p.sendMessage(prefix() + msg(p, "no-permission")); yield true; }
                yield handleReturn(p);
            }

            case "replay" -> handleReplay(p, args);
            case "stopreplay" -> {
                if (!p.hasPermission("kryonac.staff")) { p.sendMessage(prefix() + msg(p, "no-permission")); yield true; }
                yield handleStopReplay(p);
            }
            case "trailmap" -> handleTrailmap(p, args);

            case "inject" -> handleInject(p, args);
            case "lag" -> handleLag(p, args);

            case "debug" -> {
                if (!p.hasPermission("kryonac.admin")) { p.sendMessage(prefix() + msg(p, "no-permission")); yield true; }
                yield handleDebug(p);
            }
            case "entity" -> handleEntity(p);
            case "maxpps" -> {
                if (!p.hasPermission("kryonac.admin")) { p.sendMessage(prefix() + msg(p, "no-permission")); yield true; }
                yield handleMaxPPS(p, args);
            }
            case "testkb" -> handleTestKB(p, args);
            case "trace" -> handleTrace(p, args);
            case "receivepackets" -> handleReceivePackets(p, args);
            case "scanplugins" -> {
                if (!p.hasPermission("kryonac.admin")) { p.sendMessage(prefix() + msg(p, "no-permission")); yield true; }
                yield handleScanPlugins(p);
            }

            case "superthanks" -> handleSuperThanks(p);
            case "sponsor" -> handleSponsor(p);

            case "broadcast" -> handleBroadcast(p, args);
            case "average" -> handleAverage(p, args);

            case "fullplay" -> {
                String[] subArgs = new String[args.length - 1];
                System.arraycopy(args, 1, subArgs, 0, args.length - 1);
                yield handleFullPlay(p, subArgs);
            }

            case "reload" -> {
                if (!p.hasPermission("kryonac.staff")) { p.sendMessage(prefix() + msg(p, "no-permission")); yield true; }
                plugin.reloadPlugin();
                p.sendMessage(prefix() + "§aKryonAC reloaded!");
                yield true;
            }
            case "info" -> {
                p.sendMessage(prefix() + "§bKryonAC - Advanced Protection");
                p.sendMessage("§7» Status: §aOnline & Protecting");
                p.sendMessage("§7» Engine: §fPacket-Based Detection");
                yield true;
            }
            case "troubleshoot" -> {
                if (!p.hasPermission("kryonac.admin")) { p.sendMessage(prefix() + msg(p, "no-permission")); yield true; }
                plugin.getTroubleshootEngine().handle(p, args);
                yield true;
            }

            case "ss", "screenshare", "freeze", "unfreeze", "invsee", "endersee" ->
                screenshareCommand.handle(p, args);

            case "ban", "tempban", "punish" ->
                banCommand.handle(p, args);

            case "aclogs" -> {
                if (!p.hasPermission("kryonac.staff")) { p.sendMessage(prefix() + msg(p, "no-permission")); yield true; }
                yield alertCommand.handleACLogs(p, args.length > 1 ? Arrays.copyOfRange(args, 1, args.length) : new String[0]);
            }

            case "network" -> {
                if (!p.hasPermission("kryonac.staff")) { p.sendMessage(prefix() + msg(p, "no-permission")); yield true; }
                yield networkCommands.handleNetwork(p);
            }
            case "send" -> {
                if (!p.hasPermission("kryonac.admin")) { p.sendMessage(prefix() + msg(p, "no-permission")); yield true; }
                String[] subArgs = new String[args.length - 1];
                System.arraycopy(args, 1, subArgs, 0, args.length - 1);
                yield networkCommands.handleSend(p, subArgs);
            }
            case "alertnetwork" -> {
                if (!p.hasPermission("kryonac.staff")) { p.sendMessage(prefix() + msg(p, "no-permission")); yield true; }
                String[] subArgs = new String[args.length - 1];
                System.arraycopy(args, 1, subArgs, 0, args.length - 1);
                yield networkCommands.handleAlertNetwork(p, subArgs);
            }
            case "networkstatus" -> {
                if (!p.hasPermission("kryonac.staff")) { p.sendMessage(prefix() + msg(p, "no-permission")); yield true; }
                yield networkCommands.handleNetworkStatus(p);
            }

            default -> {
                if (!p.hasPermission("kryonac.staff")) { p.sendMessage(prefix() + msg(p, "no-permission")); }
                yield true;
            }
        };
    }

    // ── Simple subcommands ──

    private boolean handleHelp(Player p) {
        p.sendMessage("§8§m━━━━━━━━ §b§lKryonAC §8§m━━━━━━━━");
        p.sendMessage("§7» §f/kryonac help §7- Show this help");
        p.sendMessage("§7» §f/kryonac checks §7- List all checks and status");
        p.sendMessage("§7» §f/kryonac info §7- Plugin info");
        p.sendMessage("§7» §f/kryonac reload §7- Reload config");
        p.sendMessage("");
        p.sendMessage("§b§lDetection Commands:");
        p.sendMessage("§7» §f/alerts §7- Toggle alerts");
        p.sendMessage("§7» §f/verbose §7- Toggle every-flag feed");
        p.sendMessage("§7» §f/alertsdelay [ms] §7- Set alert cooldown");
        p.sendMessage("§7» §f/aclogs <player> §7- View alert history");
        p.sendMessage("§7» §f/kryonac average [player] §7- Player flag score");
        p.sendMessage("§7» §f/kryonac top §7- Top flagged players");
        p.sendMessage("");
        p.sendMessage("§b§lStaff Commands:");
        p.sendMessage("§7» §f/kryonac ss <player> §7- Screenshare");
        p.sendMessage("§7» §f/kryonac freeze/unfreeze <player>");
        p.sendMessage("§7» §f/kryonac invsee/endersee <player>");
        p.sendMessage("§7» §f/kryonac follow <server> <player>");
        p.sendMessage("§7» §f/kryonac return §7- Return to prev loc");
        p.sendMessage("§7» §f/kryonac ban <player> [reason]");
        p.sendMessage("§7» §f/kryonac lag <player> §7- Stress test");
        p.sendMessage("§7» §f/kryonac inject <player> §7- Block inject test");
        p.sendMessage("§7» §f/kryonac replay <player>");
        p.sendMessage("§7» §f/kryonac uuid <player>");
        p.sendMessage("§7» §f/report <player> <reason>");
        p.sendMessage("§7» §f/spectate <player>");
        p.sendMessage("");
        p.sendMessage("§b§lNetwork Commands:");
        p.sendMessage("§7» §f/kryonac network §7- Network info");
        p.sendMessage("§7» §f/kryonac send <player> <server>");
        p.sendMessage("§7» §f/kryonac alertnetwork <server> <msg>");
        p.sendMessage("§7» §f/kryonac networkstatus");
        p.sendMessage("");
        p.sendMessage("§b§lAdmin Commands:");
        p.sendMessage("§7» §f/kryonac fullplay <player>");
        p.sendMessage("§7» §f/kryonac broadcast <msg>");
        p.sendMessage("§7» §f/kryonac troubleshoot [action]");
        p.sendMessage("§7» §f/kryonac debug");
        p.sendMessage("§7» §f/staffmode, /debug, /maxpps, /languageset");
        p.sendMessage("§8§m━━━━━━━━━━━━━━━━━━━━━━");
        return true;
    }

    private boolean handleSetup(Player p, String[] args) {
        if (args.length == 1) {
            setupWizard.start(p);
        } else {
            setupWizard.handleClick(p, args[1]);
        }
        return true;
    }

    private boolean handleChecks(Player p) {
        if (!p.hasPermission("kryonac.staff")) { p.sendMessage(prefix() + msg(p, "no-permission")); return true; }
        var checks = plugin.getRegisteredChecks();
        p.sendMessage("§8§m━━━━━━ §b§lKryonAC Checks §8§m━━━━━━");
        p.sendMessage("§7Total: §f" + checks.size() + " §7checks registered");
        for (var check : checks) {
            String status = check.isEnabled() ? "§a✔" : "§c✘";
            p.sendMessage("  " + status + " §f" + check.getCheckType().getDisplayName()
                    + " §8(§7" + check.getCheckType().getCheckKind().getDisplayName()
                    + "§8) §7[" + check.getCheckType().getDefaultSeverity() + "§7]");
        }
        p.sendMessage("§8§m━━━━━━━━━━━━━━━━━━━━━━");
        return true;
    }

    private boolean handleTop(Player p) {
        if (!p.hasPermission("kryonac.staff")) { p.sendMessage(prefix() + msg(p, "no-permission")); return true; }
        AlertManager am = plugin.getAlertManager();
        var sorted = new ArrayList<Map.Entry<UUID, Double>>();
        for (Map.Entry<UUID, Map<String, Double>> entry : am.getAllPlayersVL().entrySet()) {
            double total = 0;
            for (double v : entry.getValue().values()) total += v;
            if (total > 0) sorted.add(new AbstractMap.SimpleEntry<>(entry.getKey(), total));
        }
        sorted.sort((a, b) -> Double.compare(b.getValue(), a.getValue()));
        p.sendMessage("§8§m━━━━━━ §b§lTop Flagged §8§m━━━━━━");
        if (sorted.isEmpty()) {
            p.sendMessage("  §7No flagged players.");
        } else {
            int limit = Math.min(10, sorted.size());
            for (int i = 0; i < limit; i++) {
                Map.Entry<UUID, Double> e = sorted.get(i);
                String name = Bukkit.getOfflinePlayer(e.getKey()).getName();
                if (name == null) name = e.getKey().toString().substring(0, 8);
                String color = i == 0 ? "§c" : i < 3 ? "§e" : "§7";
                p.sendMessage("  " + color + "#" + (i + 1) + " §f" + name + " §8- §7VL: §f" + String.format("%.1f", e.getValue()));
            }
        }
        p.sendMessage("§8§m━━━━━━━━━━━━━━━━━━━━━━");
        return true;
    }

    private boolean handleLogin(Player p, String[] args) {
        if (args.length < 4) {
            p.sendMessage(prefix() + "§cUsage: §f/kryonac login <username> <password> <pin>");
            return true;
        }
        if (plugin.getLoginAuthManager().isAuthenticated(p)) {
            p.sendMessage(prefix() + "§aYou are already authenticated.");
            return true;
        }
        var result = plugin.getLoginAuthManager().login(p, args[1], args[2], args[3]);
        switch (result) {
            case SUCCESS -> p.sendMessage(prefix() + "§aAuthentication successful! All commands are now available.");
            case WRONG_PASSWORD -> p.sendMessage(prefix() + "§cWrong password. " + plugin.getLoginAuthManager().getRemainingAttempts(p) + " attempts remaining.");
            case WRONG_PIN -> p.sendMessage(prefix() + "§cWrong PIN. " + plugin.getLoginAuthManager().getRemainingAttempts(p) + " attempts remaining.");
            case NOT_FOUND -> p.sendMessage(prefix() + "§cStaff account not found. Check your username.");
            case ALREADY_AUTHENTICATED -> p.sendMessage(prefix() + "§aYou are already authenticated.");
            case BANNED -> {
                long remaining = plugin.getLoginAuthManager().getBanTimeRemaining(p);
                p.sendMessage(prefix() + "§cToo many failed login attempts. Banned for " + (remaining / 60000) + " more minutes.");
            }
        }
        return true;
    }

    private boolean handleUuid(Player p, String[] args) {
        if (!p.hasPermission("kryonac.getuuid")) { p.sendMessage(prefix() + msg(p, "no-permission")); return true; }
        if (args.length < 2) { p.sendMessage(prefix() + "§cUsage: §f/kryonac uuid <player>"); return true; }
        Player target = Bukkit.getPlayer(args[1]);
        if (target == null) { p.sendMessage(prefix() + msg(p, "commands.player-not-found")); return true; }
        TextComponent msg = new TextComponent(prefix() + "§f" + target.getName() + "'s UUID: §b" + target.getUniqueId().toString());
        msg.setClickEvent(new ClickEvent(ClickEvent.Action.COPY_TO_CLIPBOARD, target.getUniqueId().toString()));
        msg.setHoverEvent(new HoverEvent(HoverEvent.Action.SHOW_TEXT, new Text[]{new Text("§aClick to copy UUID")}));
        p.spigot().sendMessage(msg);
        return true;
    }

    private boolean handleFollow(Player p, String[] args) {
        if (args.length < 3) { p.sendMessage(prefix() + "§cUsage: §f/kryonac follow <server> <player>"); return true; }
        String targetServer = args[1];
        String targetPlayer = args[2];
        plugin.saveReturnPoint(p);
        plugin.sendReturnPoint(p.getUniqueId(), plugin.getProxyServerName(),
                p.getWorld().getName(), p.getLocation().getX(), p.getLocation().getY(), p.getLocation().getZ(),
                p.getLocation().getYaw(), p.getLocation().getPitch());
        plugin.sendSpectateRequest(p.getUniqueId(), targetPlayer, targetServer);
        try {
            ByteArrayOutputStream b = new ByteArrayOutputStream();
            DataOutputStream out = new DataOutputStream(b);
            out.writeUTF("Connect");
            out.writeUTF(targetServer);
            p.sendPluginMessage(plugin, "BungeeCord", b.toByteArray());
        } catch (Exception e) { KryonLogger.staticWarn("CommandManager", "Error: " + e.getMessage());
            Bukkit.dispatchCommand(p, "server " + targetServer);
        }
        return true;
    }

    private boolean handleReturn(Player p) {
        var screenshareService = plugin.getScreenshareService();
        if (screenshareService == null) { p.sendMessage(prefix() + "§cScreenshare service not available."); return true; }
        var rp = screenshareService.getReturnPoints().remove(p.getUniqueId());
        if (rp == null) { p.sendMessage(prefix() + "§cNo return point saved. Use §f/spectate §cor §f/kryonac follow§c first."); return true; }
        String currentServer = plugin.getProxyServerName();
        if (rp.server.equals(currentServer)) {
            org.bukkit.World w = Bukkit.getWorld(rp.world);
            if (w == null) { p.sendMessage(prefix() + "§cReturn world no longer exists."); return true; }
            p.setGameMode(GameMode.SPECTATOR);
            p.teleport(new Location(w, rp.x, rp.y, rp.z, rp.yaw, rp.pitch));
            p.setGameMode(GameMode.SURVIVAL);
            p.sendMessage(prefix() + "§aReturned to your previous location.");
        } else {
            p.sendMessage(prefix() + "§aReturning to your original server...");
            try {
                ByteArrayOutputStream b = new ByteArrayOutputStream();
                DataOutputStream out = new DataOutputStream(b);
                out.writeUTF("Connect");
                out.writeUTF(rp.server);
                p.sendPluginMessage(plugin, "BungeeCord", b.toByteArray());
            } catch (Exception e) { KryonLogger.staticWarn("CommandManager", "Error: " + e.getMessage());
                Bukkit.dispatchCommand(p, "server " + rp.server);
            }
        }
        return true;
    }

    private boolean handleReplay(Player p, String[] args) {
        if (!p.hasPermission("kryonac.staff")) { p.sendMessage(prefix() + msg(p, "no-permission")); return true; }
        if (args.length < 2) { p.sendMessage(prefix() + "§cUsage: §f/kryonac replay <player>"); return true; }
        plugin.getReplayManager().startPlayback(p, args[1]);
        return true;
    }

    private boolean handleStopReplay(Player p) {
        plugin.getReplayManager().stopPlayback(p);
        return true;
    }

    private boolean handleTrailmap(Player p, String[] args) {
        if (!p.hasPermission("kryonac.staff")) { p.sendMessage(prefix() + msg(p, "no-permission")); return true; }
        if (args.length < 2) { p.sendMessage(prefix() + "§cUsage: §f/kryonac trailmap <player>"); return true; }
        plugin.getReplayManager().showTrail(p, args[1]);
        return true;
    }

    private boolean handleInject(Player p, String[] args) {
        if (!p.hasPermission("kryonac.admin")) { p.sendMessage(prefix() + msg(p, "no-permission")); return true; }
        if (args.length < 2) { p.sendMessage(prefix() + "§cUsage: §f/kryonac inject <player>"); return true; }
        Player target = Bukkit.getPlayerExact(args[1]);
        if (target == null) { p.sendMessage(prefix() + "§cPlayer not found."); return true; }
        if (target == p) { p.sendMessage(prefix() + "§cYou cannot inject yourself."); return true; }
        Location originalLoc = target.getLocation().clone();
        org.bukkit.block.Block front = target.getTargetBlockExact(4);
        if (front == null || front.getType().isAir()) { p.sendMessage(prefix() + "§cTarget must be facing a solid block."); return true; }
        Location injectLoc = front.getLocation().add(0.5, 0.5, 0.5);
        p.sendMessage(prefix() + "§7Injecting §f" + target.getName() + " §7into §f" + front.getType().name() + "§7...");
        boolean wasInvuln = target.isInvulnerable();
        target.setInvulnerable(true);
        target.teleport(injectLoc);
        Bukkit.getScheduler().runTaskLater(plugin, () -> {
            Location after = target.getLocation();
            double moved = after.distanceSquared(injectLoc);
            boolean corrected = moved > 0.3;
            target.teleport(originalLoc);
            target.setInvulnerable(wasInvuln);
            var report = new StringBuilder();
            report.append(prefix()).append("§7Inject report for §f").append(target.getName()).append("§8:\n");
            report.append("  §8├─ §7Block: §f").append(front.getType().name()).append("\n");
            if (corrected) {
                report.append("  §8├─ §7Corrected: §aYes §8(< 2 ticks)\n");
                report.append("  §8└─ §7Verdict: §a§lLEGIT");
            } else {
                boolean stillInBlock = !after.getBlock().getType().isAir();
                report.append("  §8├─ §7Corrected: §cNo\n");
                report.append("  §8├─ §7Stayed in block: ").append(stillInBlock ? "§cYes" : "§eMoved but not corrected").append("\n");
                report.append("  §8└─ §7Verdict: §c§lSUSPICIOUS");
            }
            p.sendMessage(report.toString());
        }, 2L);
        return true;
    }

    private boolean handleLag(Player p, String[] args) {
        if (!p.hasPermission("kryonac.admin")) { p.sendMessage(prefix() + msg(p, "no-permission")); return true; }
        if (args.length < 2) { p.sendMessage(prefix() + "§cUsage: §f/kryonac lag <player> [1-10]"); return true; }
        Player target = Bukkit.getPlayerExact(args[1]);
        if (target == null) { p.sendMessage(prefix() + "§cPlayer not found."); return true; }
        int intensity = 5;
        if (args.length >= 3) {
            try {
                intensity = Integer.parseInt(args[2]);
                if (intensity < 1 || intensity > 10) {
                    p.sendMessage(prefix() + "§cIntensity must be 1-10.");
                    return true;
                }
            } catch (NumberFormatException e) {
                p.sendMessage(prefix() + "§cInvalid number: §f" + args[2]);
                return true;
            }
        }
        String fpsDisplay = plugin.getStressTester().getFpsDisplay(target.getUniqueId());
        boolean started = plugin.getStressTester().toggle(p, target, intensity);
        if (started) {
            p.sendMessage("§8  §7Estimated FPS: " + fpsDisplay);
            p.sendMessage("§8  §7If cheats trigger on hidden entities \u2192 auto-flag.");
        }
        return true;
    }

    private boolean handleDebug(Player p) {
        p.sendMessage(prefix() + "§b=== KryonAC Debug Info ===");
        p.sendMessage("§7\u00bb Ping: §f" + p.getPing() + "ms");
        p.sendMessage("§7\u00bb Location: §f" + p.getLocation());
        p.sendMessage("§7\u00bb Gamemode: §f" + p.getGameMode());
        return true;
    }

    private boolean handleEntity(Player p) {
        p.sendMessage(prefix() + "§bEntity Analysis:");
        p.sendMessage("§7\u00bb Total Entities: §f" + p.getWorld().getEntities().size());
        p.sendMessage("§7\u00bb Nearby Entities (32 blocks): §f" + p.getNearbyEntities(32, 32, 32).size());
        return true;
    }

    private boolean handleMaxPPS(Player p, String[] args) {
        if (args.length < 2) { p.sendMessage(prefix() + "§bMax packets per second: §f" + plugin.getMaxPPS()); return true; }
        try {
            long pps = Long.parseLong(args[1]);
            plugin.setMaxPPS(pps);
            p.sendMessage(prefix() + "§aMax packets per second set to: §f" + pps);
        } catch (NumberFormatException e) {
            p.sendMessage(prefix() + msg(p, "commands.invalid-number"));
        }
        return true;
    }

    /** /kryonac trace export <player> [minutes]: the player's movement trace as a CSV the replay test can read. */
    private boolean handleTrace(Player p, String[] args) {
        if (args.length < 3 || !args[1].equalsIgnoreCase("export")) {
            p.sendMessage(prefix() + "§cUsage: §f/kryonac trace export <player> [minutes]");
            return true;
        }
        var db = plugin.getDatabaseManager();
        if (db == null || !db.isEnabled()) {
            p.sendMessage(prefix() + "§cThe database is not available.");
            return true;
        }
        long minutes = 10;
        if (args.length >= 4) {
            try {
                minutes = Math.max(1, Math.min(1440, Long.parseLong(args[3])));
            } catch (NumberFormatException e) {
                p.sendMessage(prefix() + "§cMinutes must be a number.");
                return true;
            }
        }
        String name = args[2];
        long since = System.currentTimeMillis() - minutes * 60_000L;
        java.io.File dir = new java.io.File(plugin.getDataFolder(), "trace-exports");
        dir.mkdirs();
        java.io.File out = new java.io.File(dir,
                name.replaceAll("[^A-Za-z0-9_]", "_") + "-" + System.currentTimeMillis() + ".csv");
        Bukkit.getScheduler().runTaskAsynchronously(plugin, () -> {
            int rows = db.exportTraceCsv(name, since, out);
            Bukkit.getScheduler().runTask(plugin, () -> p.sendMessage(prefix() + (rows < 0
                    ? "§cThe export failed, see the console."
                    : "§aExported §f" + rows + " §arows to §f" + out.getPath())));
        });
        return true;
    }

    private boolean handleTestKB(Player p, String[] args) {
        if (args.length < 3) { p.sendMessage(prefix() + "§cUsage: §f/kryonac testkb <player> <weak/medium/strong>"); return true; }
        Player target = Bukkit.getPlayer(args[1]);
        if (target == null) { p.sendMessage(prefix() + msg(p, "commands.player-not-found")); return true; }
        String strength = args[2].toLowerCase();
        org.bukkit.util.Vector velocity = switch (strength) {
            case "weak" -> new org.bukkit.util.Vector(1, 0.5, 0);
            case "medium" -> new org.bukkit.util.Vector(2, 1, 0);
            case "strong" -> new org.bukkit.util.Vector(3, 1.5, 0);
            default -> null;
        };
        if (velocity == null) { p.sendMessage(prefix() + "§cUsage: /kryonac testkb <player> <weak/medium/strong>"); return true; }
        for (com.kryonac.kryonAC.checks.Check check : plugin.getRegisteredChecks()) {
            if (check instanceof com.kryonac.kryonAC.checks.combat.Velocity velocityCheck) {
                velocityCheck.markKnockback(target.getUniqueId());
            }
        }
        target.setVelocity(velocity);
        p.sendMessage(prefix() + "§aTest knockback sent to §f" + target.getName());
        return true;
    }

    private boolean handleReceivePackets(Player p, String[] args) {
        if (args.length < 2) { p.sendMessage(prefix() + "§cUsage: §f/kryonac receivepackets <player> [timeout-ms]"); return true; }
        Player target = Bukkit.getPlayer(args[1]);
        if (target == null) { p.sendMessage(prefix() + msg(p, "commands.player-not-found")); return true; }
        ReceivePacketsCommand rpc = plugin.getReceivePacketsCommand();
        if (rpc == null) { p.sendMessage(prefix() + "§cReceivePackets not available (PacketEvents not loaded)."); return true; }
        String[] subArgs = new String[args.length - 1];
        System.arraycopy(args, 1, subArgs, 0, args.length - 1);
        rpc.onCommand(p, null, "receivepackets", subArgs);
        return true;
    }

    private boolean handleScanPlugins(Player p) {
        p.sendMessage(prefix() + "§eScanning " + plugin.getServer().getPluginManager().getPlugins().length + " plugins for backdoor signatures...");
        com.kryonac.kryonAC.security.PluginBackdoorScanner scanner = plugin.getBackdoorScanner();
        if (scanner == null) { p.sendMessage(prefix() + "§cBackdoor scanner not initialized."); return true; }
        java.util.List<String> findings = scanner.scanAndReport();
        if (findings.isEmpty()) {
            p.sendMessage(prefix() + "§aNo backdoor signatures found. Server is clean.");
        } else {
            p.sendMessage(prefix() + "§c§l" + findings.size() + " suspicious finding(s):");
            for (String f : findings) {
                p.sendMessage("  §8» §f" + f);
            }
            p.sendMessage(prefix() + "§7Remove the flagged plugins from plugins/ and restart.");
        }
        return true;
    }

    private boolean handleSuperThanks(Player p) {
        var translations = new LinkedHashMap<String, String>();
        translations.put("en", "I want to thank Minecassia for supporting and participating in this plugin, especially the owner GoodGuss! I also want to thank Klotsiplaneet, the Estonian server that gave me one of the best receptions of all the servers I've played on, and their wonderful team \u2764");
        translations.put("it", "Voglio ringraziare Minecassia per aver supportato e partecipato a questo plugin, specialmente il proprietario GoodGuss! Voglio anche ringraziare Klotsiplaneet, il server estone che mi ha dato una delle migliori accoglienze tra tutti i server in cui ho giocato, e il loro meraviglioso team \u2764");
        translations.put("es", "Quiero agradecer a Minecassia por apoyar y participar en este plugin, especialmente al due\u00f1o GoodGuss! Tambi\u00e9n quiero agradecer a Klotsiplaneet, el servidor estonio que me dio una de las mejores acogidas de todos los servidores en los que he jugado, y a su maravilloso equipo (Feliz cumplea\u00f1os Lexi\u2764)");
        translations.put("fr", "Je tiens \u00e0 remercier Minecassia pour son soutien et sa participation \u00e0 ce plugin, en particulier le propri\u00e9taire GoodGuss! Je tiens \u00e9galement \u00e0 remercier Klotsiplaneet, le serveur estonien qui m'a offert l'un des meilleurs accueils parmi tous les serveurs o\u00f9 j'ai jou\u00e9, et leur merveilleuse \u00e9quipe \u2764");
        translations.put("de", "Ich m\u00f6chte mich bei Minecassia bedanken, dass sie dieses Plugin unterst\u00fctzt und daran teilgenommen hat, besonders dem Besitzer GoodGuss! Ich m\u00f6chte mich auch bei Klotsiplaneet bedanken, dem estnischen Server, der mir einen der besten Empf\u00e4nge aller Server, auf denen ich gespielt habe, bereitet hat, und ihrem wunderbaren Team \u2764");
        translations.put("pt", "Quero agradecer \u00e0 Minecassia por apoiar e participar deste plugin, especialmente ao propriet\u00e1rio GoodGuss! Quero tamb\u00e9m agradecer ao Klotsiplaneet, o servidor estoniano que me deu uma das melhores recep\u00e7\u00f5es de todos os servidores em que joguei, e \u00e0 sua maravilhosa equipe \u2764");
        translations.put("ru", "\u042f \u0445\u043e\u0447\u0443 \u043f\u043e\u0431\u043b\u0430\u0433\u043e\u0434\u0430\u0440\u0438\u0442\u044c Minecassia \u0437\u0430 \u043f\u043e\u0434\u0434\u0435\u0440\u0436\u043a\u0443 \u0438 \u0443\u0447\u0430\u0441\u0442\u0438\u0435 \u0432 \u044d\u0442\u043e\u043c \u043f\u043b\u0430\u0433\u0438\u043d\u0435, \u043e\u0441\u043e\u0431\u0435\u043d\u043d\u043e \u0432\u043b\u0430\u0434\u0435\u043b\u044c\u0446\u0430 GoodGuss! \u0422\u0430\u043a\u0436\u0435 \u0445\u043e\u0447\u0443 \u043f\u043e\u0431\u043b\u0430\u0433\u043e\u0434\u0430\u0440\u0438\u0442\u044c Klotsiplaneet, \u044d\u0441\u0442\u043e\u043d\u0441\u043a\u0438\u0439 \u0441\u0435\u0440\u0432\u0435\u0440, \u043a\u043e\u0442\u043e\u0440\u044b\u0439 \u043e\u043a\u0430\u0437\u0430\u043b \u043c\u043d\u0435 \u043e\u0434\u0438\u043d \u0438\u0437 \u043b\u0443\u0447\u0448\u0438\u0445 \u043f\u0440\u0438\u0435\u043c\u043e\u0432 \u0441\u0440\u0435\u0434\u0438 \u0432\u0441\u0435\u0445 \u0441\u0435\u0440\u0432\u0435\u0440\u043e\u0432, \u0433\u0434\u0435 \u044f \u0438\u0433\u0440\u0430\u043b, \u0438 \u0438\u0445 \u0437\u0430\u043c\u0435\u0447\u0430\u0442\u0435\u043b\u044c\u043d\u0443\u044e \u043a\u043e\u043c\u0430\u043d\u0434\u0443 \u2764");
        translations.put("zh", "\u6211\u8981\u611f\u8c22Minecassia\u5bf9\u8fd9\u4e2a\u63d2\u4ef6\u7684\u652f\u6301\u548c\u53c2\u4e0e\uff0c\u7279\u522b\u662f\u6240\u6709\u8005GoodGuss\uff01\u6211\u8fd8\u8981\u611f\u8c22Klotsiplaneet\uff0c\u8fd9\u4e2a\u7231\u6c99\u5c3c\u4e9a\u670d\u52a1\u5668\u7ed9\u4e86\u6211\u6240\u6709\u73a9\u8fc7\u7684\u670d\u52a1\u5668\u4e2d\u6700\u597d\u7684\u63a5\u5f85\u4e4b\u4e00\uff0c\u4ee5\u53ca\u4ed6\u4eec\u51fa\u8272\u7684\u56e2\u961f \u2764");
        translations.put("ja", "Minecassia\u304c\u3053\u306e\u30d7\u30e9\u30b0\u30a4\u30f3\u3092\u30b5\u30dd\u30fc\u30c8\u3057\u53c2\u52a0\u3057\u3066\u304f\u308c\u305f\u3053\u3068\u306b\u611f\u8b1d\u3057\u307e\u3059\u3001\u7279\u306b\u30aa\u30fc\u30ca\u30fc\u306eGoodGuss\uff01\u307e\u305f\u3001Klotsiplaneet\u3001\u79c1\u304c\u30d7\u30ec\u30a4\u3057\u305f\u3059\u3079\u3066\u306e\u30b5\u30fc\u30d0\u30fc\u306e\u4e2d\u3067\u6700\u9ad8\u306e\u6b53\u8fce\u3092\u3057\u3066\u304f\u308c\u305f\u30a8\u30b9\u30c8\u30cb\u30a2\u306e\u30b5\u30fc\u30d0\u30fc\u3068\u3001\u305d\u306e\u7d20\u6674\u3089\u3057\u3044\u30c1\u30fc\u30e0\u306b\u3082\u611f\u8b1d\u3057\u307e\u3059 \u2764");
        translations.put("ar", "\u0623\u0648\u062f \u0623\u0646 \u0623\u0634\u0643\u0631 Minecassia \u0639\u0644\u0649 \u062f\u0639\u0645\u0647\u0627 \u0648\u0645\u0634\u0627\u0631\u0643\u062a\u0647\u0627 \u0641\u064a \u0647\u0630\u0627 \u0627\u0644\u0628\u0644\u0627\u062c\u064a\u0646\u060c \u0648\u062e\u0627\u0635\u0629 \u0627\u0644\u0645\u0627\u0644\u0643 GoodGuss! \u0643\u0645\u0627 \u0623\u0648\u062f \u0623\u0646 \u0623\u0634\u0643\u0631 Klotsiplaneet\u060c \u0627\u0644\u0633\u064a\u0631\u0641\u0631 \u0627\u0644\u0625\u0633\u062a\u0648\u0646\u064a \u0627\u0644\u0630\u064a \u0642\u062f\u0645 \u0644\u064a \u0648\u0627\u062d\u062f\u0629 \u0645\u0646 \u0623\u0641\u0636\u0644 \u0627\u0644\u0627\u0633\u062a\u0642\u0628\u0627\u0644\u0627\u062a \u0628\u064a\u0646 \u062c\u0645\u064a\u0639 \u0627\u0644\u0633\u064a\u0631\u0641\u0631\u0627\u062a \u0627\u0644\u062a\u064a \u0644\u0639\u0628\u062a \u0641\u064a\u0647\u0627\u060c \u0648\u0641\u0631\u064a\u0642\u0647\u0645 \u0627\u0644\u0631\u0627\u0626\u0639 \u2764");
        translations.put("in", "\u092e\u0948\u0902 Minecassia \u0915\u094b \u0907\u0938 \u092a\u094d\u0932\u0917\u0907\u0928 \u0915\u093e \u0938\u092e\u0930\u094d\u0925\u0928 \u0915\u0930\u0928\u0947 \u0914\u0930 \u0907\u0938\u092e\u0947\u0902 \u092d\u093e\u0917 \u0932\u0947\u0928\u0947 \u0915\u0947 \u0932\u093f\u090f \u0927\u0928\u094d\u092f\u0935\u093e\u0926 \u0926\u0947\u0928\u093e \u091a\u093e\u0939\u0924\u093e \u0939\u0942\u0901, \u0935\u093f\u0936\u0947\u0937 \u0930\u0942\u092a \u0938\u0947 \u092e\u093e\u0932\u093f\u0915 GoodGuss! \u092e\u0948\u0902 Klotsiplaneet, \u090f\u0938\u094d\u091f\u094b\u0928\u093f\u092f\u093e\u0908 \u0938\u0930\u094d\u0935\u0930 \u0915\u094b \u092d\u0940 \u0927\u0928\u094d\u092f\u0935\u093e\u0926 \u0926\u0947\u0928\u093e \u091a\u093e\u0939\u0924\u093e \u0939\u0942\u0901, \u091c\u093f\u0938\u0928\u0947 \u092e\u0941\u091d\u0947 \u0909\u0928 \u0938\u092d\u0940 \u0938\u0930\u094d\u0935\u0930\u094b\u0902 \u092e\u0947\u0902 \u0938\u0947 \u0938\u092c\u0938\u0947 \u0905\u091a\u094d\u091b\u093e \u0938\u094d\u0935\u093e\u0917\u0924 \u0926\u093f\u092f\u093e \u091c\u0939\u093e\u0901 \u092e\u0948\u0902\u0928\u0947 \u0916\u0947\u0932\u093e \u0939\u0948, \u0914\u0930 \u0909\u0928\u0915\u0940 \u0905\u0926\u094d\u092d\u0941\u0924 \u091f\u0940\u092e \u2764");
        translations.put("et", "Ma tahan t\u00e4nada Minecassiat selle plugina toetamise ja selles osalemise eest, eriti omanikku GoodGuss! Samuti tahan t\u00e4nada klotsiplaneeti, Eesti serverit, kes andis mulle \u00fche parima vastuv\u00f5tu k\u00f5igist serveritest, kus ma m\u00e4nginud olen, ja nende imelist meeskonda \u2764");
        String playerLang = plugin.getLanguageManager().getPlayerLanguage(p);
        String message = translations.getOrDefault(playerLang, translations.get("en"));
        p.sendMessage(MessageUtil.translateHexColorCodes("&#00D6FF&lK&#55E4FF&lr&#AAF1FF&ly&#FFFFFF&lo&#D7FCFF&ln&#AFF8FF&lA&#87F5FF&lC \u00a78\u00bb &f" + message));
        return true;
    }

    private boolean handleSponsor(Player p) {
        p.sendMessage(prefix() + "\u00a7eSponsor info coming soon!");
        return true;
    }

    private boolean handleBroadcast(Player p, String[] args) {
        if (!p.hasPermission("kryonac.admin")) { p.sendMessage(prefix() + msg(p, "no-permission")); return true; }
        if (args.length < 2) { p.sendMessage(prefix() + "\u00a7cUsage: \u00a7f/kryonac broadcast <message>"); return true; }
        StringBuilder sb = new StringBuilder();
        for (int i = 1; i < args.length; i++) { if (i > 1) sb.append(" "); sb.append(args[i]); }
        Bukkit.broadcastMessage(prefix() + MessageUtil.translateHexColorCodes(sb.toString()));
        return true;
    }

    private boolean handleAverage(Player p, String[] args) {
        if (!p.hasPermission("kryonac.staff")) { p.sendMessage(prefix() + msg(p, "no-permission")); return true; }
        Player target = args.length < 2 ? p : Bukkit.getPlayer(args[1]);
        if (target == null) { p.sendMessage(prefix() + msg(p, "commands.player-not-found")); return true; }
        AlertManager am = plugin.getAlertManager();
        Map<String, Double> vls = am.getAllVL(target.getUniqueId());
        var logs = am.getAlertLogs(target.getUniqueId(), 86400000);
        if (vls.isEmpty()) {
            p.sendMessage(prefix() + "\u00a7f" + target.getName() + " \u00a77has no recent flags \u2014 \u00a71/10 \u00a77(clean)");
            return true;
        }
        double totalVL = 0; int checkCount = 0;
        for (Map.Entry<String, Double> e : vls.entrySet()) { if (e.getValue() > 0) { totalVL += e.getValue(); checkCount++; } }
        double avgVL = checkCount > 0 ? totalVL / checkCount : 0;
        double intensityScore = Math.min(avgVL / 50.0, 1.0);
        double breadthScore = Math.min(checkCount / (double) plugin.getRegisteredChecks().size(), 1.0);
        double alertScore = Math.min(logs.size() / 50.0, 1.0);
        double score = 1.0 + ((intensityScore * 0.5 + breadthScore * 0.3 + alertScore * 0.2) * 9.0);
        if (score > 10.0) score = 10.0;
        String color = score < 3 ? "\u00a7a" : score < 5 ? "\u00a7e" : score < 7 ? "\u00a76" : "\u00a7c";
        p.sendMessage(prefix() + "\u00a7f" + target.getName() + " \u00a78\u00bb \u00a77Average: " + color + String.format("%.1f", score) + "\u00a77/10");
        p.sendMessage("\u00a78  \u00a77Checks flagged: \u00a7f" + checkCount + " \u00a77| \u00a77Total alerts: \u00a7f" + logs.size());
        for (Map.Entry<String, Double> e : vls.entrySet()) {
            if (e.getValue() > 0) {
                StringBuilder bar = new StringBuilder("\u00a78[");
                double pct = Math.min(e.getValue() / 100.0, 1.0);
                int filled = (int) (pct * 10);
                for (int i = 0; i < 10; i++) {
                    if (i < filled) bar.append(pct < 0.3 ? "\u00a7a\u258c" : pct < 0.6 ? "\u00a7e\u258c" : "\u00a7c\u258c");
                    else bar.append("\u00a77\u258c");
                }
                bar.append("\u00a78]");
                p.sendMessage("\u00a78  \u00a77" + e.getKey() + " \u00a78\u00bb VL: \u00a7f" + String.format("%.1f", e.getValue()) + " " + bar);
            }
        }
        return true;
    }

    private boolean handleFullPlay(Player p, String[] args) {
        if (!p.hasPermission("kryonac.admin")) { p.sendMessage(prefix() + "\u00a7cNo permission."); return true; }
        var fm = plugin.getFullPlayManager();
        var ws = plugin.getFullPlayWebServer();
        if (fm == null || !fm.isEnabled()) { p.sendMessage(prefix() + "\u00a7cFullPlay is not enabled."); return true; }
        if (args.length < 1) { p.sendMessage(prefix() + "\u00a7cUsage: /fullplay <player> [check-name]"); return true; }
        Player target = Bukkit.getPlayer(args[0]);
        if (target == null) { p.sendMessage(prefix() + "\u00a7cPlayer \u00a7f" + args[0] + " \u00a7cis not online."); return true; }
        String checkName = args.length > 1 ? args[1] : "Manual";
        String token = fm.saveRecording(target, checkName);
        if (token == null) { p.sendMessage(prefix() + "\u00a7cNo recording data for \u00a7f" + target.getName()); return true; }
        boolean hasFirebase = fm.getFirebaseUrl() != null && !fm.getFirebaseUrl().isEmpty();
        boolean hasViewer = fm.getViewerUrl() != null && !fm.getViewerUrl().isEmpty();
        String url = hasFirebase && hasViewer ? fm.getViewerUrl() + "/#" + token : ws != null ? ws.getUrl() + "/#" + token : "http://localhost:8765/#" + token;
        p.sendMessage(prefix() + "\u00a7aFullPlay recording saved for \u00a7f" + target.getName());
        p.sendMessage(prefix() + "\u00a77Token: \u00a7f" + token);
        p.sendMessage(prefix() + "\u00a77Open: \u00a7b" + url);
        var msg = new TextComponent(prefix() + "\u00a77Click to open: ");
        var link = new TextComponent("\u00a7b\u00a7l" + url);
        link.setClickEvent(new ClickEvent(ClickEvent.Action.OPEN_URL, url));
        link.setHoverEvent(new HoverEvent(HoverEvent.Action.SHOW_TEXT, new Text[]{new Text("\u00a77Click to open FullPlay replay")}));
        msg.addExtra(link);
        p.spigot().sendMessage(msg);
        return true;
    }

    // ── Tab completions ──

    @Override
    public List<String> tabComplete(String[] args) {
        if (args.length == 1) {
            return List.of("help", "reload", "info", "checks", "top", "troubleshoot", "login", "uuid",
                    "superthanks", "sponsor", "broadcast", "average", "follow", "return", "replay",
                    "stopreplay", "trailmap", "inject", "lag", "ss", "screenshare", "freeze", "unfreeze",
                    "invsee", "endersee", "ban", "tempban", "punish", "aclogs", "network", "send",
                    "alertnetwork", "networkstatus", "fullplay", "debug", "entity", "maxpps",
                    "testkb", "receivepackets", "trace");
        }
        String sub = args[0].toLowerCase();
        return switch (sub) {
            case "average", "uuid", "inject", "trailmap", "lag", "fullplay" ->
                args.length == 2 ? Bukkit.getOnlinePlayers().stream().map(Player::getName).toList() : List.of();
            case "screenshare", "ss" -> {
                if (args.length == 3 && args[1].equalsIgnoreCase("config")) yield List.of("staff", "victim");
                if (args.length == 4 && args[1].equalsIgnoreCase("config")) yield List.of("here");
                if (args.length == 5 && args[1].equalsIgnoreCase("config")) yield List.of("start", "fallback");
                if (args.length == 6 && args[1].equalsIgnoreCase("config")) yield List.of("--confirm");
                if (args.length == 2) yield Bukkit.getOnlinePlayers().stream().map(Player::getName).toList();
                yield List.of();
            }
            case "freeze", "unfreeze", "invsee", "endersee", "ban", "tempban", "punish", "aclogs" ->
                args.length == 2 ? Bukkit.getOnlinePlayers().stream().map(Player::getName).toList() : List.of();
            case "troubleshoot" ->
                args.length == 2 ? List.of("scan", "repair", "backup", "savedata", "killcb", "confirm", "cancel") : List.of();
            case "alertnetwork" -> {
                if (args.length == 2) yield networkCommands.getKnownServers();
                yield List.of();
            }
            case "send" -> {
                if (args.length == 2) yield Bukkit.getOnlinePlayers().stream().map(Player::getName).toList();
                if (args.length == 3) yield List.of("<server>");
                yield List.of();
            }
            default -> List.of();
        };
    }
}
