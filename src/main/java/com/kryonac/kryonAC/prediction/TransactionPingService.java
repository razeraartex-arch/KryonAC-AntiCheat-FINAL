package com.kryonac.kryonAC.prediction;

import com.github.retrooper.packetevents.PacketEvents;
import com.github.retrooper.packetevents.event.PacketListenerAbstract;
import com.github.retrooper.packetevents.event.PacketReceiveEvent;
import com.github.retrooper.packetevents.protocol.packettype.PacketType;
import com.github.retrooper.packetevents.wrapper.play.client.WrapperPlayClientPong;
import com.github.retrooper.packetevents.wrapper.play.server.WrapperPlayServerPing;
import com.kryonac.kryonAC.KryonAC;
import com.kryonac.kryonAC.checks.combat.Velocity;
import com.kryonac.kryonAC.data.PlayerData;
import com.kryonac.kryonAC.utils.TransactionTracker;
import org.bukkit.Bukkit;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.event.player.PlayerQuitEvent;

import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * Sends periodic ping packets and measures true RTT via client pong responses.
 * Also synchronizes the Velocity check window with acknowledged knockback packets.
 */
public class TransactionPingService extends PacketListenerAbstract implements Listener {

    private final KryonAC plugin;
    private final AtomicInteger nextId = new AtomicInteger(1);
    private final Map<UUID, Integer> pendingPing = new ConcurrentHashMap<>();
    private final Map<UUID, Integer> velocityTransactions = new ConcurrentHashMap<>();
    private int taskId = -1;

    public TransactionPingService(KryonAC plugin) {
        this.plugin = plugin;
    }

    public void start() {
        if (taskId != -1) return;
        taskId = Bukkit.getScheduler().runTaskTimer(plugin, this::broadcastPing, 60L, 60L).getTaskId();
    }

    public void stop() {
        if (taskId != -1) {
            Bukkit.getScheduler().cancelTask(taskId);
            taskId = -1;
        }
        pendingPing.clear();
        velocityTransactions.clear();
    }

    /**
     * Tie a ping transaction to an in-flight velocity check for that player.
     */
    public void registerVelocityTransaction(Player player, int transactionId) {
        velocityTransactions.put(player.getUniqueId(), transactionId);
        sendPing(player, transactionId);
    }

    public void sendPing(Player player, int transactionId) {
        if (!plugin.isPacketEventsAvailable()) return;
        PlayerData data = plugin.getPlayerDataManager() != null
                ? plugin.getPlayerDataManager().get(player) : null;
        TransactionTracker.sendTransaction(data, transactionId);
        pendingPing.put(player.getUniqueId(), transactionId);
        try {
            WrapperPlayServerPing ping = new WrapperPlayServerPing(transactionId);
            PacketEvents.getAPI().getPlayerManager().sendPacket(player, ping);
        } catch (Exception e) {
            plugin.getLogger().warning("[KryonAC] Failed to send ping to " + player.getName() + ": " + e.getMessage());
        }
    }

    private void broadcastPing() {
        if (!plugin.isPacketEventsAvailable()) return;
        for (Player player : Bukkit.getOnlinePlayers()) {
            if (player.hasPermission("kryonac.bypass")) continue;
            int id = nextId.getAndIncrement() & 0x7FFF;
            sendPing(player, id);
        }
    }

    @Override
    public void onPacketReceive(PacketReceiveEvent event) {
        if (event.getPacketType() != PacketType.Play.Client.PONG) return;
        if (!(event.getPlayer() instanceof Player player)) return;

        WrapperPlayClientPong pong = new WrapperPlayClientPong(event);
        int id = pong.getId();

        PlayerData data = plugin.getPlayerDataManager() != null
                ? plugin.getPlayerDataManager().get(player) : null;
        TransactionTracker.handleResponse(data, id);

        Integer expected = pendingPing.get(player.getUniqueId());
        if (expected != null && expected == id) {
            pendingPing.remove(player.getUniqueId());
        }

        Integer velocityTx = velocityTransactions.get(player.getUniqueId());
        if (velocityTx != null && velocityTx == id) {
            velocityTransactions.remove(player.getUniqueId());
        }
    }

    @EventHandler
    public void onQuit(PlayerQuitEvent event) {
        UUID uuid = event.getPlayer().getUniqueId();
        pendingPing.remove(uuid);
        velocityTransactions.remove(uuid);
    }

    @EventHandler
    public void onJoin(PlayerJoinEvent event) {
        // Prime ping tracking shortly after join
        Bukkit.getScheduler().runTaskLater(plugin, () -> {
            Player p = event.getPlayer();
            if (p.isOnline()) sendPing(p, nextId.getAndIncrement() & 0x7FFF);
        }, 20L);
    }
}
