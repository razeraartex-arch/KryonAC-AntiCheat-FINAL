package com.kryonac.kryonAC.managers;

import com.kryonac.kryonAC.KryonAC;
import org.bukkit.Bukkit;
import org.bukkit.GameMode;
import org.bukkit.Material;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.inventory.InventoryClickEvent;
import org.bukkit.event.player.PlayerInteractEntityEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.ItemMeta;

import java.util.*;

public class StaffSpectateGUI implements Listener {

    private final KryonAC plugin;
    private static final String PREFIX = "§8Staff Actions - ";
    private static final String BAN_TYPE = "§8Ban Type - ";
    private static final String DURATION = "§8Duration - ";
    private static final String REASON = "§8Reason - ";
    private static final String CONFIRM = "§8Confirm - ";

    private final Map<UUID, BanData> banData = new HashMap<>();

    private record BanData(String targetName, String type, String duration, String reason) {
        BanData withType(String t) { return new BanData(targetName, t, duration, reason); }
        BanData withDuration(String d) { return new BanData(targetName, type, d, reason); }
        BanData withReason(String r) { return new BanData(targetName, type, duration, r); }
    }

    private static final Map<String, String> DURATIONS = new LinkedHashMap<>();
    static {
        DURATIONS.put("1d", "1 Day");
        DURATIONS.put("3d", "3 Days");
        DURATIONS.put("7d", "1 Week");
        DURATIONS.put("14d", "2 Weeks");
        DURATIONS.put("30d", "1 Month");
        DURATIONS.put("120d", "4 Months");
        DURATIONS.put("365d", "1 Year");
    }

    private static final Material[] DUR_MATERIALS = {
            Material.CLAY_BALL, Material.BRICK, Material.GOLD_NUGGET,
            Material.GOLD_INGOT, Material.DIAMOND, Material.EMERALD, Material.NETHER_STAR
    };

    private static final String[] REASONS = {
            "Heavy Insults", "Blatant Cheating", "Hacked Client",
            "Combat Hacks", "Movement Hacks", "Exploiting", "Ban Evasion", "Other"
    };

    private static final Material[] REASON_MATERIALS = {
            Material.REDSTONE_BLOCK, Material.TNT, Material.DIAMOND_SWORD,
            Material.BOW, Material.FEATHER, Material.PISTON, Material.IRON_BARS, Material.BOOK
    };

    public StaffSpectateGUI(KryonAC plugin) {
        this.plugin = plugin;
    }

    @EventHandler(priority = EventPriority.HIGHEST)
    public void onPlayerInteractEntity(PlayerInteractEntityEvent event) {
        Player p = event.getPlayer();
        if (p.getGameMode() != GameMode.SPECTATOR) return;
        if (!(event.getRightClicked() instanceof Player target)) return;
        event.setCancelled(true);
        openMainGUI(p, target);
    }

    private void openMainGUI(Player staffer, Player target) {
        Inventory inv = Bukkit.createInventory(null, 27, PREFIX + target.getName());
        fillBorders(inv, Material.BLACK_STAINED_GLASS_PANE);
        inv.setItem(10, createItem(Material.COMPASS, "§bSpectate", "Enter " + target.getName() + "'s view"));
        inv.setItem(11, createItem(Material.BARRIER, "§cBan", "Open ban options for " + target.getName()));
        inv.setItem(12, createItem(Material.WRITTEN_BOOK, "§eACLogs", "View " + target.getName() + "'s alert history"));
        inv.setItem(13, createItem(Material.PAPER, "§dDupeIP", "Check duplicate IPs for " + target.getName()));
        inv.setItem(14, createItem(Material.GRAY_STAINED_GLASS_PANE, "§7SS", "Coming soon"));
        staffer.openInventory(inv);
    }

    private void openBanTypeGUI(Player staffer, String targetName) {
        Inventory inv = Bukkit.createInventory(null, 27, BAN_TYPE + targetName);
        fillBorders(inv, Material.BLACK_STAINED_GLASS_PANE);
        inv.setItem(11, createItem(Material.CLOCK, "§eTemporary Ban", "Ban for a set duration"));
        inv.setItem(13, createItem(Material.BARRIER, "§cPermanent Ban", "Ban permanently"));
        inv.setItem(15, createItem(Material.ANVIL, "§dDevice Ban", "Ban by device + IP" + (DURATIONS.isEmpty() ? "" : " (with duration)")));
        staffer.openInventory(inv);
    }

    private void openDurationGUI(Player staffer, String targetName) {
        Inventory inv = Bukkit.createInventory(null, 27, DURATION + targetName);
        fillBorders(inv, Material.BLACK_STAINED_GLASS_PANE);
        int idx = 9;
        for (var entry : DURATIONS.entrySet()) {
            inv.setItem(idx, createItem(DUR_MATERIALS[idx - 9], "§e" + entry.getValue(), "§7/" + entry.getKey()));
            idx++;
        }
        staffer.openInventory(inv);
    }

    private void openReasonGUI(Player staffer, String targetName) {
        Inventory inv = Bukkit.createInventory(null, 27, REASON + targetName);
        fillBorders(inv, Material.BLACK_STAINED_GLASS_PANE);
        for (int i = 0; i < REASONS.length; i++)
            inv.setItem(i + 9, createItem(REASON_MATERIALS[i], "§e" + REASONS[i], "§7Click to select"));
        staffer.openInventory(inv);
    }

