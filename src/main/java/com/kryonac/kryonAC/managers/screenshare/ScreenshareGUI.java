package com.kryonac.kryonAC.managers.screenshare;

import com.kryonac.kryonAC.KryonAC;
import com.kryonac.kryonAC.utils.KryonLogger;
import org.bukkit.Bukkit;
import org.bukkit.Material;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.inventory.InventoryClickEvent;
import org.bukkit.event.inventory.InventoryDragEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.ItemMeta;
import org.bukkit.inventory.meta.SkullMeta;

import java.text.SimpleDateFormat;
import java.util.*;

public class ScreenshareGUI implements Listener {

    private static final String PREFIX = "§8[§bKryonAC§8] ";

    private final KryonAC plugin;
    private ScreenshareController controller;
    private final Map<UUID, String> selectedPlayer = new HashMap<>();
    private final Map<UUID, String> viewingEvidence = new HashMap<>();

    // ── GUI size constants ──
    private static final int PLAYER_SELECTOR_SIZE = 54;
    private static final int TOOLS_SIZE = 54;
    private static final int INVENTORY_SIZE = 45;
    private static final int ENDER_CHEST_SIZE = 27;
    private static final int PUNISH_SIZE = 27;
    private static final int LOG_SIZE = 54;

    public ScreenshareGUI(KryonAC plugin) {
        this.plugin = plugin;
        Bukkit.getPluginManager().registerEvents(this, plugin);
    }

    public void setController(ScreenshareController controller) {
        this.controller = controller;
    }

    // ═══════════════════════════════════════════
    //  PLAYER SELECTOR — rich info per player
    // ═══════════════════════════════════════════

    public void openPlayerSelector(Player staffer) {
        Inventory inv = Bukkit.createInventory(null, PLAYER_SELECTOR_SIZE, "§0SS ▸ Select Player");
        int slot = 0;
        for (Player online : Bukkit.getOnlinePlayers()) {
            if (online == staffer) continue;
            boolean alreadySS = controller.isScreensharing(online.getUniqueId());
            if (slot >= 45) break; // leave last row for decoration

            ItemStack item = new ItemStack(alreadySS ? Material.REDSTONE_BLOCK : Material.PLAYER_HEAD);
            ItemMeta meta = item.getItemMeta();
            if (meta != null) {
                String status = alreadySS ? "§c§lIN SCREENSHARE" : "§a§lAVAILABLE";
                meta.setDisplayName(alreadySS ? "§c" + online.getName() : "§a" + online.getName());
                meta.setLore(Arrays.asList(
                    "§8» " + status,
                    "",
                    "§7● §fPing: §e" + online.getPing() + "ms",
                    "§7● §fWorld: §7" + online.getWorld().getName(),
                    "§7● §fGamemode: §7" + online.getGameMode().name(),
                    "",
                    alreadySS ? "§cAlready in screenshare" : "§eClick to start screenshare"
                ));
                item.setItemMeta(meta);
            }
            inv.setItem(slot++, item);
        }
        // Decorative bottom row
        ItemStack info = createItem(Material.ENDER_PEARL, "§b§lSS Manager",
            List.of("§7Online: §f" + Bukkit.getOnlinePlayers().size(), "§7Active SS: §e" + controller.getActiveSessionCount()));
        inv.setItem(49, info);
        fillRow(inv, 45, 54, Material.BLACK_STAINED_GLASS_PANE, " ");
        staffer.openInventory(inv);
    }

    // ═══════════════════════════════════════════
    //  WORLD SELECTOR
    // ═══════════════════════════════════════════

