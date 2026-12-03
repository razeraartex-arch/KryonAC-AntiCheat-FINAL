package com.kryonac.kryonAC.commands;

import com.kryonac.kryonAC.KryonAC;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.command.Command;
import org.bukkit.command.CommandExecutor;
import org.bukkit.command.CommandSender;
import org.bukkit.entity.ArmorStand;
import org.bukkit.entity.Entity;
import org.bukkit.entity.EntityType;
import org.bukkit.entity.Player;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

public class AchallCommand implements CommandExecutor {

    private final KryonAC plugin;
    private final Map<UUID, List<Entity>> playerHallucinations = new HashMap<>();

    public AchallCommand(KryonAC plugin) {
        this.plugin = plugin;
    }

    @Override
    public boolean onCommand(CommandSender sender, Command command, String label, String[] args) {
        Player player = (sender instanceof Player) ? (Player) sender : null;

        if (!sender.hasPermission("kryonac.staff")) {
            sender.sendMessage(plugin.getLanguageManager().getMessage(player, "no-permission"));
            return true;
        }

        if (args.length < 1) {
            sender.sendMessage(plugin.getLanguageManager().getMessage(player, "commands.achallucination.usage"));
            return true;
        }

        Player target = Bukkit.getPlayer(args[0]);
        if (target == null) {
            sender.sendMessage(plugin.getLanguageManager().getMessage(player, "commands.player-not-found"));
            return true;
        }

        // Remove previous hallucinations if they exist
        if (playerHallucinations.containsKey(target.getUniqueId())) {
            removeHallucinations(target);
            sender.sendMessage(plugin.getLanguageManager().getMessage(player, "commands.achallucination.removed"));
            return true;
        }

        // Create 4 invisible entities around the player
        List<Entity> entities = new ArrayList<>();
        Location baseLocation = target.getLocation();

        // 4 positions in a square around the player
        Location[] positions = {
                baseLocation.clone().add(2, 0, 0),   // East
                baseLocation.clone().add(-2, 0, 0),  // West
                baseLocation.clone().add(0, 0, 2),   // North
                baseLocation.clone().add(0, 0, -2)   // South
        };

        for (Location pos : positions) {
            // Spawn invisible ArmorStand
            ArmorStand armor = (ArmorStand) target.getWorld().spawnEntity(pos, EntityType.ARMOR_STAND);

            armor.setInvisible(true);
            armor.setInvulnerable(false);
            armor.setSmall(false);
            armor.setGravity(true);
            armor.setCanPickupItems(false);
            armor.setArms(true);

            entities.add(armor);
        }

        playerHallucinations.put(target.getUniqueId(), entities);
        sender.sendMessage(plugin.getLanguageManager().getMessage(player, "commands.achallucination.spawned"));

        return true;
    }

    private void removeHallucinations(Player player) {
        if (playerHallucinations.containsKey(player.getUniqueId())) {
            playerHallucinations.get(player.getUniqueId()).forEach(Entity::remove);
            playerHallucinations.remove(player.getUniqueId());
        }
    }
}