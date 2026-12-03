package com.kryonac.kryonAC.managers;

import com.kryonac.kryonAC.KryonAC;
import com.kryonac.kryonAC.checks.CheckType;
import com.kryonac.kryonAC.checks.DetectionSource;
import com.kryonac.kryonAC.utils.DiscordWebhook;
import com.kryonac.kryonAC.utils.LanguageManager;
import com.kryonac.kryonAC.utils.MessageUtil;
import com.kryonac.kryonAC.utils.KryonLogger;
import com.kryonac.kryonAC.utils.Thresholds;
import net.md_5.bungee.api.chat.ClickEvent;
import net.md_5.bungee.api.chat.HoverEvent;
import net.md_5.bungee.api.chat.TextComponent;
import org.bukkit.Bukkit;
import org.bukkit.entity.Player;

import java.io.ByteArrayOutputStream;
import java.io.DataOutputStream;
import java.util.*;
import java.util.concurrent.ConcurrentHashMap;
import java.util.stream.Collectors;

public class AlertManager {

    private final KryonAC plugin;
    private final LanguageManager lang;

    private final Set<UUID> alertsEnabled = ConcurrentHashMap.newKeySet();
    private final Set<UUID> verboseEnabled = ConcurrentHashMap.newKeySet();
    private final Set<UUID> exemptPlayers = ConcurrentHashMap.newKeySet();
    private final Map<UUID, Map<String, Double>> vlMap = new ConcurrentHashMap<>();
    private final Map<UUID, Map<String, Integer>> alertCounts = new ConcurrentHashMap<>();
    private final Map<UUID, Map<String, Long>> lastAlertTimes = new ConcurrentHashMap<>();
    private final Map<UUID, List<AlertLog>> alertLogs = new ConcurrentHashMap<>();

    private long alertDelay = 0L;
    private long tierDelayA = 250L;
    private long tierDelayB = 1000L;
    private long tierDelayC = 3000L;
    private boolean verboseConsole = false;
    private final org.bukkit.scheduler.BukkitTask decayTask;
    private DiscordWebhook discord;
    private static final double VL_CAP = 100.0;
    private static final double VL_DECAY_PER_TICK = 0.025;

    // Punishment score decay
    private int scoreDecayMinutes = 5;
    private int decayAmount = 2;
    private final org.bukkit.scheduler.BukkitTask punishmentDecayTask;

    private final List<org.bukkit.event.Listener> vlChangeListeners = new ArrayList<>();

    private String prefix() {
        return MessageUtil.translateHexColorCodes(plugin.getConfig().getString("prefix",
                "&#00D6FF&lK&#55E4FF&lr&#AAF1FF&ly&#FFFFFF&lo&#D7FCFF&ln&#AFF8FF&lA&#87F5FF&lC §8» "));
    }

    public AlertManager(KryonAC plugin, LanguageManager lang) {
        this.plugin = plugin;
        this.lang = lang;
        this.discord = new DiscordWebhook(plugin);
        loadAlertLogsFromDisk();
        this.decayTask = Bukkit.getScheduler().runTaskTimer(plugin, this::decayAllVL, 20L, 20L);

        this.tierDelayA = plugin.getConfig().getLong("alerts.delay.a", 250L);
        this.tierDelayB = plugin.getConfig().getLong("alerts.delay.b", 1000L);
        this.tierDelayC = plugin.getConfig().getLong("alerts.delay.c", 3000L);
        this.verboseConsole = plugin.getConfig().getBoolean("alerts.verbose-console", false);

        // Load punishment decay config
        this.scoreDecayMinutes = plugin.getConfig().getInt("punishments.score-decay-minutes", 5);
        this.decayAmount = plugin.getConfig().getInt("punishments.decay-amount", 2);
        long decayTicks = scoreDecayMinutes * 60L * 20L;
        this.punishmentDecayTask = Bukkit.getScheduler().runTaskTimer(plugin, this::decayPunishmentScores, decayTicks, decayTicks);
    }

    public void reloadDiscord() {
        this.discord.reload();
    }