    public void openWorldSelector(Player staffer, Player target) {
        Inventory inv = Bukkit.createInventory(null, 27, "§0SS ▸ Select World");
        int slot = 0;
        for (String worldName : Bukkit.getWorlds().stream().map(w -> w.getName()).sorted().toArray(String[]::new)) {
            if (slot >= 18) break;
            ItemStack item = new ItemStack(Material.GRASS_BLOCK);
            ItemMeta meta = item.getItemMeta();
            if (meta != null) {
                meta.setDisplayName("§a" + worldName);
                meta.setLore(Arrays.asList(
                    "§7Target: §f" + target.getName(),
                    "§7Ping: §e" + target.getPing() + "ms",
                    "",
                    "§eClick to start SS in this world"
                ));
                item.setItemMeta(meta);
            }
            inv.setItem(slot++, item);
        }
        fillRow(inv, 18, 27, Material.BLACK_STAINED_GLASS_PANE, " ");
        selectedPlayer.put(staffer.getUniqueId(), target.getName());
        staffer.openInventory(inv);
    }

    // ═══════════════════════════════════════════
    //  MAIN CONTROL PANEL (54-slot)
    // ═══════════════════════════════════════════

    public void openControlPanel(Player staffer) {
        Inventory inv = Bukkit.createInventory(null, 27, "§0SS ▸ Control Panel");
        inv.setItem(11, createItem(Material.GREEN_CONCRETE, "§a§lStart New SS",
            List.of("§7Open player selector", "", "§eClick to start")));
        inv.setItem(13, createItem(Material.BOOK, "§b§lActive Sessions",
            List.of("§7Total: §e" + controller.getActiveSessionCount(), "", "§eClick to view")));
        inv.setItem(15, createItem(Material.RED_CONCRETE, "§c§lEnd All",
            List.of("§7End all active screenshares", "", "§cClick to end all")));
        inv.setItem(22, createItem(Material.ENDER_PEARL, "§7Stats",
            List.of("§7Active: §e" + controller.getActiveSessionCount(), "§7Online: §e" + Bukkit.getOnlinePlayers().size())));
        staffer.openInventory(inv);
    }

    // ═══════════════════════════════════════════
    //  TOOLS GUI (54-slot) — main SS panel
    // ═══════════════════════════════════════════

    public void openToolsGUI(Player staffer, Player target) {
        Inventory inv = Bukkit.createInventory(null, TOOLS_SIZE, "§0SS ▸ " + target.getName());
        ScreenshareSession session = controller.getSession(target.getUniqueId());

        // Row 0: decorative header
        ItemStack header = createItem(Material.PLAYER_HEAD, "§b§l" + target.getName(),
            List.of("§7Ping: §e" + target.getPing() + "ms",
                    "§7World: §7" + target.getWorld().getName(),
                    "§7Started: §e" + new SimpleDateFormat("HH:mm:ss").format(new Date()),
                    "§7Duration: §e" + (session != null ? session.getDurationString() : "?")));
        inv.setItem(4, header);

        // Row 1: investigation tools
        inv.setItem(9,  createItem(Material.CHEST,          "§e§lInventory",
            List.of("§7View " + target.getName() + "'s inventory", "", "§eClick to open")));
        inv.setItem(10, createItem(Material.ENDER_CHEST,    "§d§lEnder Chest",
            List.of("§7View " + target.getName() + "'s ender chest", "", "§eClick to open")));
        inv.setItem(11, createItem(Material.DIAMOND_CHESTPLATE, "§6§lArmor",
            List.of("§7View equipped armor items", "", "§eClick to open")));
        inv.setItem(12, createItem(Material.PACKED_ICE,     "§b§lFreeze Toggle",
            List.of("§7Current: " + (controller.isFrozen(target.getUniqueId()) ? "§aFrozen" : "§cUnfrozen"),
                    "", "§eClick to toggle")));
        inv.setItem(13, createItem(Material.COMPASS,        "§a§lTeleport",
            List.of("§7Teleport to " + target.getName(), "", "§eClick to teleport")));
        inv.setItem(14, createItem(Material.WRITABLE_BOOK,  "§d§lChat Log",
            List.of("§7View chat messages during SS", "", "§eClick to view")));
        inv.setItem(15, createItem(Material.COMMAND_BLOCK,  "§5§lCommand Log",
            List.of("§7View commands run during SS", "", "§eClick to view")));
        inv.setItem(16, createItem(Material.BOOK,           "§b§lProcess List",
            List.of("§7Check running processes", "§7on " + target.getName() + "'s client", "", "§7(Manual check)")));
        inv.setItem(17, createItem(Material.FIREWORK_ROCKET,"§a§lEffects",
            List.of("§7Toggle freeze particles", "", "§eClick to toggle")));

        // Row 2: punishment & session control
        inv.setItem(18, createItem(Material.IRON_SWORD,     "§c§lKick",
            List.of("§7Kick " + target.getName(), "", "§cClick to kick")));
        inv.setItem(19, createItem(Material.GOLDEN_SWORD,   "§6§lTemp Ban",
            List.of("§7Ban " + target.getName() + " temporarily", "", "§eClick for menu")));
        inv.setItem(20, createItem(Material.DIAMOND_SWORD,  "§4§lPerm Ban",
            List.of("§7Permanently ban " + target.getName(), "", "§cClick to ban")));
        inv.setItem(22, createItem(Material.PAPER,          "§7Session Info",
            List.of("§7Player: §f" + target.getName(),
                    "§7Ping: §e" + target.getPing() + "ms",
                    "§7World: §e" + target.getWorld().getName(),
                    "§7Time: §e" + new SimpleDateFormat("HH:mm:ss").format(new Date()))));
        inv.setItem(24, createItem(Material.BARRIER,        "§c§lEnd SS",
            List.of("§7Unfreeze + teleport back", "", "§cClick to end")));

        // Decorative borders
        fillBorders54(inv);
        staffer.openInventory(inv);
    }

