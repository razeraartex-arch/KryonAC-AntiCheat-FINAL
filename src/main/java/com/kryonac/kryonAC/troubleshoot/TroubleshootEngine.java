package com.kryonac.kryonAC.troubleshoot;

import com.kryonac.kryonAC.checks.Check;
import com.kryonac.kryonAC.checks.CheckType;
import org.bukkit.Bukkit;
import org.bukkit.Chunk;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.World;
import org.bukkit.block.BlockState;
import org.bukkit.block.CommandBlock;
import org.bukkit.command.Command;
import org.bukkit.command.CommandMap;
import org.bukkit.command.CommandSender;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.PlayerInventory;
import org.bukkit.potion.PotionEffect;

import java.io.*;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.text.SimpleDateFormat;
import java.time.Duration;
import java.util.*;
import com.kryonac.kryonAC.utils.KryonLogger;
import java.util.concurrent.*;
import java.util.function.Consumer;
import java.util.logging.Logger;
import java.util.stream.Collectors;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

public class TroubleshootEngine {

    private static TroubleshootEngine instance;

    private static final String DEFAULT_REPO_URL = "https://raw.githubusercontent.com/razeraartex-arch/KryonAC/main";
    private static final String DEFAULT_REPO_TOKEN = "";

    private final Logger logger;
    private final File dataFolder;
    private final TroubleshootDataProvider data;
    private final HttpClient httpClient;
    private final ScheduledExecutorService scheduler;
    private final String remoteRepoUrl;
    private final String repoToken;
    private final int keepLastBackups;
    private final int keepPerPlayerSnapshots;
    private final boolean notifyStaffOnBackup;
    private final boolean notifyStaffOnCbKill;
    private final File configFile;
    private final File backupDir;
    private final File snapDir;
    private final File langDir;
    private final Map<UUID, List<PendingRepair>> pendingRepairs = new ConcurrentHashMap<>();
    private final Map<UUID, ScheduledFuture<?>> pendingTimeouts = new ConcurrentHashMap<>();
    private boolean safeMode = false;
    private volatile boolean standaloneMode = false;
    private static final SimpleDateFormat DATE_FMT = new SimpleDateFormat("yyyy-MM-dd_HH-mm-ss");
    private static final SimpleDateFormat LOG_FMT = new SimpleDateFormat("yyyy-MM-dd HH:mm:ss");
    private static final long PENDING_EXPIRE_MS = 30000;

    public TroubleshootEngine(
            org.bukkit.plugin.java.JavaPlugin plugin,
            Logger logger,
            File dataFolder,
            String remoteRepoUrl,
            String repoToken,
            int keepLastBackups,
            int keepPerPlayerSnapshots,
            boolean notifyStaffOnBackup,
            boolean notifyStaffOnCbKill
    ) {
        this.logger = logger;
        this.dataFolder = dataFolder;
        this.data = new DefaultDataProvider(plugin, logger);
        this.remoteRepoUrl = (remoteRepoUrl != null && !remoteRepoUrl.isEmpty()) ? remoteRepoUrl : DEFAULT_REPO_URL;
        this.repoToken = (repoToken != null && !repoToken.isEmpty()) ? repoToken : DEFAULT_REPO_TOKEN;
        this.keepLastBackups = keepLastBackups;
        this.keepPerPlayerSnapshots = keepPerPlayerSnapshots;
        this.notifyStaffOnBackup = notifyStaffOnBackup;
        this.notifyStaffOnCbKill = notifyStaffOnCbKill;
        this.configFile = new File(dataFolder, "config.yml");
        this.backupDir = new File(new File(dataFolder, "resources"), "BackUps");
        this.snapDir = new File(dataFolder, "snapshots");
        this.langDir = new File(dataFolder, "languages");
        this.httpClient = HttpClient.newBuilder()
                .connectTimeout(Duration.ofSeconds(10))
                .followRedirects(HttpClient.Redirect.NORMAL)
                .build();
        this.scheduler = Executors.newSingleThreadScheduledExecutor(r -> {
            Thread t = new Thread(r, "KryonAC-Engine");
            t.setDaemon(true);
            return t;
        });
        instance = this;
    }

    public static TroubleshootEngine getInstance() {
        return instance;
    }

    public boolean isSafeMode() {
        return safeMode;
    }

    public void shutdown() {
        scheduler.shutdownNow();
    }

    public void init() {
        if (!backupDir.exists()) backupDir.mkdirs();
        if (!snapDir.exists()) snapDir.mkdirs();
        if (!langDir.exists()) langDir.mkdirs();
        loadOfflineConfigAndRun();
        registerStandaloneCommand();
        startWatchdog();
        logger.info("[KryonAC-Engine] TroubleshootEngine initialized (repo: " + remoteRepoUrl + ")");
    }

    public boolean isStandaloneMode() { return standaloneMode; }

    // ──────────────────────────────────────────────
    // STANDALONE SURVIVAL — COMMAND + WATCHDOG
    // ──────────────────────────────────────────────

    private void registerStandaloneCommand() {
        try {
            Object server = Bukkit.getServer();
            CommandMap cmdMap = (CommandMap) server.getClass().getMethod("getCommandMap").invoke(server);
            TroubleshootEngine engine = this;
            cmdMap.register("kryonac", new Command("kryonacdebug",
                    "KryonAC Engine emergency command (survives main plugin death)",
                    "/kryonacdebug [scan|repair|backup|savedata|restoredata|killcb|confirm|cancel]",
                    Collections.emptyList()) {
                @Override
                public boolean execute(CommandSender sender, String label, String[] args) {
                    if (!sender.hasPermission("kryonac.staff")) {
                        sender.sendMessage("§cNo permission.");
                        return true;
                    }
                    String[] engineArgs = new String[args.length + 1];
                    engineArgs[0] = "kryonacdebug";
                    System.arraycopy(args, 0, engineArgs, 1, args.length);
                    engine.handle(sender, engineArgs);
                    return true;
                }
            });
            logger.info("[KryonAC-Engine] Standalone command registered: /kryonacdebug");
        } catch (Exception e) {
            logger.warning("[KryonAC-Engine] Could not register standalone command: " + e.getMessage());
        }
    }

