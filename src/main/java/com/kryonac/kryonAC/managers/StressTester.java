package com.kryonac.kryonAC.managers;

import com.kryonac.kryonAC.KryonAC;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.entity.ArmorStand;
import org.bukkit.entity.Entity;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.entity.EntityDamageByEntityEvent;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.event.player.PlayerMoveEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.SkullMeta;
import org.bukkit.scheduler.BukkitTask;

import java.util.*;
import java.util.concurrent.ConcurrentHashMap;

public class StressTester implements Listener {

    private final KryonAC plugin;
    private final Map<UUID, StressSession> activeSessions = new ConcurrentHashMap<>();
    private final Map<UUID, FpsTracker> fpsTrackers = new ConcurrentHashMap<>();

    private static final int SPAWN_INTERVAL_TICKS = 1;
    private static final int FPS_CHECK_INTERVAL = 3;
    private static final double SPAWN_RADIUS = 3;

    private int maxEntities = 800;
    private int initialBatch = 40;
    private int maxBatch = 100;
    private int stopAtFps = 3;

    public StressTester(KryonAC plugin) {
        this.plugin = plugin;
    }

    private void applyIntensity(int level) {
        level = Math.max(1, Math.min(10, level));
        this.initialBatch = 10 + (level - 1) * 10;
        this.maxBatch = 30 + (level - 1) * 25;
        this.maxEntities = 200 + (level - 1) * 200;
        this.stopAtFps = Math.max(1, 5 - level / 3);
    }

    // ── FPS Estimation ──

    public static class FpsTracker {
        private static final int WINDOW = 40;
        private final long[] intervals = new long[WINDOW];
        private int index = 0;
        private int count = 0;
        private long lastPacketTime = 0;

        public void record(long now) {
            if (lastPacketTime != 0) {
                long interval = now - lastPacketTime;
                if (interval > 0 && interval < 500) {
                    intervals[index] = interval;
                    index = (index + 1) % WINDOW;
                    if (count < WINDOW) count++;
                }
            }
            lastPacketTime = now;
        }

        public int getEstimatedFps() {
            if (count < 5) return -1;

            long sum = 0;
            int valid = 0;
            long maxInterval = 0;
            int burstCount = 0;

            for (int i = 0; i < count; i++) {
                long interval = intervals[i];
                if (interval < 50) {
                    sum += interval;
                    valid++;
                }
                if (interval > maxInterval) maxInterval = interval;
                if (interval < 8) burstCount++;
            }

            if (valid == 0) return -1;

            double avgInterval = (double) sum / valid;
            double burstRatio = (double) burstCount / count;
            double estFps;

            if (burstRatio > 0.4) {
                estFps = Math.min(1000.0 / maxInterval, 60);
            } else if (avgInterval < 45) {
                estFps = 60;
            } else if (avgInterval < 55) {
                estFps = Math.min(1000.0 / maxInterval, 60);
            } else {
                estFps = 1000.0 / avgInterval;
            }

            return Math.max(1, Math.min(120, (int) Math.round(estFps)));
        }
    }

    @EventHandler
    public void onPlayerMove(PlayerMoveEvent event) {
        Player p = event.getPlayer();
        if (p.getGameMode() == org.bukkit.GameMode.SPECTATOR) return;
        FpsTracker tracker = fpsTrackers.computeIfAbsent(p.getUniqueId(), k -> new FpsTracker());
        tracker.record(System.currentTimeMillis());
    }

    // ── Stress Session ──

    private static class StressSession {
        final UUID targetId;
        final List<Integer> entityIds = new ArrayList<>();
        BukkitTask spawnTask;
        BukkitTask monitorTask;
        int phase = 0;
        boolean active = true;
        int lastFps = -1;
        int currentBatch = 40;

        StressSession(UUID targetId) {
            this.targetId = targetId;
        }
    }

    public boolean toggle(Player staff, Player target, int intensity) {
        UUID tid = target.getUniqueId();
        StressSession existing = activeSessions.get(tid);
        if (existing != null) {
            stopSession(tid);
            staff.sendMessage("§8[§bKryonAC§8] §cStress test ended for §f" + target.getName());
            return false;
        }
        startSession(staff, target, intensity);
        return true;
    }

    public boolean isActive(UUID targetUUID) {
        return activeSessions.containsKey(targetUUID);
    }