    // ═══════════════════════════════════════════
    //  INVENTORY VIEWER (45-slot)
    // ═══════════════════════════════════════════

    public void openInventoryView(Player staffer, Player target) {
        Inventory inv = Bukkit.createInventory(null, INVENTORY_SIZE, "§0" + target.getName() + " ▸ Inventory");
        ItemStack[] contents = target.getInventory().getContents();
        for (int i = 0; i < 36 && i < contents.length; i++) {
            if (contents[i] != null) inv.setItem(i, contents[i]);
        }
        inv.setItem(36, target.getInventory().getHelmet());
        inv.setItem(37, target.getInventory().getChestplate());
        inv.setItem(38, target.getInventory().getLeggings());
        inv.setItem(39, target.getInventory().getBoots());
        inv.setItem(40, target.getInventory().getItemInOffHand());
        staffer.openInventory(inv);
    }

    // ═══════════════════════════════════════════
    //  ENDER CHEST VIEWER (27-slot)
    // ═══════════════════════════════════════════

    public void openEnderChestView(Player staffer, Player target) {
        Inventory inv = Bukkit.createInventory(null, ENDER_CHEST_SIZE, "§0" + target.getName() + " ▸ Ender Chest");
        ItemStack[] contents = target.getEnderChest().getContents();
        for (int i = 0; i < contents.length && i < 27; i++) {
            if (contents[i] != null) inv.setItem(i, contents[i]);
        }
        staffer.openInventory(inv);
    }

    // ═══════════════════════════════════════════
    //  CHAT LOG VIEWER (54-slot, paginated)
    // ═══════════════════════════════════════════

    public void openChatLog(Player staffer, Player target) {
        ScreenshareSession session = controller.getSession(target.getUniqueId());
        if (session == null) return;
        List<String> log = session.getChatLog();
        Inventory inv = Bukkit.createInventory(null, LOG_SIZE, "§0" + target.getName() + " ▸ Chat Log");
        viewingEvidence.put(staffer.getUniqueId(), "chat:" + target.getName());

        int slot = 0;
        for (int i = Math.max(0, log.size() - 45); i < log.size() && slot < 45; i++) {
            String line = log.get(i);
            ItemStack item = createItem(Material.PAPER, "§7" + line,
                List.of("§8#" + i));
            inv.setItem(slot++, item);
        }
        inv.setItem(49, createItem(Material.ARROW, "§eBack to Tools",
            List.of("§7Click to return")));
        fillRow(inv, 45, 54, Material.BLACK_STAINED_GLASS_PANE, " ");
        staffer.openInventory(inv);
    }