    private void decayAllVL() {
        for (Map.Entry<UUID, Map<String, Double>> playerEntry : vlMap.entrySet()) {
            Map<String, Double> vls = playerEntry.getValue();
            for (Map.Entry<String, Double> checkEntry : vls.entrySet()) {
                double newVal = Math.max(0.0, checkEntry.getValue() - VL_DECAY_PER_TICK);
                checkEntry.setValue(newVal);
            }
        }
    }

    private void decayPunishmentScores() {
        for (Map.Entry<UUID, Map<String, Double>> playerEntry : vlMap.entrySet()) {
            Map<String, Double> vls = playerEntry.getValue();
            double totalScore = vls.values().stream().mapToDouble(Double::doubleValue).sum();
            if (totalScore > 0) {
                // Decay each check proportionally
                double decayRatio = Math.max(0, 1.0 - (decayAmount / Math.max(totalScore, 1.0)));
                for (Map.Entry<String, Double> checkEntry : vls.entrySet()) {
                    double newVal = checkEntry.getValue() * decayRatio;
                    checkEntry.setValue(Math.max(0, newVal));
                }
            }
        }
    }

    public void registerVlChangeListener(org.bukkit.event.Listener listener) {
        vlChangeListeners.add(listener);
    }

    public double getVL(UUID uuid, String check) {
        Map<String, Double> vls = vlMap.get(uuid);
        return vls != null ? vls.getOrDefault(check, 0.0) : 0.0;
    }

    public Map<String, Double> getAllVL(UUID uuid) {
        return vlMap.getOrDefault(uuid, Collections.emptyMap());
    }

    public Map<UUID, Map<String, Double>> getAllPlayersVL() {
        return Collections.unmodifiableMap(vlMap);
    }

    public void clearAllVL(UUID uuid) {
        vlMap.remove(uuid);
    }

    public void alertStaff(Player target, String checkName, String type, String checkKind, String info, int buffer) {
        alertStaff(target, checkName, type, checkKind, () -> info, buffer, DetectionSource.BUKKIT_FALLBACK);
    }

    public void alertStaff(Player target, String checkName, String type, String checkKind, java.util.function.Supplier<String> info, int buffer) {
        alertStaff(target, checkName, type, checkKind, info, buffer, DetectionSource.BUKKIT_FALLBACK);
    }

    public void alertStaff(Player target, String checkName, String type, String checkKind, String info, int buffer, DetectionSource source) {
        alertStaff(target, checkName, type, checkKind, () -> info, buffer, source);
    }

