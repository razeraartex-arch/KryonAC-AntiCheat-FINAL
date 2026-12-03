package com.kryonac.kryonAC;

import com.kryonac.kryonAC.prediction.DetectionLayer;
import com.kryonac.kryonAC.prediction.MovementSnapshot;
import com.kryonac.kryonAC.checks.Check;
import com.kryonac.kryonAC.data.PlayerData;
import com.kryonac.kryonAC.services.ScreenshareService;
import org.bukkit.Bukkit;
import org.bukkit.GameMode;
import org.bukkit.World;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import com.kryonac.kryonAC.utils.KryonLogger;
import org.bukkit.event.Listener;
import org.bukkit.event.entity.EntityDamageEvent;
import org.bukkit.event.player.*;
import org.bukkit.scheduler.BukkitTask;

import java.util.Map;
import java.util.Set;
import java.util.UUID;

public class EventHub implements Listener {

    private final KryonAC plugin;
    private final Map<UUID, Long> lastVelocityTime = new java.util.concurrent.ConcurrentHashMap<>();
    private final Map<UUID, Long> lastFallImmunity = new java.util.concurrent.ConcurrentHashMap<>();
    private final Map<UUID, String> playerBrands = new java.util.concurrent.ConcurrentHashMap<>();

    private BukkitTask stealthTask;

    public EventHub(KryonAC plugin) {
        this.plugin = plugin;
        this.stealthTask = Bukkit.getScheduler().runTaskTimer(plugin, () -> {
            if (plugin.getAntiTamperManager() != null) {
                plugin.getAntiTamperManager().stealthCheck();
            }
        }, 1200L, 1200L);
    }

    private boolean isBricked() {
        return plugin.getAntiTamperManager() != null && plugin.getAntiTamperManager().isBricked();
    }

    @EventHandler(priority = org.bukkit.event.EventPriority.LOWEST)
    public void onPlayerJoinSpectate(PlayerJoinEvent event) {
        if (isBricked()) return;
        Player p = event.getPlayer();
        String spectateTarget = plugin.getScreenshareService() != null 
            ? plugin.getScreenshareService().getPendingSpectates().remove(p.getUniqueId()) 
            : null;
        if (spectateTarget != null) {
            Player target = Bukkit.getPlayer(spectateTarget);
            if (target != null) {
                p.setGameMode(GameMode.SPECTATOR);
                Bukkit.getScheduler().runTask(plugin, () -> {
                    if (!p.isOnline()) return;
                    p.teleport(target);
                    if (Bukkit.getPluginCommand("vanish") != null) {
                        Bukkit.dispatchCommand(p, "vanish");
                    }
                });
            }
        }
        ScreenshareService.AuthTransfer transfer = plugin.getScreenshareService() != null
            ? plugin.getScreenshareService().getReceivedAuthTransfers().remove(p.getUniqueId())
            : null;
        if (transfer != null && System.currentTimeMillis() - transfer.receivedAt < 10000) {
            String currentIp = (p.getAddress() != null && p.getAddress().getAddress() != null)
                    ? p.getAddress().getAddress().getHostAddress() : "127.0.0.1";
            if (transfer.ip.equals(currentIp)) {
                plugin.getLoginAuthManager().forceAuthenticate(p, currentIp, transfer.loginTime);
            }
        }

        ScreenshareService.ReturnPoint rp = plugin.getScreenshareService() != null
            ? plugin.getScreenshareService().getReturnPoints().remove(p.getUniqueId())
            : null;
        if (rp != null && rp.server.equals(plugin.getProxyServerName())) {
            World w = Bukkit.getWorld(rp.world);
            if (w != null) {
                p.setGameMode(GameMode.SPECTATOR);
                Bukkit.getScheduler().runTask(plugin, () -> {
                    if (!p.isOnline()) return;
                    p.teleport(new org.bukkit.Location(w, rp.x, rp.y, rp.z, rp.yaw, rp.pitch));
                    p.setGameMode(GameMode.SURVIVAL);
                    p.sendMessage("§8[§bKryonAC§8] §aYou have been returned to your previous location.");
                });
            }
        }
    }

