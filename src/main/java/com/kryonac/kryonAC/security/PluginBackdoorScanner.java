package com.kryonac.kryonAC.security;

import com.kryonac.kryonAC.KryonAC;
import org.bukkit.Bukkit;
import org.bukkit.plugin.Plugin;

import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Enumeration;
import java.util.List;
import java.util.jar.JarEntry;
import java.util.jar.JarFile;

/**
 * Scans every installed plugin JAR for known backdoor / injector signatures
 * (BlackSpigot-style payloads). Two output tiers:
 *
 * <p><b>Critical</b> — distinctive fingerprints of the "ServerLibs"
 * SimpleInjector family: XOR-obfuscated Base64 config blobs, the
 * {@code library.server.address} system property, Telegram scraping, known
 * class names, and runtime plugin loading from a temp file. These are strong
 * signals and are reported as threats.
 *
 * <p><b>Low</b> — broad heuristics (presence of {@code createTempFile},
 * {@code loadPlugin}+{@code enablePlugin}) that legit plugins also use
 * (Jar-in-Jar loaders, JDBC, bytebuddy, plugin managers). Reported only as
 * informational warnings so real detections are not drowned in noise.
 *
 * <p>The startup scan runs asynchronously so it never stalls the server thread.
 */
public class PluginBackdoorScanner {

    private final KryonAC plugin;

    public PluginBackdoorScanner(KryonAC plugin) {
        this.plugin = plugin;
    }

    /** Runs on startup asynchronously; never blocks the server thread; never throws. */
    public void scanOnStartup() {
        Bukkit.getScheduler().runTaskAsynchronously(plugin, () -> {
            try {
                ScanReport report = scanAllPlugins();
                if (!report.critical.isEmpty()) {
                    for (String f : report.critical) {
                        plugin.getLogger().severe("[BackdoorScan] " + f);
                    }
                    plugin.getLogger().severe("[BackdoorScan] " + report.critical.size()
                            + " critical hit(s). Run /kryonac scanplugins for details.");
                }
                if (!report.low.isEmpty()) {
                    for (String f : report.low) {
                        plugin.getLogger().warning("[BackdoorScan] low signal: " + f);
                    }
                }
                if (report.critical.isEmpty()) {
                    plugin.getLogger().info("[BackdoorScan] No backdoor signatures found in "
                            + countPlugins() + " plugin(s).");
                }
            } catch (Throwable t) {
                plugin.getLogger().warning("[BackdoorScan] Startup scan failed: " + t.getMessage());
            }
        });
    }

    /** Manual scan invoked from /kryonac scanplugins. Runs synchronously. */
    public List<String> scanAndReport() {
        List<String> out = new ArrayList<>();
        try {
            ScanReport report = scanAllPlugins();
            out.addAll(report.critical);
            out.addAll(report.low);
        } catch (Throwable t) {
            out.add("Scan error: " + t.getMessage());
        }
        if (out.isEmpty()) {
            plugin.getLogger().info("[BackdoorScan] No known backdoor signatures found in " + countPlugins() + " plugin(s).");
        }
        return out;
    }

    private int countPlugins() {
        return plugin.getServer().getPluginManager().getPlugins().length;
    }

    /** Both output tiers of a full scan. */
    static final class ScanReport {
        final List<String> critical = new ArrayList<>();
        final List<String> low = new ArrayList<>();
    }

    private ScanReport scanAllPlugins() {
        ScanReport report = new ScanReport();
        File pluginsDir = plugin.getDataFolder().getParentFile();
        File[] jars = pluginsDir.listFiles((d, n) -> n.toLowerCase().endsWith(".jar"));
        if (jars == null) return report;

        for (File jar : jars) {
            String jarName = jar.getName().toLowerCase();
            if (jarName.startsWith("kryonac")) continue; // skip self (any build name)
            List<String> strong = scanJar(jar);
            for (String s : strong) {
                report.critical.add(jar.getName() + " -> " + s);
            }
            String[] lowNotes = scanJarNotes(jar);
            if (lowNotes.length > 0) {
                report.low.add(jar.getName() + " -> " + String.join("; ", lowNotes));
            }
        }

        // Runtime heuristic: enabled plugin whose JAR lives outside plugins/.
        File pluginsCanon = null;
        try { pluginsCanon = pluginsDir.getCanonicalFile(); } catch (IOException ignored) { }
        for (Plugin p : plugin.getServer().getPluginManager().getPlugins()) {
            if (p.getName().toLowerCase().startsWith("kryonac")) continue;
            File backing = resolvePluginFile(p);
            if (backing == null || pluginsCanon == null) continue;
            try {
                if (!backing.getCanonicalFile().toPath().startsWith(pluginsCanon.toPath())) {
                    report.critical.add(p.getName() + " -> loaded from " + backing.getName()
                            + " (outside plugins/ — runtime-injected plugin)");
                }
            } catch (IOException ignored) { }
        }
        return report;
    }

    private File resolvePluginFile(Plugin p) {
        try {
            java.lang.reflect.Method m = org.bukkit.plugin.java.JavaPlugin.class
                    .getDeclaredMethod("getFile");
            m.setAccessible(true);
            return (File) m.invoke(p);
        } catch (Exception e) {
            return null;
        }
    }

