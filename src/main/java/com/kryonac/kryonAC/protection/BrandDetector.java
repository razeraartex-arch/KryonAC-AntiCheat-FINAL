package com.kryonac.kryonAC.protection;

import com.github.retrooper.packetevents.event.PacketListenerAbstract;
import com.github.retrooper.packetevents.event.PacketReceiveEvent;
import com.github.retrooper.packetevents.protocol.packettype.PacketType;
import com.github.retrooper.packetevents.wrapper.play.client.WrapperPlayClientPluginMessage;
import com.kryonac.kryonAC.KryonAC;
import com.kryonac.kryonAC.utils.KryonLogger;
import org.bukkit.Bukkit;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.player.PlayerJoinEvent;

import java.lang.reflect.Method;
import java.nio.charset.StandardCharsets;

public class BrandDetector extends PacketListenerAbstract implements Listener {

    private final KryonAC plugin;
    private final boolean paperBrandApi;

    public BrandDetector(KryonAC plugin) {
        this.plugin = plugin;
        boolean hasApi = false;
        try {
            Method m = Player.class.getMethod("getClientBrandName");
            hasApi = m != null;
        } catch (Exception e) {
            hasApi = false;
        }
        this.paperBrandApi = hasApi;
        if (hasApi) {
            plugin.getLogger().info("[BrandDetector] Paper getClientBrandName() API detected");
        }
    }

    @EventHandler
    public void onPlayerJoin(PlayerJoinEvent event) {
        Player player = event.getPlayer();
        if (!paperBrandApi) return;
        Bukkit.getScheduler().runTaskLater(plugin, () -> {
            if (!player.isOnline()) return;
            try {
                Method m = Player.class.getMethod("getClientBrandName");
                String brand = (String) m.invoke(player);
                if (brand != null && !brand.isEmpty()) {
                    plugin.getPlayerBrands().put(player.getUniqueId(), brand);
                    plugin.getDatabaseManager().updatePlayerField(player.getUniqueId(), "brand", brand);
                    plugin.getLogger().info("[BrandDetector] " + player.getName() + " brand: " + brand);
                }
            } catch (Exception e) { KryonLogger.staticWarn("BrandDetector", "Error: " + e.getMessage()); }
        }, 20L);
    }

    @Override
    public void onPacketReceive(PacketReceiveEvent event) {
        try {
            if (event.getPacketType() != PacketType.Play.Client.PLUGIN_MESSAGE) return;

            Player player = (Player) event.getPlayer();
            if (player == null) return;

            WrapperPlayClientPluginMessage packet = new WrapperPlayClientPluginMessage(event);
            String channel = packet.getChannelName();

            if (!channel.equals("minecraft:brand") && !channel.equals("MC|Brand")) return;

            byte[] data = packet.getData();
            if (data == null || data.length == 0) return;

            String brand;
            int index = 0;
            int length = 0;
            int shift = 0;
            while (index < data.length) {
                byte b = data[index++];
                length |= (b & 0x7F) << shift;
                if ((b & 0x80) == 0) break;
                shift += 7;
                if (shift > 35) return;
            }
            if (length <= 0 || index + length > data.length) {
                brand = new String(data, StandardCharsets.UTF_8).replaceAll("[^\\x20-\\x7E]", "").trim();
            } else {
                brand = new String(data, index, length, StandardCharsets.UTF_8).trim();
            }

            if (brand.isEmpty()) return;
            plugin.getPlayerBrands().put(player.getUniqueId(), brand);
            String finalBrand = brand;
            Bukkit.getScheduler().runTask(plugin, () ->
                plugin.getDatabaseManager().updatePlayerField(player.getUniqueId(), "brand", finalBrand));
        } catch (Exception e) { KryonLogger.staticWarn("BrandDetector", "Error: " + e.getMessage());
        }
    }
}