    private void startWatchdog() {
        scheduler.scheduleAtFixedRate(() -> {
            if (!data.isMainAlive() && !standaloneMode) {
                standaloneMode = true;
                logger.warning("[KryonAC-Engine] *** MAIN PLUGIN DIED — entering standalone mode ***");
                logger.warning("[KryonAC-Engine] Engine is ALIVE. Use /kryonacdebug for emergency ops.");
            }
        }, 10, 10, TimeUnit.SECONDS);
    }

    // ──────────────────────────────────────────────
    // OFFLINE STARTUP FIXES
    // ──────────────────────────────────────────────

    private void loadOfflineConfigAndRun() {
        File tsFile = new File(dataFolder, "troubleshoot.yml");
        if (!tsFile.exists()) {
            data.saveDefaultResource("troubleshoot.yml");
            tsFile = new File(dataFolder, "troubleshoot.yml");
        }
        if (!tsFile.exists()) return;

        YamlConfiguration ts = YamlConfiguration.loadConfiguration(tsFile);
        if (!ts.getBoolean("auto-fix-on-startup", true)) return;

        logger.info("[KryonAC-Engine] Running offline startup fixes...");

        if (ts.getBoolean("safe-mode.enabled", false)) {
            safeMode = true;
            logger.warning("[KryonAC-Engine] SAFE MODE enabled — all checks disabled, only anti-crash active");
        }

        if (ts.getBoolean("command-blocks.kill-on-startup", false)) {
            List<String> worlds = ts.getStringList("command-blocks.scan-worlds");
            boolean repeatingOnly = ts.getBoolean("command-blocks.disable-repeating-only", true);
            for (String worldName : worlds) {
                World world = data.getWorld(worldName);
                if (world == null) continue;
                int killed = killCommandBlocksOffline(world, repeatingOnly);
                if (killed > 0)
                    logger.info("[KryonAC-Engine] Offline: disabled " + killed + " command blocks in " + worldName);
            }
        }

        if (ts.getBoolean("auto-repair-on-startup", false)) {
            logger.info("[KryonAC-Engine] Auto-repair on startup...");
            List<String> fixed = new ArrayList<>(), skipped = new ArrayList<>(), failed = new ArrayList<>();
            repairConfig(fixed, failed);
            repairLanguages(fixed, failed);
            for (String s : fixed) logger.info("  [FIXED] " + s);
            for (String s : failed) logger.info("  [FAILED] " + s);
        }

        logger.info("[KryonAC-Engine] Offline startup fixes complete.");
    }

    private int killCommandBlocksOffline(World world, boolean repeatingOnly) {
        int count = 0;
        for (Chunk chunk : world.getLoadedChunks()) {
            for (BlockState state : chunk.getTileEntities()) {
                if (!(state instanceof CommandBlock cb)) continue;
                if (repeatingOnly && !isRepeating(cb)) continue;
                String cmd = cb.getCommand();
                cb.setCommand("");
                cb.update(true, false);
                count++;
                logger.info("[KryonAC-Engine] Disabled CB at " + world.getName() + " (" + cb.getX() + ", " + cb.getY() + ", " + cb.getZ() + ") was: \"" + cmd + "\"");
            }
        }
        return count;
    }

    private boolean isRepeating(CommandBlock cb) {
        try {
            Object nms = cb.getClass().getMethod("getTileEntity").invoke(cb);
            Object mode = nms.getClass().getField("a").get(nms);
            return mode.toString().contains("REPEATING");
        } catch (Exception e) {
            return false;
        }
    }

    // ──────────────────────────────────────────────
    // HTTP FETCHER
    // ──────────────────────────────────────────────

    public String fetchFromRepo(String relativePath) {
        try {
            String url = remoteRepoUrl + "/" + relativePath;
            HttpRequest.Builder builder = HttpRequest.newBuilder()
                    .uri(URI.create(url))
                    .timeout(Duration.ofSeconds(15))
                    .GET();
            if (repoToken != null && !repoToken.isEmpty()) {
                builder.header("Authorization", "Bearer " + repoToken);
            }
            HttpRequest req = builder.build();
            HttpResponse<String> resp = httpClient.send(req, HttpResponse.BodyHandlers.ofString());
            if (resp.statusCode() == 200) return resp.body();
            logger.warning("[KryonAC-Engine] HTTP " + resp.statusCode() + " fetching " + url);
        } catch (Exception e) {
            logger.warning("[KryonAC-Engine] Fetch failed " + relativePath + ": " + e.getMessage());
        }
        return null;
    }

    public boolean fetchAndSave(String relativePath, File targetFile) {
        String content = fetchFromRepo(relativePath);
        if (content == null) return false;
        try {
            targetFile.getParentFile().mkdirs();
            Files.writeString(targetFile.toPath(), content, StandardCharsets.UTF_8);
            return true;
        } catch (IOException e) {
            logger.warning("[KryonAC-Engine] Save failed " + targetFile.getName() + ": " + e.getMessage());
            return false;
        }
    }

    // ──────────────────────────────────────────────
    // COMMAND ROUTER
    // ──────────────────────────────────────────────

    public void handle(CommandSender sender, String[] args) {
        if (args.length < 2) { runScan(sender); return; }
        switch (args[1].toLowerCase()) {
            case "scan" -> runScan(sender);
            case "repair" -> runRepair(sender);
            case "backup" -> runBackup(sender, args);
            case "savedata" -> runSaveData(sender, args);
            case "restoredata" -> runRestoreData(sender, args);
            case "killcb" -> runKillCB(sender, args);
            case "confirm" -> confirmPending(sender);
            case "cancel" -> cancelPending(sender);
            default -> sender.sendMessage("§cUnknown module. Use: scan, repair, backup, savedata, killcb");
        }
    }

