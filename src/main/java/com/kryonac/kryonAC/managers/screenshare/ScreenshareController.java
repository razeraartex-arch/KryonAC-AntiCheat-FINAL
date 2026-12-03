package com.kryonac.kryonAC.managers.screenshare;

import com.kryonac.kryonAC.KryonAC;
import net.md_5.bungee.api.chat.ClickEvent;
import net.md_5.bungee.api.chat.HoverEvent;
import net.md_5.bungee.api.chat.TextComponent;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.Particle;
import org.bukkit.Sound;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.block.BlockBreakEvent;
import org.bukkit.event.block.BlockPlaceEvent;
import org.bukkit.event.entity.EntityDamageByEntityEvent;
import org.bukkit.event.entity.EntityPickupItemEvent;
import org.bukkit.event.inventory.InventoryClickEvent;
import org.bukkit.event.player.PlayerCommandPreprocessEvent;
import org.bukkit.event.player.PlayerDropItemEvent;
import org.bukkit.event.player.PlayerInteractEvent;
import org.bukkit.event.player.PlayerMoveEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.ItemMeta;

import java.text.SimpleDateFormat;
import java.util.*;
import java.util.concurrent.ConcurrentHashMap;

public class ScreenshareController implements Listener {
    private final KryonAC plugin;
    private final ScreensharePositionManager posManager;
    private final ScreenshareGUI gui;
    private final Map<UUID, ScreenshareSession> sessions = new ConcurrentHashMap<>();
    private final Map<UUID, Location> frozenLocations = new ConcurrentHashMap<>();

    // Color-enum mapping for particle effects
    private static final double EFFECT_RADIUS = 1.8;
    private static final int EFFECT_INTERVAL = 10; // ticks
    private static final int FREEZE_CHECK_INTERVAL = 5; // ticks

    public ScreenshareController(KryonAC plugin, ScreensharePositionManager posManager, ScreenshareGUI gui) {
        this.plugin = plugin;
        this.posManager = posManager;
        this.gui = gui;
        Bukkit.getPluginManager().registerEvents(this, plugin);
    }

    // ═══════════════════════════════════════════════════
    //  FULL SCREENSHARE (with staffer, positions, GUI)
    // ═══════════════════════════════════════════════════