    @EventHandler
    public void onPlayerJoin(PlayerJoinEvent event) {
        if (isBricked()) return;
        Player p = event.getPlayer();
        UUID uuid = p.getUniqueId();

        // Enforce device bans: check off the main thread, kick on the main thread
        if (plugin.getDatabaseManager() != null) {
            String joinIp = (p.getAddress() != null && p.getAddress().getAddress() != null)
                    ? p.getAddress().getAddress().getHostAddress() : "";
            Bukkit.getScheduler().runTaskAsynchronously(plugin, () -> {
                // Banned account, or a banned IP (catches alts reconnecting from the same connection)
                String accountReason = plugin.getDatabaseManager().getActiveDeviceBanReason(uuid);
                final String banReason = accountReason != null
                        ? accountReason
                        : plugin.getDatabaseManager().getActiveDeviceBanReasonByIp(joinIp);
                if (banReason == null) return;
                Bukkit.getScheduler().runTask(plugin, () -> {
                    if (p.isOnline()) {
                        p.kickPlayer(plugin.getLanguageManager().getMessage(p, "security.deviceban.kick-message")
                                .replace("{reason}", banReason));
                    }
                });
            });
        }

        boolean isFirstJoin = plugin.getDatabaseManager() != null
                && plugin.getDatabaseManager().isEnabled()
                && !plugin.getDatabaseManager().hasPlayer(uuid);
        if (isFirstJoin) {
            plugin.getDatabaseManager().savePlayer(uuid, p.getName(), "", "", "",
                    false, false, false, "");
        }

        Bukkit.getScheduler().runTaskLater(plugin, () -> {
            if (!p.isOnline()) return;

            com.kryonac.kryonAC.utils.GeyserUtils.detectBedrockPlayer(p);

            String staffPerm = plugin.getConfig().getString("staff-permission", "kryonac.staff");
            if (p.hasPermission(staffPerm) || p.hasPermission("kryonac.admin")) {
                plugin.getAlertManager().getAlertsEnabled().add(uuid);
            }

            if (plugin.getStaffModeService().isPersistentlyStaffMode(uuid)) {
                plugin.getStaffModePlayers().add(uuid);
            }

            String ip = (p.getAddress() != null && p.getAddress().getAddress() != null)
                    ? p.getAddress().getAddress().getHostAddress() : "127.0.0.1";
            String brand = playerBrands.getOrDefault(uuid, "Vanilla/Unknown");
            String mcVersion = Bukkit.getMinecraftVersion();
            try {
                if (Bukkit.getPluginManager().isPluginEnabled("ViaVersion")) {
                    Class<?> viaClass = Class.forName("com.viaversion.viaversion.api.Via");
                    Object api = viaClass.getMethod("getAPI").invoke(null);
                    int protocol = (int) api.getClass().getMethod("getPlayerVersion", java.util.UUID.class).invoke(api, uuid);
                    mcVersion = plugin.protocolToVersion(protocol);
                }
            } catch (Exception e) {
            KryonLogger.staticWarn("EventHub", "ViaVersion protocol detection failed: " + e.getMessage());
        }
            plugin.getDatabaseManager().savePlayer(uuid, p.getName(), ip, brand, mcVersion,
                    plugin.getStaffModePlayers().contains(uuid), false, false, "");

            if (!plugin.getConfig().getBoolean("setup-complete", false)
                    && p.hasPermission("kryonac.admin")
                    && plugin.getSetupWizard() != null
                    && !plugin.getSetupWizard().isInSetup(p)) {
                p.sendMessage("§8§m━━━━━━━━ §b§lKryonAC Setup §8§m━━━━━━━━");
                p.sendMessage("§8[§bKryonAC§8] §eSetup not completed.");
                p.sendMessage("§8[§bKryonAC§8] §eUse §f/kryonac setup §eto begin.");
            }
        }, 60L);
    }

