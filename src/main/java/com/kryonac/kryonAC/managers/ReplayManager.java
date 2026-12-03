package com.kryonac.kryonAC.managers;

import com.kryonac.kryonAC.KryonAC;
import org.bukkit.Bukkit;
import org.bukkit.GameMode;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.Particle;
import org.bukkit.Sound;
import org.bukkit.entity.*;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.entity.EntityDamageByEntityEvent;
import org.bukkit.event.entity.ProjectileLaunchEvent;
import org.bukkit.event.player.PlayerInteractAtEntityEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.ItemMeta;
import org.bukkit.inventory.meta.SkullMeta;
import org.bukkit.potion.PotionEffect;
import org.bukkit.scheduler.BukkitTask;

import java.util.*;
import com.kryonac.kryonAC.utils.KryonLogger;

public class ReplayManager implements Listener {

    private final KryonAC plugin;
    private final Map<UUID, List<ReplayFrame>> buffers = new HashMap<>();
    private final Map<UUID, ReplayData> savedReplays = new HashMap<>();
    private final Map<UUID, ActivePlayback> activePlaybacks = new HashMap<>();
    private final Map<UUID, List<RecordedEvent>> recordedProjectiles = new HashMap<>();
    private final Map<UUID, List<RecordedEvent>> recordedHits = new HashMap<>();
    private final Map<Integer, ReplayData> armorStandReplays = new HashMap<>();
    private final Map<UUID, BukkitTask> activeTrails = new HashMap<>();
    private BukkitTask recordTask;
    private int currentFrameIndex = 0;

    private static final int MAX_FRAMES = 400;

    public static class ReplayFrame {
        public final double x, y, z;
        public final float yaw, pitch;
        public final double velX, velY, velZ;
        public final boolean onGround;
        public final double health;
        public final int hunger;
        public final float saturation;

        public ReplayFrame(Player p) {
            Location loc = p.getLocation();
            this.x = loc.getX();
            this.y = loc.getY();
            this.z = loc.getZ();
            this.yaw = loc.getYaw();
            this.pitch = loc.getPitch();
            this.velX = p.getVelocity().getX();
            this.velY = p.getVelocity().getY();
            this.velZ = p.getVelocity().getZ();
            this.onGround = p.isOnGround();
            this.health = p.getHealth();
            this.hunger = p.getFoodLevel();
            this.saturation = p.getSaturation();
        }
    }

    public static class ReplaySnapshot {
        public final ItemStack[] armor;
        public final ItemStack[] inventory;
        public final Collection<PotionEffect> effects;

        public ReplaySnapshot(Player p) {
            this.armor = p.getInventory().getArmorContents();
            this.inventory = p.getInventory().getContents();
            this.effects = p.getActivePotionEffects();
        }
    }

    public static class RecordedEvent {
        public final int frameIndex;
        public final String data;
        public final UUID targetUUID;

        public RecordedEvent(int frameIndex, String data, UUID targetUUID) {
            this.frameIndex = frameIndex;
            this.data = data;
            this.targetUUID = targetUUID;
        }
    }

    public static class ReplayData {
        public final List<ReplayFrame> frames;
        public final ReplaySnapshot snapshot;
        public final List<RecordedEvent> projectiles;
        public final List<RecordedEvent> hits;
        public final long capturedAt;
        public final String triggerCheck;

        public ReplayData(List<ReplayFrame> frames, ReplaySnapshot snapshot,
                          List<RecordedEvent> projectiles, List<RecordedEvent> hits, String triggerCheck) {
            this.frames = frames;
            this.snapshot = snapshot;
            this.projectiles = projectiles;
            this.hits = hits;
            this.capturedAt = System.currentTimeMillis();
            this.triggerCheck = triggerCheck;
        }
    }

    private record ActivePlayback(int entityId, BukkitTask task) {}

    public ReplayManager(KryonAC plugin) {
        this.plugin = plugin;
    }

    @EventHandler
    public void onProjectileLaunch(ProjectileLaunchEvent event) {
        if (!(event.getEntity().getShooter() instanceof Player p)) return;
        if (!buffers.containsKey(p.getUniqueId())) return;
        EntityType type = event.getEntity().getType();
        if (type == EntityType.ARROW || type == EntityType.SNOWBALL || type == EntityType.EGG ||
            type == EntityType.ENDER_PEARL || type.name().contains("POTION") ||
            type.name().contains("EXP") || type == EntityType.TRIDENT) {
            recordedProjectiles.computeIfAbsent(p.getUniqueId(), k -> new ArrayList<>())
                .add(new RecordedEvent(currentFrameIndex, type.name(), null));
        }
    }

