package com.kryonac.kryonAC.utils;

import org.bukkit.ChatColor;
import org.bukkit.configuration.file.FileConfiguration;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.plugin.java.JavaPlugin;
import org.bukkit.entity.Player;

import java.io.File;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

public class LanguageManager {

    private final JavaPlugin plugin;
    private final Map<String, FileConfiguration> languages = new ConcurrentHashMap<>();
    private final Map<UUID, String> playerLanguages = new ConcurrentHashMap<>();
    private String currentLanguage = "en";

    public LanguageManager(JavaPlugin plugin) {
        this.plugin = plugin;
        loadAllLanguages();
    }

    private void loadAllLanguages() {
        languages.clear();
        String[] langs = {"en", "it", "es", "fr", "de", "pt", "ru", "ja", "zh", "ar", "et", "in"};

        for (String lang : langs) {
            File langFile = new File(plugin.getDataFolder(), "languages" + File.separator + lang + ".yml");
            if (!langFile.exists()) {
                plugin.saveResource("languages/" + lang + ".yml", false);
            }
            languages.put(lang, YamlConfiguration.loadConfiguration(langFile));
        }
    }

    /**
     * Returns the language associated with the player (e.g., "it")
     * This fixes an error in SuperThanksCommand
     */
    public String getPlayerLanguage(Player player) {
        if (player == null) return currentLanguage;
        return playerLanguages.getOrDefault(player.getUniqueId(), currentLanguage);
    }

    public String getMessage(Player player, String path) {
        String lang = getPlayerLanguage(player);
        FileConfiguration config = languages.get(lang);
        if (config == null) config = languages.get("en");

        String msg = config.getString(path);
        if (msg == null) {
            FileConfiguration enConfig = languages.get("en");
            if (enConfig != null) msg = enConfig.getString(path);
        }
        if (msg == null) return "§c[Missing: " + path + "]";

        return ChatColor.translateAlternateColorCodes('&', msg.replace("\\n", "\n"));
    }

    /**
     * Gets a message without a player (used for console or log)
     */
    public String getMessage(String path) {
        FileConfiguration config = languages.get(currentLanguage);
        if (config == null) config = languages.get("en");
        String msg = config.getString(path, "§c[Missing: " + path + "]");
        return ChatColor.translateAlternateColorCodes('&', msg.replace("\\n", "\n"));
    }

    public void setPlayerLanguage(UUID uuid, String lang) {
        if (languages.containsKey(lang)) {
            playerLanguages.put(uuid, lang);
        }
    }

    public void removePlayer(UUID uuid) {
        playerLanguages.remove(uuid);
    }

    public boolean isValidLanguage(String lang) {
        return languages.containsKey(lang);
    }

    public void setLanguage(String lang) {
        if (languages.containsKey(lang)) this.currentLanguage = lang;
    }

    public void reloadLanguages() {
        loadAllLanguages();
    }
}