    // ──────────────────────────────────────────────
    // MODULE 1 — DIAGNOSTICS
    // ──────────────────────────────────────────────

    private void runScan(CommandSender sender) {
        sender.sendMessage("§b=== KryonAC Troubleshoot Report ===");
        scanEnv(sender);
        scanMemory(sender);
        scanPlayers(sender);
        scanChecks(sender);
        scanConfig(sender);
        sender.sendMessage("§b===================================");
    }

    private void scanEnv(CommandSender sender) {
        send(sender, "§7[ENV]  Server: " + data.getServerName() + " " + data.getMinecraftVersion()
                + " | TPS: " + (data.getTps() > 18 ? "§a" : "§e") + String.format("%.1f", data.getTps())
                + "§7 | Java: " + System.getProperty("java.version")
                + " | Uptime: " + (System.currentTimeMillis() - data.getServerStartTime()) / 60000 + "m");
        boolean pe = data.isPluginEnabled("packetevents");
        send(sender, (pe ? "§a[OK]§7" : "§c[ERROR]§7") + "  PacketEvents: " + (pe ? "ACTIVE" : "NOT FOUND"));
        boolean vv = data.isPluginEnabled("ViaVersion");
        send(sender, (vv ? "§a[OK]§7" : "§e[WARN]§7") + "  ViaVersion: " + (vv ? "FOUND" : "NOT FOUND"));
        send(sender, "§7[ENV]  Remote Repo: " + remoteRepoUrl);
    }

    private void scanMemory(CommandSender sender) {
        Runtime rt = Runtime.getRuntime();
        long max = rt.maxMemory(), total = rt.totalMemory(), free = rt.freeMemory(), used = total - free;
        send(sender, "§7[MEM]  Used: §f" + used / 1048576 + "§7/§f" + max / 1048576 + " MB (§f" + (used * 100 / max) + "%§7)"
                + " | Worlds: §f" + data.getWorlds().size() + "§7 | Chunks: §f" + data.getTotalChunks());
    }

    private void scanPlayers(CommandSender sender) {
        Collection<? extends Player> online = data.getOnlinePlayers();
        send(sender, "§7[PLAYERS]  Online: §f" + online.size());
        for (Player p : online) {
            int ping = 0;
            try { ping = p.getPing(); } catch (Exception e) { KryonLogger.staticWarn("TroubleshootEngine", "Error getting ping: " + e.getMessage()); }
            String ver = "?";
            try { ver = p.getClass().getMethod("getClientVersion").invoke(p).toString(); } catch (Exception e) { KryonLogger.staticWarn("TroubleshootEngine", "Error getting version: " + e.getMessage()); }
            send(sender, "  §7- §f" + p.getName() + " §7| Ping: " + (ping > 100 ? "§e" : "§a") + ping + "ms§7 | Ver: §f" + ver + "§7 | §f" + p.getWorld().getName());
        }
    }

    private void scanChecks(CommandSender sender) {
        StringBuilder sb = new StringBuilder("§7[CHECKS]  ");
        for (Check check : data.getRegisteredChecks()) {
            CheckType ct = check.getCheckType();
            sb.append(ct != null ? ct.name() : "UNKNOWN").append(": ").append(check.isEnabled() ? "§aON" : "§cOFF").append("§7 | ");
        }
        send(sender, sb.toString());
    }

    private void scanConfig(CommandSender sender) {
        send(sender, data.hasCfg("language") ? "§a[OK]§7  Config: OK" : "§c[ERROR]§7  Config: missing language key");
        send(sender, data.hasCfg("punishments.ban-threshold") ? "§a[OK]§7  Punishments: OK (in config.yml)" : "§e[WARN]§7  Punishments: missing");
        int lc = langDir.isDirectory() ? Objects.requireNonNull(langDir.listFiles((d, n) -> n.endsWith(".yml"))).length : 0;
        send(sender, lc >= 12 ? "§a[OK]§7  Languages: " + lc + "/12" : "§e[WARN]§7  Languages: " + lc + "/12");
        send(sender, "§7[CFG]  Alert-Delay: §f" + data.cfgBool("alert-delay", false) + "§7 | Max-PPS: §f" + data.cfgInt("max-pps", 500));
        int ban = data.cfgInt("punishments.ban-threshold", -1), kick = data.cfgInt("punishments.kick-threshold", -1), warn = data.cfgInt("punishments.warn-threshold", -1);
        if (ban > 0 && kick > 0 && ban < kick) send(sender, "§e[WARN]§7  punishments.ban-threshold < punishments.kick-threshold");
        if (kick > 0 && warn > 0 && kick < warn) send(sender, "§e[WARN]§7  punishments.kick-threshold < punishments.warn-threshold");
        long bak = backupDir.isDirectory() ? Objects.requireNonNull(backupDir.listFiles((d, n) -> n.endsWith(".zip"))).length : 0;
        send(sender, "§7[CFG]  Backups: §f" + bak + "§7 | Snapshots: §f" + (snapDir.isDirectory() ? Objects.requireNonNull(snapDir.listFiles((d, n) -> n.endsWith(".yml"))).length : 0));
    }

    // ──────────────────────────────────────────────
    // MODULE 2 — AUTO-REPAIR
    // ──────────────────────────────────────────────