    public void alertStaff(Player target, String checkName, String type, String checkKind, java.util.function.Supplier<String> info, int buffer, DetectionSource source) {
        if (exemptPlayers.contains(target.getUniqueId())) return;

        plugin.saveReplay(target, checkName);

        UUID uuid = target.getUniqueId();

        // Grim-style: every flag is recorded. VL, counts and punishments run
        // unconditionally — only the dispatch to staff is throttled.
        double currentVL = addVL(target, checkName, buffer);

        String countKey = checkName + ":" + type;
        int alertCount = alertCounts.computeIfAbsent(uuid, k -> new ConcurrentHashMap<>())
                .merge(countKey, 1, Integer::sum);

        enforcePunishments(target, checkName, type, currentVL);

        // Verbose channel (like Grim's /grim verbose): every flag, full info,
        // zero throttling. The info string renders at most once, and only when
        // at least one channel actually has a listener.
        boolean hasVerbose = !verboseEnabled.isEmpty() || verboseConsole;

        // Normal channel: tier-aware, per-check configurable cooldown.
        Map<String, Long> times = lastAlertTimes.computeIfAbsent(uuid, k -> new ConcurrentHashMap<>());
        long now = System.currentTimeMillis();
        long last = times.getOrDefault(checkName, 0L);
        boolean allowNormal = now - last >= resolveCooldown(checkName, type);

        if (!hasVerbose && !allowNormal) return;

        String infoText = safeInfo(info);
        if (hasVerbose) {
            sendVerbose(target, checkName, type, infoText, currentVL);
        }

        if (!allowNormal) return;
        times.put(checkName, now);

        discord.sendAlert(target.getName(), checkName, type, infoText, currentVL, alertCount, target.getWorld().getName());

        forwardAlertToProxy(target, checkName, type, checkKind, infoText, currentVL, alertCount, source);

        String shortInfo = extractShortInfo(infoText);

        String format = lang.getMessage("security.alerts.format");
        if (format == null || format.isEmpty() || format.contains("[Missing:")) {
            format = "§b[{world}] §f{player} §8> §f{check} §c{type} §8(VL: §f{total_vl}§8) §7{short_info} ";
        }

        String coloredType = coloredType(type);

        String alertText = MessageUtil.translateHexColorCodes(
                format
                        .replace("{prefix}", "")
                        .replace("{world}", target.getWorld().getName())
                        .replace("{player}", target.getName())
                        .replace("{check}", checkName)
                        .replace("{type}", coloredType)
                        .replace("{check_kind}", checkKind)
                        .replace("{total_vl}", String.valueOf((int) currentVL))
                        .replace("{amount}", String.valueOf(alertCount))
                        .replace("{short_info}", shortInfo)
                        .replace("{source}", source.getDisplay())
        );

        double finalVL = currentVL;
        String finalCheckKind = checkKind;
        Bukkit.getScheduler().runTask(plugin, () -> {
            String hoverTemplate = lang.getMessage("security.alerts.hover");
            String hoverText;
            if (hoverTemplate != null && !hoverTemplate.isEmpty() && !hoverTemplate.contains("[Missing:")) {
                hoverText = hoverTemplate
                        .replace("{ping}", String.valueOf(target.getPing()))
                        .replace("{info}", infoText)
                        .replace("{check_kind}", finalCheckKind)
                        .replace("{total_vl}", String.valueOf((int) finalVL));
            } else {
                hoverText = "§bPing: §f" + target.getPing() + "ms\n" +
                        "§bInfo: §f" + infoText + "\n" +
                        "§bDetection: §f" + finalCheckKind + "\n" +
                        "§bVL: §c" + (int) finalVL + "\n\n" +
                        "§eClick to spectate!";
            }

            TextComponent alertMsg = new TextComponent(alertText);
            alertMsg.setHoverEvent(new HoverEvent(HoverEvent.Action.SHOW_TEXT,
                    new TextComponent[]{new TextComponent(MessageUtil.translateHexColorCodes(hoverText))}));
            alertMsg.setClickEvent(new ClickEvent(ClickEvent.Action.RUN_COMMAND, "/kacspectate " + target.getName()));

            boolean staffNotifs = plugin.getConfig().getBoolean("staff-notifications", true);
            if (!staffNotifs) return;

            String staffPerm = plugin.getConfig().getString("staff-permission", "kryonac.staff");
            for (UUID staffUUID : alertsEnabled) {
                Player staff = Bukkit.getPlayer(staffUUID);
                if (staff != null && (staff.hasPermission(staffPerm) || staff.hasPermission("kryonac.admin") || staff.hasPermission("kryonac.alerts"))) {
                    staff.spigot().sendMessage(alertMsg);
                }
            }
        });

        logAlert(uuid, checkName, infoText, currentVL);

        // Always log to console (respects debug-level: 0=silent, 1=normal, 2+=verbose)
        int debugLevel = plugin.getConfig().getInt("debug-level", 1);
        if (debugLevel >= 1) {
            String consoleFmt = lang.getMessage("plugin.console-alert");
            if (consoleFmt == null || consoleFmt.isEmpty() || consoleFmt.contains("[Missing:")) {
                consoleFmt = "[KryonAC] {player} -> {check} VL: {vl}";
            }
            Bukkit.getLogger().info(MessageUtil.translateHexColorCodes(
                    consoleFmt
                            .replace("{player}", target.getName())
                            .replace("{check}", checkName)
                            .replace("{type}", type)
                            .replace("{vl}", String.valueOf((int) currentVL))
                            .replace("{amount}", String.valueOf(alertCount))
            ));
        }

        plugin.getAiReviewManager().onFlag(target, checkName, type, checkKind, infoText, currentVL);
    }

