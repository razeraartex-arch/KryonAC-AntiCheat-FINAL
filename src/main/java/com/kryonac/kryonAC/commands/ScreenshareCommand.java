package com.kryonac.kryonAC.commands;

import com.kryonac.kryonAC.KryonAC;
import com.kryonac.kryonAC.utils.LanguageManager;
import com.kryonac.kryonAC.utils.MessageUtil;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.World;
import org.bukkit.entity.Player;
import java.util.List;

public class ScreenshareCommand implements CommandHandler {

    private final KryonAC plugin;
    private final LanguageManager lang;

    public ScreenshareCommand(KryonAC plugin, LanguageManager lang) {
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
        return switch (sub) {
            case "ss", "screenshare" -> handleScreenshare(p, args);
            case "freeze" -> handleFreeze(p, args);
            case "unfreeze" -> handleUnfreeze(p, args);
            case "invsee" -> handleInvSee(p, args);
            case "endersee" -> handleEnderSee(p, args);
            default -> false;
        };
    }

    private boolean handleScreenshare(Player p, String[] args) {
        if (!p.hasPermission("kryonac.admin")) {
            p.sendMessage(prefix() + msg(p, "no-permission"));
            return true;
        }

        if (args.length >= 2 && args[1].equalsIgnoreCase("config")) {
            return handleSsConfig(p, args);
        }

        if (args.length >= 2 && args[1].equalsIgnoreCase("tp") && args.length >= 3) {
            Player target = Bukkit.getPlayerExact(args[2]);
            if (target == null) { p.sendMessage(prefix() + "§cPlayer not found."); return true; }
            if (!plugin.getScreenshareController().isFrozen(target.getUniqueId())) {
                p.sendMessage(prefix() + "§c" + target.getName() + " is not in screenshare.");
                return true;
            }
            p.teleport(target.getLocation());
            p.sendMessage("§8[§bKryonAC§8] §aTeleported to §f" + target.getName());
            return true;
        }

        if (args.length >= 2 && args[1].equalsIgnoreCase("kick") && args.length >= 3) {
            Player target = Bukkit.getPlayerExact(args[2]);
            if (target == null) { p.sendMessage(prefix() + "§cPlayer not found."); return true; }
            if (!plugin.getScreenshareController().isFrozen(target.getUniqueId())) {
                p.sendMessage(prefix() + "§c" + target.getName() + " is not in screenshare.");
                return true;
            }
            String reason = args.length >= 4 ? String.join(" ", java.util.Arrays.copyOfRange(args, 3, args.length)) : "Kicked by staff";
            plugin.getScreenshareController().stopScreenshare(target.getUniqueId());
            target.kickPlayer("§c" + reason);
            p.sendMessage("§8[§bKryonAC§8] §cKicked §f" + target.getName() + " §cfrom screenshare.");
            return true;
        }

        if (args.length < 2) {
            p.sendMessage(prefix() + "§cUsage: §f/kryonac ss <player>");
            return true;
        }

        Player target = Bukkit.getPlayerExact(args[1]);
        if (target == null) {
            p.sendMessage(prefix() + "§cPlayer not found on this server.");
            return true;
        }

        if (plugin.getScreenshareController().isFrozen(target.getUniqueId())) {
            p.sendMessage(prefix() + "§c" + target.getName() + " is already frozen.");
            return true;
        }

        boolean started = plugin.getScreenshareController().startScreenshare(p.getUniqueId(), target.getUniqueId());
        if (started) {
            p.sendMessage("§8[§bKryonAC§8] §aScreenshare started for §f" + target.getName());
        }
        return true;
    }

    private boolean handleSsConfig(Player p, String[] args) {
        if (args.length < 5) {
            p.sendMessage("§8[§bKryonAC§8] §cUsage:");
            p.sendMessage("§8  §f/kryonac ss config (staff|victim) here (start|fallback) --confirm");
            p.sendMessage("§8  §f/kryonac ss config (staff|victim) <x> <y> <z> [world] (start|fallback) --confirm");
            return true;
        }

        String role = args[2].toLowerCase();
        if (!role.equals("staff") && !role.equals("victim")) {
            p.sendMessage(prefix() + "§cRole must be 'staff' or 'victim'.");
            return true;
        }

        String when;
        Location loc;

        if (args[3].equalsIgnoreCase("here")) {
            loc = p.getLocation();
            if (args.length < 5) {
                p.sendMessage(prefix() + "§cUsage: specify (start|fallback)");
                return true;
            }
            when = args[4].toLowerCase();
            if (!when.equals("start") && !when.equals("fallback")) {
                p.sendMessage(prefix() + "§cPhase must be 'start' or 'fallback'.");
                return true;
            }
            if (args.length < 6 || !args[5].equals("--confirm")) {
                p.sendMessage(prefix() + "§cAdd §f--confirm §cto apply this position.");
                return true;
            }
        } else {
            try {
                double x = Double.parseDouble(args[3]);
                double y = Double.parseDouble(args[4]);
                double z = Double.parseDouble(args[5]);
                World world;
                int idx = 6;
                if (idx < args.length && !args[idx].equalsIgnoreCase("start") && !args[idx].equalsIgnoreCase("fallback")) {
                    world = Bukkit.getWorld(args[idx]);
                    if (world == null) {
                        p.sendMessage(prefix() + "§cWorld not found: " + args[idx]);
                        return true;
                    }
                    idx++;
                } else {
                    world = p.getWorld();
                }
                if (idx >= args.length) {
                    p.sendMessage(prefix() + "§cSpecify (start|fallback)");
                    return true;
                }
                when = args[idx].toLowerCase();
                if (!when.equals("start") && !when.equals("fallback")) {
                    p.sendMessage(prefix() + "§cPhase must be 'start' or 'fallback'.");
                    return true;
                }
                idx++;
                if (idx >= args.length || !args[idx].equals("--confirm")) {
                    p.sendMessage(prefix() + "§cAdd §f--confirm §cto apply this position.");
                    return true;
                }
                loc = new Location(world, x, y, z);
            } catch (NumberFormatException e) {
                p.sendMessage(prefix() + "§cInvalid coordinates. Use 'here' or numbers.");
                return true;
            }
        }

        String roleKey = role.equals("staff") ? "Staff" : "Victim";
        String whenKey = when.equals("start") ? "Start" : "Fallback";
        plugin.getScreensharePositionManager().saveLocation(p.getWorld().getName(), roleKey + whenKey, loc);
        p.sendMessage("§8[§bKryonAC§8] §aSaved " + role + " " + when + " position to §f" + p.getWorld().getName());
        return true;
    }

