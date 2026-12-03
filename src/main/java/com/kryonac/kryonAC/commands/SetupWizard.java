package com.kryonac.kryonAC.commands;

import com.kryonac.kryonAC.KryonAC;
import com.kryonac.kryonAC.auth.LoginAuthManager;
import net.md_5.bungee.api.chat.ClickEvent;
import net.md_5.bungee.api.chat.HoverEvent;
import net.md_5.bungee.api.chat.TextComponent;
import org.bukkit.configuration.file.FileConfiguration;
import org.bukkit.entity.Player;

import java.util.*;
import java.util.concurrent.ConcurrentHashMap;

public class SetupWizard {

    private final KryonAC plugin;
    private final Map<UUID, SetupState> sessions = new ConcurrentHashMap<>();
    private final Random random = new Random();

    private static final String PREFIX = "§8[§b⚙§8] §f";

    private enum Step {
        CREDENTIAL_USERNAME, CREDENTIAL_PASSWORD, CREDENTIAL_PIN,
        CHECKS_MODE, ALERTS, STAFF_CHAT,
        DISCORD, DISCORD_WEBHOOK, ANTIXRAY, XRAY_BEHAVIOR, LANGUAGE, CONFIRM, DONE
    }

    private static class SetupState {
        Step step;
        String checksMode = "balanced";
        boolean alertsEnabled = true;
        boolean discordEnabled = false;
        String discordWebhook = "";
        boolean antiXrayEnabled = false;
        boolean xrayBehaviorEnabled = true;
        String language = "en";

        String credUsername;
        String credPassword;
        String credPin;
    }

    public SetupWizard(KryonAC plugin) {
        this.plugin = plugin;
    }

    public void start(Player p) {
        if (sessions.containsKey(p.getUniqueId())) {
            p.sendMessage(PREFIX + "§eYou already have a setup in progress. Use §f/kryonac setup§e to restart.");
            return;
        }
        SetupState state = new SetupState();
        sessions.put(p.getUniqueId(), state);

        // Always start with credentials — even if already set, allow re-configuration
        askCredUsername(p);
    }

    public boolean handleClick(Player p, String action) {
        SetupState state = sessions.get(p.getUniqueId());
        if (state == null) return false;

        switch (action) {
            case "strict" -> { state.checksMode = "strict"; next(p); }
            case "balanced" -> { state.checksMode = "balanced"; next(p); }
            case "relaxed" -> { state.checksMode = "relaxed"; next(p); }

            case "alerts_on" -> { state.alertsEnabled = true; next(p); }
            case "alerts_off" -> { state.alertsEnabled = false; next(p); }

            case "discord_on" -> { state.discordEnabled = true; askDiscordWebhook(p); }
            case "discord_off" -> { state.discordEnabled = false; next(p); }

            case "ax_on" -> { state.antiXrayEnabled = true; next(p); }
            case "ax_off" -> { state.antiXrayEnabled = false; next(p); }

            case "xb_on" -> { state.xrayBehaviorEnabled = true; next(p); }
            case "xb_off" -> { state.xrayBehaviorEnabled = false; next(p); }

            case "lang_en" -> { state.language = "en"; next(p); }
            case "lang_it" -> { state.language = "it"; next(p); }
            case "lang_es" -> { state.language = "es"; next(p); }
            case "lang_fr" -> { state.language = "fr"; next(p); }
            case "lang_de" -> { state.language = "de"; next(p); }
            case "lang_pt" -> { state.language = "pt"; next(p); }
            case "lang_ru" -> { state.language = "ru"; next(p); }
            case "lang_et" -> { state.language = "et"; next(p); }
            case "lang_ja" -> { state.language = "ja"; next(p); }
            case "lang_zh" -> { state.language = "zh"; next(p); }
            case "lang_in" -> { state.language = "in"; next(p); }
            case "lang_ar" -> { state.language = "ar"; next(p); }

            case "apply" -> { apply(p); }
            case "cancel" -> { sessions.remove(p.getUniqueId()); p.sendMessage(PREFIX + "§cSetup cancelled."); }

            default -> { return false; }
        }
        return true;
    }