    public boolean startScreenshare(UUID stafferUUID, UUID targetUUID) {
        if (sessions.containsKey(targetUUID)) return false;
        Player target = Bukkit.getPlayer(targetUUID);
        Player staffer = Bukkit.getPlayer(stafferUUID);
        if (target == null || staffer == null) return false;

        String worldName = target.getWorld().getName();
        ScreenshareSession session = new ScreenshareSession(target, staffer, worldName);

        ScreensharePositionManager.WorldPositions wp = posManager.getPositions(worldName);
        Location victimStartLoc = null;
        Location staffStartLoc = null;
        if (wp != null) {
            if (wp.victimStart != null) {
                victimStartLoc = wp.victimStart;
                target.teleport(victimStartLoc);
            }
            if (wp.staffStart != null) {
                staffStartLoc = wp.staffStart;
                staffer.teleport(staffStartLoc);
            }
        }

        if (victimStartLoc != null) {
            frozenLocations.put(targetUUID, victimStartLoc.clone());
        } else {
            frozenLocations.put(targetUUID, target.getLocation().clone());
        }

        applyFreeze(target);
        playSound(target, Sound.BLOCK_ANVIL_LAND, 0.6f, 1.0f);
        playSound(staffer, Sound.BLOCK_NOTE_BLOCK_PLING, 1.0f, 1.5f);
        sessions.put(targetUUID, session);

        String tName = target.getName();
        staffer.sendMessage("§8§m━━━━━━━━━━━━━━━━━━━━━━");
        staffer.sendMessage("§8[§bKryonAC§8] §aScreenshare started for §f" + tName);
        staffer.sendMessage("§8  §7● §fPing: §e" + target.getPing() + "ms");
        staffer.sendMessage("§8  §7● §fWorld: §e" + worldName);
        staffer.sendMessage("§8  §7● §fSession started §e" + new SimpleDateFormat("HH:mm:ss").format(new Date()));

        TextComponent actions = new TextComponent("§8  §7● §fActions: §f");
        actions.addExtra(buildSsButton("§e[Inv]§7",       "§eView §f" + tName + "§e's inventory", "/kryonac invsee " + tName));
        actions.addExtra(buildSsButton(" §d[Ender]§7",     "§dView §f" + tName + "§e's ender chest", "/kryonac endersee " + tName));
        actions.addExtra(buildSsButton(" §a[TP]§7",        "§aTeleport to §f" + tName, "/kryonac ss tp " + tName));
        actions.addExtra(buildSsButton(" §c[Kick]§7",      "§cKick §f" + tName, "/kryonac ss kick " + tName));
        actions.addExtra(buildSsButton(" §4[Ban]§7",       "§4Open ban menu for §f" + tName, "/kryonac ban " + tName));
        actions.addExtra(buildSsButton(" §c§l[End SS]§7",  "§c§lEnd this screenshare", "/kryonac unfreeze " + tName));
        staffer.spigot().sendMessage(actions);
        staffer.sendMessage("§8§m━━━━━━━━━━━━━━━━━━━━━━");

        // Freeze tick timer — pulls target back if they move
        session.setFreezeTask(Bukkit.getScheduler().runTaskTimer(plugin, () -> {
            Player t = Bukkit.getPlayer(targetUUID);
            if (t == null || !sessions.containsKey(targetUUID)) return;
            Location loc = frozenLocations.get(targetUUID);
            if (loc != null && t.getLocation().distanceSquared(loc) > 0.1) {
                t.teleport(loc);
                t.setWalkSpeed(0);
                t.setFlySpeed(0);
            }
        }, 0L, FREEZE_CHECK_INTERVAL));

        // Particle effects timer
        if (plugin.getConfig().getBoolean("screenshare.effects", true)) {
            session.setEffectsTask(Bukkit.getScheduler().runTaskTimer(plugin, () -> {
                Player t = Bukkit.getPlayer(targetUUID);
                if (t == null || !sessions.containsKey(targetUUID)) return;
                Location loc = t.getLocation().add(0, 1, 0);
                Random rnd = new Random();
                for (int i = 0; i < 6; i++) {
                    double angle = 2 * Math.PI * i / 6;
                    double x = Math.cos(angle) * EFFECT_RADIUS;
                    double z = Math.sin(angle) * EFFECT_RADIUS;
                    t.getWorld().spawnParticle(Particle.PORTAL, loc.clone().add(x, 0, z), 3, 0, 0.3, 0, 0.02);
                    t.getWorld().spawnParticle(Particle.WITCH, loc.clone().add(x, 0.5, z), 1, 0, 0, 0, 0);
                }
            }, 0L, EFFECT_INTERVAL));
        }

        // Action-bar timer (only for staff)
        Bukkit.getScheduler().runTaskTimer(plugin, new Runnable() {
            @Override
            public void run() {
                if (!sessions.containsKey(targetUUID)) return;
                Player t = Bukkit.getPlayer(targetUUID);
                Player s = Bukkit.getPlayer(stafferUUID);
                String time = new SimpleDateFormat("mm:ss").format(new Date(session.getStartTime()));
                if (s != null) s.sendActionBar("§bSS §8▸ §f" + tName + " §8┃ §e" + time + " §8┃ §7Ping: §e" + (t != null ? t.getPing() : "?") + "ms");
            }
        }, 0L, 20L);

        // Victim notification
        Bukkit.getScheduler().runTaskLater(plugin, () -> {
            Player t = Bukkit.getPlayer(targetUUID);
            if (t != null && sessions.containsKey(targetUUID)) {
                t.sendMessage("§8§m━━━━━━━━━━━━━━━━━━━━━━");
                t.sendMessage("§8[§bKryonAC§8] §cYou have been frozen by a staff member.");
                t.sendMessage("§8  §7● §fDate: §e" + java.time.LocalDate.now());
                t.sendMessage("§8  §7● §fStaff: §e" + staffer.getName());
                t.sendMessage("§8  §7● §fPing: §e" + target.getPing() + "ms");
                t.sendMessage("§8  §7");
                t.sendMessage("§8  §cPlease stay still and follow instructions.");
                t.sendMessage("§8  §7Do not log out or you will be banned.");
                t.sendMessage("§8§m━━━━━━━━━━━━━━━━━━━━━━");
            }
        }, 10L);

        // Open tools GUI for staffer
        Bukkit.getScheduler().runTaskLater(plugin, () -> {
            Player s = Bukkit.getPlayer(stafferUUID);
            Player t = Bukkit.getPlayer(targetUUID);
            if (s != null && t != null && sessions.containsKey(targetUUID)) {
                gui.openToolsGUI(s, t);
            }
        }, 5L);

        // Console log
        plugin.getLogger().info("[Screenshare] SS started: " + tName + " by " + staffer.getName() + " in " + worldName);

        return true;
    }