    private void runRepair(CommandSender sender) {
        sender.sendMessage("§b=== Auto-Repair Starting ===");
        scheduler.submit(() -> {
            List<String> fixed = new ArrayList<>(), skipped = new ArrayList<>(), failed = new ArrayList<>();
            repairConfig(fixed, failed);
            repairLanguages(fixed, failed);
            repairDatabase(fixed, failed);
            data.runSync(() -> {
                List<PendingRepair> pending = new ArrayList<>();
                checkPendingActions(sender, pending, fixed);
                if (!pending.isEmpty()) {
                    storePending(sender, pending);
                    sender.sendMessage("§e[KryonAC] §7Found " + pending.size() + " issues requiring confirmation:");
                    for (int i = 0; i < pending.size(); i++)
                        sender.sendMessage("  §7" + (i + 1) + ". " + pending.get(i).description);
                    sender.sendMessage("§eType §6/kac troubleshoot confirm§e or §6/kac troubleshoot cancel");
                }
                logRepair(fixed, skipped, failed);
                printRepairSummary(sender, fixed, skipped, failed);
            });
        });
    }

    private void validateYamlFile(File file, String repoPath, List<String> fixed, List<String> failed) {
        if (!file.exists()) {
            if (!fetchAndSave(repoPath, file)) {
                data.saveDefaultResource(repoPath.replace("src/main/resources/", ""));
            }
            fixed.add(file.getName() + " restored");
            return;
        }
        try {
            YamlConfiguration.loadConfiguration(file);
        } catch (Exception e) {
            file.delete();
            if (!fetchAndSave(repoPath, file)) {
                data.saveDefaultResource(repoPath.replace("src/main/resources/", ""));
            }
            fixed.add("corrupted " + file.getName() + " replaced from repo");
        }
    }

    private void repairConfig(List<String> fixed, List<String> failed) {
        validateYamlFile(configFile, "src/main/resources/config.yml", fixed, failed);
        data.reloadCfg();
        String[][] required = {{"language","en"},{"alert-delay","false"},{"max-pps","500"},{"prefix","&#00D6FF&lK&#55E4FF&lr&#AAF1FF&ly&#FFFFFF&lo&#D7FCFF&ln&#AFF8FF&lA&#87F5FF&lC §8» "}};
        for (String[] kv : required) {
            if (!data.hasCfg(kv[0])) {
                data.setCfg(kv[0], kv[1]); fixed.add("config.yml '" + kv[0] + "' default");
            }
        }
        int ban = data.cfgInt("punishments.ban-threshold",0), kick = data.cfgInt("punishments.kick-threshold",0), warn = data.cfgInt("punishments.warn-threshold",0);
        if (ban>0&&kick>0&&ban<kick) { data.setCfg("punishments.ban-threshold",kick); data.setCfg("punishments.kick-threshold",ban); fixed.add("ban<kick swapped"); }
        if (kick>0&&warn>0&&kick<warn) { data.setCfg("punishments.kick-threshold",warn); data.setCfg("punishments.warn-threshold",kick); fixed.add("kick<warn swapped"); }
        String lang = data.cfgStr("language","en");
        if (!isValidLang(lang)) { data.setCfg("language","en"); fixed.add("invalid language reset"); }
        int dbg = data.cfgInt("debug-level",-1);
        if (dbg<0||dbg>3) { data.setCfg("debug-level",Math.max(0,Math.min(3,dbg))); fixed.add("debug-level clamped"); }
        data.saveCfg();
    }

    private void repairLanguages(List<String> fixed, List<String> failed) {
        for (String lang : new String[]{"en","it","es","fr","de","pt","ru","ja","zh","ar","et","in"}) {
            File f = new File(langDir, lang+".yml");
            if (!f.exists()) {
                if (!fetchAndSave("src/main/resources/languages/"+lang+".yml", f)) {
                    data.saveDefaultResource("languages/"+lang+".yml");
                    fixed.add(lang+".yml from jar");
                } else fixed.add(lang+".yml fetched");
            } else {
                try { YamlConfiguration.loadConfiguration(f); } catch (Exception e) {
                    f.delete();
                    if (!fetchAndSave("src/main/resources/languages/"+lang+".yml", f))
                        data.saveDefaultResource("languages/"+lang+".yml");
                    fixed.add("corrupted "+lang+".yml replaced");
                }
            }
        }
    }


    private void repairDatabase(List<String> fixed, List<String> failed) {
        if (!"mysql".equalsIgnoreCase(data.cfgStr("database.type","file"))) return;
        try {
            String host = data.cfgStr("database.mysql.host","localhost");
            int port = data.cfgInt("database.mysql.port",3306);
            String url = "jdbc:mysql://"+host+":"+port+"/"+data.cfgStr("database.mysql.database","kryonac")+"?useSSL=false&connectTimeout=3000";
            Class.forName("com.mysql.cj.jdbc.Driver");
            try (java.sql.Connection conn = java.sql.DriverManager.getConnection(url, data.cfgStr("database.mysql.username","root"), data.cfgStr("database.mysql.password",""))) {
                if (conn.isValid(2)) fixed.add("MySQL connection OK");
            }
        } catch (Exception e) {
            data.setCfg("database.type","file"); data.saveCfg();
            failed.add("MySQL unreachable → fallback to file");
            logger.warning("[KryonAC-Engine] MySQL fallback: "+e.getMessage());
        }
    }

    private void checkPendingActions(CommandSender sender, List<PendingRepair> pending, List<String> fixed) {
        boolean hasVl = data.getOnlinePlayers().stream().anyMatch(p ->
                data.getRegisteredChecks().stream().anyMatch(c -> c.getCheckType() != null && data.getVL(p, c.getCheckType().name()) > 0));
        if (hasVl) pending.add(new PendingRepair("Reset all VL data? (active entries)", s -> { data.getAlertManager().clearAll(); fixed.add("VL reset"); }));
        long err = data.getRegisteredChecks().stream().filter(c -> c.getCheckType() == null).count();
        if (err > 0) pending.add(new PendingRepair("Reload all checks? ("+err+" errors)", s -> { data.reloadPlugin(); fixed.add("Checks reloaded"); }));
    }