    public boolean handleChat(Player p, String message) {
        SetupState state = sessions.get(p.getUniqueId());
        if (state == null) return false;

        switch (state.step) {
            case CREDENTIAL_USERNAME -> {
                if (message.isEmpty()) {
                    p.sendMessage(PREFIX + "§cUsername cannot be empty. Try again:");
                    return true;
                }
                state.credUsername = message;
                askCredPassword(p);
                return true;
            }
            case CREDENTIAL_PASSWORD -> {
                state.credPassword = message;
                askCredPin(p);
                return true;
            }
            case CREDENTIAL_PIN -> {
                state.credPin = message;
                saveCredentials(p);
                return true;
            }
            case DISCORD_WEBHOOK -> {
                if (message.isEmpty() || (!message.startsWith("https://discord.com/api/webhooks/") && !message.startsWith("https://discordapp.com/api/webhooks/"))) {
                    p.sendMessage(PREFIX + "§cInvalid webhook URL. Paste the full Discord webhook URL:");
                    p.sendMessage(PREFIX + "§7It should start with §fhttps://discord.com/api/webhooks/");
                    return true;
                }
                state.discordWebhook = message;
                p.sendMessage(PREFIX + "§a§lWebhook URL saved!");
                next(p);
                return true;
            }
            default -> { return false; }
        }
    }

    private void saveCredentials(Player p) {
        SetupState state = sessions.get(p.getUniqueId());
        plugin.getLoginAuthManager().registerCredentials(p.getUniqueId(), state.credUsername, state.credPassword, state.credPin);
        p.sendMessage(PREFIX + "§a§lCredentials saved successfully!");
        p.sendMessage(PREFIX + "§7Now continue with the plugin configuration.");
        askChecksMode(p);
    }

    private void askCredUsername(Player p) {
        SetupState state = sessions.get(p.getUniqueId());
        state.step = Step.CREDENTIAL_USERNAME;
        p.sendMessage("");
        p.sendMessage("§8§m━━━━━━━━ §b§lKryonAC Setup §8§m━━━━━━━━");
        p.sendMessage(PREFIX + "§eWelcome to the KryonAC setup wizard!");
        p.sendMessage(PREFIX + "§eFirst, let's set up your staff login credentials.");
        p.sendMessage("");
        p.sendMessage(PREFIX + "§bChoose your login username:");
        p.sendMessage(PREFIX + "§7(Type it in chat)");
    }

    private void askCredPassword(Player p) {
        SetupState state = sessions.get(p.getUniqueId());
        state.step = Step.CREDENTIAL_PASSWORD;
        p.sendMessage(PREFIX + "§bNow, choose a password:");
        p.sendMessage(PREFIX + "§7(Type it in chat)");
    }

    private void askCredPin(Player p) {
        SetupState state = sessions.get(p.getUniqueId());
        state.step = Step.CREDENTIAL_PIN;
        p.sendMessage(PREFIX + "§bFinally, set your PIN:");
        p.sendMessage(PREFIX + "§7(Type it in chat)");
    }

    private void next(Player p) {
        SetupState state = sessions.get(p.getUniqueId());

        switch (state.step) {
            case CHECKS_MODE -> askAlerts(p);
            case ALERTS -> askDiscord(p);
            case DISCORD, DISCORD_WEBHOOK -> askAntiXray(p);
            case ANTIXRAY -> askXrayBehavior(p);
            case XRAY_BEHAVIOR -> askLanguage(p);
            case LANGUAGE -> askConfirm(p);
            default -> {}
        }
    }

    private void askChecksMode(Player p) {
        SetupState state = sessions.get(p.getUniqueId());
        state.step = Step.CHECKS_MODE;
        p.sendMessage("");
        p.sendMessage("§8§m━━━━━━━━ §b§lKryonAC Setup §8§m━━━━━━━━");
        p.sendMessage(PREFIX + "§7Which checks should be enabled? §cStrict §7activates all 39, §aRelaxed §7only the essential 9.");
        p.sendMessage("");
        sendButton(p, "§c Strict", "strict", "§7Enables ALL 39 checks — maximum detection, more false positives");
        sendButton(p, "§e Balanced", "balanced", "§7Keeps your current config.yml defaults (Recommended)");
        sendButton(p, "§a Relaxed", "relaxed", "§7Only fly, speed, killaura, reach, scaffold, phase, velocity, autoclicker, weirdpackets");
        p.sendMessage("");
    }

    private void askAlerts(Player p) {
        SetupState state = sessions.get(p.getUniqueId());
        state.step = Step.ALERTS;
        p.sendMessage("");
        p.sendMessage(PREFIX + "§7Enable chat alerts?");
        sendButton(p, "§a Yes, enable alerts", "alerts_on", "§7Staff receive alerts in chat");
        sendButton(p, "§c No, disable", "alerts_off", "§7Console only");
        p.sendMessage("");
    }

