package com.kryonac.kryonAC;

import com.github.retrooper.packetevents.PacketEvents;
import com.github.retrooper.packetevents.event.PacketListenerAbstract;
import com.kryonac.kryonAC.antixray.AntiXray;
import com.kryonac.kryonAC.checks.*;
import com.kryonac.kryonAC.checks.prediction.PredictionGuard;
import com.kryonac.kryonAC.checks.movement.*;
import com.kryonac.kryonAC.checks.combat.*;
import com.kryonac.kryonAC.checks.packets.*;
import com.kryonac.kryonAC.checks.world.*;
import com.kryonac.kryonAC.checks.experimental.*;
import com.kryonac.kryonAC.protection.*;
import com.kryonac.kryonAC.troubleshoot.TroubleshootEngine;
import org.bukkit.event.Listener;
import org.bukkit.plugin.Plugin;

import java.util.ArrayList;
import java.util.List;

public class CheckRegistry {

    private final KryonAC plugin;
    private final List<Check> registeredChecks = new ArrayList<>();
    private final List<PacketCheck> packetChecks = new ArrayList<>();
    private final List<PacketListenerAbstract> registeredPacketListeners = new ArrayList<>();
    private AntiXray antiXray;

    public CheckRegistry(KryonAC plugin) {
        this.plugin = plugin;

    }