    // ═══════════════════════════════════════════
    //  COMMAND LOG VIEWER (54-slot, paginated)
    // ═══════════════════════════════════════════

    public void openCommandLog(Player staffer, Player target) {
        ScreenshareSession session = controller.getSession(target.getUniqueId());
        if (session == null) return;
        List<String> log = session.getCommandLog();
        Inventory inv = Bukkit.createInventory(null, LOG_SIZE, "§0" + target.getName() + " ▸ Command Log");
        viewingEvidence.put(staffer.getUniqueId(), "cmd:" + target.getName());

        int slot = 0;
        for (int i = Math.max(0, log.size() - 45); i < log.size() && slot < 45; i++) {
            String line = log.get(i);
            ItemStack item = createItem(Material.COMMAND_BLOCK, "§5" + line,
                List.of("§8#" + i));
            inv.setItem(slot++, item);
        }
        inv.setItem(49, createItem(Material.ARROW, "§eBack to Tools",
            List.of("§7Click to return")));
        fillRow(inv, 45, 54, Material.BLACK_STAINED_GLASS_PANE, " ");
        staffer.openInventory(inv);
    }

    // ═══════════════════════════════════════════
    //  QUICK PUNISH GUI (27-slot)
    // ═══════════════════════════════════════════

    public void openQuickPunish(Player staffer, Player target, String type) {
        ScreenshareSession session = controller.getSession(target.getUniqueId());
        Inventory inv = Bukkit.createInventory(null, PUNISH_SIZE, "§0Punish ▸ " + target.getName());

        inv.setItem(4, createItem(Material.PLAYER_HEAD, "§c§l" + target.getName(),
            List.of("§7Type: " + type, "§7Verdict: §e" + (session != null ? session.getVerdict() : "none"))));

        if (type.equals("ban")) {
            inv.setItem(11, createItem(Material.RED_WOOL, "§c§lPerm Ban",
                List.of("§7Permanent ban", "§cClick to confirm")));
            inv.setItem(12, createItem(Material.ORANGE_WOOL, "§6§l7d Ban",
                List.of("§7Duration: 7 days", "§eClick to confirm")));
            inv.setItem(13, createItem(Material.YELLOW_WOOL, "§e§l30d Ban",
                List.of("§7Duration: 30 days", "§eClick to confirm")));
            inv.setItem(14, createItem(Material.LIME_WOOL, "§a§lKick",
                List.of("§7Kick the player", "§aClick to confirm")));
        } else {
            inv.setItem(11, createItem(Material.RED_WOOL, "§c§lKick",
                List.of("§7Kick " + target.getName(), "§cClick to confirm")));
            inv.setItem(13, createItem(Material.YELLOW_WOOL, "§e§lWarn",
                List.of("§7Send a warning", "§eClick to confirm")));
        }

        inv.setItem(22, createItem(Material.ARROW, "§eBack to Tools",
            List.of("§7Click to return")));
        fillRow(inv, 18, 27, Material.BLACK_STAINED_GLASS_PANE, " ");
        staffer.openInventory(inv);
    }

    // ═══════════════════════════════════════════
    //  GET TARGET FROM TITLE HELPER
    // ═══════════════════════════════════════════

    private Player getTargetFromTitle(String title) {
        if (title.contains("▸")) {
            String[] parts = title.split("▸");
            if (parts.length >= 2) {
                String name = parts[1].trim();
                // Remove prefix codes if any
                if (name.length() > 2 && name.charAt(0) == '\u00A7') name = name.substring(2);
                return Bukkit.getPlayer(name);
            }
        }
        if (title.startsWith("§0SS ▸ ")) {
            String name = title.replace("§0SS ▸ ", "").trim();
            return Bukkit.getPlayer(name);
        }
        return null;
    }

    // ═══════════════════════════════════════════
    //  HELPERS
    // ═══════════════════════════════════════════

