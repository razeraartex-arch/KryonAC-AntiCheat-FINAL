package com.kryonac.kryonAC.protection;

import com.github.retrooper.packetevents.event.PacketListenerAbstract;
import com.github.retrooper.packetevents.event.PacketReceiveEvent;
import com.kryonac.kryonAC.KryonAC;
import org.bukkit.Bukkit;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.player.AsyncPlayerPreLoginEvent;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.event.player.PlayerQuitEvent;

import java.util.Deque;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentLinkedDeque;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.ThreadLocalRandom;
import java.util.concurrent.TimeUnit;

public class AntiBotShield extends PacketListenerAbstract implements Listener {

    private final KryonAC plugin;

    // Thread-safe maps for packets and Glacier Queue
    private final Map<UUID, Integer> packetCounter = new ConcurrentHashMap<>();
    private final Map<UUID, Long> glacierQueue = new ConcurrentHashMap<>();
    private final Map<String, Long> ipQueue = new ConcurrentHashMap<>();

    // Mass join (bot wave) tracking: join attempts per IP + global attempts per second
    private final Map<String, Deque<Long>> joinAttempts = new ConcurrentHashMap<>();
    private final Map<Long, Integer> globalJoinCounts = new ConcurrentHashMap<>();
    private final Map<UUID, Long> joinTimes = new ConcurrentHashMap<>();

    private final ScheduledExecutorService scheduler = Executors.newSingleThreadScheduledExecutor();

    // Filter settings
    private int maxPPS = 150; // Max packets per second allowed

    // Wave (mass join) settings
    private int waveThreshold = 8;          // global join attempts within the window that trigger the wave
    private int ipThreshold = 5;            // join attempts from the SAME IP within the window that trigger its queue
    private long waveWindowMs = 10_000;     // detection window
    private long waveDurationMs = 60_000;   // how long the wave stays active once triggered (fixed)
    private int cooldownMin = 10;           // minimum cooldown seconds
    private int cooldownMax = 120;          // maximum cooldown seconds (2 minutes)

    private volatile long waveUntil = 0;    // wave mode active until this timestamp
    private volatile int blockedByWave = 0; // players queued by the wave (stats only)

    public AntiBotShield(KryonAC plugin) {
        this.plugin = plugin;
        this.maxPPS = (int) plugin.getMaxPPS();
        this.waveThreshold = Math.max(2, plugin.getConfig().getInt("antibot.wave-threshold", 8));
        this.ipThreshold = Math.max(2, plugin.getConfig().getInt("antibot.ip-threshold", 5));
        this.waveWindowMs = Math.max(1, plugin.getConfig().getLong("antibot.wave-window-seconds", 10)) * 1000L;
        this.waveDurationMs = Math.max(5, plugin.getConfig().getLong("antibot.wave-duration-seconds", 60)) * 1000L;
        this.cooldownMin = Math.max(1, plugin.getConfig().getInt("antibot.cooldown-min-seconds", 10));
        this.cooldownMax = Math.max(this.cooldownMin, plugin.getConfig().getInt("antibot.cooldown-max-seconds", 120));

        // Every second: reset the packet counter and prune old join tracking
        this.scheduler.scheduleAtFixedRate(() -> {
            long now = System.currentTimeMillis();
            packetCounter.clear();
            pruneGlobalJoins(now);
            joinAttempts.entrySet().removeIf(e -> e.getValue().isEmpty());
        }, 1, 1, TimeUnit.SECONDS);
    }

    public void setMaxPPS(int maxPPS) {
        this.maxPPS = maxPPS;
    }

    public int getBlockedByWave() {
        return blockedByWave;
    }