    // ═══════════════════════════════════════════════════
    //  FREEZE-ONLY (no staffer, no teleport)
    // ═══════════════════════════════════════════════════

    public boolean freezePlayer(UUID targetUUID) {
        if (sessions.containsKey(targetUUID)) return false;
        Player target = Bukkit.getPlayer(targetUUID);
        if (target == null) return false;

        ScreenshareSession session = new ScreenshareSession(target, null, target.getWorld().getName());
        frozenLocations.put(targetUUID, target.getLocation().clone());
        applyFreeze(target);
        playSound(target, Sound.BLOCK_ANVIL_LAND, 0.6f, 1.0f);

        session.setFreezeTask(Bukkit.getScheduler().runTaskTimer(plugin, () -> {
            Player t = Bukkit.getPlayer(targetUUID);
            if (t == null || !sessions.containsKey(targetUUID)) return;
            Location loc = frozenLocations.get(targetUUID);
            if (loc != null && t.getLocation().distanceSquared(loc) > 0.1) {
                t.teleport(loc);
                t.setWalkSpeed(0);
                t.setFlySpeed(0);
            }
        }, 0L, FREEZE_CHECK_INTERVAL));

        sessions.put(targetUUID, session);
        return true;
    }

    // ═══════════════════════════════════════════════════
    //  STOP SESSION
    // ═══════════════════════════════════════════════════

    public void stopScreenshare(UUID targetUUID) {
        ScreenshareSession session = sessions.remove(targetUUID);
        if (session == null) return;

        if (session.getFreezeTask() != null) { session.getFreezeTask().cancel(); session.setFreezeTask(null); }
        if (session.getEffectsTask() != null) { session.getEffectsTask().cancel(); session.setEffectsTask(null); }
        frozenLocations.remove(targetUUID);

        Player target = Bukkit.getPlayer(targetUUID);
        Player staffer = session.getStafferId() != null ? Bukkit.getPlayer(session.getStafferId()) : null;
        String durationStr = session.getDurationString();

        if (target != null) {
            removeFreeze(target);
            playSound(target, Sound.BLOCK_NOTE_BLOCK_PLING, 1.0f, 2.0f);
            ScreensharePositionManager.WorldPositions wp = posManager.getPositions(session.getWorldName());
            if (wp != null && wp.victimFallback != null) {
                target.teleport(wp.victimFallback);
            }
            target.sendMessage("§8§m━━━━━━━━━━━━━━━━━━━━━━");
            target.sendMessage("§8[§bKryonAC§8] §aYou have been unfrozen.");
            target.sendMessage("§8  §7● §fDuration: §e" + durationStr);
            target.sendMessage("§8  §7● §fStaff: §e" + (staffer != null ? staffer.getName() : "unknown"));
            target.sendMessage("§8§m━━━━━━━━━━━━━━━━━━━━━━");
        }

        // Notify staffer + observers
        notifySessionEnd(staffer, target, session, durationStr);
        for (UUID obsId : session.getObservers()) {
            Player obs = Bukkit.getPlayer(obsId);
            if (obs != null && !obs.equals(staffer)) notifySessionEnd(obs, target, session, durationStr);
        }

        // Console log with evidence summary
        plugin.getLogger().info("[Screenshare] SS ended: " + (target != null ? target.getName() : "?")
            + " | dur=" + durationStr
            + " | chat=" + session.getChatLog().size() + " lines"
            + " | cmds=" + session.getCommandLog().size() + " lines"
            + " | verdict=" + (session.getVerdict() != null ? session.getVerdict() : "none"));
    }

