package com.kryonac.kryonAC.commands;

import com.github.retrooper.packetevents.event.PacketListenerAbstract;
import com.github.retrooper.packetevents.event.PacketReceiveEvent;
import com.github.retrooper.packetevents.protocol.packettype.PacketType;
import com.github.retrooper.packetevents.protocol.packettype.PacketTypeCommon;
import com.kryonac.kryonAC.KryonAC;
import com.kryonac.kryonAC.utils.MessageUtil;
import com.kryonac.kryonAC.utils.PacketPlayers;
import org.bukkit.Bukkit;
import org.bukkit.command.Command;
import org.bukkit.command.CommandExecutor;
import org.bukkit.command.CommandSender;
import org.bukkit.entity.Player;
import org.bukkit.scheduler.BukkitTask;
import org.jetbrains.annotations.NotNull;

import java.util.concurrent.ConcurrentHashMap;
import java.util.Map;
import java.util.UUID;

public class ReceivePacketsCommand extends PacketListenerAbstract implements CommandExecutor {

    private final KryonAC plugin;
    private final Map<UUID, UUID> activeSniffers = new ConcurrentHashMap<>();
    private final Map<UUID, BukkitTask> snifferTasks = new ConcurrentHashMap<>();

    public ReceivePacketsCommand(KryonAC plugin) {
        this.plugin = plugin;
    }

    private String getPrefix() {
        String rawPrefix = plugin.getConfig().getString("prefix", "&#00D6FF&lK&#55E4FF&lr&#AAF1FF&ly&#FFFFFF&lo&#D7FCFF&ln&#AFF8FF&lA&#87F5FF&lC §8» ");
        return MessageUtil.translateHexColorCodes(rawPrefix);
    }

    @Override
    public boolean onCommand(@NotNull CommandSender sender, @NotNull Command command, @NotNull String label, @NotNull String[] args) {
        if (!(sender instanceof Player player)) {
            sender.sendMessage(plugin.getLanguageManager().getMessage("commands.player-only"));
            return true;
        }

        if (!player.hasPermission("kryonac.staff")) {
            player.sendMessage(getPrefix() + plugin.getLanguageManager().getMessage(player, "no-permission"));
            return true;
        }

        if (args.length < 1) {
            player.sendMessage(getPrefix() + plugin.getLanguageManager().getMessage(player, "commands.receivepackets.usage"));
            return true;
        }

        Player target = Bukkit.getPlayer(args[0]);
        if (target == null) {
            player.sendMessage(getPrefix() + plugin.getLanguageManager().getMessage(player, "commands.player-not-found"));
            return true;
        }

        UUID staffUUID = player.getUniqueId();
        UUID targetUUID = target.getUniqueId();

        // If already active, disable
        if (activeSniffers.containsKey(staffUUID) && activeSniffers.get(staffUUID).equals(targetUUID)) {
            stopSniffer(player, target);
            return true;
        }

        // Get the timeout (default 5000ms = 5 seconds)
        long timeoutMs = 5000;
        if (args.length > 1) {
            try {
                timeoutMs = Long.parseLong(args[1]);
                if (timeoutMs <= 0) {
                    player.sendMessage(getPrefix() + plugin.getLanguageManager().getMessage(player, "commands.invalid-number"));
                    return true;
                }
            } catch (NumberFormatException e) {
                player.sendMessage(getPrefix() + plugin.getLanguageManager().getMessage(player, "commands.invalid-number"));
                return true;
            }
        }

        // Start the sniffer
        activeSniffers.put(staffUUID, targetUUID);
        player.sendMessage(getPrefix() + plugin.getLanguageManager().getMessage(player, "commands.receivepackets.enabled")
                .replace("{player}", target.getName()));
        player.sendMessage(getPrefix() + "§7Sniffing for " + timeoutMs + "ms...");

        // Schedule auto-stop
        BukkitTask task = Bukkit.getScheduler().runTaskLater(plugin, () -> {
            stopSniffer(player, target);
        }, timeoutMs / 50); // Convert ms to ticks (1 tick = 50ms)

        snifferTasks.put(staffUUID, task);

        return true;
    }

    private void stopSniffer(Player staff, Player target) {
        UUID staffUUID = staff.getUniqueId();
        activeSniffers.remove(staffUUID);

        // Cancel the task if it exists
        if (snifferTasks.containsKey(staffUUID)) {
            snifferTasks.get(staffUUID).cancel();
            snifferTasks.remove(staffUUID);
        }

        staff.sendMessage(getPrefix() + plugin.getLanguageManager().getMessage(staff, "commands.receivepackets.disabled")
                .replace("{player}", target.getName()));
    }

    @Override
    public void onPacketReceive(PacketReceiveEvent event) {
        Player player = PacketPlayers.resolve(event);
        if (player == null) return;

        UUID playerUUID = player.getUniqueId();
        String action = mapPacket(event.getPacketType());

        if (action == null) return;

        for (Map.Entry<UUID, UUID> entry : activeSniffers.entrySet()) {
            if (!entry.getValue().equals(playerUUID)) continue;

            Player staff = Bukkit.getPlayer(entry.getKey());
            if (staff != null && staff.isOnline()) {
                int ping = player.getPing();
                staff.sendMessage(plugin.getLanguageManager().getMessage(staff, "commands.receivepackets.format")
                        .replace("{player}", player.getName())
                        .replace("{action}", action)
                        .replace("{ping}", String.valueOf(ping)));
            }
        }
    }

    private String mapPacket(PacketTypeCommon type) {
        if (type == PacketType.Play.Client.PLAYER_POSITION) return "§eMovement (Pos)";
        if (type == PacketType.Play.Client.PLAYER_POSITION_AND_ROTATION) return "§eMovement (Pos+Rot)";
        if (type == PacketType.Play.Client.PLAYER_ROTATION) return "§eRotation";
        if (type == PacketType.Play.Client.PLAYER_FLYING) return "§eFlying";
        if (type == PacketType.Play.Client.INTERACT_ENTITY) return "§cAttack/Interact";
        if (type == PacketType.Play.Client.ANIMATION) return "§aSwing (Arm)";
        if (type == PacketType.Play.Client.PLAYER_DIGGING) return "§6Digging";
        if (type == PacketType.Play.Client.PLAYER_BLOCK_PLACEMENT) return "§6BlockPlace";
        if (type == PacketType.Play.Client.USE_ITEM) return "§6UseItem";
        if (type == PacketType.Play.Client.HELD_ITEM_CHANGE) return "§5HotbarSwitch";
        if (type == PacketType.Play.Client.ENTITY_ACTION) return "§dEntityAction";
        if (type == PacketType.Play.Client.STEER_VEHICLE) return "§7Vehicle";
        if (type == PacketType.Play.Client.TELEPORT_CONFIRM) return "§7TeleportConfirm";
        if (type == PacketType.Play.Client.CHAT_MESSAGE) return "§bChat";
        if (type == PacketType.Play.Client.CLICK_WINDOW) return "§5ClickWindow";
        if (type == PacketType.Play.Client.CREATIVE_INVENTORY_ACTION) return "§5CreativeAction";
        if (type == PacketType.Play.Client.CLOSE_WINDOW) return "§5CloseWindow";
        if (type == PacketType.Play.Client.PLAYER_ABILITIES) return "§eAbilities";
        if (type == PacketType.Play.Client.PLAYER_INPUT) return "§eInput";
        if (type == PacketType.Play.Client.RESOURCE_PACK_STATUS) return "§7ResourcePack";
        if (type == PacketType.Play.Client.SPECTATE) return "§dSpectate";
        return "§7" + type.getName();
    }
}