    // 1. BLIZZARD-SHIELD: Low-level packet filtering
    @Override
    public void onPacketReceive(PacketReceiveEvent event) {
        Player player = (Player) event.getPlayer();
        if (player == null) return;

        UUID uuid = player.getUniqueId();

        // If player is still in Glacier Queue, cancel every raw packet
        if (glacierQueue.containsKey(uuid)) {
            long unlockTime = glacierQueue.get(uuid);
            if (System.currentTimeMillis() < unlockTime) {
                event.setCancelled(true); // Ice wall: packet dies here
                return;
            } else {
                glacierQueue.remove(uuid); // Cooldown expired, removed from queue
            }
        }

        // Increment and check packets per second (PPS)
        int currentPPS = packetCounter.merge(uuid, 1, Integer::sum);

        if (currentPPS > maxPPS) {
            event.setCancelled(true); // Block the attack instantly

            // If not already queued, insert with random time
            if (!glacierQueue.containsKey(uuid)) {
                // Generate random seconds between 10 and 120 (2 minutes)
                int randomSeconds = ThreadLocalRandom.current().nextInt(cooldownMin, cooldownMax + 1);
                long unlockTime = System.currentTimeMillis() + TimeUnit.SECONDS.toMillis(randomSeconds);
                glacierQueue.put(uuid, unlockTime);

                // Kick the client asynchronously and safely on Bukkit's main thread
                final int finalSeconds = randomSeconds;
                Bukkit.getScheduler().runTask(plugin, () -> {
                    player.kickPlayer(plugin.getLanguageManager().getMessage(player, "security.antibot.kick-message")
                            .replace("{pps}", String.valueOf(currentPPS))
                            .replace("{seconds}", String.valueOf(finalSeconds)));
                });
            }
        }
    }

    // 2. GLACIER QUEUE + WAVE DETECTOR: Blocks bot waves, everyone waits in line
    @EventHandler
    public void onPlayerPreLogin(AsyncPlayerPreLoginEvent event) {
        long now = System.currentTimeMillis();
        UUID uuid = event.getUniqueId();
        String ip = event.getAddress() != null ? event.getAddress().getHostAddress() : "unknown";

        recordJoinAttempt(ip, now);

        // 2a. Per-account queue: if queued, refuse with the ORIGINAL remaining time
        // (the cooldown is never re-rolled: once it expires, the player may enter).
        boolean waitedTurn = false;
        Long unlock = glacierQueue.get(uuid);
        if (unlock != null) {
            if (unlock > now) {
                event.disallow(AsyncPlayerPreLoginEvent.Result.KICK_OTHER,
                        plugin.getLanguageManager().getMessage("security.antibot.prelogin-kick")
                                .replace("{seconds}", String.valueOf(TimeUnit.MILLISECONDS.toSeconds(unlock - now))));
                return;
            }
            glacierQueue.remove(uuid);
            waitedTurn = true;
        }

        // 2b. Per-IP queue (bots cycle through random UUIDs from the same IP)
        Long ipUnlock = ipQueue.get(ip);
        if (ipUnlock != null) {
            if (ipUnlock > now) {
                event.disallow(AsyncPlayerPreLoginEvent.Result.KICK_OTHER,
                        plugin.getLanguageManager().getMessage("security.antibot.prelogin-kick")
                                .replace("{seconds}", String.valueOf(TimeUnit.MILLISECONDS.toSeconds(ipUnlock - now))));
                return;
            }
            ipQueue.remove(ip);
            waitedTurn = true;
        }

        boolean waveActive = waveUntil > now;

        // 2c. Same-IP flood: this IP alone joins too fast -> queue it with a
        // random 10s-2min cooldown (no need for a global wave to trigger).
        if (countJoins(ip, now) >= ipThreshold && !waitedTurn) {
            queueConnection(event, uuid, ip, now);
            return;
        }

        // 2d. Mass join detection -> fixed-duration wave (never extended by
        // retries, so it always ends by itself and the door reopens).
        int globalAttempts = countGlobalJoins(now);
        if (globalAttempts >= waveThreshold && !waitedTurn) {
            if (!waveActive) {
                plugin.getLogger().warning("[KryonAC] [AntiBotShield] Mass join detected: "
                        + globalAttempts + " attempts in " + (waveWindowMs / 1000) + "s. "
                        + "Glacier Queue activated, everyone joins in line ("
                        + cooldownMin + "-" + cooldownMax + "s, wave "
                        + (waveDurationMs / 1000) + "s).");
                // Kick the already-joined mass so everyone goes back in line:
                // each one gets a random cooldown and rejoins one by one.
                kickRecentJoiners(now);
            }
            waveUntil = now + waveDurationMs;
            waveActive = true;
        }

        // 2e. While the wave is active, new arrivals go in line too (one random
        // turn each). Players who already waited their cooldown can enter.
        if (waveActive && !waitedTurn) {
            queueConnection(event, uuid, ip, now);
        }
    }