    @EventHandler
    public void onEntityDamage(EntityDamageByEntityEvent event) {
        if (!(event.getDamager() instanceof Player p)) return;
        if (!buffers.containsKey(p.getUniqueId())) return;
        Entity target = event.getEntity();
        String label = target.getType().name();
        if (target instanceof Player t) label += " (" + t.getName() + ")";
        recordedHits.computeIfAbsent(p.getUniqueId(), k -> new ArrayList<>())
            .add(new RecordedEvent(currentFrameIndex, label, target.getUniqueId()));
    }

    public void startRecording() {
        if (recordTask != null) recordTask.cancel();
        recordTask = Bukkit.getScheduler().runTaskTimer(plugin, () -> {
            for (Player p : Bukkit.getOnlinePlayers()) {
                List<ReplayFrame> buf = buffers.computeIfAbsent(p.getUniqueId(), k -> new ArrayList<>());
                buf.add(new ReplayFrame(p));
                if (buf.size() > MAX_FRAMES) buf.remove(0);
            }
            currentFrameIndex++;
        }, 0L, 1L);
    }

    public void stopRecording() {
        if (recordTask != null) { recordTask.cancel(); recordTask = null; }
        buffers.clear();
        recordedProjectiles.clear();
        recordedHits.clear();
        for (BukkitTask task : activeTrails.values()) {
            task.cancel();
        }
        activeTrails.clear();
    }

    public void saveReplay(Player target, String checkName) {
        List<ReplayFrame> frames = buffers.get(target.getUniqueId());
        if (frames == null || frames.isEmpty()) return;
        ReplaySnapshot snapshot = new ReplaySnapshot(target);
        List<RecordedEvent> projCopy = new ArrayList<>(recordedProjectiles.getOrDefault(target.getUniqueId(), Collections.emptyList()));
        List<RecordedEvent> hitsCopy = new ArrayList<>(recordedHits.getOrDefault(target.getUniqueId(), Collections.emptyList()));
        savedReplays.put(target.getUniqueId(), new ReplayData(new ArrayList<>(frames), snapshot, projCopy, hitsCopy, checkName));
    }

    public void showTrail(Player viewer, String targetName) {
        Player target = Bukkit.getPlayerExact(targetName);
        if (target == null) {
            viewer.sendMessage("§8[§bKryonAC§8] §cPlayer §f" + targetName + " §cis not online.");
            return;
        }

        List<ReplayFrame> frames = buffers.get(target.getUniqueId());
        if (frames == null || frames.isEmpty()) {
            viewer.sendMessage("§8[§bKryonAC§8] §cNo trail data for §f" + targetName);
            return;
        }

        // Pre-compute colors per frame
        double minY = frames.stream().mapToDouble(f -> f.y).min().orElse(0);
        double maxY = frames.stream().mapToDouble(f -> f.y).max().orElse(1);
        double range = Math.max(maxY - minY, 1);

        int n = frames.size();
        float[] rArr = new float[n];
        float[] gArr = new float[n];
        float[] bArr = new float[n];

        for (int i = 0; i < n; i++) {
            ReplayFrame f = frames.get(i);
            float heightRatio = (float) ((f.y - minY) / range);
            float r = heightRatio * 0.8f + 0.2f;
            float g = 1.0f - heightRatio * 0.7f;
            float bl = heightRatio > 0.6f ? (heightRatio - 0.6f) * 2.5f : 0.0f;
            float age = (float) i / n;
            float fade = 1.0f - age * 0.6f;
            rArr[i] = r * fade;
            gArr[i] = g * fade;
            bArr[i] = bl * fade;
        }

        // Store locations to avoid world access issues later
        String worldName = target.getWorld().getName();
        double[][] locs = new double[n][3];
        for (int i = 0; i < n; i++) {
            ReplayFrame f = frames.get(i);
            locs[i][0] = f.x;
            locs[i][1] = f.y + 0.5;
            locs[i][2] = f.z;
        }

        viewer.sendMessage("§8[§bKryonAC§8] §aShowing trail for §f" + targetName
            + " §8(§7" + n + " points, " + (n / 20) + "s§8)");

        // Re-spawn particles every 3 ticks for 10 seconds (200 ticks)
        final int[] aliveTicks = {0};
        final java.util.concurrent.atomic.AtomicReference<BukkitTask> trailTaskRef = new java.util.concurrent.atomic.AtomicReference<>();
        BukkitTask trailTask = Bukkit.getScheduler().runTaskTimer(plugin, new Runnable() {
            @Override
            public void run() {
                aliveTicks[0]++;
                if (aliveTicks[0] > 200) {
                    activeTrails.remove(viewer.getUniqueId());
                    BukkitTask t = trailTaskRef.get();
                    if (t != null) t.cancel();
                    return;
                }
                org.bukkit.World world = Bukkit.getWorld(worldName);
                if (world == null) return;
                for (int i = 0; i < n; i++) {
                    Location loc = new Location(world, locs[i][0], locs[i][1], locs[i][2]);
                    viewer.spawnParticle(Particle.DUST, loc, 1,
                        new Particle.DustOptions(org.bukkit.Color.fromRGB(
                            (int) (rArr[i] * 255), (int) (gArr[i] * 255), (int) (bArr[i] * 255)), 0.8f));
                }
            }
        }, 0L, 3L);
        trailTaskRef.set(trailTask);
        BukkitTask oldTrail = activeTrails.put(viewer.getUniqueId(), trailTask);
        if (oldTrail != null) oldTrail.cancel();
    }