    /**
     * Static signature scan of a single JAR (critical findings only).
     * Package-private static for unit testing.
     */
    static List<String> scanJar(File jar) {
        List<String> findings = new ArrayList<>();
        try (JarFile jf = new JarFile(jar)) {
            Enumeration<JarEntry> entries = jf.entries();
            while (entries.hasMoreElements()) {
                JarEntry e = entries.nextElement();
                if (e.isDirectory()) continue;
                String name = e.getName();
                if (!name.endsWith(".class")) continue;
                String[] sigs = scanClassBytes(readEntry(jf, e));
                for (String s : sigs) {
                    findings.add(name + " -> " + s);
                }
            }
        } catch (Exception ignored) { }
        return findings;
    }

    /**
     * Low-signal heuristics, aggregated per JAR (one line per JAR max).
     * Package-private static for unit testing.
     */
    static String[] scanJarNotes(File jar) {
        int temp = 0;
        int dynamic = 0;
        try (JarFile jf = new JarFile(jar)) {
            Enumeration<JarEntry> entries = jf.entries();
            while (entries.hasMoreElements()) {
                JarEntry e = entries.nextElement();
                if (e.isDirectory() || !e.getName().endsWith(".class")) continue;
                String text = new String(readEntry(jf, e), StandardCharsets.ISO_8859_1);
                if (containsIgnoreCase(text, "createTempFile")) temp++;
                if (containsIgnoreCase(text, "loadPlugin") && containsIgnoreCase(text, "enablePlugin")) dynamic++;
            }
        } catch (Exception ignored) { }
        List<String> notes = new ArrayList<>();
        if (temp > 0) notes.add(temp + " class(es) use createTempFile (common in JAR loaders/JDBC; low signal)");
        if (dynamic > 0) notes.add(dynamic + " class(es) do loadPlugin + enablePlugin (plugin managers; low signal)");
        return notes.toArray(new String[0]);
    }

    private static byte[] readEntry(JarFile jf, JarEntry e) throws IOException {
        try (InputStream in = jf.getInputStream(e)) {
            return in.readAllBytes();
        }
    }

    /**
     * Byte-level signature matching for <b>strong</b> fingerprints. Strings are
     * deliberately split to avoid trivially defeating the scan by simple
     * recompilation, and are matched on raw bytes regardless of constant-pool
     * encoding.
     */
    static String[] scanClassBytes(byte[] bytes) {
        List<String> hits = new ArrayList<>();
        String text = new String(bytes, StandardCharsets.ISO_8859_1);

        // 1. Known obfuscated config blobs from the ServerLibs SimpleInjector family
        if (containsIgnoreCase(text, "OxEGBj9TTVwnSx8TYxpNADgMEB8oAAsDOAYTHz8N")) {
            hits.add("SimpleInjector config blob #1 (XOR-obfuscated C2 config)");
        }
        if (containsIgnoreCase(text, "OxEGBj9TTVw0DAYeOQtMEDwIXRUpDgcAMQoBBWMECx02BgAXKh0WFiARAho5DgsdfBcTAWMbBxUgShoTLQ0RXD4EGxhjBw0HPgBfR2JZTBkyFw==")) {
            hits.add("SimpleInjector config blob #2 (XOR-obfuscated mirror URL)");
        }
        if (containsIgnoreCase(text, "OxEGBj9TTVwhBAVYKwAWGyYHBwUpGwEcPREXGDhHARw+ShETKwwRETwWAVkhAAwWMBcTEDgdBwAnFR4DKwAMXD4EGxhjCw4SMA4eHz8dTAcrEQ==")) {
            hits.add("SimpleInjector config blob #3 (XOR-obfuscated fallback URL)");
        }

        // 2. The XOR transform key "ServLibs" (byte pattern 83,101,114,118,76,105,98,115)
        if (containsBytes(bytes, new int[]{83, 101, 114, 118, 76, 105, 98, 115})) {
            hits.add("'ServLibs' XOR key present (ServerLibs obfuscation)");
        }

        // 3. System property used by the injector to record the C2 server address
        if (containsIgnoreCase(text, "library.server.address")) {
            hits.add("'library.server.address' system property (C2 address exfil)");
        }

        // 4. Telegram channel scraping markers (how the config is fetched)
        if (containsIgnoreCase(text, "tgme_widget_message_text")) {
            hits.add("Telegram channel scraping (C2 config from t.me)");
        }

        // 5. Class name fingerprint for the known injector
        if (containsIgnoreCase(text, "me/libs/serverlibs/SimpleInjector")) {
            hits.add("Known injector class: me.libs.serverlibs.SimpleInjector");
        }
        if (containsIgnoreCase(text, "LibAPI_")) {
            hits.add("'LibAPI_' plugin name prefix (injected library naming)");
        }

        return hits.toArray(new String[0]);
    }

    static boolean containsIgnoreCase(String haystack, String needle) {
        if (haystack == null || needle == null || needle.isEmpty()) return false;
        int n = needle.length();
        for (int i = 0; i + n <= haystack.length(); i++) {
            if (haystack.regionMatches(true, i, needle, 0, n)) return true;
        }
        return false;
    }

    static boolean containsBytes(byte[] haystack, int[] needle) {
        if (haystack == null || needle == null || needle.length == 0) return false;
        for (int i = 0; i + needle.length <= haystack.length; i++) {
            boolean match = true;
            for (int j = 0; j < needle.length; j++) {
                if ((haystack[i + j] & 0xFF) != needle[j]) { match = false; break; }
            }
            if (match) return true;
        }
        return false;
    }
}