    private void fillBorders54(Inventory inv) {
        ItemStack filler = createItem(Material.BLACK_STAINED_GLASS_PANE, " ");
        for (int i = 0; i < 9; i++) inv.setItem(i, filler);
        for (int i = 45; i < 54; i++) inv.setItem(i, filler);
    }

    private void fillRow(Inventory inv, int start, int end, Material mat, String name) {
        ItemStack filler = createItem(mat, name);
        for (int i = start; i < end; i++) inv.setItem(i, filler);
    }

    private ItemStack createItem(Material material, String name) {
        return createItem(material, name, null);
    }

    private ItemStack createItem(Material material, String name, List<String> lore) {
        ItemStack item = new ItemStack(material);
        ItemMeta meta = item.getItemMeta();
        if (meta != null) {
            meta.setDisplayName(name);
            if (lore != null) meta.setLore(lore);
            item.setItemMeta(meta);
        }
        return item;
    }

    // ═══════════════════════════════════════════
    //  INVENTORY CLICK HANDLER
    // ═══════════════════════════════════════════

    @EventHandler
    public void onInventoryClick(InventoryClickEvent event) {
        String title = event.getView().getTitle();
        if (event.getCurrentItem() == null || !event.getCurrentItem().hasItemMeta()) return;

        Player staffer = (Player) event.getWhoClicked();
        String itemName = event.getCurrentItem().getItemMeta().getDisplayName();

        // ── Player selector ──
        if (title.contains("▸ Select Player")) {
            event.setCancelled(true);
            if (event.getCurrentItem().getType() == Material.PLAYER_HEAD || event.getCurrentItem().getType() == Material.REDSTONE_BLOCK) {
                String playerName = itemName.replace("§a", "").replace("§c", "");
                Player target = Bukkit.getPlayer(playerName);
                if (target != null && !controller.isScreensharing(target.getUniqueId())) {
                    openWorldSelector(staffer, target);
                }
            }
            return;
        }

        // ── World selector ──
        if (title.contains("▸ Select World")) {
            event.setCancelled(true);
            if (event.getCurrentItem().getType() == Material.GRASS_BLOCK) {
                String worldName = itemName.replace("§a", "");
                String targetName = selectedPlayer.get(staffer.getUniqueId());
                Player target = Bukkit.getPlayer(targetName);
                if (target != null) {
                    controller.startScreenshare(staffer.getUniqueId(), target.getUniqueId());
                    staffer.closeInventory();
                }
            }
            return;
        }

        // ── Control panel ──
        if (title.contains("▸ Control Panel")) {
            event.setCancelled(true);
            if (itemName.contains("Start New SS")) {
                openPlayerSelector(staffer);
            } else if (itemName.contains("End All")) {
                controller.unfreezeAll();
                staffer.sendMessage(PREFIX + "§cAll screenshares ended.");
                staffer.closeInventory();
            }
            return;
        }

        // ── Inventory / Ender Chest view ──
        if (title.contains("▸ Inventory") || title.contains("▸ Ender Chest")) {
            event.setCancelled(true);
            return;
        }

        // ── Main tools panel ──
        if (title.contains("▸") && !title.contains("Chat Log") && !title.contains("Command Log")
            && !title.contains("Punish") && !title.contains("Select")) {
            event.setCancelled(true);
            Player target = getTargetFromTitle(title);
            if (target == null) return;

            if (itemName.contains("Inventory")) {
                openInventoryView(staffer, target);
            } else if (itemName.contains("Ender Chest")) {
                openEnderChestView(staffer, target);
            } else if (itemName.contains("Armor")) {
                openInventoryView(staffer, target);
            } else if (itemName.contains("Freeze Toggle")) {
                if (controller.isFrozen(target.getUniqueId())) {
                    controller.stopScreenshare(target.getUniqueId());
                    staffer.sendMessage(PREFIX + "§aUnfrozen §f" + target.getName());
                }
                staffer.closeInventory();
            } else if (itemName.contains("Teleport")) {
                staffer.teleport(target.getLocation());
                staffer.sendMessage(PREFIX + "§aTeleported to §f" + target.getName());
                staffer.closeInventory();
            } else if (itemName.contains("Chat Log")) {
                openChatLog(staffer, target);
            } else if (itemName.contains("Command Log")) {
                openCommandLog(staffer, target);
            } else if (itemName.contains("Process List")) {
                staffer.closeInventory();
                staffer.sendMessage(PREFIX + "§7Process list: check manually on the client.");
            } else if (itemName.contains("Effects")) {
                boolean current = plugin.getConfig().getBoolean("screenshare.effects", true);
                plugin.getConfig().set("screenshare.effects", !current);
                plugin.saveConfig();
                staffer.sendMessage(PREFIX + "§aEffects " + (!current ? "enabled" : "disabled"));
                openToolsGUI(staffer, target);
            } else if (itemName.contains("Kick")) {
                controller.stopScreenshare(target.getUniqueId());
                target.kickPlayer("§cYou have been kicked during screenshare investigation.");
                staffer.sendMessage(PREFIX + "§cKicked §f" + target.getName());
                staffer.closeInventory();
            } else if (itemName.contains("Temp Ban")) {
                openQuickPunish(staffer, target, "ban");
            } else if (itemName.contains("Perm Ban")) {
                Bukkit.dispatchCommand(staffer, "kryonac ban " + target.getName() + " Screenshare - Permanent ban");
                controller.stopScreenshare(target.getUniqueId());
                staffer.closeInventory();
            } else if (itemName.contains("End SS")) {
                controller.stopScreenshare(target.getUniqueId());
                staffer.closeInventory();
            }
            return;
        }

        // ── Chat Log viewer ──
        if (title.contains("▸ Chat Log") || title.contains("▸ Command Log")) {
            event.setCancelled(true);
            if (itemName.contains("Back to Tools")) {
                String key = viewingEvidence.get(staffer.getUniqueId());
                if (key != null) {
                    String[] parts = key.split(":");
                    if (parts.length >= 2) {
                        Player target = Bukkit.getPlayer(parts[1]);
                        if (target != null) openToolsGUI(staffer, target);
                    }
                }
            }
            return;
        }

        // ── Punish GUI ──
        if (title.contains("▸ " + "Punish") || title.contains("Punish ▸")) {
            event.setCancelled(true);
            Player target = getTargetFromTitle(title);
            if (target == null) return;

            if (itemName.contains("Back to Tools")) {
                openToolsGUI(staffer, target);
            } else if (itemName.contains("Perm Ban")) {
                Bukkit.dispatchCommand(staffer, "kryonac ban " + target.getName() + " Screenshare - Perm ban");
                controller.stopScreenshare(target.getUniqueId());
                staffer.closeInventory();
            } else if (itemName.contains("7d Ban")) {
                Bukkit.dispatchCommand(staffer, "kryonac tempban " + target.getName() + " 7d Screenshare - 7 day ban");
                controller.stopScreenshare(target.getUniqueId());
                staffer.closeInventory();
            } else if (itemName.contains("30d Ban")) {
                Bukkit.dispatchCommand(staffer, "kryonac tempban " + target.getName() + " 30d Screenshare - 30 day ban");
                controller.stopScreenshare(target.getUniqueId());
                staffer.closeInventory();
            } else if (itemName.contains("Kick")) {
                target.kickPlayer("§cKicked during screenshare investigation.");
                controller.stopScreenshare(target.getUniqueId());
                staffer.sendMessage(PREFIX + "§cKicked §f" + target.getName());
                staffer.closeInventory();
            }
            return;
        }
    }

    @EventHandler
    public void onPlayerQuit(PlayerQuitEvent event) {
        selectedPlayer.remove(event.getPlayer().getUniqueId());
        viewingEvidence.remove(event.getPlayer().getUniqueId());
    }

    @EventHandler
    public void onInventoryDrag(InventoryDragEvent event) {
        String title = event.getView().getTitle();
        if (title.contains("▸") ||
            title.contains("Select Player") || title.contains("Select World")) {
            event.setCancelled(true);
        }
    }
}