    @EventHandler
    public void onPlayerJoinLang(PlayerJoinEvent event) {
        if (isBricked()) return;
        Player p = event.getPlayer();
        if (!p.hasPermission("kryonac.changelang")) return;
        java.io.File pendingFile = new java.io.File(plugin.getDataFolder(), "pending_language.yml");
        if (!pendingFile.exists()) return;
        org.bukkit.configuration.file.YamlConfiguration pendingConfig = org.bukkit.configuration.file.YamlConfiguration.loadConfiguration(pendingFile);
        String pendingLang = pendingConfig.getString("language");
        if (pendingLang == null || pendingLang.isEmpty()) return;

        Bukkit.getScheduler().runTaskLater(plugin, () -> {
            if (!p.isOnline()) return;
            net.md_5.bungee.api.chat.TextComponent msg = new net.md_5.bungee.api.chat.TextComponent(
                    "§8[§bKryonAC§8] §eYou changed language to §f" + pendingLang + " §ebut haven't restarted yet. Restart to apply changes?"
            );
            net.md_5.bungee.api.chat.TextComponent restartBtn = new net.md_5.bungee.api.chat.TextComponent(" §a§l[Restart]");
            restartBtn.setClickEvent(new net.md_5.bungee.api.chat.ClickEvent(
                    net.md_5.bungee.api.chat.ClickEvent.Action.RUN_COMMAND, "/applylang"
            ));
            restartBtn.setHoverEvent(new net.md_5.bungee.api.chat.HoverEvent(
                    net.md_5.bungee.api.chat.HoverEvent.Action.SHOW_TEXT,
                    new net.md_5.bungee.api.chat.hover.content.Text[]{new net.md_5.bungee.api.chat.hover.content.Text("§7Click to restart the server")}
            ));
            msg.addExtra(restartBtn);
            p.spigot().sendMessage(msg);
        }, 100L);
    }

    @EventHandler
    public void onPlayerVelocity(PlayerVelocityEvent event) {
        if (isBricked()) return;
        lastVelocityTime.put(event.getPlayer().getUniqueId(), System.currentTimeMillis());
    }

    @EventHandler(priority = org.bukkit.event.EventPriority.MONITOR)
    public void onPlayerMove(PlayerMoveEvent event) {
        if (isBricked()) return;
        Player player = event.getPlayer();
        var pdm = plugin.getPlayerDataManager();
        PlayerData playerData = pdm != null ? pdm.get(player) : null;

        if (pdm != null) {
            pdm.get(player).update(player);
        }

        if (plugin.getMovementPredictionService() != null
                && event.getFrom() != null && event.getTo() != null
                && event.getFrom().getWorld() != null
                && event.getFrom().getWorld().equals(event.getTo().getWorld())) {

            if (playerData != null && DetectionLayer.isPacketAuthoritative(plugin, player)) {
                // Packet by packet, each with the input of its own tick: the server tick that handles this event may
                // be several client ticks behind the netty thread.
                plugin.getMovementPredictionService().validateQueuedMoves(player, playerData);
            } else {
                MovementSnapshot snapshot = DetectionLayer.resolveMovement(
                        player, playerData, event.getFrom(), event.getTo());
                plugin.getMovementPredictionService().validateSnapshot(player, snapshot);
            }
        }
    }

    @EventHandler
    public void onEntityDamage(EntityDamageEvent event) {
        if (isBricked()) return;
        if (event.getCause() == EntityDamageEvent.DamageCause.FALL
            && event.isCancelled()) {
            if (event.getEntity() instanceof Player p) {
                lastFallImmunity.put(p.getUniqueId(), System.currentTimeMillis());
            }
        }
    }

    @EventHandler
    public void onPlayerQuit(PlayerQuitEvent event) {
        if (isBricked()) return;
        Player p = event.getPlayer();
        UUID uuid = p.getUniqueId();
        plugin.getAlertManager().getAlertsEnabled().remove(uuid);
        plugin.getAlertManager().clearPlayer(uuid);
        if (plugin.getPunishmentService() != null) plugin.getPunishmentService().clearPlayer(uuid);
        if (plugin.getRewindService() != null) plugin.getRewindService().clearPlayer(uuid);
        if (plugin.getPlayerDataManager() != null) plugin.getPlayerDataManager().remove(uuid);
        if (plugin.getMovementPredictionService() != null) plugin.getMovementPredictionService().clearPlayer(uuid);
        if (plugin.getLoginAuthManager() != null) plugin.getLoginAuthManager().handleQuit(p);
        lastVelocityTime.remove(uuid);
        lastFallImmunity.remove(uuid);
        playerBrands.remove(uuid);
        plugin.getLanguageManager().removePlayer(uuid);
        if (plugin.getScreenshareService() != null) plugin.getScreenshareService().removePlayer(uuid);
        if (plugin.getAiReviewManager() != null) plugin.getAiReviewManager().removePlayer(uuid);
        com.kryonac.kryonAC.utils.GeyserUtils.unregisterBedrockPlayer(uuid);
        com.kryonac.kryonAC.utils.ViaVersionUtil.unload(uuid);
        for (Check check : plugin.getRegisteredChecks()) {
            check.clearPlayer(uuid);
        }
    }