    private boolean isValidLang(String lang) {
        return Arrays.asList("en","it","es","fr","de","pt","ru","ja","zh","ar","et","in").contains(lang);
    }

    private void logRepair(List<String> fixed, List<String> skipped, List<String> failed) {
        try (FileWriter fw = new FileWriter(new File(dataFolder,"repair.log"), true)) {
            if (new File(dataFolder,"repair.log").length() == 0) fw.write("=== KryonAC Repair Log ===\n");
            fw.write("["+LOG_FMT.format(new Date())+"] Repair session\n");
            for (String s : fixed) fw.write("  [FIXED] "+s+"\n");
            for (String s : skipped) fw.write("  [SKIPPED] "+s+"\n");
            for (String s : failed) fw.write("  [FAILED] "+s+"\n");
        } catch (IOException e) { logger.warning("[KryonAC-Engine] repair.log: "+e.getMessage()); }
    }

    private void printRepairSummary(CommandSender sender, List<String> fixed, List<String> skipped, List<String> failed) {
        sender.sendMessage("§b=== Auto-Repair Complete ===");
        for (String s : fixed) sender.sendMessage("§a  Fixed: "+s);
        for (String s : skipped) sender.sendMessage("§e  Skipped: "+s);
        for (String s : failed) sender.sendMessage("§c  Could not fix: "+s);
        sender.sendMessage("§b===========================");
    }

    // ──────────────────────────────────────────────
    // PENDING REPAIR SYSTEM
    // ──────────────────────────────────────────────

    private void storePending(CommandSender sender, List<PendingRepair> repairs) {
        UUID uuid = sender instanceof Player ? ((Player)sender).getUniqueId() : UUID.nameUUIDFromBytes("console".getBytes());
        pendingRepairs.put(uuid, repairs);
        ScheduledFuture<?> timeout = scheduler.schedule(() -> {
            pendingRepairs.remove(uuid);
            pendingTimeouts.remove(uuid);
            data.runSync(() -> sender.sendMessage("§c[KryonAC] Pending expired."));
        }, PENDING_EXPIRE_MS, TimeUnit.MILLISECONDS);
        pendingTimeouts.put(uuid, timeout);
    }

    private void confirmPending(CommandSender sender) {
        UUID uuid = sender instanceof Player ? ((Player)sender).getUniqueId() : UUID.nameUUIDFromBytes("console".getBytes());
        List<PendingRepair> list = pendingRepairs.remove(uuid);
        if (list == null) { sender.sendMessage("§cNo pending."); return; }
        ScheduledFuture<?> t = pendingTimeouts.remove(uuid);
        if (t != null) t.cancel(false);
        sender.sendMessage("§aExecuting "+list.size()+" pending...");
        data.runSync(() -> { list.forEach(r -> r.action.accept(sender)); sender.sendMessage("§aDone."); });
    }

    private void cancelPending(CommandSender sender) {
        UUID uuid = sender instanceof Player ? ((Player)sender).getUniqueId() : UUID.nameUUIDFromBytes("console".getBytes());
        if (pendingRepairs.remove(uuid) != null) {
            ScheduledFuture<?> t = pendingTimeouts.remove(uuid);
            if (t != null) t.cancel(false);
            sender.sendMessage("§cCancelled.");
        } else sender.sendMessage("§cNo pending.");
    }

    private static class PendingRepair {
        final String description; final Consumer<CommandSender> action;
        PendingRepair(String d, Consumer<CommandSender> a) { this.description = d; this.action = a; }
    }

    // ──────────────────────────────────────────────
    // MODULE 3 — WORLD BACKUP
    // ──────────────────────────────────────────────

    private void runBackup(CommandSender sender, String[] args) {
        if (args.length < 3) { sender.sendMessage("§cUsage: /kryonac troubleshoot backup <world> | *"); return; }
        boolean all = args[2].equals("*");
        List<String> worlds = all ? data.getWorlds().stream().map(World::getName).collect(Collectors.toList()) : Collections.singletonList(args[2]);
        if (!backupDir.exists()) backupDir.mkdirs();
        for (String wn : worlds) {
            World w = data.getWorld(wn);
            if (w == null) { sender.sendMessage("§cWorld '"+wn+"' not found."); continue; }
            File wf = w.getWorldFolder();
            if (!wf.isDirectory()) { sender.sendMessage("§cFolder for '"+wn+"' not found."); continue; }
            long free = new File(".").getFreeSpace();
            if (free < 500L*1024*1024) {
                List<PendingRepair> p = new ArrayList<>();
                p.add(new PendingRepair("Backup "+wn+" low disk ("+(free/1048576)+"MB)", s -> doBackup(s,w,wf)));
                storePending(sender, p); return;
            }
            doBackup(sender,w,wf);
        }
    }