    private void notifySessionEnd(Player staffer, Player target, ScreenshareSession session, String durationStr) {
        if (staffer == null) return;
        ScreensharePositionManager.WorldPositions wp = posManager.getPositions(session.getWorldName());
        if (wp != null && wp.staffFallback != null) {
            staffer.teleport(wp.staffFallback);
        }
        staffer.sendMessage("§8§m━━━━━━━━━━━━━━━━━━━━━━");
        staffer.sendMessage("§8[§bKryonAC§8] §cScreenshare ended");
        staffer.sendMessage("§8  §7● §fPlayer: §c" + (target != null ? target.getName() : "unknown"));
        staffer.sendMessage("§8  §7● §fDuration: §e" + durationStr);
        staffer.sendMessage("§8  §7● §fChat: §e" + session.getChatLog().size() + " msgs");
        staffer.sendMessage("§8  §7● §fCommands: §e" + session.getCommandLog().size() + " cmds");
        staffer.sendMessage("§8  §7● §fVerdict: §e" + (session.getVerdict() != null ? session.getVerdict() : "none"));
        staffer.sendMessage("§8§m━━━━━━━━━━━━━━━━━━━━━━");
    }

    public void unfreezeAll() {
        for (UUID uuid : new ArrayList<>(sessions.keySet())) {
            stopScreenshare(uuid);
        }
    }

    // ═══════════════════════════════════════════════════
    //  FREEZE HELPERS
    // ═══════════════════════════════════════════════════

    private void applyFreeze(Player p) {
        p.setWalkSpeed(0);
        p.setFlySpeed(0);
        p.setInvulnerable(true);
    }

    private void removeFreeze(Player p) {
        p.setWalkSpeed(0.2f);
        p.setFlySpeed(0.1f);
        p.setInvulnerable(false);
    }

    private void playSound(Player p, Sound sound, float volume, float pitch) {
        try { p.playSound(p.getLocation(), sound, volume, pitch); }
        catch (Exception ignored) {}
    }

    // ═══════════════════════════════════════════════════
    //  CHAT / COMMAND LOGGING
    // ═══════════════════════════════════════════════════

    public void logChat(UUID uuid, String message) {
        ScreenshareSession session = sessions.get(uuid);
        if (session != null) session.logChat(message);
    }

    public void logCommand(UUID uuid, String command) {
        ScreenshareSession session = sessions.get(uuid);
        if (session != null) session.logCommand(command);
    }

    // ═══════════════════════════════════════════════════
    //  OBSERVER MANAGEMENT  (multi‑staff)
    // ═══════════════════════════════════════════════════

    public boolean addObserver(Player staffer, UUID targetUUID) {
        ScreenshareSession session = sessions.get(targetUUID);
        if (session == null) return false;
        if (session.addObserver(staffer)) {
            staffer.sendMessage("§8[§bKryonAC§8] §aNow observing §f" + (Bukkit.getPlayer(targetUUID) != null ? Bukkit.getPlayer(targetUUID).getName() : "?"));
            Player targetPlayer = Bukkit.getPlayer(targetUUID);
            if (targetPlayer != null) {
                staffer.teleport(targetPlayer);
                return true;
            }
            return false;
        }
        return false;
    }

    public boolean removeObserver(UUID stafferUUID, UUID targetUUID) {
        ScreenshareSession session = sessions.get(targetUUID);
        return session != null && session.removeObserver(stafferUUID);
    }

    // ═══════════════════════════════════════════════════
    //  HOTBAR ITEMS FOR STAFF
    // ═══════════════════════════════════════════════════

    public void giveStaffHotbar(Player staffer, Player target) {
        staffer.getInventory().clear();
        staffer.getInventory().setItem(0, makeHotbarItem(Material.COMPASS, "§a§lTeleport to §f" + target.getName(),
            List.of("§7Click to teleport to " + target.getName())));
        staffer.getInventory().setItem(1, makeHotbarItem(Material.CHEST, "§e§lInventory",
            List.of("§7View " + target.getName() + "'s inventory")));
        staffer.getInventory().setItem(2, makeHotbarItem(Material.ENDER_CHEST, "§d§lEnder Chest",
            List.of("§7View " + target.getName() + "'s ender chest")));
        staffer.getInventory().setItem(4, makeHotbarItem(Material.PACKED_ICE, "§b§lFreeze Toggle",
            List.of("§7Click to toggle freeze")));
        staffer.getInventory().setItem(7, makeHotbarItem(Material.BARRIER, "§c§lEnd SS",
            List.of("§7End this screenshare")));
        staffer.getInventory().setItem(8, makeHotbarItem(Material.BOOK, "§d§lTools GUI",
            List.of("§7Open the full tools panel")));
    }

    private ItemStack makeHotbarItem(Material mat, String name, List<String> lore) {
        ItemStack item = new ItemStack(mat);
        ItemMeta meta = item.getItemMeta();
        if (meta != null) {
            meta.setDisplayName(name);
            meta.setLore(lore);
            item.setItemMeta(meta);
        }
        return item;
    }