    private static String safeInfo(java.util.function.Supplier<String> info) {
        try {
            String value = info == null ? null : info.get();
            return value == null ? "" : value;
        } catch (Throwable t) {
            return "";
        }
    }

    /**
     * Tier-aware per-check alert cooldown (ms). Each check can override the
     * tier default in detections.yml via {@code <check>.alerts.interval-ms}.
     * A positive global {@code alertDelay} (set via /alertsdelay) acts as a
     * hard minimum on top of the resolved tier cooldown.
     */
    private long resolveCooldown(String checkName, String type) {
        CheckType ct = CheckType.fromConfigKey(checkName);
        if (ct != null) {
            long perCheck = Thresholds.getLong(ct.name().toLowerCase(), "alerts.interval-ms", 0L);
            if (perCheck > 0) return perCheck;
        }
        long tier = switch (type) {
            case "A" -> tierDelayA;
            case "B" -> tierDelayB;
            default -> tierDelayC;
        };
        return alertDelay > 0 ? Math.max(tier, alertDelay) : tier;
    }

    /**
     * Sends a verbose line to every subscribed staffer (and optionally the
     * console). Unlike normal alerts this channel is never throttled and
     * always carries the full, untruncated info string.
     */
    private void sendVerbose(Player target, String checkName, String type, String info, double vl) {
        String fmt = lang.getMessage("security.alerts.verbose-format");
        if (fmt == null || fmt.isEmpty() || fmt.contains("[Missing:")) {
            fmt = "§8[§cVERBOSE§8] §b[{world}] §f{player} §8> §f{check} §b{type} §8(VL: §f{vl}§8) §7{info}";
        }
        String line = MessageUtil.translateHexColorCodes(
                fmt.replace("{world}", target.getWorld().getName())
                        .replace("{player}", target.getName())
                        .replace("{check}", checkName)
                        .replace("{type}", coloredType(type))
                        .replace("{vl}", String.valueOf((int) vl))
                        .replace("{info}", info)
        );

        if (verboseConsole) {
            Bukkit.getLogger().info(line);
        }
        String staffPerm = plugin.getConfig().getString("staff-permission", "kryonac.staff");
        for (UUID verboseUUID : verboseEnabled) {
            Player staff = Bukkit.getPlayer(verboseUUID);
            if (staff != null && (staff.hasPermission(staffPerm) || staff.hasPermission("kryonac.admin") || staff.hasPermission("kryonac.alerts"))) {
                staff.sendMessage(line);
            }
        }
    }

    private String coloredType(String type) {
        return switch (type) {
            case "A" -> "§cA";
            case "B" -> "§eB";
            case "C" -> "§7C";
            default -> "§f" + type;
        };
    }

    private void forwardAlertToProxy(Player target, String checkName, String type, String checkKind, String info, double vl, int alertCount, DetectionSource source) {
        if (!plugin.isProxyEnabled()) return;
        java.util.List<String> forwardTypes = plugin.getConfig().getStringList("proxy.forward-types");
        if (!forwardTypes.contains(type)) return;
        try {
            ByteArrayOutputStream byteOut = new ByteArrayOutputStream();
            DataOutputStream out = new DataOutputStream(byteOut);
            out.writeUTF("Alert");
            out.writeUTF(plugin.getProxyServerName());
            out.writeUTF(target.getName());
            out.writeUTF(checkName);
            out.writeUTF(type);
            out.writeUTF(checkKind);
            out.writeUTF(info);
            out.writeDouble(vl);
            out.writeInt(alertCount);
            out.writeUTF(target.getWorld().getName());
            out.writeUTF(source.getDisplay());
            plugin.sendProxyAlert(byteOut.toByteArray());
        } catch (Exception e) {
            plugin.getLogger().warning("Failed to forward alert to proxy: " + e.getMessage());
        }
    }