    private void doBackup(CommandSender sender, World world, File worldFolder) {
        String ts = DATE_FMT.format(new Date());
        String bn = world.getName()+"_"+ts;
        File dest = new File(backupDir, bn);
        sender.sendMessage("§7[KryonAC] Starting backup '"+world.getName()+"'...");
        scheduler.submit(() -> {
            world.save(); dest.mkdirs();
            List<File> files = new ArrayList<>(); gatherFiles(worldFolder, worldFolder, files);
            data.runSync(() -> sender.sendMessage("§7[KryonAC] Copying "+files.size()+" files..."));
            for (File f : files) {
                if (f.getName().endsWith(".lock")) continue;
                try { Files.copy(f.toPath(), new File(dest, worldFolder.toURI().relativize(f.toURI()).getPath()).toPath(), StandardCopyOption.REPLACE_EXISTING); }
                catch (IOException e) { logger.warning("[KryonAC] Backup: "+f.getName()+": "+e.getMessage()); }
            }
            File playersDir = new File(dest, "playerdata");
            playersDir.mkdirs();
            data.runSync(() -> sender.sendMessage("§7[KryonAC] Saving player data..."));
            for (Player p : data.getOnlinePlayers()) {
                try {
                    YamlConfiguration snap = new YamlConfiguration();
                    String sts = LOG_FMT.format(new Date());
                    snap.set("player.uuid", p.getUniqueId().toString());
                    snap.set("player.name", p.getName());
                    snap.set("player.timestamp", sts);
                    snap.set("player.ip", p.getAddress() != null ? p.getAddress().getAddress().getHostAddress() : "unknown");
                    snap.set("player.ping", getPing(p));
                    snap.set("player.gamemode", p.getGameMode().name());
                    snap.set("player.location.world", p.getWorld().getName());
                    Location pl = p.getLocation();
                    snap.set("player.location.x", pl.getX()); snap.set("player.location.y", pl.getY()); snap.set("player.location.z", pl.getZ());
                    snap.set("player.status.health", p.getHealth()); snap.set("player.status.food", p.getFoodLevel());
                    snap.set("player.inventory", serializeInv(p.getInventory()));
                    snap.set("player.armor", serializeArmor(p.getInventory()));
                    double tvl = 0;
                    for (Check c : data.getRegisteredChecks()) { if (c.getCheckType() == null) continue; double v = data.getVL(p, c.getCheckType().name()); tvl += v; snap.set("player.vl."+c.getCheckType().name(), v); }
                    snap.set("player.vl.total", tvl);
                    snap.save(new File(playersDir, p.getName()+".yml"));
                } catch (Exception e) {
                    logger.warning("[KryonAC] Backup: failed to save player "+p.getName()+": "+e.getMessage());
                }
            }
            File zip = new File(backupDir, bn+".zip");
            data.runSync(() -> sender.sendMessage("§7[KryonAC] Compressing..."));
            try (ZipOutputStream zos = new ZipOutputStream(new FileOutputStream(zip))) { zipDir(dest, dest, zos); } catch (IOException e) { data.runSync(() -> sender.sendMessage("§cCompression failed.")); return; }
            deleteDir(dest);
            long sz = zip.length(); String ss = sz > 1048576 ? String.format("%.1f MB",sz/1048576.0) : String.format("%.1f KB",sz/1024.0);
            data.runSync(() -> sender.sendMessage("§a[KryonAC] Backup: backups/"+bn+".zip ("+ss+")"));
            pruneOldBackups(backupDir, keepLastBackups);
            if (notifyStaffOnBackup) {
                String m = "§7[KryonAC] Backup: "+bn+".zip ("+ss+")";
                data.runSync(() -> data.getOnlinePlayers().forEach(p -> { if (p.hasPermission("kryonac.staff")) p.sendMessage(m); }));
            }
        });
    }

    private void gatherFiles(File base, File dir, List<File> list) {
        File[] fs = dir.listFiles(); if (fs == null) return;
        for (File f : fs) { if (f.isDirectory()) { if (!f.getName().matches("datapacks|advancements|stats")) gatherFiles(base,f,list); } else list.add(f); }
    }

    private void zipDir(File base, File dir, ZipOutputStream zos) throws IOException {
        byte[] buf = new byte[8192];
        for (File f : Objects.requireNonNullElse(dir.listFiles(), new File[0])) {
            if (f.isDirectory()) zipDir(base,f,zos);
            else { ZipEntry ze = new ZipEntry(base.toURI().relativize(f.toURI()).getPath().replace('\\','/')); zos.putNextEntry(ze); try (FileInputStream in = new FileInputStream(f)) { int l; while ((l = in.read(buf))>0) zos.write(buf,0,l); } zos.closeEntry(); }
        }
    }

    private void deleteDir(File dir) { File[] fs = dir.listFiles(); if (fs != null) for (File f : fs) { if (f.isDirectory()) deleteDir(f); f.delete(); } dir.delete(); }

    private void pruneOldBackups(File dir, int keep) {
        File[] b = dir.listFiles((d,n)->n.endsWith(".zip")); if (b == null || b.length <= keep) return;
        Arrays.sort(b, Comparator.comparingLong(File::lastModified));
        for (int i = 0; i < b.length-keep; i++) b[i].delete();
    }

    // ──────────────────────────────────────────────
    // MODULE 4 — PLAYER SNAPSHOT
    // ──────────────────────────────────────────────

