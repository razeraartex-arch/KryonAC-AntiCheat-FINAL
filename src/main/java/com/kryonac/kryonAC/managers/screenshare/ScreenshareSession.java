package com.kryonac.kryonAC.managers.screenshare;

import org.bukkit.Location;
import org.bukkit.entity.Player;
import org.bukkit.scheduler.BukkitTask;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;

public class ScreenshareSession {
    private final UUID targetId;
    private final UUID stafferId;
    private final long startTime;
    private final String worldName;
    private Location frozenLocation;
    private BukkitTask freezeTask;
    private BukkitTask effectsTask;
    private boolean active;
    private final List<String> chatLog = new ArrayList<>();
    private final List<String> commandLog = new ArrayList<>();
    private final Set<UUID> observers = new HashSet<>();
    private String verdict;

    public ScreenshareSession(Player target, Player staffer, String worldName) {
        this.targetId = target.getUniqueId();
        this.stafferId = staffer != null ? staffer.getUniqueId() : null;
        this.startTime = System.currentTimeMillis();
        this.worldName = worldName;
        this.frozenLocation = target.getLocation().clone();
        this.active = true;
    }

    public UUID getTargetId() { return targetId; }
    public UUID getStafferId() { return stafferId; }
    public long getStartTime() { return startTime; }
    public String getWorldName() { return worldName; }
    public Location getFrozenLocation() { return frozenLocation; }
    public void setFrozenLocation(Location loc) { this.frozenLocation = loc; }
    public BukkitTask getFreezeTask() { return freezeTask; }
    public void setFreezeTask(BukkitTask task) { this.freezeTask = task; }
    public BukkitTask getEffectsTask() { return effectsTask; }
    public void setEffectsTask(BukkitTask task) { this.effectsTask = task; }
    public boolean isActive() { return active; }
    public void setActive(boolean active) { this.active = active; }
    public long getDuration() { return System.currentTimeMillis() - startTime; }
    public String getDurationString() {
        long dur = getDuration();
        return String.format("%d min %d sec", dur / 60000, (dur / 1000) % 60);
    }

    public void logChat(String message) { chatLog.add("[" + java.time.LocalTime.now() + "] " + message); }
    public List<String> getChatLog() { return new ArrayList<>(chatLog); }

    public void logCommand(String command) { commandLog.add("[" + java.time.LocalTime.now() + "] " + command); }
    public List<String> getCommandLog() { return new ArrayList<>(commandLog); }

    public boolean addObserver(Player p) { return observers.add(p.getUniqueId()); }
    public boolean removeObserver(UUID uuid) { return observers.remove(uuid); }
    public Set<UUID> getObservers() { return new HashSet<>(observers); }

    public String getVerdict() { return verdict; }
    public void setVerdict(String verdict) { this.verdict = verdict; }
}
