package com.kryonac.kryonAC.fullplay;

import com.kryonac.kryonAC.KryonAC;
import org.bukkit.Bukkit;
import org.bukkit.Chunk;
import org.bukkit.Location;
import org.bukkit.World;
import org.bukkit.block.Block;
import org.bukkit.entity.Entity;
import org.bukkit.entity.Player;
import org.bukkit.entity.Projectile;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.block.BlockBreakEvent;
import org.bukkit.event.block.BlockPlaceEvent;
import org.bukkit.event.entity.ProjectileLaunchEvent;
import org.bukkit.event.player.AsyncPlayerChatEvent;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.scheduler.BukkitRunnable;
import org.bukkit.scheduler.BukkitTask;

import java.util.*;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentLinkedDeque;
import java.util.concurrent.atomic.AtomicInteger;

public class FullPlayManager implements Listener {

    private static final Map<String, Integer> materialIdMap = new ConcurrentHashMap<>();
    private static final Map<Integer, String> materialNameMap = new ConcurrentHashMap<>();
    private static final AtomicInteger nextMaterialId = new AtomicInteger(1000);

    private static int getMaterialId(org.bukkit.Material mat) {
        try {
            int id = mat.getId();
            if (id > 0) return id;
            throw new Exception("invalid id");
        } catch (Exception e) {
            int id = materialIdMap.computeIfAbsent(mat.name(), k -> nextMaterialId.getAndIncrement());
            materialNameMap.put(id, mat.name());
            return id;
        }
    }

    private final KryonAC plugin;
    private BukkitTask tickTask;
    private int currentTick = 0;
    private boolean enabled = false;

    private static final int DEFAULT_BUFFER_SECONDS = 15;
    private static final int DEFAULT_CHUNK_RADIUS = 6;
    private static final int TICKS_PER_SECOND = 20;

    private final ConcurrentHashMap<UUID, PlayerBuffer> playerBuffers = new ConcurrentHashMap<>();
    private final ConcurrentLinkedDeque<SavedRecording> savedRecordings = new ConcurrentLinkedDeque<>();

    private static final int MAX_SAVED_RECORDINGS = 50;

    private int bufferSeconds = DEFAULT_BUFFER_SECONDS;
    private int chunkRadius = DEFAULT_CHUNK_RADIUS;
    private String firebaseUrl = "";
    private String viewerUrl = "";

    private static class PlayerBuffer {
        final UUID uuid;
        final String name;
        volatile int startTick;
        volatile String lastWorld = null;
        final ConcurrentLinkedDeque<FullPlayData.Frame> frames = new ConcurrentLinkedDeque<>();
        final List<FullPlayData.BlockChange> blockChanges = Collections.synchronizedList(new ArrayList<>());
        final List<FullPlayData.ProjectileSnapshot> projectiles = Collections.synchronizedList(new ArrayList<>());
        final List<FullPlayData.ChatEntry> chatEntries = Collections.synchronizedList(new ArrayList<>());
        final List<FullPlayData.ChunkData> chunks = Collections.synchronizedList(new ArrayList<>());
        volatile boolean chunkCaptured = false;

        PlayerBuffer(UUID uuid, String name, int startTick) {
            this.uuid = uuid;
            this.name = name;
            this.startTick = startTick;
        }
    }

    public static class SavedRecording {
        public final String token;
        public final FullPlayData.Recording recording;
        public final long createdAt;

        SavedRecording(String token, FullPlayData.Recording recording) {
            this.token = token;
            this.recording = recording;
            this.createdAt = System.currentTimeMillis();
        }
    }

    public FullPlayManager(KryonAC plugin) {
        this.plugin = plugin;
        loadConfig();
    }

    private void loadConfig() {
        this.bufferSeconds = plugin.getConfig().getInt("fullplay.buffer-seconds", DEFAULT_BUFFER_SECONDS);
        this.chunkRadius = plugin.getConfig().getInt("fullplay.chunk-radius", DEFAULT_CHUNK_RADIUS);
        this.enabled = plugin.getConfig().getBoolean("fullplay.enabled", false);
        this.firebaseUrl = plugin.getConfig().getString("fullplay.firebase-url", "");
        this.viewerUrl = plugin.getConfig().getString("fullplay.viewer-url", "");
    }

