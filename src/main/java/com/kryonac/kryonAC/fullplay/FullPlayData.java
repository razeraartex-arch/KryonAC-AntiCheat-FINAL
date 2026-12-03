package com.kryonac.kryonAC.fullplay;

import org.bukkit.inventory.ItemStack;

import java.util.*;

public class FullPlayData {

    public static class PlayerSnapshot {
        public final String name;
        public final String uuid;
        public final double x, y, z;
        public final float yaw, pitch;
        public final double velX, velY, velZ;
        public final boolean onGround;
        public final double health;
        public final int hunger;
        public final float saturation;
        public final int gamemode;
        public final List<String> potionEffects;
        public final String heldItem;
        public final String[] armor;

        public PlayerSnapshot(org.bukkit.entity.Player p) {
            this.name = p.getName();
            this.uuid = p.getUniqueId().toString();
            org.bukkit.Location loc = p.getLocation();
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
            this.gamemode = p.getGameMode().ordinal();
            this.potionEffects = new ArrayList<>();
            for (org.bukkit.potion.PotionEffect effect : p.getActivePotionEffects()) {
                this.potionEffects.add(effect.getType().getName() + " " + (effect.getAmplifier() + 1) + " " + (effect.getDuration() / 20) + "s");
            }
            ItemStack held = p.getInventory().getItemInMainHand();
            this.heldItem = held != null && held.getType() != null ? held.getType().name() : "AIR";
            this.armor = new String[4];
            ItemStack[] armorContents = p.getInventory().getArmorContents();
            for (int i = 0; i < 4 && i < armorContents.length; i++) {
                this.armor[i] = armorContents[i] != null && armorContents[i].getType() != null ? armorContents[i].getType().name() : "AIR";
            }
        }
    }

    public static class ChatEntry {
        public final int tick;
        public final String player;
        public final String message;

        public ChatEntry(int tick, String player, String message) {
            this.tick = tick;
            this.player = player;
            this.message = message;
        }
    }

    public static class BlockChange {
        public final int tick;
        public final int x, y, z;
        public final int materialId;
        public final byte materialData;

        public BlockChange(int tick, int x, int y, int z, int materialId, byte materialData) {
            this.tick = tick;
            this.x = x;
            this.y = y;
            this.z = z;
            this.materialId = materialId;
            this.materialData = materialData;
        }
    }

    public static class ProjectileSnapshot {
        public final int tick;
        public final String type;
        public final double x, y, z;
        public final double velX, velY, velZ;

        public ProjectileSnapshot(int tick, String type, double x, double y, double z,
                                   double velX, double velY, double velZ) {
            this.tick = tick;
            this.type = type;
            this.x = x;
            this.y = y;
            this.z = z;
            this.velX = velX;
            this.velY = velY;
            this.velZ = velZ;
        }
    }

    public static class Frame {
        public final int tick;
        public final long timestamp;
        public final int worldTime;
        public final String worldName;
        public final Map<String, PlayerSnapshot> players;
        public final List<ChatEntry> chat;

        public Frame(int tick, long timestamp, int worldTime, String worldName, Map<String, PlayerSnapshot> players, List<ChatEntry> chat) {
            this.tick = tick;
            this.timestamp = timestamp;
            this.worldTime = worldTime;
            this.worldName = worldName;
            this.players = players;
            this.chat = chat;
        }
    }

    public static class ChunkData {
        public final int cx, cz;
        public final int[] blockIds;
        public final byte[] blockData;
        public final int yOffset;
        public final int yRange;
        public final String worldName;

        public ChunkData(int cx, int cz, int[] blockIds, byte[] blockData, int yOffset, int yRange, String worldName) {
            this.cx = cx;
            this.cz = cz;
            this.blockIds = blockIds;
            this.blockData = blockData;
            this.yOffset = yOffset;
            this.yRange = yRange;
            this.worldName = worldName;
        }
    }

    public static class Recording {
        public final String playerName;
        public final String playerUuid;
        public final String worldName;
        public String triggerCheck;
        public final long startTime;
        public final List<Frame> frames;
        public final List<BlockChange> blockChanges;
        public final List<ProjectileSnapshot> projectiles;
        public final List<ChunkData> chunks;
        public final Map<Integer, String> materialNames;

        public Recording(String playerName, String playerUuid, String worldName, String triggerCheck) {
            this.playerName = playerName;
            this.playerUuid = playerUuid;
            this.worldName = worldName;
            this.triggerCheck = triggerCheck;
            this.startTime = System.currentTimeMillis();
            this.frames = new ArrayList<>();
            this.blockChanges = new ArrayList<>();
            this.projectiles = new ArrayList<>();
            this.chunks = new ArrayList<>();
            this.materialNames = new HashMap<>();
        }
    }
}