    private void startSession(Player staff, Player target, int intensity) {
        UUID tid = target.getUniqueId();
        applyIntensity(intensity);
        StressSession session = new StressSession(tid);
        activeSessions.put(tid, session);

        String[] bars = {"§7▏", "§7▏", "§7▏", "§7▏", "§7▏", "§7▏", "§7▏", "§7▏", "§7▏", "§7▏"};
        StringBuilder bar = new StringBuilder();
        for (int i = 0; i < 10; i++) bar.append(i < intensity ? "§c█" : "§7░");

        staff.sendMessage("§8[§bKryonAC§8] §aStress test started for §f" + target.getName());
        staff.sendMessage("§8  §7Intensity: " + bar + " §f" + intensity + "/10");
        staff.sendMessage("§8  §7Max entities: §f" + maxEntities + " §8| §7Batch: §f" + initialBatch + "-" + maxBatch);

        session.spawnTask = Bukkit.getScheduler().runTaskTimer(plugin, () -> {
            if (!session.active || !target.isOnline()) {
                stopSession(tid);
                return;
            }

            session.phase++;

            // Dynamic batch: start at initialBatch, ramp up to maxBatch
            session.currentBatch = Math.min(maxBatch, initialBatch + session.phase * 5);

            int toSpawn = Math.min(session.currentBatch, maxEntities - session.entityIds.size());
            if (toSpawn <= 0) return;

            Location base = target.getLocation();
            for (int i = 0; i < toSpawn; i++) {
                double angle = Math.random() * Math.PI * 2;
                double dist = Math.random() * SPAWN_RADIUS;
                double x = base.getX() + Math.cos(angle) * dist;
                double z = base.getZ() + Math.sin(angle) * dist;
                double y = base.getY() + Math.random() * 1.5;

                Location loc = new Location(target.getWorld(), x, y, z, (float) (Math.random() * 360), 0);

                ArmorStand stand = target.getWorld().spawn(loc, ArmorStand.class, as -> {
                    as.setVisible(false);
                    as.setMarker(true);
                    as.setSmall(true);
                    as.setGravity(false);
                    as.setCanPickupItems(false);
                    as.setInvulnerable(true);
                    as.setCollidable(false);
                    ItemStack head = new ItemStack(Material.PLAYER_HEAD);
                    SkullMeta meta = (SkullMeta) head.getItemMeta();
                    if (meta != null) {
                        Player[] players = Bukkit.getOnlinePlayers().toArray(new Player[0]);
                        if (players.length > 0) {
                            meta.setOwningPlayer(players[(int)(Math.random() * players.length)]);
                        }
                        head.setItemMeta(meta);
                    }
                    as.getEquipment().setHelmet(head, true);
                });

                for (Player other : Bukkit.getOnlinePlayers()) {
                    if (!other.equals(target)) {
                        other.hideEntity(plugin, stand);
                    }
                }

                session.entityIds.add(stand.getEntityId());
            }

            int total = session.entityIds.size();
            FpsTracker tracker = fpsTrackers.get(tid);
            session.lastFps = tracker != null ? tracker.getEstimatedFps() : -1;

            // Report every phase
            String fpsStr = session.lastFps > 0 ? "§a" + session.lastFps + " FPS" : "§7estimating...";
            if (session.phase <= 3 || session.phase % FPS_CHECK_INTERVAL == 0 || session.lastFps <= 10) {
                staff.sendMessage("§8  §7Phase §f" + session.phase + " §8| §7Entities: §f" + total
                    + " §8| Batch: §f" + session.currentBatch + " §8| §7FPS: " + fpsStr);
            }

            if (session.lastFps > 0 && session.lastFps <= stopAtFps) {
                staff.sendMessage("§8[§bKryonAC§8] §cFPS dropped to §f" + session.lastFps
                    + " §c— entities: " + total + ". Monitoring for cheat interactions...");
            }

        }, 0L, SPAWN_INTERVAL_TICKS);

        session.monitorTask = Bukkit.getScheduler().runTaskTimer(plugin, () -> {
            if (!session.active || !target.isOnline()) {
                stopSession(tid);
                return;
            }
            session.entityIds.removeIf(id -> {
                for (org.bukkit.World w : Bukkit.getWorlds()) {
                    for (Entity e : w.getEntities()) {
                        if (e.getEntityId() == id) return false;
                    }
                }
                return true;
            });
        }, 100L, 100L);
    }

    private void stopSession(UUID tid) {
        StressSession session = activeSessions.remove(tid);
        if (session == null) return;
        session.active = false;

        if (session.spawnTask != null) session.spawnTask.cancel();
        if (session.monitorTask != null) session.monitorTask.cancel();

        for (int eid : session.entityIds) {
            for (org.bukkit.World w : Bukkit.getWorlds()) {
                for (Entity e : w.getEntities()) {
                    if (e.getEntityId() == eid) {
                        e.remove();
                        break;
                    }
                }
            }
        }
    }

    @EventHandler
    public void onPlayerQuit(PlayerQuitEvent event) {
        UUID uuid = event.getPlayer().getUniqueId();
        stopSession(uuid);
        fpsTrackers.remove(uuid);
    }

    @EventHandler
    public void onPlayerJoin(PlayerJoinEvent event) {
        Player joined = event.getPlayer();
        for (StressSession session : activeSessions.values()) {
            Player target = Bukkit.getPlayer(session.targetId);
            if (target != null && !joined.equals(target)) {
                for (int eid : session.entityIds) {
                    for (org.bukkit.World w : Bukkit.getWorlds()) {
                        for (Entity e : w.getEntities()) {
                            if (e.getEntityId() == eid) {
                                joined.hideEntity(plugin, e);
                                break;
                            }
                        }
                    }
                }
            }
        }
    }

    @EventHandler
    public void onEntityDamage(EntityDamageByEntityEvent event) {
        if (!(event.getDamager() instanceof Player attacker)) return;
        StressSession session = activeSessions.get(attacker.getUniqueId());
        if (session == null || !session.active) return;

        Entity victim = event.getEntity();
        if (!session.entityIds.contains(victim.getEntityId())) return;

        event.setCancelled(true);

        String fpsStr = session.lastFps > 0 ? " (" + session.lastFps + " FPS)" : "";
        plugin.alertStaff(attacker, "StressTest", "A", "Heuristic",
            "Hit stress entity during test. Entities: " + session.entityIds.size()
                + ", player FPS: " + session.lastFps + fpsStr, 5);
    }

    public String getFpsDisplay(UUID uuid) {
        FpsTracker tracker = fpsTrackers.get(uuid);
        if (tracker == null) return "§7N/A";
        int fps = tracker.getEstimatedFps();
        if (fps < 0) return "§7estimating...";
        return (fps > 60 ? "§a" : fps > 30 ? "§e" : fps > 15 ? "§6" : "§c") + fps + " FPS";
    }

    public int getRawFps(UUID uuid) {
        FpsTracker tracker = fpsTrackers.get(uuid);
        return tracker != null ? tracker.getEstimatedFps() : -1;
    }

    public void stopAll() {
        new ArrayList<>(activeSessions.keySet()).forEach(this::stopSession);
    }
}