    public void clearStaffHotbar(Player staffer) {
        staffer.getInventory().clear();
    }

    // ═══════════════════════════════════════════════════
    //  CHAT BUTTON BUILDER
    // ═══════════════════════════════════════════════════

    private TextComponent buildSsButton(String label, String hover, String command) {
        TextComponent btn = new TextComponent(label);
        btn.setHoverEvent(new HoverEvent(HoverEvent.Action.SHOW_TEXT,
                new TextComponent[]{new TextComponent(hover)}));
        btn.setClickEvent(new ClickEvent(ClickEvent.Action.RUN_COMMAND, command));
        return btn;
    }

    // ═══════════════════════════════════════════════════
    //  QUERIES
    // ═══════════════════════════════════════════════════

    public boolean isScreensharing(UUID uuid) { return sessions.containsKey(uuid); }
    public boolean isFrozen(UUID uuid) { return sessions.containsKey(uuid); }
    public ScreenshareSession getSession(UUID uuid) { return sessions.get(uuid); }
    public int getActiveSessionCount() { return sessions.size(); }
    public Collection<ScreenshareSession> getActiveSessions() { return sessions.values(); }

    // ═══════════════════════════════════════════════════
    //  EVENT LISTENERS
    // ═══════════════════════════════════════════════════

    @EventHandler
    public void onPlayerMove(PlayerMoveEvent event) {
        if (event.getTo() == null) return;
        Player p = event.getPlayer();
        if (!sessions.containsKey(p.getUniqueId())) return;
        Location frozenLoc = frozenLocations.get(p.getUniqueId());
        if (frozenLoc != null && event.getTo().distanceSquared(frozenLoc) > 0.1) {
            p.teleport(frozenLoc);
        }
    }

    @EventHandler
    public void onBlockBreak(BlockBreakEvent event) {
        if (sessions.containsKey(event.getPlayer().getUniqueId())) event.setCancelled(true);
    }

    @EventHandler
    public void onBlockPlace(BlockPlaceEvent event) {
        if (sessions.containsKey(event.getPlayer().getUniqueId())) event.setCancelled(true);
    }

    @EventHandler
    public void onInventoryClick(InventoryClickEvent event) {
        if (sessions.containsKey(event.getWhoClicked().getUniqueId())) event.setCancelled(true);
    }

    @EventHandler
    public void onPlayerInteract(PlayerInteractEvent event) {
        if (sessions.containsKey(event.getPlayer().getUniqueId())) event.setCancelled(true);
    }

    @EventHandler
    public void onEntityDamage(EntityDamageByEntityEvent event) {
        if (event.getDamager() instanceof Player && sessions.containsKey(event.getDamager().getUniqueId()))
            event.setCancelled(true);
        if (event.getEntity() instanceof Player && sessions.containsKey(event.getEntity().getUniqueId()))
            event.setCancelled(true);
    }

    @EventHandler
    public void onPlayerDropItem(PlayerDropItemEvent event) {
        if (sessions.containsKey(event.getPlayer().getUniqueId())) event.setCancelled(true);
    }

    @EventHandler
    public void onPickupItem(EntityPickupItemEvent event) {
        if (event.getEntity() instanceof Player && sessions.containsKey(event.getEntity().getUniqueId()))
            event.setCancelled(true);
    }

    @EventHandler
    public void onCommand(PlayerCommandPreprocessEvent event) {
        Player p = event.getPlayer();
        if (sessions.containsKey(p.getUniqueId())) {
            logCommand(p.getUniqueId(), event.getMessage());
        }
    }

    @EventHandler
    public void onPlayerQuit(PlayerQuitEvent event) {
        UUID uuid = event.getPlayer().getUniqueId();
        ScreenshareSession session = sessions.get(uuid);
        if (session != null && session.getStafferId() != null) {
            Player staffer = Bukkit.getPlayer(session.getStafferId());
            if (staffer != null) {
                staffer.sendMessage("§8[§bKryonAC§8] §cScreenshare target §f" + event.getPlayer().getName() + " §cdisconnected!");
                staffer.sendMessage("§8[§bKryonAC§8] §7Use §e/kryonac ban " + event.getPlayer().getName() + " §7or §e/unban");
            }
        }
        stopScreenshare(uuid);
    }
}