    private void askDiscord(Player p) {
        SetupState state = sessions.get(p.getUniqueId());
        state.step = Step.DISCORD;
        p.sendMessage("");
        p.sendMessage(PREFIX + "§7Will you configure a Discord webhook?");
        sendButton(p, "§a Yes, set webhook URL", "discord_on", "§7Paste the webhook URL in chat");
        sendButton(p, "§c No, no Discord", "discord_off", "§7In-game alerts only");
        p.sendMessage("");
    }

    private void askDiscordWebhook(Player p) {
        SetupState state = sessions.get(p.getUniqueId());
        state.step = Step.DISCORD_WEBHOOK;
        p.sendMessage("");
        p.sendMessage(PREFIX + "§7Paste your Discord webhook URL:");
        p.sendMessage(PREFIX + "§7(From Discord: Server Settings > Integrations > Webhooks > New)");
    }

    private void askAntiXray(Player p) {
        SetupState state = sessions.get(p.getUniqueId());
        state.step = Step.ANTIXRAY;
        p.sendMessage("");
        p.sendMessage(PREFIX + "§7Enable AntiXray (hide ores)?");
        sendButton(p, "§a Yes, enable", "ax_on", "§7Hides ores in chunk packets");
        sendButton(p, "§c No, disable", "ax_off", "§7No X-ray protection");
        p.sendMessage("");
    }

    private void askXrayBehavior(Player p) {
        SetupState state = sessions.get(p.getUniqueId());
        state.step = Step.XRAY_BEHAVIOR;
        p.sendMessage("");
        p.sendMessage(PREFIX + "§7Enable behavioral X-ray detection?");
        sendButton(p, "§a Yes, enable", "xb_on", "§7Analyzes suspicious mining patterns");
        sendButton(p, "§c No, disable", "xb_off", "§7Packet obfuscation only");
        p.sendMessage("");
    }

    private void askLanguage(Player p) {
        SetupState state = sessions.get(p.getUniqueId());
        state.step = Step.LANGUAGE;
        p.sendMessage("");
        p.sendMessage(PREFIX + "\u00a77Choose your language / Scegli la lingua:");
        p.sendMessage("");
        sendButton(p, "\u00a7aEnglish", "lang_en", "\u00a77English (default)");
        sendButton(p, "\u00a7eItaliano", "lang_it", "\u00a77Lingua italiana");
        sendButton(p, "\u00a7dEspa\u00f1ol", "lang_es", "\u00a77Idioma espa\u00f1ol");
        sendButton(p, "\u00a76Fran\u00e7ais", "lang_fr", "\u00a77Langue fran\u00e7aise");
        p.sendMessage("");
        sendButton(p, "\u00a7aDeutsch", "lang_de", "\u00a77Deutsche Sprache");
        sendButton(p, "\u00a7ePortugu\u00eas", "lang_pt", "\u00a77L\u00edngua portuguesa");
        sendButton(p, "\u00a7d\u0420\u0443\u0441\u0441\u043a\u0438\u0439", "lang_ru", "\u00a77\u0420\u0443\u0441\u0441\u043a\u0438\u0439 \u044f\u0437\u044b\u043a");
        sendButton(p, "\u00a76Eesti", "lang_et", "\u00a77Eesti keel");
        p.sendMessage("");
        sendButton(p, "\u00a7a\u65e5\u672c\u8a9e", "lang_ja", "\u00a77\u65e5\u672c\u8a9e");
        sendButton(p, "\u00a7e\u4e2d\u6587", "lang_zh", "\u00a77\u4e2d\u6587");
        sendButton(p, "\u00a7dBahasa Indonesia", "lang_in", "\u00a77Bahasa Indonesia");
        sendButton(p, "\u00a76\u0627\u0644\u0639\u0631\u0628\u064a\u0629", "lang_ar", "\u00a77\u0627\u0644\u0644\u063a\u0629 \u0627\u0644\u0639\u0631\u0628\u064a\u0629");
        p.sendMessage("");
    }

    private void askConfirm(Player p) {
        SetupState state = sessions.get(p.getUniqueId());
        state.step = Step.CONFIRM;
        p.sendMessage("");
        p.sendMessage("§8§m━━━━━━━━ §b§lSummary §8§m━━━━━━━━");
        sendInfo(p, "Mode", state.checksMode);
        sendInfo(p, "Chat Alerts", state.alertsEnabled ? "Yes" : "No");
        sendInfo(p, "Discord", state.discordEnabled ? (state.discordWebhook.isEmpty() ? "Yes (no URL)" : "Yes") : "No");
        if (state.discordEnabled && !state.discordWebhook.isEmpty()) {
            String masked = state.discordWebhook.length() > 40
                    ? state.discordWebhook.substring(0, 40) + "..." : state.discordWebhook;
            sendInfo(p, "Webhook", masked);
        }
        sendInfo(p, "AntiXray", state.antiXrayEnabled ? "Yes" : "No");
        sendInfo(p, "Xray Behavior", state.xrayBehaviorEnabled ? "Yes" : "No");
        sendInfo(p, "Language", state.language.toUpperCase());
        p.sendMessage("");
        sendButton(p, "§a§l✔ APPLY CONFIGURATION", "apply", "§7Writes config and reloads");
        sendButton(p, "§c§l✖ CANCEL", "cancel", "§7Exit without saving");
    }