    public double addVL(Player player, String check, double amount) {
        UUID uuid = player.getUniqueId();
        Map<String, Double> vls = vlMap.computeIfAbsent(uuid, k -> new ConcurrentHashMap<>());
        double newVL = Math.min(VL_CAP, vls.getOrDefault(check, 0.0) + amount);
        vls.put(check, newVL);
        return newVL;
    }

    public double getVL(Player player, String check) {
        Map<String, Double> vls = vlMap.get(player.getUniqueId());
        return vls != null ? vls.getOrDefault(check, 0.0) : 0.0;
    }

    public void clearPlayer(UUID uuid) {
        vlMap.remove(uuid);
        alertCounts.remove(uuid);
        lastAlertTimes.remove(uuid);
        exemptPlayers.remove(uuid);
        alertLogs.remove(uuid);
        verboseEnabled.remove(uuid);
    }

    public void clearAll() {
        vlMap.clear();
        alertCounts.clear();
        lastAlertTimes.clear();
        alertsEnabled.clear();
        alertLogs.clear();
        verboseEnabled.clear();
    }

    public void shutdown() {
        if (decayTask != null) decayTask.cancel();
        if (punishmentDecayTask != null) punishmentDecayTask.cancel();
    }

    public double getTotalScore(UUID uuid) {
        Map<String, Double> vls = vlMap.get(uuid);
        if (vls == null) return 0.0;
        return vls.values().stream().mapToDouble(Double::doubleValue).sum();
    }

    public int getTotalAlerts(UUID uuid) {
        Map<String, Integer> counts = alertCounts.get(uuid);
        if (counts == null) return 0;
        return counts.values().stream().mapToInt(Integer::intValue).sum();
    }

    public int getViolationCount(UUID uuid, String checkName) {
        Map<String, Integer> counts = alertCounts.get(uuid);
        if (counts == null) return 0;
        return counts.getOrDefault(checkName, 0);
    }

    public int getCheckAlerts(UUID uuid, String checkName) {
        return getViolationCount(uuid, checkName);
    }

    public int getScoreDecayMinutes() { return scoreDecayMinutes; }
    public int getDecayAmount() { return decayAmount; }

    public void logAlert(UUID uuid, String check, String info, double vl) {
        AlertLog log = new AlertLog(check, info, vl);
        alertLogs.computeIfAbsent(uuid, k -> Collections.synchronizedList(new ArrayList<>()))
                .add(log);
        DatabaseManager db = plugin.getDatabaseManager();
        if (db.isEnabled()) {
            db.insertAlert(uuid, check, info, vl,
                    Bukkit.getPlayer(uuid) != null ? Bukkit.getPlayer(uuid).getWorld().getName() : "",
                    log.timestamp);
        }
    }

    private void loadAlertLogsFromDisk() {
        DatabaseManager db = plugin.getDatabaseManager();
        if (!db.isEnabled()) return;

        alertLogs.clear();
        long cutoff = System.currentTimeMillis() - 86400000;

        for (Map<String, Object> row : db.getAlerts(null, cutoff)) {
            if (row == null) continue;
            try {
                UUID uuid = UUID.fromString((String) row.get("uuid"));
                long timestamp = row.get("timestamp") instanceof Number ? ((Number) row.get("timestamp")).longValue() : 0;
                String check = (String) row.get("check_name");
                String info = (String) row.get("info");
                double vl = row.get("vl") instanceof Number ? ((Number) row.get("vl")).doubleValue() : 0;
                alertLogs.computeIfAbsent(uuid, k -> Collections.synchronizedList(new ArrayList<>()))
                        .add(new AlertLog(check != null ? check : "Unknown",
                                info != null ? info : "", vl, timestamp));
            } catch (IllegalArgumentException e) { KryonLogger.staticWarn("AlertManager", "Invalid argument: " + e.getMessage()); }
        }
    }

    private void enforcePunishments(Player player, String checkName, String tier, double vl) {
        if (plugin.getPunishmentService() != null) {
            plugin.getPunishmentService().checkAndPunish(player, checkName);
        }
        if (plugin.getRewindService() != null) {
            plugin.getRewindService().onFlag(player, checkName, tier, vl);
        }
    }