    public void registerProtections() {
        // Integrity verification
        if (plugin.getAntiTamperManager() != null) {
            plugin.getAntiTamperManager().stealthCheck();
        }

        plugin.getLogger().info("Registering protections...");
        org.bukkit.event.HandlerList.unregisterAll((Plugin) plugin);
        if (plugin.getEventHub() != null) plugin.getServer().getPluginManager().registerEvents(plugin.getEventHub(), plugin);

        try {
            plugin.getServer().getPluginManager().registerEvents(new BrandShield(plugin), plugin);
            plugin.getLogger().info("  Registered: BrandShield");
        } catch (Exception e) { plugin.getLogger().warning("BrandShield error: " + e.getMessage()); }

        try {
            CrashShield crashShield = new CrashShield(plugin);
            if (plugin.isPacketEventsAvailable()) {
                PacketEvents.getAPI().getEventManager().registerListener(crashShield);
                registeredPacketListeners.add(crashShield);
            }
            plugin.getLogger().info("  Registered: CrashShield" + (plugin.isPacketEventsAvailable() ? "" : " (Bukkit-only)"));
        } catch (Exception e) { plugin.getLogger().warning("CrashShield error: " + e.getMessage()); }

        try {
            BrandDetector brandDetector = new BrandDetector(plugin);
            plugin.getServer().getPluginManager().registerEvents(brandDetector, plugin);
            if (plugin.isPacketEventsAvailable()) {
                PacketEvents.getAPI().getEventManager().registerListener(brandDetector);
                registeredPacketListeners.add(brandDetector);
            }
            plugin.getLogger().info("  Registered: BrandDetector (Paper API + PacketEvents fallback)");
        } catch (Exception e) { plugin.getLogger().warning("BrandDetector error: " + e.getMessage()); }

        try {
            if (plugin.isPacketEventsAvailable()) {
                PacketEvents.getAPI().getEventManager().registerListener(plugin.getAntiBotShield());
            }
            plugin.getServer().getPluginManager().registerEvents(plugin.getAntiBotShield(), plugin);
            if (plugin.isPacketEventsAvailable()) {
                registeredPacketListeners.add(plugin.getAntiBotShield());
            }
            plugin.getLogger().info("  Registered: AntiBotShield");
        } catch (Exception e) { plugin.getLogger().warning("AntiBotShield error: " + e.getMessage()); }

        try {
            if (plugin.isPacketEventsAvailable()) {
                PacketEvents.getAPI().getEventManager().registerListener(plugin.getReceivePacketsCommand());
                registeredPacketListeners.add(plugin.getReceivePacketsCommand());
            }
            plugin.getLogger().info("  Registered: ReceivePacketsCommand" + (plugin.isPacketEventsAvailable() ? "" : " (Bukkit-only)"));
        } catch (Exception e) { plugin.getLogger().warning("ReceivePackets error: " + e.getMessage()); }

        try {
            plugin.getServer().getPluginManager().registerEvents(new com.kryonac.kryonAC.managers.StaffSpectateGUI(plugin), plugin);
            plugin.getLogger().info("  Registered: StaffSpectateGUI");
        } catch (Exception e) { plugin.getLogger().warning("StaffSpectateGUI error: " + e.getMessage()); }

        try {
            plugin.getServer().getPluginManager().registerEvents(plugin.getAntiVPNManager(), plugin);
            plugin.getLogger().info("  Registered: AntiVPNManager");
        } catch (Exception e) { plugin.getLogger().warning("AntiVPNManager error: " + e.getMessage()); }

        try {
            plugin.getServer().getPluginManager().registerEvents(plugin.getReplayManager(), plugin);
            plugin.getLogger().info("  Registered: ReplayManager");
        } catch (Exception e) { plugin.getLogger().warning("ReplayManager error: " + e.getMessage()); }

        try {
            plugin.getServer().getPluginManager().registerEvents(plugin.getLagCompensation(), plugin);
            plugin.getLogger().info("  Registered: LagCompensation");
        } catch (Exception e) { plugin.getLogger().warning("LagCompensation error: " + e.getMessage()); }

        try {
            plugin.getServer().getPluginManager().registerEvents(plugin.getStressTester(), plugin);
            plugin.getLogger().info("  Registered: StressTester");
        } catch (Exception e) { plugin.getLogger().warning("StressTester error: " + e.getMessage()); }

        try {
            if (plugin.getScreenshareController() != null) {
                plugin.getServer().getPluginManager().registerEvents(plugin.getScreenshareController(), plugin);
            }
            if (plugin.getScreenshareGUI() != null) {
                plugin.getServer().getPluginManager().registerEvents(plugin.getScreenshareGUI(), plugin);
            }
            plugin.getLogger().info("  Registered: ScreenshareController + ScreenshareGUI");
        } catch (Exception e) { plugin.getLogger().warning("ScreenshareController error: " + e.getMessage()); }

        try {
            plugin.getServer().getPluginManager().registerEvents(new com.kryonac.kryonAC.protection.ChatColorizer(), plugin);
            plugin.getLogger().info("  Registered: ChatColorizer");
        } catch (Exception e) { plugin.getLogger().warning("ChatColorizer error: " + e.getMessage()); }

        try {
            if (plugin.getXrayBehaviorDetection() != null && plugin.getXrayBehaviorDetection().isEnabled()) {
                plugin.getServer().getPluginManager().registerEvents(plugin.getXrayBehaviorDetection(), plugin);
                plugin.getLogger().info("  Registered: XrayBehaviorDetection");
            }
        } catch (Exception e) { plugin.getLogger().warning("XrayBehaviorDetection error: " + e.getMessage()); }

        if (plugin.getTroubleshootEngine() != null && plugin.getTroubleshootEngine().isSafeMode()) {
            plugin.getLogger().warning("[KryonAC-Engine] SAFE MODE — skipping all check registration, only anti-crash active");
            return;
        }

        registerCheck("weirdpackets", "WeirdPackets", () -> new WeirdPackets(plugin));
        registerCheck("timer", "Timer", () -> new com.kryonac.kryonAC.checks.movement.Timer(plugin));
        registerCheck("phase", "Phase", () -> new Phase(plugin));
        registerCheck("pingspoof", "Pingspoof", () -> new Pingspoof(plugin));
        registerCheck("packetguard", "PacketGuard", () -> new PacketGuard(plugin), true);

        registerCheck("fly", "Fly", () -> new Fly(plugin));
        registerCheck("speed", "Speed", () -> new Speed(plugin));
        registerCheck("jump", "Jump", () -> new Jump(plugin));
        registerCheck("nofall", "NoFall", () -> new NoFall(plugin));
        registerCheck("noslowdown", "NoSlowdown", () -> new NoSlowdown(plugin));
        registerCheck("noweb", "NoWeb", () -> new com.kryonac.kryonAC.checks.movement.NoWeb(plugin));
        registerCheck("jesus", "Jesus", () -> new Jesus(plugin));
        registerCheck("spider", "Spider", () -> new Spider(plugin));
        registerCheck("longjump", "LongJump", () -> new LongJump(plugin));
        registerCheck("scaffold", "Scaffold", () -> new Scaffold(plugin));
        registerCheck("fastbreak", "FastBreak", () -> new FastBreak(plugin));
        registerCheck("fastplace", "FastPlace", () -> new FastPlace(plugin));
        registerCheck("nuker", "Nuker", () -> new Nuker(plugin));
        registerCheck("autotool", "AutoTool", () -> new AutoTool(plugin));
        registerCheck("autoclicker", "AutoClicker", () -> new AutoClicker(plugin));
        registerCheck("reach", "Reach", () -> new Reach(plugin));
        registerCheck("killaura", "KillAura", () -> new KillAura(plugin));
        registerCheck("bait", "BotBait", () -> new com.kryonac.kryonAC.checks.combat.BotBait(plugin));
        registerCheck("killauraaim", "KillAuraAim", () -> new KillAuraAim(plugin));
        registerCheck("killauramultitarget", "KillAuraMultiTarget", () -> new KillAuraMultiTarget(plugin));
        registerCheck("criticals", "Criticals", () -> new Criticals(plugin));
        registerCheck("velocity", "Velocity", () -> new Velocity(plugin));
        registerCheck("aimassist", "AimAssist", () -> new AimAssist(plugin));
        registerCheck("fastuse", "FastUse", () -> new FastUse(plugin));
        registerCheck("autoarmor", "AutoArmor", () -> new AutoArmor(plugin));
        registerCheck("autosoup", "AutoSoup", () -> new AutoSoup(plugin));
        registerCheck("blatant", "Blatant", () -> new Blatant(plugin));

        registerCheck("groundspoof", "GroundSpoof", () -> new GroundSpoof(plugin));
        registerCheck("fastladder", "FastLadder", () -> new FastLadder(plugin));
        registerCheck("fastbow", "FastBow", () -> new FastBow(plugin));
        registerCheck("invalidsprint", "InvalidSprint", () -> new InvalidSprint(plugin));
        registerCheck("lagsimulation", "LagSimulation", () -> new com.kryonac.kryonAC.checks.packets.LagSimulation(plugin));
        registerCheck("antifire", "AntiFire", () -> new AntiFire(plugin));
        registerCheck("headrotation", "HeadRotation", () -> new HeadRotation(plugin));
        registerCheck("tpclick", "TPClick", () -> new TPClick(plugin));
        registerCheck("botacting", "BotActing", () -> new BotActing(plugin));
        registerCheck("airjump", "AirJump", () -> new AirJump(plugin));
        registerCheck("hitbox", "Hitbox", () -> new com.kryonac.kryonAC.checks.combat.Hitbox(plugin));
        registerCheck("step", "Step", () -> new com.kryonac.kryonAC.checks.movement.Step(plugin));
        registerCheck("blink", "Blink", () -> new com.kryonac.kryonAC.checks.packets.Blink(plugin));

        // Prediction-first, packet-primary movement guard (PacketEvents > Grim-style
        // physics > Bukkit fallback). Registered as both a PacketEvents listener AND a
        // registered Check so player-quit cleanup (clearPlayer) still runs. The existing
        // Bukkit movement checks stay active as the second alerter.
        try {
            if (plugin.getConfig().getBoolean("detection.prediction", true)) {
                PredictionGuard prediction = new PredictionGuard(plugin);
                registeredChecks.add(prediction);
                if (plugin.isPacketEventsAvailable()) {
                    PacketEvents.getAPI().getEventManager().registerListener(prediction);
                    registeredPacketListeners.add(prediction);
                    plugin.getLogger().info("  Registered: Prediction (PacketEvents-primary)");
                } else {
                    plugin.getLogger().warning("  Prediction check skipped (PacketEvents unavailable)");
                }
            } else {
                plugin.getLogger().info("  Skipped: Prediction (disabled in config)");
            }
        } catch (Exception e) {
            plugin.getLogger().warning("Prediction check error: " + e.getMessage());
        }

        try {
            if (!packetChecks.isEmpty() && plugin.isPacketEventsAvailable()) {
                PacketCheckListener listener = new PacketCheckListener(packetChecks);
                PacketEvents.getAPI().getEventManager().registerListener(listener);
                registeredPacketListeners.add(listener);
                plugin.getLogger().info("  Registered PacketCheckListener (" + packetChecks.size() + " checks)");
            } else if (!packetChecks.isEmpty()) {
                plugin.getLogger().warning("  " + packetChecks.size() + " packet checks skipped (PacketEvents unavailable)");
            }
        } catch (Exception e) { plugin.getLogger().warning("PacketCheckListener error: " + e.getMessage()); }

        try {
            this.antiXray = new com.kryonac.kryonAC.antixray.AntiXray(plugin);
            if (this.antiXray.isEnabled()) {
                plugin.getServer().getPluginManager().registerEvents((org.bukkit.event.Listener) antiXray, plugin);
                if (plugin.isPacketEventsAvailable()) {
                    PacketEvents.getAPI().getEventManager().registerListener(antiXray);
                    plugin.getLogger().info("  Registered AntiXray (packet+Bukkit fallback)");
                } else {
                    plugin.getLogger().info("  Registered AntiXray (Bukkit fallback — no PacketEvents)");
                }
            }
        } catch (Exception e) { plugin.getLogger().warning("AntiXray error: " + e.getMessage()); }
    }