    private void openConfirmGUI(Player staffer, String targetName, BanData data) {
        StringBuilder info = new StringBuilder("§7Summary:\n");
        info.append("§7Player: §f").append(targetName).append("\n");
        info.append("§7Type: §f").append(data.type()).append("\n");
        if (data.duration() != null) info.append("§7Duration: §f").append(data.duration()).append("\n");
        info.append("§7Reason: §f").append(data.reason());

        Inventory inv = Bukkit.createInventory(null, 27, CONFIRM + targetName);
        fillBorders(inv, Material.BLACK_STAINED_GLASS_PANE);
        ItemStack green = createItem(Material.LIME_STAINED_GLASS_PANE, "§a§lCONFIRM", "Execute this punishment");
        ItemMeta meta = green.getItemMeta();
        if (meta != null) { meta.setLore(List.of(info.toString().split("\n"))); green.setItemMeta(meta); }
        ItemStack red = createItem(Material.RED_STAINED_GLASS_PANE, "§c§lCANCEL", "Abort this punishment");

        for (int i = 9; i <= 13; i++) inv.setItem(i, green);
        for (int i = 14; i < 18; i++) inv.setItem(i, red);
        inv.setItem(22, createItem(Material.BARRIER, "§c§lCLOSE", "Close this menu"));
        staffer.openInventory(inv);
    }

    private void executePunishment(Player staffer, BanData data) {
        String cmd;
        if ("TEMPBAN".equals(data.type())) {
            cmd = "tempban " + data.targetName() + " " + data.duration() + " " + data.reason();
        } else if ("BAN".equals(data.type())) {
            cmd = "ban " + data.targetName() + " " + data.reason();
        } else {
            cmd = "deviceban " + data.targetName() + " " + data.reason() + (data.duration() != null ? " " + data.duration() : "");
        }
        Bukkit.dispatchCommand(staffer, cmd);
        staffer.sendMessage("§8[§bKryonAC§8] §aPunishment executed: §f" + data.type() + " §afor §f" + data.targetName());
    }

    @EventHandler
    public void onInventoryClick(InventoryClickEvent event) {
        if (!(event.getWhoClicked() instanceof Player p)) return;
        String title = event.getView().getTitle();

        if (title.startsWith(PREFIX)) {
            event.setCancelled(true);
            String targetName = title.substring(PREFIX.length());
            Player target = Bukkit.getPlayerExact(targetName);
            if (target == null) {
                p.closeInventory();
                p.sendMessage("§cPlayer is no longer online.");
                return;
            }
            switch (event.getSlot()) {
                case 10 -> p.setSpectatorTarget(target);
                case 11 -> openBanTypeGUI(p, targetName);
                case 12 -> { p.closeInventory(); Bukkit.dispatchCommand(p, "aclogs " + targetName); }
                case 13 -> { p.closeInventory(); Bukkit.dispatchCommand(p, "dupeip " + targetName); }
            }
            return;
        }

        if (title.startsWith(BAN_TYPE)) {
            event.setCancelled(true);
            String targetName = title.substring(BAN_TYPE.length());
            String type = switch (event.getSlot()) {
                case 11 -> "TEMPBAN";
                case 13 -> "BAN";
                case 15 -> "DEVICEBAN";
                default -> null;
            };
            if (type == null) return;
            banData.put(p.getUniqueId(), new BanData(targetName, type, null, null));
            if ("TEMPBAN".equals(type) || "DEVICEBAN".equals(type)) {
                openDurationGUI(p, targetName);
            } else {
                openReasonGUI(p, targetName);
            }
            return;
        }

        if (title.startsWith(DURATION)) {
            event.setCancelled(true);
            String targetName = title.substring(DURATION.length());
            var keys = DURATIONS.keySet().toArray(new String[0]);
            int idx = event.getSlot() - 9;
            if (idx < 0 || idx >= keys.length) return;
            String duration = keys[idx];
            BanData data = banData.get(p.getUniqueId());
            if (data == null) return;
            banData.put(p.getUniqueId(), data.withDuration(duration));
            openReasonGUI(p, targetName);
            return;
        }

        if (title.startsWith(REASON)) {
            event.setCancelled(true);
            String targetName = title.substring(REASON.length());
            int idx = event.getSlot() - 9;
            if (idx < 0 || idx >= REASONS.length) return;
            String reason = REASONS[idx];
            BanData data = banData.get(p.getUniqueId());
            if (data == null) return;
            banData.put(p.getUniqueId(), data.withReason(reason));
            openConfirmGUI(p, targetName, data.withReason(reason));
            return;
        }

        if (title.startsWith(CONFIRM)) {
            event.setCancelled(true);
            String targetName = title.substring(CONFIRM.length());
            int slot = event.getSlot();
            p.closeInventory();
            if (slot >= 9 && slot <= 13) {
                BanData data = banData.remove(p.getUniqueId());
                if (data != null) executePunishment(p, data);
            } else {
                banData.remove(p.getUniqueId());
                p.sendMessage("§8[§bKryonAC§8] §cPunishment cancelled.");
            }
        }
    }

    private void fillBorders(Inventory inv, Material mat) {
        ItemStack filler = createItem(mat, " ", null);
        for (int i = 0; i < 9; i++) inv.setItem(i, filler);
        for (int i = 18; i < 27; i++) inv.setItem(i, filler);
    }

    @EventHandler
    public void onPlayerQuit(PlayerQuitEvent event) {
        banData.remove(event.getPlayer().getUniqueId());
    }

    private ItemStack createItem(Material material, String name, String lore) {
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