    private boolean handleUnfreeze(Player p, String[] args) {
        if (!p.hasPermission("kryonac.admin")) {
            p.sendMessage(prefix() + msg(p, "no-permission"));
            return true;
        }
        if (args.length < 2) {
            p.sendMessage(prefix() + "§cUsage: §f/kryonac unfreeze <player>");
            return true;
        }
        Player target = Bukkit.getPlayerExact(args[1]);
        if (target == null) {
            p.sendMessage(prefix() + "§cPlayer not found.");
            return true;
        }
        if (!plugin.getScreenshareController().isFrozen(target.getUniqueId())) {
            p.sendMessage(prefix() + "§c" + target.getName() + " is not frozen.");
            return true;
        }
        plugin.getScreenshareController().stopScreenshare(target.getUniqueId());
        p.sendMessage("§8[§bKryonAC§8] §aUnfrozen §f" + target.getName());
        return true;
    }

    private boolean handleFreeze(Player p, String[] args) {
        if (!p.hasPermission("kryonac.admin")) {
            p.sendMessage(prefix() + msg(p, "no-permission"));
            return true;
        }
        if (args.length < 2) {
            p.sendMessage(prefix() + "§cUsage: §f/kryonac freeze <player>");
            return true;
        }
        Player target = Bukkit.getPlayerExact(args[1]);
        if (target == null) {
            p.sendMessage(prefix() + "§cPlayer not found.");
            return true;
        }
        if (plugin.getScreenshareController().isFrozen(target.getUniqueId())) {
            p.sendMessage(prefix() + "§c" + target.getName() + " is already frozen.");
            return true;
        }
        plugin.getScreenshareController().freezePlayer(target.getUniqueId());
        p.sendMessage("§8[§bKryonAC§8] §aFrozen §f" + target.getName() + " §a(no teleport)");
        return true;
    }

    private boolean handleInvSee(Player p, String[] args) {
        if (!p.hasPermission("kryonac.admin")) {
            p.sendMessage(prefix() + msg(p, "no-permission"));
            return true;
        }
        if (args.length < 2) {
            p.sendMessage(prefix() + "§cUsage: §f/kryonac invsee <player>");
            return true;
        }
        Player target = Bukkit.getPlayerExact(args[1]);
        if (target == null) {
            p.sendMessage(prefix() + "§cPlayer not found on this server.");
            return true;
        }
        plugin.getScreenshareGUI().openInventoryView(p, target);
        p.sendMessage("§8[§bKryonAC§8] §aViewing inventory of §f" + target.getName());
        return true;
    }

    private boolean handleEnderSee(Player p, String[] args) {
        if (!p.hasPermission("kryonac.admin")) {
            p.sendMessage(prefix() + msg(p, "no-permission"));
            return true;
        }
        if (args.length < 2) {
            p.sendMessage(prefix() + "§cUsage: §f/kryonac endersee <player>");
            return true;
        }
        Player target = Bukkit.getPlayerExact(args[1]);
        if (target == null) {
            p.sendMessage(prefix() + "§cPlayer not found on this server.");
            return true;
        }
        plugin.getScreenshareGUI().openEnderChestView(p, target);
        p.sendMessage("§8[§bKryonAC§8] §aViewing ender chest of §f" + target.getName());
        return true;
    }

    @Override
    public List<String> tabComplete(String[] args) {
        if (args.length == 0 || args[0].equalsIgnoreCase("ss") || args[0].equalsIgnoreCase("screenshare")) {
            if (args.length == 1) {
                return List.of("ss", "screenshare", "freeze", "unfreeze", "invsee", "endersee");
            }
            if (args[1].equalsIgnoreCase("config")) {
                if (args.length == 3) return List.of("staff", "victim");
                if (args.length == 4) return List.of("here");
                if (args.length == 5) return List.of("start", "fallback");
                if (args.length == 6) return List.of("--confirm");
            }
            if (args.length == 2 && !args[1].equalsIgnoreCase("config")) {
                return Bukkit.getOnlinePlayers().stream().map(Player::getName).toList();
            }
        }
        if ((args[0].equalsIgnoreCase("freeze") || args[0].equalsIgnoreCase("unfreeze") ||
             args[0].equalsIgnoreCase("invsee") || args[0].equalsIgnoreCase("endersee")) && args.length == 2) {
            return Bukkit.getOnlinePlayers().stream().map(Player::getName).toList();
        }
        return List.of();
    }
}