    private void apply(Player p) {
        SetupState state = sessions.get(p.getUniqueId());
        sessions.remove(p.getUniqueId());

        FileConfiguration config = plugin.getConfig();

        config.set("language", state.language);
        applyCheckPreset(config, state.checksMode);

        config.set("staff-notifications", "op");
        config.set("staff-permission", "kryonac.staff");
        config.set("alert-delay", false);

        config.set("anti-xray.enabled", state.antiXrayEnabled);
        config.set("xray-behavior.enabled", state.xrayBehaviorEnabled);

        if (state.discordEnabled && state.discordWebhook != null && !state.discordWebhook.isEmpty()) {
            config.set("discord.enabled", true);
            plugin.saveDiscordWebhook(state.discordWebhook);
        } else if (!state.discordEnabled) {
            config.set("discord.enabled", false);
        }

        config.set("alert-delay", false);

        if (state.alertsEnabled) {
            config.set("staff-notifications", true);
        }

        config.set("detection.groundspoof", false);
        config.set("detection.fastladder", false);
        config.set("detection.blatant", false);

        config.set("setup-complete", true);
        plugin.saveConfig();
        plugin.reloadPlugin();

        p.sendMessage("");
        p.sendMessage("§a§l✔ Configuration applied successfully!");
        p.sendMessage(PREFIX + "§7Plugin reloaded with the new settings.");
        p.sendMessage(PREFIX + "§7You can always modify with §f/kryonac setup§7 or by editing §fconfig.yml");
    }

    private void applyCheckPreset(FileConfiguration config, String mode) {
        boolean strict = mode.equals("strict");
        boolean relaxed = mode.equals("relaxed");

        if (strict) {
            for (String check : ALL_CHECKS) {
                config.set("detection." + check, true);
            }
            config.set("detection.botacting", false);
            config.set("detection.antibot", false);
        }

        if (relaxed) {
            for (String check : ALL_CHECKS) {
                config.set("detection." + check, false);
            }
            config.set("detection.fly", true);
            config.set("detection.speed", true);
            config.set("detection.killaura", true);
            config.set("detection.velocity", true);
            config.set("detection.autoclicker", true);
            config.set("detection.reach", true);
            config.set("detection.scaffold", true);
            config.set("detection.phase", true);
            config.set("detection.weirdpackets", true);
        }
    }

    private static final List<String> ALL_CHECKS = List.of(
        "weirdpackets", "timer", "phase", "pingspoof", "fly", "speed",
        "killaura", "velocity", "autoclicker", "reach", "scaffold",
        "lagsimulation", "jump", "nofall", "airjump", "jesus",
        "longjump", "noslowdown", "spider", "aimassist", "autoarmor",
        "criticals", "fastuse", "hitbox", "tpclick", "nuker",
        "fastbreak", "autotool", "autosoup", "antibot", "antifire",
        "botacting", "fastbow", "fastladder", "headrotation",
        "invalidsprint", "blatant", "killauraaim", "killauramultitarget",
        "groundspoof"
    );

    private void sendButton(Player p, String label, String action, String hover) {
        TextComponent msg = new TextComponent("  " + label);
        msg.setClickEvent(new ClickEvent(ClickEvent.Action.RUN_COMMAND, "/kryonac setup " + action));
        msg.setHoverEvent(new HoverEvent(HoverEvent.Action.SHOW_TEXT, new TextComponent[]{new TextComponent(hover)}));
        p.spigot().sendMessage(msg);
    }

    private void sendInfo(Player p, String key, String value) {
        p.sendMessage("§7" + key + ": §f" + value);
    }

    public boolean isInSetup(Player p) {
        return sessions.containsKey(p.getUniqueId());
    }

    public boolean isOnCredentialStep(Player p) {
        SetupState state = sessions.get(p.getUniqueId());
        return state != null && (state.step == Step.CREDENTIAL_USERNAME
                || state.step == Step.CREDENTIAL_PASSWORD
                || state.step == Step.CREDENTIAL_PIN
                || state.step == Step.DISCORD_WEBHOOK);
    }
}