    public void start() {
        if (!enabled) return;
        if (tickTask != null) tickTask.cancel();

        for (Player p : Bukkit.getOnlinePlayers()) {
            playerBuffers.computeIfAbsent(p.getUniqueId(), k -> new PlayerBuffer(p.getUniqueId(), p.getName(), currentTick));
        }

        tickTask = new BukkitRunnable() {
            @Override
            public void run() {
                try {
                    tick();
                } catch (Exception e) {
                    plugin.getLogger().warning("[FullPlay] Tick error: " + e.getMessage());
                }
            }
        }.runTaskTimer(plugin, 1L, 1L);

        plugin.getLogger().info("[FullPlay] Recording started (buffer: " + bufferSeconds + "s, chunk-radius: " + chunkRadius + ")");
    }

    private void tick() {
        currentTick++;
        int maxFrames = bufferSeconds * TICKS_PER_SECOND;

        for (Player p : Bukkit.getOnlinePlayers()) {
            PlayerBuffer buf = playerBuffers.computeIfAbsent(p.getUniqueId(),
                k -> new PlayerBuffer(p.getUniqueId(), p.getName(), currentTick));

            Map<String, FullPlayData.PlayerSnapshot> snapshots = new LinkedHashMap<>();
            snapshots.put(p.getUniqueId().toString(), new FullPlayData.PlayerSnapshot(p));

            World world = p.getWorld();
            String worldName = world.getName();

            for (Player other : world.getPlayers()) {
                if (!other.getUniqueId().equals(p.getUniqueId())) {
                    snapshots.put(other.getUniqueId().toString(), new FullPlayData.PlayerSnapshot(other));
                }
            }

            List<FullPlayData.ChatEntry> tickChat = new ArrayList<>();
            synchronized (buf.chatEntries) {
                Iterator<FullPlayData.ChatEntry> it = buf.chatEntries.iterator();
                while (it.hasNext()) {
                    FullPlayData.ChatEntry entry = it.next();
                    if (entry != null && entry.tick == currentTick) {
                        tickChat.add(entry);
                    }
                }
            }

            FullPlayData.Frame frame = new FullPlayData.Frame(currentTick, System.currentTimeMillis(), (int) world.getTime(), worldName, snapshots, tickChat);
            buf.frames.addLast(frame);

            while (buf.frames.size() > maxFrames) {
                buf.frames.pollFirst();
            }

            if (!buf.chunkCaptured || buf.lastWorld == null || !buf.lastWorld.equals(worldName)) {
                captureChunks(p, buf);
                buf.chunkCaptured = true;
                buf.lastWorld = worldName;
            }
        }

        Iterator<PlayerBuffer> bufIt = playerBuffers.values().iterator();
        while (bufIt.hasNext()) {
            PlayerBuffer buf = bufIt.next();
            Player p = Bukkit.getPlayer(buf.uuid);
            if (p == null || !p.isOnline()) {
                if (buf.frames.isEmpty()) {
                    bufIt.remove();
                }
            }
        }

        if (currentTick % 600 == 0) {
            Iterator<SavedRecording> recIt = savedRecordings.iterator();
            while (recIt.hasNext()) {
                SavedRecording sr = recIt.next();
                if (System.currentTimeMillis() - sr.createdAt > 3600000L) {
                    recIt.remove();
                }
            }
        }
    }

    public void stop() {
        if (tickTask != null) {
            tickTask.cancel();
            tickTask = null;
        }
        playerBuffers.clear();
        currentTick = 0;
        plugin.getLogger().info("[FullPlay] Recording stopped.");
    }

    public boolean isEnabled() {
        return enabled;
    }

    private void captureChunks(Player target, PlayerBuffer buf) {
        World world = target.getWorld();
        int cx = target.getLocation().getBlockX() >> 4;
        int cz = target.getLocation().getBlockZ() >> 4;
        int minHeight = world.getMinHeight();
        int yRange = world.getMaxHeight() - minHeight;

        for (int dx = -chunkRadius; dx <= chunkRadius; dx++) {
            for (int dz = -chunkRadius; dz <= chunkRadius; dz++) {
                int chunkX = cx + dx;
                int chunkZ = cz + dz;
                if (!world.isChunkLoaded(chunkX, chunkZ)) continue;

                Chunk chunk = world.getChunkAt(chunkX, chunkZ);
                int[] blockIds = new int[16 * yRange * 16];
                byte[] bData = new byte[16 * yRange * 16];
                boolean allAir = true;

                for (int x = 0; x < 16; x++) {
                    for (int z = 0; z < 16; z++) {
                        for (int y = minHeight; y < world.getMaxHeight(); y++) {
                            Block block = chunk.getBlock(x, y, z);
                            int id = getMaterialId(block.getType());
                            if (allAir && id != 0) allAir = false;
                            int idx = (x * yRange + (y - minHeight)) * 16 + z;
                            blockIds[idx] = id;
                            bData[idx] = (byte) 0;
                        }
                    }
                }

                buf.chunks.add(new FullPlayData.ChunkData(chunkX, chunkZ, allAir ? new int[0] : blockIds, allAir ? new byte[0] : bData, minHeight, yRange, world.getName()));
            }
        }
    }

