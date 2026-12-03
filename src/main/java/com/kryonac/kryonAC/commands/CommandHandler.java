package com.kryonac.kryonAC.commands;

import org.bukkit.entity.Player;
import java.util.List;

public interface CommandHandler {
    boolean handle(Player p, String[] args);
    default List<String> tabComplete(String[] args) { return List.of(); }
}