    // Puts a connection in the Glacier Queue with a random 10s-2min cooldown
    // and refuses it with the "in line" message.
    private void queueConnection(AsyncPlayerPreLoginEvent event, UUID uuid, String ip, long now) {
        int seconds = ThreadLocalRandom.current().nextInt(cooldownMin, cooldownMax + 1);
        long unlockTime = now + seconds * 1000L;
        glacierQueue.put(uuid, unlockTime);
        ipQueue.put(ip, unlockTime);
        blockedByWave++;

        event.disallow(AsyncPlayerPreLoginEvent.Result.KICK_OTHER,
                plugin.getLanguageManager().getMessage("security.antibot.wave-kick")
                        .replace("{seconds}", String.valueOf(seconds)));
    }

    @EventHandler
    public void onPlayerJoin(PlayerJoinEvent event) {
        joinTimes.put(event.getPlayer().getUniqueId(), System.currentTimeMillis());
    }

    @EventHandler
    public void onPlayerQuit(PlayerQuitEvent event) {
        glacierQueue.remove(event.getPlayer().getUniqueId());
        packetCounter.remove(event.getPlayer().getUniqueId());
        joinTimes.remove(event.getPlayer().getUniqueId());
    }

    // Kicks players who joined during the current wave window, placing each
    // one in the Glacier Queue with a random cooldown so the whole mass
    // rejoins "in line" instead of flooding the server again.
    private void kickRecentJoiners(long now) {
        Bukkit.getScheduler().runTask(plugin, () -> {
            long cutoff = now - waveWindowMs;
            for (Map.Entry<UUID, Long> entry : joinTimes.entrySet()) {
                if (entry.getValue() < cutoff) continue;
                Player player = Bukkit.getPlayer(entry.getKey());
                if (player == null) continue;

                int seconds = ThreadLocalRandom.current().nextInt(cooldownMin, cooldownMax + 1);
                long unlockTime = System.currentTimeMillis() + seconds * 1000L;
                glacierQueue.put(entry.getKey(), unlockTime);
                if (player.getAddress() != null) {
                    ipQueue.put(player.getAddress().getAddress().getHostAddress(), unlockTime);
                }
                blockedByWave++;

                player.kickPlayer(plugin.getLanguageManager().getMessage(player, "security.antibot.wave-kick")
                        .replace("{seconds}", String.valueOf(seconds)));
            }
        });
    }

    // ── Mass join tracking helpers ──

    private void recordJoinAttempt(String ip, long now) {
        Deque<Long> deque = joinAttempts.computeIfAbsent(ip, k -> new ConcurrentLinkedDeque<>());
        deque.addLast(now);
        while (!deque.isEmpty() && now - deque.peekFirst() > waveWindowMs) {
            deque.pollFirst();
        }
        globalJoinCounts.merge(now / 1000, 1, Integer::sum);
        pruneGlobalJoins(now);
    }

    private int countGlobalJoins(long now) {
        long cutoff = now - waveWindowMs;
        int total = 0;
        for (Map.Entry<Long, Integer> entry : globalJoinCounts.entrySet()) {
            if (entry.getKey() * 1000 >= cutoff) {
                total += entry.getValue();
            }
        }
        return total;
    }

    private int countJoins(String ip, long now) {
        Deque<Long> deque = joinAttempts.get(ip);
        if (deque == null) return 0;
        int count = 0;
        for (Long t : deque) {
            if (now - t <= waveWindowMs) count++;
        }
        return count;
    }

    private void pruneGlobalJoins(long now) {
        long cutoff = now - waveWindowMs;
        globalJoinCounts.keySet().removeIf(k -> k * 1000 < cutoff);
    }

    // Method to cleanly shut down the scheduler when reloading the plugin
    public void shutdown() {
        scheduler.shutdown();
    }
}