    private List<FullPlayData.ChunkData> captureChunksAt(World world, int centerCx, int centerCz) {
        List<FullPlayData.ChunkData> newChunks = new ArrayList<>();
        int minHeight = world.getMinHeight();
        int yRange = world.getMaxHeight() - minHeight;

        for (int dx = -chunkRadius; dx <= chunkRadius; dx++) {
            for (int dz = -chunkRadius; dz <= chunkRadius; dz++) {
                int chunkX = centerCx + dx;
                int chunkZ = centerCz + dz;
                if (!world.isChunkLoaded(chunkX, chunkZ)) continue;

                Chunk chunk = world.getChunkAt(chunkX, chunkZ);
                int[] blockIds = new int[16 * yRange * 16];
                byte[] bData = new byte[16 * yRange * 16];
                boolean allAir = true;

                for (int x = 0; x < 16; x++) {
                    for (int z = 0; z < 16; z++) {
                        for (int y = minHeight; y < world.getMaxHeight(); y++) {
                            Block block = chunk.getBlock(x, y, z);
                            int id = getMaterialId(block.getType());
                            if (allAir && id != 0) allAir = false;
                            int idx = (x * yRange + (y - minHeight)) * 16 + z;
                            blockIds[idx] = id;
                            bData[idx] = (byte) 0;
                        }
                    }
                }
                newChunks.add(new FullPlayData.ChunkData(chunkX, chunkZ, allAir ? new int[0] : blockIds, allAir ? new byte[0] : bData, minHeight, yRange, world.getName()));
            }
        }
        return newChunks;
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onBlockBreak(BlockBreakEvent event) {
        if (!enabled) return;
        Player player = event.getPlayer();
        PlayerBuffer buf = playerBuffers.get(player.getUniqueId());
        if (buf == null) return;

        Block block = event.getBlock();
        buf.blockChanges.add(new FullPlayData.BlockChange(
            currentTick,
            block.getX(), block.getY(), block.getZ(),
            getMaterialId(block.getType()), (byte) 0
        ));
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onBlockPlace(BlockPlaceEvent event) {
        if (!enabled) return;
        Player player = event.getPlayer();
        PlayerBuffer buf = playerBuffers.get(player.getUniqueId());
        if (buf == null) return;

        Block block = event.getBlock();
        buf.blockChanges.add(new FullPlayData.BlockChange(
            currentTick,
            block.getX(), block.getY(), block.getZ(),
            getMaterialId(block.getType()), (byte) 0
        ));
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onProjectileLaunch(ProjectileLaunchEvent event) {
        if (!enabled) return;
        if (!(event.getEntity().getShooter() instanceof Player player)) return;
        PlayerBuffer buf = playerBuffers.get(player.getUniqueId());
        if (buf == null) return;

        Projectile proj = event.getEntity();
        Location loc = proj.getLocation();
        buf.projectiles.add(new FullPlayData.ProjectileSnapshot(
            currentTick,
            proj.getType().name(),
            loc.getX(), loc.getY(), loc.getZ(),
            proj.getVelocity().getX(), proj.getVelocity().getY(), proj.getVelocity().getZ()
        ));
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void onChat(AsyncPlayerChatEvent event) {
        if (!enabled) return;
        Player player = event.getPlayer();
        PlayerBuffer buf = playerBuffers.get(player.getUniqueId());
        if (buf == null) return;

        buf.chatEntries.add(new FullPlayData.ChatEntry(currentTick, player.getName(), event.getMessage()));
    }

    @EventHandler
    public void onPlayerJoin(PlayerJoinEvent event) {
        if (!enabled) return;
        Player p = event.getPlayer();
        playerBuffers.computeIfAbsent(p.getUniqueId(), k -> new PlayerBuffer(p.getUniqueId(), p.getName(), currentTick));
    }

    @EventHandler
    public void onPlayerQuit(PlayerQuitEvent event) {
        if (!enabled) return;
        PlayerBuffer buf = playerBuffers.remove(event.getPlayer().getUniqueId());
        if (buf != null && !buf.frames.isEmpty()) {
            FullPlayData.Recording recording = buildRecording(buf);
            String token = UUID.randomUUID().toString().substring(0, 12);
            synchronized (savedRecordings) {
                savedRecordings.addFirst(new SavedRecording(token, recording));
                while (savedRecordings.size() > MAX_SAVED_RECORDINGS) {
                    savedRecordings.removeLast();
                }
            }
            plugin.getLogger().info("[FullPlay] Auto-saved recording for " + buf.name + " (token: " + token + ")");
        }
    }

    public String saveRecording(Player target, String checkName) {
        PlayerBuffer buf = playerBuffers.get(target.getUniqueId());
        if (buf == null || buf.frames.isEmpty()) return null;

        // Only capture chunks if buffer has few or none
        if (buf.chunks.isEmpty()) {
            List<FullPlayData.ChunkData> endChunks = captureChunksAt(target.getWorld(),
                target.getLocation().getBlockX() >> 4,
                target.getLocation().getBlockZ() >> 4);
            for (FullPlayData.ChunkData ec : endChunks) {
                boolean dup = false;
                for (FullPlayData.ChunkData existing : buf.chunks) {
                    if (existing.cx == ec.cx && existing.cz == ec.cz) {
                        dup = true;
                        break;
                    }
                }
                if (!dup) buf.chunks.add(ec);
            }
        }

        FullPlayData.Recording recording = buildRecording(buf);
        recording.triggerCheck = checkName;

        String token = UUID.randomUUID().toString().substring(0, 12);
        synchronized (savedRecordings) {
            savedRecordings.addFirst(new SavedRecording(token, recording));
            while (savedRecordings.size() > MAX_SAVED_RECORDINGS) {
                savedRecordings.removeLast();
            }
        }

        if (firebaseUrl != null && !firebaseUrl.isEmpty()) {
            final String json = recordingToJson(recording, false);
            final String tok = token;
            Bukkit.getScheduler().runTaskAsynchronously(plugin, () -> uploadToFirebase(tok, json));
        }

        return token;
    }

    private void uploadToFirebase(String token, String json) {
        try {
            java.net.URL url = new java.net.URL(firebaseUrl + "/replays/" + token + ".json");
            java.net.HttpURLConnection conn = (java.net.HttpURLConnection) url.openConnection();
            conn.setRequestMethod("PUT");
            conn.setRequestProperty("Content-Type", "application/json; charset=utf-8");
            conn.setDoOutput(true);
            conn.setConnectTimeout(10000);
            conn.setReadTimeout(30000);
            java.io.OutputStream os = conn.getOutputStream();
            os.write(json.getBytes(java.nio.charset.StandardCharsets.UTF_8));
            os.flush();
            os.close();
            int code = conn.getResponseCode();
            if (code >= 200 && code < 300) {
                plugin.getLogger().info("[FullPlay] Uploaded to Firebase: " + token);
            } else {
                java.io.InputStream errStream = conn.getErrorStream();
                String errBody = "";
                if (errStream != null) {
                    java.io.BufferedReader br = new java.io.BufferedReader(new java.io.InputStreamReader(errStream, java.nio.charset.StandardCharsets.UTF_8));
                    StringBuilder sb = new StringBuilder();
                    String line;
                    while ((line = br.readLine()) != null) sb.append(line);
                    br.close();
                    errBody = sb.toString();
                }
                plugin.getLogger().warning("[FullPlay] Firebase upload failed (" + code + ") for token: " + token + " | " + errBody);
            }
            conn.disconnect();
        } catch (Exception e) {
            plugin.getLogger().fine("[FullPlay] Firebase upload error: " + e.getMessage());
        }
    }

    private String recordingToJson(FullPlayData.Recording recording) {
        return recordingToJson(recording, true);
    }

    private String recordingToJson(FullPlayData.Recording recording, boolean includeBlocks) {
        StringBuilder sb = new StringBuilder();
        sb.append("{\"playerName\":\"").append(escapeJson(recording.playerName)).append("\",");
        sb.append("\"playerUuid\":\"").append(escapeJson(recording.playerUuid)).append("\",");
        sb.append("\"worldName\":\"").append(escapeJson(recording.worldName)).append("\",");
        sb.append("\"triggerCheck\":\"").append(escapeJson(recording.triggerCheck)).append("\",");

        sb.append("\"materialNames\":{");
        boolean firstMat = true;
        for (Map.Entry<Integer, String> entry : materialNameMap.entrySet()) {
            if (!firstMat) sb.append(",");
            firstMat = false;
            sb.append("\"").append(entry.getKey()).append("\":\"").append(escapeJson(entry.getValue())).append("\"");
        }
        sb.append("},");

        sb.append("\"chunks\":[");
        for (int i = 0; i < recording.chunks.size(); i++) {
            if (i > 0) sb.append(",");
            FullPlayData.ChunkData c = recording.chunks.get(i);
            sb.append("{\"cx\":").append(c.cx).append(",\"cz\":").append(c.cz).append(",");
            sb.append("\"yOff\":").append(c.yOffset).append(",");
            sb.append("\"yRange\":").append(c.yRange).append(",");
            sb.append("\"wn\":\"").append(escapeJson(c.worldName)).append("\",");
            sb.append("\"blocks\":[");
            if (includeBlocks) {
                if (c.blockIds.length > 0) {
                    for (int j = 0; j < c.blockIds.length; j++) {
                        if (j > 0) sb.append(",");
                        sb.append(c.blockIds[j]);
                    }
                }
            } else {
                if (c.blockIds.length > 0) {
                    boolean first = true;
                    for (int j = 0; j < c.blockIds.length; j++) {
                        if (c.blockIds[j] != 0) {
                            if (!first) sb.append(",");
                            sb.append("\"").append(j).append(":").append(c.blockIds[j]).append("\"");
                            first = false;
                        }
                    }
                }
            }
            sb.append("]}");
        }
        sb.append("],");

        sb.append("\"blockChanges\":[");
        for (int i = 0; i < recording.blockChanges.size(); i++) {
            if (i > 0) sb.append(",");
            FullPlayData.BlockChange bc = recording.blockChanges.get(i);
            sb.append("{\"t\":").append(bc.tick);
            sb.append(",\"x\":").append(bc.x).append(",\"y\":").append(bc.y).append(",\"z\":").append(bc.z);
            sb.append(",\"m\":").append(bc.materialId).append("}");
        }
        sb.append("],");

        sb.append("\"projectiles\":[");
        for (int i = 0; i < recording.projectiles.size(); i++) {
            if (i > 0) sb.append(",");
            FullPlayData.ProjectileSnapshot ps = recording.projectiles.get(i);
            sb.append("{\"t\":").append(ps.tick);
            sb.append(",\"type\":\"").append(escapeJson(ps.type)).append("\"");
            sb.append(",\"x\":").append(safeDouble(ps.x)).append(",\"y\":").append(safeDouble(ps.y)).append(",\"z\":").append(safeDouble(ps.z));
            sb.append(",\"vx\":").append(safeDouble(ps.velX)).append(",\"vy\":").append(safeDouble(ps.velY)).append(",\"vz\":").append(safeDouble(ps.velZ));
            sb.append("}");
        }
        sb.append("],");

        sb.append("\"frames\":[");
        for (int i = 0; i < recording.frames.size(); i++) {
            if (i > 0) sb.append(",");
            FullPlayData.Frame f = recording.frames.get(i);
            sb.append("{\"tick\":").append(f.tick).append(",\"ts\":").append(f.timestamp).append(",\"wt\":").append(f.worldTime).append(",\"wn\":\"").append(escapeJson(f.worldName)).append("\",");
            sb.append("\"players\":{");
            boolean firstP = true;
            for (java.util.Map.Entry<String, FullPlayData.PlayerSnapshot> entry : f.players.entrySet()) {
                if (!firstP) sb.append(",");
                firstP = false;
                FullPlayData.PlayerSnapshot ps = entry.getValue();
                sb.append("\"").append(escapeJson(entry.getKey())).append("\":{");
                sb.append("\"name\":\"").append(escapeJson(ps.name)).append("\",");
                sb.append("\"uuid\":\"").append(escapeJson(ps.uuid)).append("\",");
                sb.append("\"x\":").append(safeDouble(ps.x)).append(",");
                sb.append("\"y\":").append(safeDouble(ps.y)).append(",");
                sb.append("\"z\":").append(safeDouble(ps.z)).append(",");
                sb.append("\"yaw\":").append(safeFloat(ps.yaw)).append(",");
                sb.append("\"pitch\":").append(safeFloat(ps.pitch)).append(",");
                sb.append("\"vx\":").append(safeDouble(ps.velX)).append(",");
                sb.append("\"vy\":").append(safeDouble(ps.velY)).append(",");
                sb.append("\"vz\":").append(safeDouble(ps.velZ)).append(",");
                sb.append("\"g\":").append(ps.onGround).append(",");
                sb.append("\"hp\":").append(safeFloat(ps.health)).append(",");
                sb.append("\"food\":").append(ps.hunger).append(",");
                sb.append("\"sat\":").append(safeFloat(ps.saturation)).append(",");
                sb.append("\"gm\":").append(ps.gamemode).append(",");
                sb.append("\"held\":\"").append(escapeJson(ps.heldItem)).append("\"");
                sb.append(",\"armor\":[");
                for (int a = 0; a < 4; a++) {
                    if (a > 0) sb.append(",");
                    String armorPiece = (a < ps.armor.length && ps.armor[a] != null && !ps.armor[a].equals("AIR")) ? ps.armor[a] : "";
                    sb.append("\"").append(escapeJson(armorPiece)).append("\"");
                }
                sb.append("]");
                if (!ps.potionEffects.isEmpty()) {
                    sb.append(",\"effects\":[");
                    for (int e = 0; e < ps.potionEffects.size(); e++) {
                        if (e > 0) sb.append(",");
                        sb.append("\"").append(escapeJson(ps.potionEffects.get(e))).append("\"");
                    }
                    sb.append("]");
                }
                sb.append("}");
            }
            sb.append("}");
            if (!f.chat.isEmpty()) {
                sb.append(",\"chat\":[");
                for (int c = 0; c < f.chat.size(); c++) {
                    if (c > 0) sb.append(",");
                    FullPlayData.ChatEntry ce = f.chat.get(c);
                    sb.append("{\"p\":\"").append(escapeJson(ce.player)).append("\",\"m\":\"").append(escapeJson(ce.message)).append("\"}");
                }
                sb.append("]");
            }
            sb.append("}");
        }
        sb.append("]}");
        return sb.toString();
    }

    private static String escapeJson(String s) {
        if (s == null) return "";
        return s.replace("\\", "\\\\").replace("\"", "\\\"").replace("\n", "\\n").replace("\r", "\\r").replace("\t", "\\t");
    }

    private static String safeDouble(double v) {
        if (Double.isNaN(v) || Double.isInfinite(v)) return "0.0";
        return String.format(java.util.Locale.US, "%.3f", v);
    }

    private static String safeFloat(double v) {
        if (Double.isNaN(v) || Double.isInfinite(v)) return "0.0";
        return String.format(java.util.Locale.US, "%.1f", v);
    }

    public String getViewerUrl() {
        return viewerUrl;
    }

    public String getFirebaseUrl() {
        return firebaseUrl;
    }

    private FullPlayData.Recording buildRecording(PlayerBuffer buf) {
        Player p = Bukkit.getPlayer(buf.uuid);
        String worldName = p != null ? p.getWorld().getName() : "world";
        String playerName = p != null ? p.getName() : buf.name;

        FullPlayData.Recording recording = new FullPlayData.Recording(playerName, buf.uuid.toString(), worldName, "");

        recording.frames.addAll(buf.frames);
        recording.chunks.addAll(buf.chunks);

        synchronized (buf.blockChanges) {
            recording.blockChanges.addAll(buf.blockChanges);
        }
        synchronized (buf.projectiles) {
            recording.projectiles.addAll(buf.projectiles);
        }

        return recording;
    }

    public SavedRecording getByToken(String token) {
        for (SavedRecording sr : savedRecordings) {
            if (sr.token.equals(token)) return sr;
        }
        return null;
    }

    public Collection<SavedRecording> getAllSaved() {
        return Collections.unmodifiableCollection(savedRecordings);
    }

    public FullPlayData.Recording getRecording(String playerName) {
        for (PlayerBuffer buf : playerBuffers.values()) {
            if (buf.name.equalsIgnoreCase(playerName)) {
                return buildRecording(buf);
            }
        }
        for (SavedRecording sr : savedRecordings) {
            if (sr.recording.playerName.equalsIgnoreCase(playerName)) {
                return sr.recording;
            }
        }
        return null;
    }

    public void reload() {
        loadConfig();
        if (enabled) {
            stop();
            start();
        }
    }
}
