package com.kryonac.kryonAC.security;

import com.kryonac.kryonAC.KryonAC;
import org.bukkit.Bukkit;
import org.bukkit.scheduler.BukkitTask;

import java.io.File;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.Map;

/**
 * Integrity watchdog — automatic brick on JAR tampering.
 *
 * <p>The JAR carries an embedded SHA-256 manifest (built at package time,
 * after shading). On startup and every N minutes we re-verify the running JAR
 * against it — ANY modified, missing, or newly-injected
 * {@code com/kryonac/kryonAC} class bricks the plugin.
 */
public class AntiTamperManager {

    private final KryonAC plugin;
    private boolean bricked = false;
    private boolean marked = false;
    private String errorCode = null;

    private BukkitTask periodicTask;

    private long verifyIntervalMinutes = 5;

    public AntiTamperManager(KryonAC plugin) {
        this.plugin = plugin;
        reloadConfig();
    }

    public void reloadConfig() {
        this.verifyIntervalMinutes = plugin.getConfig().getLong("anti-tamper.verify-interval-minutes", 5);
    }

    /** Full startup verification. */
    public void verify() {
        if (plugin == null) return;

        if (!verifyIntegrity(resolveJar())) return;

        // Verify passed — clean stale brick marker from previous boots
        new BrickMarker(plugin).remove();

        startPeriodic();
    }

    private boolean verifyIntegrity(File jar) {
        File target = resolvePristineJar(jar);
        boolean dynamicCopy = target != null
                && !target.getAbsolutePath().equals(jar.getAbsolutePath());

        boolean inPlaceRemap = false;
        if (!dynamicCopy && jar != null && jar.exists()) {
            File deployedJar = findDeployedJar(jar);
            if (deployedJar != null && deployedJar.exists()
                    && jar.length() > deployedJar.length()) {
                inPlaceRemap = true;
                target = deployedJar;
            }
        }

        TamperManifest.Snapshot snap = TamperManifest.snapshot(target);
        if (snap.expected.isEmpty()) {
            // Missing / empty manifest is ALWAYS a tamper signal — never bypassable.
            brick("manifest_missing");
            return false;
        }

        String mismatch = compareSnapshot(snap);
        if (mismatch != null) {
            TamperManifest.Snapshot again = TamperManifest.snapshot(target);
            mismatch = compareSnapshot(again);
        } else {
            if (dynamicCopy || inPlaceRemap) {
                plugin.getLogger().info("[AntiTamper] Paper remap detected; deployed JAR verified intact.");
            }
            return true;
        }

        if ((dynamicCopy || inPlaceRemap) && mismatch != null) {
            plugin.getLogger().warning("[AntiTamper] Deployed JAR intact (" + mismatch
                    + "); Paper remap differs — skipping brick.");
            return true;
        }

        if (mismatch != null) { brick(mismatch); return false; }
        return true;
    }

    /**
     * If the loaded JAR is a Paper remapper hot-load copy named
     * {@code name-<epoch digits>.jar}, resolve the deployed (pristine) JAR.
     * Otherwise return the loaded file itself.
     */
    private File resolvePristineJar(File loaded) {
        if (loaded == null || loaded.getParentFile() == null) return loaded;
        String name = loaded.getName();
        int dot = name.lastIndexOf('.');
        if (dot <= 0) return loaded;
        String base = name.substring(0, dot);
        String ext = name.substring(dot);
        int dash = base.lastIndexOf('-');
        if (dash > 0 && dash < base.length() - 1) {
            String tail = base.substring(dash + 1);
            if (tail.matches("\\d{8,}")) {
                File candidate = new File(loaded.getParentFile(), base.substring(0, dash) + ext);
                if (candidate.exists()) return candidate;
            }
        }
        return loaded;
    }

    /**
     * Find the original deployed JAR by name in the plugins folder.
     * Used for in-place Paper remap detection (loaded JAR is larger than deployed).
     */
    private File findDeployedJar(File loaded) {
        if (loaded == null || loaded.getParentFile() == null) return null;
        File pluginsDir = loaded.getParentFile();
        String name = loaded.getName();
        int dot = name.lastIndexOf('.');
        if (dot <= 0) return null;
        String base = name.substring(0, dot);
        String ext = name.substring(dot);
        int dash = base.lastIndexOf('-');
        if (dash > 0 && dash < base.length() - 1) {
            String tail = base.substring(dash + 1);
            if (tail.matches("\\d{8,}")) {
                String originalName = base.substring(0, dash) + ext;
                File candidate = new File(pluginsDir, originalName);
                if (candidate.exists()) return candidate;
            }
        }
        if (pluginsDir.getParentFile() != null) {
            File parentCandidate = new File(pluginsDir.getParentFile(), name);
            if (parentCandidate.exists() && !parentCandidate.getAbsolutePath().equals(loaded.getAbsolutePath())) {
                return parentCandidate;
            }
        }
        return null;
    }

    /** @return a brick code for the first difference, or null if intact. */
    private String compareSnapshot(TamperManifest.Snapshot snap) {
        Map<String, String> expected = snap.expected;
        Map<String, String> current = snap.current;

        for (Map.Entry<String, String> e : expected.entrySet()) {
            String cur = current.get(e.getKey());
            if (cur == null) return "class_missing:" + shortName(e.getKey());
            if (!MessageDigest.isEqual(cur.getBytes(StandardCharsets.UTF_8),
                                       e.getValue().getBytes(StandardCharsets.UTF_8))) {
                return "class_modified:" + shortName(e.getKey());
            }
        }
        for (String name : current.keySet()) {
            if (!expected.containsKey(name)) return "class_injected:" + shortName(name);
        }
        return null;
    }

    /** Stealth integrity check, callable from other classes. */
    public void stealthCheck() {
        if (bricked) return;
        verifyIntegrity(resolveJar());
    }

    private void startPeriodic() {
        if (periodicTask != null) periodicTask.cancel();
        long ticks = Math.max(20L, verifyIntervalMinutes * 60L * 20L);
        periodicTask = Bukkit.getScheduler().runTaskTimerAsynchronously(plugin, () -> {
            if (bricked) return;
            verifyIntegrity(resolveJar());
        }, ticks, ticks);
    }

    private String shortName(String path) {
        int i = path.lastIndexOf('/');
        return i >= 0 ? path.substring(i + 1) : path;
    }

    private File resolveJar() {
        try {
            URL url = plugin.getClass().getProtectionDomain().getCodeSource().getLocation();
            return url != null ? new File(url.toURI()) : null;
        } catch (Exception e) {
            return null;
        }
    }

    private void brick(String code) {
        if (bricked) return;
        this.errorCode = code;
        this.bricked = true;
        activateBrick();
    }

    private void activateBrick() {
        if (marked) return;
        marked = true;

        plugin.getLogger().severe("============================================");
        plugin.getLogger().severe("   AntiTamper - BRICK ACTIVATED  (" + errorCode + ")");
        plugin.getLogger().severe("   Unauthorized modification detected.        ");
        plugin.getLogger().severe("   All plugin checks are now disabled.        ");
        plugin.getLogger().severe("============================================");

        Bukkit.getScheduler().runTask(plugin, () -> {
            new BrickMarker(plugin).place();
            if (plugin.getCheckRegistry() != null) {
                plugin.getCheckRegistry().unregisterAllPacketListeners();
                plugin.getCheckRegistry().clear();
            }
        });
    }

    public boolean isBricked() {
        if (bricked) return true;
        return new BrickMarker(plugin).isBricked();
    }

    public String getErrorCode() { return errorCode; }
}