    private int checkInterval(String group) {
        return plugin.getCheckInterval(group);
    }

    private void registerCheck(String configKey, String displayName, CheckSupplier supplier) {
        registerCheck(configKey, displayName, supplier, false);
    }

    private void registerCheck(String configKey, String displayName, CheckSupplier supplier, boolean packetOnly) {
        if (plugin.getConfig().getBoolean("detection." + configKey, true)) {
            try {
                Check check = supplier.create();
                if (packetOnly) {
                    if (check instanceof PacketListenerAbstract && plugin.isPacketEventsAvailable()) {
                        PacketEvents.getAPI().getEventManager().registerListener((PacketListenerAbstract) check);
                        registeredPacketListeners.add((PacketListenerAbstract) check);
                        plugin.getLogger().info("  Registered: " + displayName + " (PacketEvents)");
                    } else {
                        plugin.getLogger().warning(displayName + " skipped: not a PacketListenerAbstract or PacketEvents unavailable");
                    }
                } else {
                    plugin.getServer().getPluginManager().registerEvents((Listener) check, plugin);
                    registeredChecks.add(check);
                    if (check instanceof PacketCheck pc) {
                        packetChecks.add(pc);
                    }
                    if (check instanceof PacketListenerAbstract pla && plugin.isPacketEventsAvailable()) {
                        PacketEvents.getAPI().getEventManager().registerListener(pla);
                        registeredPacketListeners.add(pla);
                        plugin.getLogger().info("  Registered: " + displayName + " + PacketEvents");
                    } else {
                        plugin.getLogger().info("  Registered: " + displayName);
                    }
                }
            } catch (Exception e) {
                plugin.getLogger().warning(displayName + " check error: " + e.getMessage());
            }
        } else {
            plugin.getLogger().info("  Skipped: " + displayName + " (disabled in config)");
        }
    }

    @FunctionalInterface
    private interface CheckSupplier {
        Check create() throws Exception;
    }

    public List<Check> getRegisteredChecks() { return registeredChecks; }
    public List<PacketListenerAbstract> getRegisteredPacketListeners() { return registeredPacketListeners; }
    public List<PacketCheck> getPacketChecks() { return packetChecks; }
    public com.kryonac.kryonAC.antixray.AntiXray getAntiXray() { return antiXray; }

    public void unregisterAllPacketListeners() {
        if (plugin.isPacketEventsAvailable()) {
            for (PacketListenerAbstract listener : registeredPacketListeners) {
                PacketEvents.getAPI().getEventManager().unregisterListener(listener);
            }
        }
    }

    public void clear() {
        registeredPacketListeners.clear();
        registeredChecks.clear();
        packetChecks.clear();
    }
}
