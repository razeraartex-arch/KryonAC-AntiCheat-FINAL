package com.kryonac.kryonAC.services;

import com.kryonac.kryonAC.KryonAC;
import com.kryonac.kryonAC.managers.screenshare.ScreenshareController;
import com.kryonac.kryonAC.managers.screenshare.ScreenshareGUI;
import com.kryonac.kryonAC.managers.screenshare.ScreensharePositionManager;
import org.bukkit.entity.Player;

import java.util.*;

public class ScreenshareService {

    private final KryonAC plugin;
    private final ScreenshareController controller;
    private final ScreenshareGUI gui;
    private final ScreensharePositionManager positionManager;
    private final Map<UUID, String> pendingSpectates = new HashMap<>();
    private final Map<UUID, AuthTransfer> receivedAuthTransfers = new HashMap<>();
    private final Map<UUID, ReturnPoint> returnPoints = new HashMap<>();

    public ScreenshareService(KryonAC plugin) {
        this.plugin = plugin;
        this.positionManager = new ScreensharePositionManager(plugin);
        this.gui = new ScreenshareGUI(plugin);
        this.controller = new ScreenshareController(plugin, positionManager, gui);
        this.gui.setController(controller);
    }

    public void initialize() {
        // Screenshare positions loaded from config
    }

    public ScreenshareController getController() {
        return controller;
    }

    public ScreenshareGUI getGUI() {
        return gui;
    }

    public ScreensharePositionManager getPositionManager() {
        return positionManager;
    }

    public Map<UUID, String> getPendingSpectates() {
        return pendingSpectates;
    }

    public Map<UUID, AuthTransfer> getReceivedAuthTransfers() {
        return receivedAuthTransfers;
    }

    public Map<UUID, ReturnPoint> getReturnPoints() {
        return returnPoints;
    }

    public void saveReturnPoint(Player player) {
        returnPoints.put(player.getUniqueId(), new ReturnPoint(
                plugin.getProxyService().getServerName(),
                player.getWorld().getName(),
                player.getLocation().getX(), player.getLocation().getY(), player.getLocation().getZ(),
                player.getLocation().getYaw(), player.getLocation().getPitch()
        ));
    }

    public void removePlayer(UUID uuid) {
        pendingSpectates.remove(uuid);
        receivedAuthTransfers.remove(uuid);
        returnPoints.remove(uuid);
    }

    public void cleanup() {
        pendingSpectates.clear();
        receivedAuthTransfers.clear();
        returnPoints.clear();
    }

    public static class AuthTransfer {
        public final String ip;
        public final long loginTime;
        public final long receivedAt;

        public AuthTransfer(String ip, long loginTime) {
            this.ip = ip;
            this.loginTime = loginTime;
            this.receivedAt = System.currentTimeMillis();
        }
    }

    public static class ReturnPoint {
        public final String server;
        public final String world;
        public final double x, y, z;
        public final float yaw, pitch;

        public ReturnPoint(String server, String world, double x, double y, double z, float yaw, float pitch) {
            this.server = server;
            this.world = world;
            this.x = x;
            this.y = y;
            this.z = z;
            this.yaw = yaw;
            this.pitch = pitch;
        }
    }
}