    public void startPlayback(Player staff, String targetName) {
        Player target = Bukkit.getPlayerExact(targetName);
        UUID targetUUID = target != null ? target.getUniqueId() : null;

        if (targetUUID == null) {
            for (var entry : savedReplays.entrySet()) {
                Player p = Bukkit.getPlayer(entry.getKey());
                if (p != null && p.getName().equalsIgnoreCase(targetName)) {
                    targetUUID = entry.getKey();
                    target = p;
                    break;
                }
            }
        }

        if (targetUUID == null) {
            staff.sendMessage("§8[§bKryonAC§8] §cNo replay found for §f" + targetName);
            return;
        }

        ReplayData data = savedReplays.get(targetUUID);
        if (data == null) {
            staff.sendMessage("§8[§bKryonAC§8] §cNo replay saved for §f" + targetName + "§c. They haven't been flagged recently.");
            return;
        }

        if (data.frames.isEmpty()) {
            staff.sendMessage("§8[§bKryonAC§8] §cReplay is empty.");
            return;
        }

        if (target == null || !target.isOnline()) {
            staff.sendMessage("§8[§bKryonAC§8] §c" + targetName + " is offline. Can only replay online players.");
            return;
        }

        if (activePlaybacks.containsKey(staff.getUniqueId())) {
            staff.sendMessage("§8[§bKryonAC§8] §cYou already have an active replay. Use §f/kryonac stopreplay§c first.");
            return;
        }

        Player finalTarget = target;
        ReplayData finalData = data;
        ReplayFrame start = data.frames.get(0);
        Location startLoc = new Location(target.getWorld(), start.x, start.y, start.z, start.yaw, start.pitch);
        ArmorStand stand = target.getWorld().spawn(startLoc, ArmorStand.class, as -> {
            as.setVisible(false);
            as.setMarker(true);
            as.setSmall(true);
            as.setGravity(false);
            as.setCanPickupItems(false);
            as.setCustomName("§b" + finalTarget.getName() + " §7- §o" + finalData.triggerCheck + " §8(" + finalData.frames.size() / 20 + "s)");
            as.setCustomNameVisible(true);
            ItemStack head = new ItemStack(Material.PLAYER_HEAD);
            SkullMeta meta = (SkullMeta) head.getItemMeta();
            if (meta != null) { meta.setOwningPlayer(finalTarget); head.setItemMeta(meta); }
            as.getEquipment().setHelmet(head, true);
        });

        armorStandReplays.put(stand.getEntityId(), data);

        staff.setGameMode(GameMode.SPECTATOR);
        staff.teleport(startLoc.clone().add(0, 3, 3));

        int entityId = stand.getEntityId();
        org.bukkit.World world = target.getWorld();
        ArmorStand finalStand = stand;
        Player finalStaff = staff;

        BukkitTask task = Bukkit.getScheduler().runTaskTimer(plugin, new Runnable() {
            int index = 0;
            @Override
            public void run() {
                if (index >= finalData.frames.size() || !finalStaff.isOnline() || !finalStand.isValid()) {
                    stopPlayback(finalStaff);
                    return;
                }
                ReplayFrame frame = finalData.frames.get(index);
                Location loc = new Location(world, frame.x, frame.y, frame.z, frame.yaw, frame.pitch);
                finalStand.teleport(loc);

                // Trail particle behind the armor stand during playback
                float progress = (float) index / finalData.frames.size();
                float tr = 0.2f + progress * 0.6f;
                float tg = 0.8f - progress * 0.5f;
                float tb = progress * 0.8f;
                Location trailLoc = loc.clone().add(0, 1.2, 0);
                finalStaff.spawnParticle(Particle.DUST, trailLoc, 1,
                    new Particle.DustOptions(org.bukkit.Color.fromRGB(
                        (int) (tr * 255), (int) (tg * 255), (int) (tb * 255)), 0.6f));

                for (RecordedEvent e : finalData.projectiles) {
                    if (e.frameIndex == index) {
                        spawnProjectile(finalStand.getLocation(), frame.yaw, frame.pitch, e.data, world);
                    }
                }
                for (RecordedEvent e : finalData.hits) {
                    if (e.frameIndex == index) {
                        showHitEffect(e, world);
                    }
                }
                index++;
            }
        }, 0L, 1L);

        activePlaybacks.put(staff.getUniqueId(), new ActivePlayback(entityId, task));

        staff.sendMessage("§8[§bKryonAC§8] §aPlaying back §f" + target.getName() + " §8(§7" + data.triggerCheck + "§8)");
        staff.sendMessage("§8  §7Left-click the marker to enter first-person view");
        staff.sendMessage("§8  §7Right-click the marker to view §e" + target.getName() + "§7's info");
        staff.sendMessage("§8  §7Use §f/kryonac stopreplay §7to end");
    }