    private void runSaveData(CommandSender sender, String[] args) {
        if (args.length < 3) { sender.sendMessage("§cUsage: /kryonac troubleshoot savedata <player>"); return; }
        Player target = data.getPlayerExact(args[2]);
        if (target == null) { sender.sendMessage("§cPlayer not found."); return; }
        sender.sendMessage("§7[KryonAC] Snapshotting "+target.getName()+"...");
        scheduler.submit(() -> {
            String ts = DATE_FMT.format(new Date());
            YamlConfiguration snap = new YamlConfiguration();
            snap.set("snapshot.timestamp", LOG_FMT.format(new Date()));
            snap.set("snapshot.taken-by", sender.getName());
            snap.set("snapshot.identity.uuid", target.getUniqueId().toString());
            snap.set("snapshot.identity.name", target.getName());
            snap.set("snapshot.identity.display-name", target.getDisplayName());
            snap.set("snapshot.identity.ip", target.getAddress() != null ? target.getAddress().getAddress().getHostAddress() : "unknown");
            snap.set("snapshot.identity.client-brand", data.getPlayerBrands().getOrDefault(target.getUniqueId(), "Unknown"));
            snap.set("snapshot.identity.version", data.getMinecraftVersion());
            snap.set("snapshot.connection.ping", getPing(target));
            snap.set("snapshot.connection.locale", target.getLocale());
            Location l = target.getLocation();
            snap.set("snapshot.location.world", l.getWorld().getName()); snap.set("snapshot.location.x", l.getX()); snap.set("snapshot.location.y", l.getY()); snap.set("snapshot.location.z", l.getZ());
            snap.set("snapshot.location.yaw", (double)l.getYaw()); snap.set("snapshot.location.pitch", (double)l.getPitch());
            snap.set("snapshot.location.biome", l.getBlock().getBiome().getKey().toString());
            snap.set("snapshot.location.chunk-x", l.getChunk().getX()); snap.set("snapshot.location.chunk-z", l.getChunk().getZ());
            snap.set("snapshot.status.health", target.getHealth()); snap.set("snapshot.status.max-health", target.getMaxHealth());
            snap.set("snapshot.status.absorption", target.getAbsorptionAmount());
            snap.set("snapshot.status.food", target.getFoodLevel()); snap.set("snapshot.status.saturation", target.getSaturation());
            snap.set("snapshot.status.gamemode", target.getGameMode().name()); snap.set("snapshot.status.is-flying", target.isFlying());
            snap.set("snapshot.status.is-sprinting", target.isSprinting()); snap.set("snapshot.status.is-sneaking", target.isSneaking());
            snap.set("snapshot.status.is-sleeping", target.isSleeping()); snap.set("snapshot.status.is-swimming", target.isSwimming());
            snap.set("snapshot.status.is-gliding", target.isGliding()); snap.set("snapshot.status.is-op", target.isOp());
            snap.set("snapshot.status.is-banned", target.isBanned()); snap.set("snapshot.status.is-whitelisted", target.isWhitelisted());
            snap.set("snapshot.status.fire-ticks", target.getFireTicks()); snap.set("snapshot.status.fall-distance", target.getFallDistance());
            snap.set("snapshot.status.remaining-air", target.getRemainingAir());
            snap.set("snapshot.potions", serializeEffects(target));
            snap.set("snapshot.movement.walk-speed", target.getWalkSpeed()); snap.set("snapshot.movement.fly-speed", target.getFlySpeed());
            org.bukkit.util.Vector vel = target.getVelocity();
            snap.set("snapshot.movement.velocity.x", vel.getX()); snap.set("snapshot.movement.velocity.y", vel.getY()); snap.set("snapshot.movement.velocity.z", vel.getZ());
            snap.set("snapshot.inventory.slots", serializeInv(target.getInventory())); snap.set("snapshot.inventory.armor", serializeArmor(target.getInventory()));
            snap.set("snapshot.inventory.offhand", target.getInventory().getItemInOffHand().getType() != Material.AIR ? target.getInventory().getItemInOffHand().getType().name()+" x"+target.getInventory().getItemInOffHand().getAmount() : "none");
            snap.set("snapshot.inventory.ender-chest", serializeEnderChest(target));
            snap.set("snapshot.experience.level", target.getLevel()); snap.set("snapshot.experience.points", target.getExp()*100); snap.set("snapshot.experience.total", target.getTotalExperience());
            Location bed = target.getBedSpawnLocation();
            if (bed != null) { snap.set("snapshot.spawn.world", bed.getWorld().getName()); snap.set("snapshot.spawn.x", bed.getX()); snap.set("snapshot.spawn.y", bed.getY()); snap.set("snapshot.spawn.z", bed.getZ()); }
            Location lastDeath = target.getLastDeathLocation();
            if (lastDeath != null) { snap.set("snapshot.last-death.world", lastDeath.getWorld().getName()); snap.set("snapshot.last-death.x", lastDeath.getX()); snap.set("snapshot.last-death.y", lastDeath.getY()); snap.set("snapshot.last-death.z", lastDeath.getZ()); }
            double tvl = 0;
            for (Check c : data.getRegisteredChecks()) { if (c.getCheckType() == null) continue; double v = data.getVL(target, c.getCheckType().name()); tvl += v; snap.set("snapshot.kryonac.per-check-vl."+c.getCheckType().name(), v); }
            snap.set("snapshot.kryonac.total-vl", tvl);
            snap.set("snapshot.kryonac.alert-count-24h", data.getAlertManager().getAlertLogs(target.getUniqueId(), 86400000).size());
            if (!snapDir.exists()) snapDir.mkdirs();
            File sf = new File(snapDir, target.getName()+"_"+ts+".yml");
            try { snap.save(sf); data.runSync(() -> sender.sendMessage("§a[KryonAC] Snapshot: snapshots/"+target.getName()+"_"+ts+".yml")); pruneOldSnapshots(target.getName()); }
            catch (IOException e) { data.runSync(() -> sender.sendMessage("§cSnapshot failed: "+e.getMessage())); }
        });
    }

    private int getPing(Player p) {
        try { return p.getPing(); } catch (Exception e) { try { Object ep = p.getClass().getMethod("getHandle").invoke(p); return ep.getClass().getField("ping").getInt(ep); } catch (Exception ex) { return -1; } }
    }

    private void runRestoreData(CommandSender sender, String[] args) {
        if (args.length < 4) { sender.sendMessage("§cUsage: /kryonac troubleshoot restoredata <player> <snapshot>"); return; }
        File sf = new File(snapDir, args[3]);
        if (!sf.exists()) { sender.sendMessage("§cSnapshot not found."); return; }
        List<PendingRepair> p = new ArrayList<>();
        p.add(new PendingRepair("Restore "+args[2]+" from "+args[3]+"?", s -> {
            Player t = data.getPlayerExact(args[2]);
            if (t == null) { s.sendMessage("§cPlayer offline."); return; }
            YamlConfiguration y = YamlConfiguration.loadConfiguration(sf);
            World w = data.getWorld(y.getString("snapshot.location.world"));
            if (w == null) w = t.getWorld();
            t.teleport(new Location(w, y.getDouble("snapshot.location.x",t.getLocation().getX()), y.getDouble("snapshot.location.y",t.getLocation().getY()), y.getDouble("snapshot.location.z",t.getLocation().getZ()), (float)y.getDouble("snapshot.location.yaw",0), (float)y.getDouble("snapshot.location.pitch",0)));
            t.setHealth(Math.min(y.getDouble("snapshot.status.health",20),t.getMaxHealth())); t.setFoodLevel(y.getInt("snapshot.status.food",20)); t.setSaturation((float)y.getDouble("snapshot.status.saturation",5));
            s.sendMessage("§aRestore complete.");
        }));
        storePending(sender, p);
    }

