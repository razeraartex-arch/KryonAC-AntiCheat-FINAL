package com.kryonac.kryonAC.protection;

import org.bukkit.ChatColor;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.player.AsyncPlayerChatEvent;

public class ChatColorizer implements Listener {

    @EventHandler(priority = EventPriority.LOWEST)
    public void onAsyncPlayerChat(AsyncPlayerChatEvent event) {
        String msg = event.getMessage();

        // Translate &#RRGGBB → §x§R§R§G§G§B§B
        msg = msg.replaceAll("&#([0-9a-fA-F])([0-9a-fA-F])([0-9a-fA-F])([0-9a-fA-F])([0-9a-fA-F])([0-9a-fA-F])",
            "§x§$1§$2§$3§$4§$5§$6");

        // Translate <#RRGGBB> → §x§R§R§G§G§B§B
        msg = msg.replaceAll("<#([0-9a-fA-F])([0-9a-fA-F])([0-9a-fA-F])([0-9a-fA-F])([0-9a-fA-F])([0-9a-fA-F])>",
            "§x§$1§$2§$3§$4§$5§$6");

        // Translate & codes → § codes (only when followed by valid color char)
        msg = ChatColor.translateAlternateColorCodes('&', msg);

        event.setMessage(msg);
    }
}