    private void spawnProjectile(Location loc, float yaw, float pitch, String typeName, org.bukkit.World world) {
        Location spawnLoc = loc.clone().add(0, 1.5, 0);
        spawnLoc.setYaw(yaw);
        spawnLoc.setPitch(pitch);
        try {
            EntityType type = EntityType.valueOf(typeName);
            Entity e = world.spawnEntity(spawnLoc, type);
            if (e instanceof Projectile proj) {
                proj.setVelocity(spawnLoc.getDirection().multiply(1.5));
                proj.setShooter(null);
            }
        } catch (Exception e) { KryonLogger.staticWarn("ReplayManager", "Error: " + e.getMessage()); }
    }

    private void showHitEffect(RecordedEvent event, org.bukkit.World world) {
        Entity target = null;
        if (event.targetUUID != null) {
            for (Entity e : world.getEntities()) {
                if (e.getUniqueId().equals(event.targetUUID)) {
                    target = e;
                    break;
                }
            }
        }
        Location hitLoc = target != null ? target.getLocation().add(0, 1, 0) : null;
        if (hitLoc == null) return;
        world.spawnParticle(Particle.CRIT, hitLoc, 15, 0.5, 0.5, 0.5, 0.1);
        world.playSound(hitLoc, Sound.ENTITY_PLAYER_HURT, 1.0f, 1.0f);
    }

    @EventHandler
    public void onPlayerInteractAtEntity(PlayerInteractAtEntityEvent event) {
        if (!(event.getRightClicked() instanceof ArmorStand stand)) return;
        ReplayData data = armorStandReplays.get(stand.getEntityId());
        if (data == null) return;
        event.setCancelled(true);
        openReplayInfoGUI(event.getPlayer(), data);
    }

