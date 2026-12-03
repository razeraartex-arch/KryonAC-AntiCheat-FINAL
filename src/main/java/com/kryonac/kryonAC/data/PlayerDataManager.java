package com.kryonac.kryonAC.data;

import com.kryonac.kryonAC.KryonAC;
import org.bukkit.entity.Player;

import java.util.UUID;
import java.util.Collections;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

public class PlayerDataManager {

    private final KryonAC plugin;
    private final ConcurrentHashMap<UUID, PlayerData> dataMap = new ConcurrentHashMap<>();

    public PlayerDataManager(KryonAC plugin) {
        this.plugin = plugin;
    }

    public PlayerData get(Player player) {
        return dataMap.computeIfAbsent(player.getUniqueId(), k -> new PlayerData(player));
    }

    public PlayerData get(UUID uuid) {
        return dataMap.get(uuid);
    }

    public void remove(UUID uuid) {
        dataMap.remove(uuid);
    }

    public void clear() {
        dataMap.clear();
    }

    public Map<UUID, PlayerData> all() {
        return Collections.unmodifiableMap(dataMap);
    }
}
