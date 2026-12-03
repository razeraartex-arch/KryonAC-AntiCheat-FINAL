package com.kryonac.kryonAC.services;

import com.kryonac.kryonAC.KryonAC;
import com.kryonac.kryonAC.utils.LanguageManager;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.file.YamlConfiguration;

import java.io.File;
import java.io.IOException;
import java.util.*;
import java.util.stream.Collectors;

public class ConfigService {

    private final KryonAC plugin;
    private LanguageManager languageManager;
    private Set<String> filteredWords = new HashSet<>();
    private String selectedLanguage;
    private YamlConfiguration detectionConfig;

    public ConfigService(KryonAC plugin) {
        this.plugin = plugin;
    }

    public void load() {
        plugin.saveDefaultConfig();
        plugin.saveResource("troubleshoot.yml", false);

        String[] resources = { "filter.yml", "detections.yml" };
        for (String res : resources) plugin.saveResource(res, false);
        reloadDetectionConfig();

        List<String> langs = Arrays.asList("en", "it", "es", "fr", "pt", "de", "ru", "et", "ja", "zh", "in", "ar");
        for (String lang : langs) plugin.saveResource("languages/" + lang + ".yml", false);

        selectedLanguage = plugin.getConfig().getString("language", "en");
        languageManager = new LanguageManager(plugin);
        languageManager.setLanguage(selectedLanguage);
        cacheFilteredWords();
    }

    private void reloadDetectionConfig() {
        File detectionFile = new File(plugin.getDataFolder(), "detections.yml");
        if (detectionFile.exists()) {
            this.detectionConfig = YamlConfiguration.loadConfiguration(detectionFile);
        } else {
            this.detectionConfig = new YamlConfiguration();
        }
    }

    /** Read a double threshold from detections.yml: <check>.<key> */
    public double getThreshold(String check, String key, double def) {
        return detectionConfig != null
            ? detectionConfig.getDouble(check + "." + key, def)
            : def;
    }

    /** Read an int threshold from detections.yml: <check>.<key> */
    public int getThresholdInt(String check, String key, int def) {
        return detectionConfig != null
            ? detectionConfig.getInt(check + "." + key, def)
            : def;
    }

    /** Read a long threshold from detections.yml: <check>.<key> */
    public long getThresholdLong(String check, String key, long def) {
        return detectionConfig != null
            ? detectionConfig.getLong(check + "." + key, def)
            : def;
    }

    /** Read a String threshold from detections.yml: <check>.<key> */
    public String getThresholdString(String check, String key, String def) {
        return detectionConfig != null
            ? detectionConfig.getString(check + "." + key, def)
            : def;
    }

    /** Get a ConfigurationSection from detections.yml */
    public ConfigurationSection getDetectionSection(String path) {
        return detectionConfig != null ? detectionConfig.getConfigurationSection(path) : null;
    }

    /** Get the raw detection YamlConfiguration (read-only access) */
    public YamlConfiguration getDetectionConfig() {
        return detectionConfig;
    }

    public void reload() {
        plugin.reloadConfig();
        reloadDetectionConfig();
        selectedLanguage = plugin.getConfig().getString("language", "en");
        if (languageManager != null) {
            languageManager.setLanguage(selectedLanguage);
            languageManager.reloadLanguages();
        }
        cacheFilteredWords();
    }

    public void cacheFilteredWords() {
        File filterFile = new File(plugin.getDataFolder(), "filter.yml");
        YamlConfiguration filterConfig = YamlConfiguration.loadConfiguration(filterFile);
        filteredWords.clear();
        ConfigurationSection filters = filterConfig.getConfigurationSection("filters");
        if (filters != null) {
            for (String lang : filters.getKeys(false)) {
                List<String> words = filters.getStringList(lang);
                if (words != null) {
                    for (String word : words) {
                        filteredWords.add(word.toLowerCase(Locale.ROOT));
                    }
                }
            }
        }
    }

    /**
     * Intelligent profanity filter with multiple evasion detection techniques.
     * Detects: direct matches, repeating letters (fffuuck), number substitutions (f4ck),
     * and typos via Levenshtein distance. But WON'T flag legit words.
     */
    public boolean isProfane(String message) {
        if (message == null || message.isEmpty()) return false;
        
        String normalized = java.text.Normalizer.normalize(message, java.text.Normalizer.Form.NFKC)
                .toLowerCase(java.util.Locale.ROOT);
        
        String[] words = normalized.split("[^a-zA-Z0-9àâäèéêëìîïòôöùûüæœç]+");
        
        for (String word : words) {
            if (word.isEmpty()) continue;
            
            String deRepeat = removeRepeatingLetters(word);
            String deObfuscated = removeNumberSubstitutions(deRepeat);
            
            if (filteredWords.contains(deObfuscated)) return true;
            
            for (String filtered : filteredWords) {
                if (Math.abs(deObfuscated.length() - filtered.length()) > 2) continue;
                
                int distance = getLevenshteinDistance(deObfuscated, filtered);
                int tolerance = filtered.length() <= 4 ? 1 : 2;
                
                if (distance <= tolerance && distance > 0 && isLikelyProfanity(filtered, deObfuscated, distance)) {
                    return true;
                }
            }
        }
        
        return false;
    }
    
    /** Remove repeating letters: fffuuuccckkk -> fuck */
    private String removeRepeatingLetters(String word) {
        if (word.length() <= 1) return word;
        StringBuilder sb = new StringBuilder();
        char prev = word.charAt(0);
        sb.append(prev);
        for (int i = 1; i < word.length(); i++) {
            char c = word.charAt(i);
            if (c != prev) { sb.append(c); prev = c; }
        }
        return sb.toString();
    }
    