    private void openReplayInfoGUI(Player viewer, ReplayData data) {
        ReplaySnapshot snap = data.snapshot;
        if (snap == null) return;

        Inventory inv = Bukkit.createInventory(null, 54, "§8Replay: " + data.triggerCheck);

        ReplayFrame lastFrame = data.frames.get(data.frames.size() - 1);

        ItemStack head = new ItemStack(Material.PLAYER_HEAD);
        SkullMeta headMeta = (SkullMeta) head.getItemMeta();
        if (headMeta != null) {
            headMeta.setDisplayName("§b" + data.triggerCheck.replace("§8(", "").replace(")", ""));
            head.setItemMeta(headMeta);
        }

        inv.setItem(0, head);
        inv.setItem(1, createInfoItem(Material.REDSTONE, "§cHealth", "§7" + String.format("%.1f", lastFrame.health) + " §4❤"));
        inv.setItem(2, createInfoItem(Material.COOKED_PORKCHOP, "§6Hunger", "§7" + lastFrame.hunger + " §6/ 20"));
        inv.setItem(3, createInfoItem(Material.POTION, "§bSaturation", "§7" + String.format("%.1f", lastFrame.saturation)));

        inv.setItem(9, snap.armor[3] != null ? snap.armor[3] : createInfoItem(Material.AIR, "§7Boots", "§7Empty"));
        inv.setItem(10, snap.armor[2] != null ? snap.armor[2] : createInfoItem(Material.AIR, "§7Leggings", "§7Empty"));
        inv.setItem(11, snap.armor[1] != null ? snap.armor[1] : createInfoItem(Material.AIR, "§7Chestplate", "§7Empty"));
        inv.setItem(12, snap.armor[0] != null ? snap.armor[0] : createInfoItem(Material.AIR, "§7Helmet", "§7Empty"));

        int effectSlot = 14;
        for (PotionEffect effect : snap.effects) {
            if (effectSlot >= 18) break;
            String name = effect.getType().getName();
            int amp = effect.getAmplifier() + 1;
            int seconds = effect.getDuration() / 20;
            inv.setItem(effectSlot++, createInfoItem(Material.BREWING_STAND, "§d" + name + " " + amp,
                "§7" + seconds + "s remaining"));
        }

        int[] invSlots = {
            18, 19, 20, 21, 22, 23, 24, 25, 26,
            27, 28, 29, 30, 31, 32, 33, 34, 35,
            36, 37, 38, 39, 40, 41, 42, 43, 44,
            45, 46, 47, 48, 49, 50, 51, 52, 53
        };
        for (int i = 0; i < invSlots.length && i < snap.inventory.length; i++) {
            if (snap.inventory[i] != null) {
                inv.setItem(invSlots[i], snap.inventory[i]);
            }
        }

        viewer.openInventory(inv);
    }

    public void stopPlayback(Player staff) {
        ActivePlayback pb = activePlaybacks.remove(staff.getUniqueId());
        if (pb == null) {
            staff.sendMessage("§8[§bKryonAC§8] §cNo active replay.");
            return;
        }
        pb.task().cancel();
        for (Entity e : staff.getWorld().getEntities()) {
            if (e.getEntityId() == pb.entityId()) { e.remove(); break; }
        }
        armorStandReplays.remove(pb.entityId());
        staff.sendMessage("§8[§bKryonAC§8] §cReplay stopped.");
    }

    @EventHandler
    public void onPlayerQuit(PlayerQuitEvent event) {
        UUID uuid = event.getPlayer().getUniqueId();
        ActivePlayback pb = activePlaybacks.remove(uuid);
        if (pb != null) {
            pb.task().cancel();
            for (Entity e : event.getPlayer().getWorld().getEntities()) {
                if (e.getEntityId() == pb.entityId()) { e.remove(); break; }
            }
            armorStandReplays.remove(pb.entityId());
        }
        BukkitTask trail = activeTrails.remove(uuid);
        if (trail != null) trail.cancel();
        buffers.remove(uuid);
        savedReplays.remove(uuid);
        recordedProjectiles.remove(uuid);
        recordedHits.remove(uuid);
    }

    public List<String> getReplayablePlayers(Player staff) {
        List<String> names = new ArrayList<>();
        for (var entry : savedReplays.entrySet()) {
            Player p = Bukkit.getPlayer(entry.getKey());
            if (p != null && p.isOnline()) names.add(p.getName());
        }
        return names;
    }

    public void clearReplays() { savedReplays.clear(); armorStandReplays.clear(); }
    public ReplayData getReplay(UUID uuid) { return savedReplays.get(uuid); }

    private ItemStack createInfoItem(Material material, String name, String lore) {
        ItemStack item = new ItemStack(material);
        ItemMeta meta = item.getItemMeta();
        if (meta != null) {
            meta.setDisplayName(name);
            if (lore != null) meta.setLore(List.of(lore));
            item.setItemMeta(meta);
        }
        return item;
    }
}
