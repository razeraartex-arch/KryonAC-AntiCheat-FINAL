package com.kryonac.kryonAC.prediction;

import com.kryonac.kryonAC.KryonAC;
import org.bukkit.Bukkit;

import java.util.ArrayList;
import java.util.List;
import java.util.Queue;
import java.util.concurrent.ConcurrentLinkedQueue;

public final class MovementTraceRecorder {

    private final KryonAC plugin;
    private final Queue<MovementTraceRow> pending = new ConcurrentLinkedQueue<>();

    public MovementTraceRecorder(KryonAC plugin) {
        this.plugin = plugin;
        Bukkit.getScheduler().runTaskTimerAsynchronously(plugin, this::flush, 20L, 20L);
    }

    public void record(MovementTraceRow row) {
        pending.add(row);
    }

    /** Notes who the player was and how the plugin was set up when this trace session started. */
    public void session(long sessionId, String uuid, String name, String brand, String clientVersion,
                        String pluginVersion, String settings) {
        Bukkit.getScheduler().runTaskAsynchronously(plugin, () -> {
            if (plugin.getDatabaseManager() != null) {
                plugin.getDatabaseManager().insertTraceSession(sessionId, uuid, name, brand, clientVersion,
                        pluginVersion, settings);
            }
        });
    }

    private void flush() {
        if (pending.isEmpty()) return;
        List<MovementTraceRow> batch = new ArrayList<>();
        MovementTraceRow row;
        while ((row = pending.poll()) != null) {
            batch.add(row);
        }
        if (plugin.getDatabaseManager() != null) {
            plugin.getDatabaseManager().insertMovementTraces(batch);
        }
    }
}