    /** Remove number/symbol substitutions: f4ck, f*ck, @ss -> fuck, ass */
    private String removeNumberSubstitutions(String word) {
        return word.replace("0", "o").replace("1", "i").replace("3", "e")
                .replace("4", "a").replace("5", "s").replace("7", "t")
                .replace("8", "b").replace("9", "g").replace("*", "")
                .replace("@", "a").replace("!", "i").replace("$", "s")
                .replace("-", "").replace("_", "");
    }
    
    /** Verify Levenshtein match is profanity, not legit word like "duck", "bass", etc. */
    private boolean isLikelyProfanity(String filteredWord, String userWord, int distance) {
        if (filteredWord.length() <= 3) {
            return distance <= 1 && !isCommonLegitWord(userWord);
        }
        return !isCommonLegitWord(userWord);
    }
    
    /** Common legit words to prevent false positives */
    private boolean isCommonLegitWord(String word) {
        Set<String> legit = new HashSet<>(Arrays.asList(
                "bass", "bell", "duck", "bust", "funk", "puss", "till", "mule",
                "damn", "heck", "frick", "hug", "tuck", "luck", "buck", "suck",
                "yuck", "punk", "dunk", "junk", "bunk", "sink", "link", "miss",
                "hiss", "kiss", "piss", "fuss", "muss", "herb", "nit", "grin"
        ));
        return legit.contains(word);
    }

    public int getLevenshteinDistance(String a, String b) {
        if (a == null || b == null) return -1;
        if (a.isEmpty()) return b.length();
        if (b.isEmpty()) return a.length();

        int[] costs = new int[b.length() + 1];
        for (int j = 0; j <= b.length(); j++) costs[j] = j;

        for (int i = 1; i <= a.length(); i++) {
            costs[0] = i;
            int nw = i - 1;
            for (int j = 1; j <= b.length(); j++) {
                int cj = Math.min(1 + Math.min(costs[j], costs[j - 1]), a.charAt(i - 1) == b.charAt(j - 1) ? nw : nw + 1);
                nw = costs[j];
                costs[j] = cj;
            }
        }
        return costs[b.length()];
    }

    public LanguageManager getLanguageManager() {
        return languageManager;
    }

    public Set<String> getFilteredWords() {
        return filteredWords;
    }

    public String getSelectedLanguage() {
        return selectedLanguage;
    }

    public void setSelectedLanguage(String lang) {
        this.selectedLanguage = lang;
        plugin.getConfig().set("language", lang);
        plugin.saveConfig();
    }

    public long getMaxPPS() {
        return plugin.getConfig().getLong("max-pps", 500);
    }

    public void setMaxPPS(long maxPPS) {
        plugin.getConfig().set("max-pps", maxPPS);
        plugin.saveConfig();
    }

    public boolean isAlertDelayEnabled() {
        return plugin.getConfig().getBoolean("alert-delay", false);
    }

    public long getAlertCooldown() {
        return plugin.getConfig().getLong("cooldown", 1000);
    }

    public int getCheckInterval(String group) {
        return plugin.getConfig().getInt("check-intervals." + group, 0);
    }

    public String protocolToVersion(int protocol) {
        return switch (protocol) {
            case 776 -> "26.2";
            case 775 -> "26.1.x";
            case 774 -> "1.21.11";
            case 773 -> "1.21.9 / 1.21.10";
            case 772 -> "1.21.7 / 1.21.8";
            case 771 -> "1.21.6";
            case 770 -> "1.21.5";
            case 769 -> "1.21.4";
            case 768 -> "1.21.2 / 1.21.3";
            case 767 -> "1.21 / 1.21.1";
            case 766 -> "1.20.5 / 1.20.6";
            case 765 -> "1.20.3 / 1.20.4";
            case 764 -> "1.20.2";
            case 763 -> "1.20 / 1.20.1";
            case 762 -> "1.19.4";
            case 761 -> "1.19.3";
            case 760 -> "1.19.1 / 1.19.2";
            case 759 -> "1.19";
            case 758 -> "1.18.2";
            case 757 -> "1.18 / 1.18.1";
            case 756 -> "1.17.1";
            case 755 -> "1.17";
            case 754 -> "1.16.4 / 1.16.5";
            case 753 -> "1.16.3";
            case 751 -> "1.16.2";
            case 736 -> "1.16.1";
            case 735 -> "1.16";
            case 578 -> "1.15.2";
            case 575 -> "1.15.1";
            case 573 -> "1.15";
            case 498 -> "1.14.4";
            case 490 -> "1.14.3";
            case 485 -> "1.14.2";
            case 480 -> "1.14.1";
            case 477 -> "1.14";
            case 404 -> "1.13.2";
            case 401 -> "1.13.1";
            case 393 -> "1.13";
            case 340 -> "1.12.2";
            case 338 -> "1.12.1";
            case 335 -> "1.12";
            case 316 -> "1.11.2";
            case 315 -> "1.11";
            case 210 -> "1.10.x";
            case 110 -> "1.9.3 / 1.9.4";
            case 109 -> "1.9.2";
            case 108 -> "1.9.1";
            case 107 -> "1.9";
            case 47 -> "1.8.x";
            case 5 -> "1.7.6 - 1.7.10";
            case 4 -> "1.7.2 - 1.7.5";
            default -> "Protocol " + protocol;
        };
    }
}