    @EventHandler
    public void onPlayerChangedWorld(PlayerChangedWorldEvent event) {
        if (isBricked()) return;
        UUID uuid = event.getPlayer().getUniqueId();
        if (plugin.getPlayerDataManager() != null) plugin.getPlayerDataManager().remove(uuid);
        if (plugin.getStaffModeService().isPersistentlyStaffMode(uuid)) {
            if (!plugin.getStaffModePlayers().contains(uuid)) {
                plugin.getStaffModePlayers().add(uuid);
            }
        } else {
            plugin.getStaffModePlayers().remove(uuid);
        }
    }

    @EventHandler
    public void onPlayerRespawn(PlayerRespawnEvent event) {
        if (isBricked()) return;
        UUID uuid = event.getPlayer().getUniqueId();
        if (plugin.getPlayerDataManager() != null) plugin.getPlayerDataManager().remove(uuid);
    }

    @EventHandler
    public void onChat(AsyncPlayerChatEvent event) {
        if (isBricked()) return;
        try {
            Player player = event.getPlayer();
            if (plugin.getSetupWizard().isOnCredentialStep(player)) {
                event.setCancelled(true);
                plugin.getSetupWizard().handleChat(player, event.getMessage());
                return;
            }
            if (plugin.getScreenshareService() != null) {
                plugin.getScreenshareService().getController().logChat(player.getUniqueId(), player.getName() + ": " + event.getMessage());
            }
            if (plugin.getConfigService().isProfane(event.getMessage()) && !player.hasPermission("kryonac.antiswear")) {
                event.setCancelled(true);
                player.sendMessage(plugin.getLanguageManager().getMessage(player, "chat.anti-swear"));
                return;
            }
            if (plugin.getStaffModePlayers().contains(player.getUniqueId())) {
                event.setCancelled(true);
                String msg = plugin.getLanguageManager().getMessage(player, "chat.staff-chat-format")
                        .replace("{player}", player.getName())
                        .replace("{message}", event.getMessage());
                plugin.getStaffModePlayers().forEach(uuid -> {
                    Player s = Bukkit.getPlayer(uuid);
                    if (s != null) s.sendMessage(msg);
                });
                plugin.sendStaffChat(player.getName(), event.getMessage());
            }
        } catch (Exception e) {
            plugin.getLogger().warning("Error in chat event: " + e.getMessage());
        }
    }

    @EventHandler(priority = org.bukkit.event.EventPriority.MONITOR)
    public void onChatMonitor(AsyncPlayerChatEvent event) {
        if (isBricked()) return;
        try {
            Player player = event.getPlayer();
            if (plugin.getStaffModePlayers().contains(player.getUniqueId())) return;
            plugin.getDatabaseManager().updatePlayerField(player.getUniqueId(), "muted", event.isCancelled() ? 1 : 0);
        } catch (Exception e) {
            plugin.getLogger().warning("Error in chat monitor: " + e.getMessage());
        }
    }

    // Getters for plugin
    public Long getLastVelocityTime(UUID uuid) { return lastVelocityTime.get(uuid); }
    public Long getLastFallImmunity(UUID uuid) { return lastFallImmunity.get(uuid); }
    public String getPlayerBrand(UUID uuid) { return playerBrands.get(uuid); }
    public Map<UUID, String> getPlayerBrands() { return playerBrands; }
    public void setPlayerBrand(UUID uuid, String brand) { playerBrands.put(uuid, brand); }
}
