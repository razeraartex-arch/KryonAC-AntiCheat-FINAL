package com.kryonac.kryonAC.services;

import com.kryonac.kryonAC.KryonAC;
import com.kryonac.kryonAC.managers.DatabaseManager;
import org.bukkit.entity.Player;

import java.util.UUID;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

public class StaffModeService {

    private final KryonAC plugin;
    private final Set<UUID> staffModePlayers = ConcurrentHashMap.newKeySet();

    public StaffModeService(KryonAC plugin) {
        this.plugin = plugin;
    }

    public void loadFromDatabase() {
        // Staff mode is now loaded on-demand via isPersistentlyStaffMode()
        staffModePlayers.clear();
    }

    public boolean isStaffMode(UUID uuid) {
        return staffModePlayers.contains(uuid) || isPersistentlyStaffMode(uuid);
    }

    public boolean isPersistentlyStaffMode(UUID uuid) {
        DatabaseManager db = plugin.getDatabaseManager();
        if (db == null) return false;
        try {
            var row = db.getPlayer(uuid);
            if (row == null) return false;
            Object val = row.get("staffmode");
            return val instanceof Number && ((Number) val).intValue() == 1;
        } catch (Exception e) {
            return false;
        }
    }

    public void setStaffMode(UUID uuid, boolean enabled) {
        if (enabled) {
            staffModePlayers.add(uuid);
        } else {
            staffModePlayers.remove(uuid);
        }
    }

    public void setPersistentStaffMode(UUID uuid, boolean enabled) {
        DatabaseManager db = plugin.getDatabaseManager();
        if (db != null) {
            db.updatePlayerField(uuid, "staffmode", enabled ? 1 : 0);
        }
    }

    public Set<UUID> getStaffModePlayers() {
        return staffModePlayers;
    }

    public void clear() {
        staffModePlayers.clear();
    }
}