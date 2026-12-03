package com.kryonac.kryonAC.utils;

import org.bukkit.GameMode;
import org.bukkit.Location;
import org.bukkit.entity.LivingEntity;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.block.BlockBreakEvent;
import org.bukkit.event.block.BlockPlaceEvent;
import org.bukkit.event.player.PlayerInteractEntityEvent;
import org.bukkit.event.player.PlayerInteractEvent;
import org.bukkit.event.player.PlayerMoveEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.event.player.PlayerTeleportEvent;
import org.bukkit.util.BoundingBox;

import java.util.*;
import java.util.concurrent.ConcurrentHashMap;

public class LagCompensation implements Listener {

    private final Map<UUID, Deque<PositionSnapshot>> positionHistory = new ConcurrentHashMap<>();
    private final Map<UUID, Map<InteractionType, PositionSnapshot>> interactionPositions = new ConcurrentHashMap<>();
    private final Map<UUID, BacklogData> backlogTracking = new ConcurrentHashMap<>();

    private static final int HISTORY_SECONDS = 3;
    private static final long MAX_REWIND_MS = 1000;
    private static final long BACKLOG_GAP_MS = 150;
    private static final long BACKLOG_BURST_MS = 10;

    public enum InteractionType {
        BLOCK_PLACE, BLOCK_BREAK, INTERACT_BLOCK, INTERACT_ENTITY
    }

    public record PositionSnapshot(long time, double x, double y, double z) {
        public Location toLocation(org.bukkit.World world) {
            return new Location(world, x, y, z);
        }
    }

    private static class BacklogData {
        long lastPacketTime = 0;
        boolean inBacklog = false;
        int backlogCount = 0;
    }

    // ── Position History (Levels 1 & 2) ──

    @EventHandler(priority = EventPriority.LOWEST)
    public void onPlayerMove(PlayerMoveEvent event) {
        Player p = event.getPlayer();
        if (p.getGameMode() == GameMode.SPECTATOR) return;

        long now = System.currentTimeMillis();

        // Backlog detection (Level 1)
        BacklogData bd = backlogTracking.computeIfAbsent(p.getUniqueId(), k -> new BacklogData());
        long sinceLast = bd.lastPacketTime == 0 ? 50 : now - bd.lastPacketTime;

        if (sinceLast > BACKLOG_GAP_MS && !bd.inBacklog) {
            bd.inBacklog = true;
        }

        if (bd.inBacklog) {
            if (sinceLast < BACKLOG_BURST_MS) {
                bd.backlogCount++;
            }
            if (sinceLast >= 50) {
                bd.inBacklog = false;
                bd.backlogCount = 0;
            }
        }

        bd.lastPacketTime = now;

        // Position history (Level 2)
        Deque<PositionSnapshot> history = positionHistory.computeIfAbsent(p.getUniqueId(), k -> new ArrayDeque<>());
        Location loc = event.getTo();

        while (!history.isEmpty() && now - history.peekFirst().time > HISTORY_SECONDS * 1000L) {
            history.pollFirst();
        }

        history.addLast(new PositionSnapshot(now, loc.getX(), loc.getY(), loc.getZ()));
    }

    @EventHandler
    public void onPlayerTeleport(PlayerTeleportEvent event) {
        Player p = event.getPlayer();
        Deque<PositionSnapshot> history = positionHistory.get(p.getUniqueId());
        if (history != null) {
            long now = System.currentTimeMillis();
            Location loc = event.getTo();
            history.addLast(new PositionSnapshot(now, loc.getX(), loc.getY(), loc.getZ()));
        }
    }

    // ── Interaction Snapshots (Level 3) ──

    @EventHandler(priority = EventPriority.LOWEST)
    public void onBlockPlace(BlockPlaceEvent event) {
        recordInteraction(event.getPlayer(), InteractionType.BLOCK_PLACE);
    }

    @EventHandler(priority = EventPriority.LOWEST)
    public void onBlockBreak(BlockBreakEvent event) {
        recordInteraction(event.getPlayer(), InteractionType.BLOCK_BREAK);
    }

    @EventHandler(priority = EventPriority.LOWEST)
    public void onPlayerInteract(PlayerInteractEvent event) {
        if (event.getClickedBlock() != null) {
            recordInteraction(event.getPlayer(), InteractionType.INTERACT_BLOCK);
        }
    }