    private String serializeInv(PlayerInventory inv) {
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < inv.getSize(); i++) { ItemStack it = inv.getItem(i); if (it != null && it.getType() != Material.AIR) sb.append("\n      ").append(i).append(": \"").append(it.getType().name()).append(" x").append(it.getAmount()).append("\""); }
        return sb.length() > 0 ? sb.substring(1) : "none";
    }

    private String serializeArmor(PlayerInventory inv) {
        return "head: \""+(inv.getHelmet()!=null?inv.getHelmet().getType().name():"none")+"\"\n      chest: \""+(inv.getChestplate()!=null?inv.getChestplate().getType().name():"none")+"\"\n      legs: \""+(inv.getLeggings()!=null?inv.getLeggings().getType().name():"none")+"\"\n      feet: \""+(inv.getBoots()!=null?inv.getBoots().getType().name():"none")+"\"";
    }

    private String serializeEnderChest(Player player) {
        org.bukkit.inventory.Inventory ec = player.getEnderChest();
        if (ec == null) return "none";
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < ec.getSize(); i++) { org.bukkit.inventory.ItemStack it = ec.getItem(i); if (it != null && it.getType() != Material.AIR) sb.append("\n      ").append(i).append(": \"").append(it.getType().name()).append(" x").append(it.getAmount()).append("\""); }
        return sb.length() > 0 ? sb.substring(1) : "empty";
    }

    private String serializeEffects(Player player) {
        StringBuilder sb = new StringBuilder();
        for (PotionEffect pe : player.getActivePotionEffects()) sb.append("\n    - type: \"").append(pe.getType().getName()).append("\"\n      amplifier: ").append(pe.getAmplifier()).append("\n      duration-ticks: ").append(pe.getDuration());
        return sb.length() > 0 ? sb.substring(1) : "none";
    }

    private void pruneOldSnapshots(String name) {
        File[] snaps = snapDir.listFiles((d,n) -> n.startsWith(name+"_") && n.endsWith(".yml"));
        if (snaps == null || snaps.length <= keepPerPlayerSnapshots) return;
        Arrays.sort(snaps, Comparator.comparingLong(File::lastModified));
        for (int i = 0; i < snaps.length - keepPerPlayerSnapshots; i++) snaps[i].delete();
    }

    // ──────────────────────────────────────────────
    // MODULE 5 — COMMAND BLOCK KILLER
    // ──────────────────────────────────────────────

    private void runKillCB(CommandSender sender, String[] args) {
        if (args.length < 3) { sender.sendMessage("§cUsage: /kryonac troubleshoot killcb <world> [--list|--remove]"); return; }
        World w = data.getWorld(args[2]);
        if (w == null) { sender.sendMessage("§cWorld not found."); return; }
        boolean listOnly = args.length > 3 && args[3].equalsIgnoreCase("--list");
        if (args.length > 3 && args[3].equalsIgnoreCase("--remove")) {
            List<PendingRepair> p = new ArrayList<>(); p.add(new PendingRepair("Remove ALL CBs in "+args[2]+"? Destructive!", s -> doKillCB(s,w,true))); storePending(sender,p); return;
        }
        doKillCB(sender,w,listOnly);
    }

    private void doKillCB(CommandSender sender, World world, boolean remove) {
        scheduler.submit(() -> {
            int found = 0, disabled = 0, removed = 0;
            List<String> log = new ArrayList<>();
            for (Chunk c : world.getLoadedChunks()) for (BlockState bs : c.getTileEntities()) {
                if (!(bs instanceof CommandBlock cb)) continue;
                found++; String loc = world.getName()+" ("+cb.getX()+","+cb.getY()+","+cb.getZ()+")"; String cmd = cb.getCommand(); String act;
                if (remove) { bs.getBlock().setType(Material.AIR); act = "REMOVED"; removed++; }
                else { cb.setCommand(""); cb.update(true,false); act = "DISABLED"; disabled++; }
                log.add("["+log.size()+"] "+loc+"\n    Command: \""+cmd+"\"\n    Action: "+act);
            }
            int f = found, d = disabled, r = removed;
            data.runSync(() -> {
                sender.sendMessage("§7[KryonAC] CB Scan ("+world.getName()+"): "+world.getLoadedChunks().length+" chunks, "+f+" found"+(remove?" (removed "+r+")":" (disabled "+d+")"));
                if (!log.isEmpty()) {
                    String ts = new SimpleDateFormat("yyyy-MM-dd_HH-mm-ss").format(new Date());
                    try (FileWriter fw = new FileWriter(new File(dataFolder, "cb_log_"+ts+".txt"))) {
                        fw.write("=== CB Log — "+LOG_FMT.format(new Date())+" ===\nTaken by: "+sender.getName()+"\n\n"); for (String e : log) fw.write(e+"\n\n");
                    } catch (IOException e) { sender.sendMessage("§cLog write failed."); }
                    sender.sendMessage("§7  Logged: cb_log_"+ts+".txt");
                    if (notifyStaffOnCbKill) {
                        String m = "§e[KryonAC] "+sender.getName()+" "+(remove?"removed":"disabled")+" "+f+" CBs in "+world.getName();
                        data.getOnlinePlayers().forEach(p -> { if (p.hasPermission("kryonac.staff")) p.sendMessage(m); });
                    }
                }
            });
        });
    }

    // ──────────────────────────────────────────────
    // UTILITY
    // ──────────────────────────────────────────────

    private void send(CommandSender sender, String msg) { sender.sendMessage(data.color(msg)); }
}