    public List<AlertLog> getAlertLogs(UUID uuid, long since) {
        List<AlertLog> logs = alertLogs.get(uuid);
        if (logs == null) return Collections.emptyList();
        long cutoff = System.currentTimeMillis() - since;
        List<AlertLog> filtered = logs.stream().filter(e -> e.timestamp >= cutoff).collect(Collectors.toList());
        // Prune old entries from memory
        logs.removeIf(e -> e.timestamp < cutoff);
        // Rebuild disk entry with only recent logs
        rebuildDiskEntry(uuid, filtered);
        return filtered;
    }

    private void rebuildDiskEntry(UUID uuid, List<AlertLog> recentLogs) {
        DatabaseManager db = plugin.getDatabaseManager();
        if (!db.isEnabled()) return;
        db.deleteOldAlerts(System.currentTimeMillis() - 86400000);
    }

    private String extractShortInfo(String info) {
        if (info == null || info.isEmpty()) return "";
        // A bait that was hit says so, whatever numbers follow it.
        if (info.startsWith(com.kryonac.kryonAC.checks.combat.BotBait.ALERT_INFO)) {
            return "§c" + com.kryonac.kryonAC.checks.combat.BotBait.ALERT_INFO;
        }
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

    // ===== Getters & Setters =====

    public void sendDiscordPunishment(String playerName, String action, String reason, String checkName) {
        discord.sendPunishment(playerName, action, reason, checkName);
    }

    public Set<UUID> getAlertsEnabled() { return alertsEnabled; }
    public Set<UUID> getExemptPlayers() { return exemptPlayers; }
    public long getAlertDelay() { return alertDelay; }
    public void setAlertDelay(long delay) { this.alertDelay = delay; }

    // ── Verbose channel (Grim-style) ──

    public boolean isVerboseEnabled(UUID uuid) { return verboseEnabled.contains(uuid); }

    public void setVerboseEnabled(UUID uuid, boolean enabled) {
        if (enabled) {
            verboseEnabled.add(uuid);
            alertsEnabled.add(uuid);
        } else {
            verboseEnabled.remove(uuid);
        }
    }

    public boolean toggleVerbose(UUID uuid) {
        setVerboseEnabled(uuid, !isVerboseEnabled(uuid));
        return isVerboseEnabled(uuid);
    }

    public boolean hasVerboseListeners() { return !verboseEnabled.isEmpty() || verboseConsole; }

    public boolean isVerboseConsole() { return verboseConsole; }

    public void setVerboseConsole(boolean enabled) { this.verboseConsole = enabled; }

    public long getTierDelay(String tier) {
        return switch (tier) {
            case "A" -> tierDelayA;
            case "B" -> tierDelayB;
            default -> tierDelayC;
        };
    }

    /**
     * Builds a clickable chat button (TextComponent) with hover + click-to-run.
     * Used to append staff action buttons (SS, Freeze, Ban, Logs, Follow) to alerts.
     */
    public static TextComponent buildActionButton(String label, String hover, String command) {
        TextComponent btn = new TextComponent(MessageUtil.translateHexColorCodes(label));
        btn.setHoverEvent(new HoverEvent(HoverEvent.Action.SHOW_TEXT,
                new TextComponent[]{new TextComponent(MessageUtil.translateHexColorCodes(hover))}));
        btn.setClickEvent(new ClickEvent(ClickEvent.Action.RUN_COMMAND, command));
        return btn;
    }

    public static class AlertLog {
        public final String check;
        public final String info;
        public final double vl;
        public final long timestamp;

        public AlertLog(String check, String info, double vl) {
            this.check = check;
            this.info = info;
            this.vl = vl;
            this.timestamp = System.currentTimeMillis();
        }

        public AlertLog(String check, String info, double vl, long timestamp) {
            this.check = check;
            this.info = info;
            this.vl = vl;
            this.timestamp = timestamp;
        }
    }
}