    @EventHandler(priority = EventPriority.LOWEST)
    public void onPlayerInteractEntity(PlayerInteractEntityEvent event) {
        recordInteraction(event.getPlayer(), InteractionType.INTERACT_ENTITY);
    }

    private void recordInteraction(Player p, InteractionType type) {
        if (p.getGameMode() == GameMode.SPECTATOR) return;
        long now = System.currentTimeMillis();
        Location loc = p.getLocation();
        interactionPositions
            .computeIfAbsent(p.getUniqueId(), k -> new ConcurrentHashMap<>())
            .put(type, new PositionSnapshot(now, loc.getX(), loc.getY(), loc.getZ()));
    }

    // ── Public API ──

    /** Level 1: Check if the player was in a backlog burst recently */
    public boolean hasBacklog(UUID uuid) {
        BacklogData bd = backlogTracking.get(uuid);
        return bd != null && bd.inBacklog;
    }

    /** Level 1: Get how many packets were queued in the backlog */
    public int getBacklogSize(UUID uuid) {
        BacklogData bd = backlogTracking.get(uuid);
        return bd != null ? bd.backlogCount : 0;
    }

    /** Level 2: Get target's position at a given timestamp (for hit rewinding) */
    public PositionSnapshot getPositionAt(UUID playerUUID, long timestamp) {
        Deque<PositionSnapshot> history = positionHistory.get(playerUUID);
        if (history == null || history.isEmpty()) return null;

        PositionSnapshot best = null;
        long bestDiff = Long.MAX_VALUE;
        synchronized (history) {
            for (PositionSnapshot snap : history) {
                long diff = Math.abs(snap.time - timestamp);
                if (diff < bestDiff) {
                    bestDiff = diff;
                    best = snap;
                    if (diff <= 25) break;
                }
            }
        }
        if (bestDiff > 200) return null;
        return best;
    }

    /** Level 2: Get a rewound hitbox for the target entity */
    public BoundingBox getRewoundHitbox(LivingEntity target, long rewindTimeMs) {
        BoundingBox current = target.getBoundingBox();
        if (rewindTimeMs <= 0) return current;

        PositionSnapshot snap = getPositionAt(target.getUniqueId(), System.currentTimeMillis() - rewindTimeMs);
        if (snap == null) return current;

        double centerX = (current.getMinX() + current.getMaxX()) / 2;
        double centerY = (current.getMinY() + current.getMaxY()) / 2;
        double centerZ = (current.getMinZ() + current.getMaxZ()) / 2;

        return current.shift(snap.x - centerX, snap.y - centerY, snap.z - centerZ);
    }

    /** Level 3: Get the player's position at their last interaction of a given type */
    public PositionSnapshot getInteractionPosition(UUID playerUUID, InteractionType type) {
        Map<InteractionType, PositionSnapshot> snaps = interactionPositions.get(playerUUID);
        if (snaps == null) return null;
        PositionSnapshot snap = snaps.get(type);
        if (snap == null) return null;
        // Only use snapshots within the last 2 seconds
        if (System.currentTimeMillis() - snap.time > 2000) return null;
        return snap;
    }

    /** Calculate rewind time from attacker's ping (shared logic for all combat checks) */
    public static long getRewindMs(int attackerPing) {
        return Math.min(attackerPing / 2L, MAX_REWIND_MS);
    }

    @EventHandler
    public void onPlayerQuit(PlayerQuitEvent event) {
        clearPlayer(event.getPlayer().getUniqueId());
    }

    /** Remove players who haven't moved in 5 minutes to prevent memory leaks. */
    public void cleanupStaleEntries() {
        long cutoff = System.currentTimeMillis() - 5 * 60 * 1000L;
        for (Map.Entry<UUID, Deque<PositionSnapshot>> entry : positionHistory.entrySet()) {
            Deque<PositionSnapshot> history = entry.getValue();
            synchronized (history) {
                if (!history.isEmpty() && history.peekLast().time < cutoff) {
                    clearPlayer(entry.getKey());
                }
            }
        }
    }

    public void clearPlayer(UUID uuid) {
        positionHistory.remove(uuid);
        interactionPositions.remove(uuid);
        backlogTracking.remove(uuid);
    }

    public void clearAll() {
        positionHistory.clear();
        interactionPositions.clear();
        backlogTracking.clear();
    }
}
