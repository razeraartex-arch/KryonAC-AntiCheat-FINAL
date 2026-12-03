package com.kryonac.kryonAC.security;

import java.io.BufferedReader;
import java.io.File;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.Enumeration;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.jar.JarEntry;
import java.util.jar.JarFile;

/**
 * Reads and computes the embedded SHA-256 integrity manifest.
 *
 * <p>The manifest is baked into the JAR at build time (after shading) as the
 * {@code tamper/manifest.dat} entry, so it is always self-consistent with the
 * exact bytes a server runs — this both defeats "delete the checksum file"
 * bypasses and removes the rebuild-same-version foot-gun.
 */
public final class TamperManifest {

    public static final String ENTRY = "tamper/manifest.dat";
    private static final String HEADER = "KRYONAC_TAMPER_MANIFEST_V2";
    private static final String PACKAGE = "com/kryonac/kryonAC/";

    private TamperManifest() {}

    /** Parse the expected checksums embedded in the given JAR. Empty map if absent. */
    public static Map<String, String> loadExpected(File jar) {
        Map<String, String> map = new LinkedHashMap<>();
        if (jar == null || !jar.exists()) return map;
        try (JarFile jf = new JarFile(jar)) {
            JarEntry e = jf.getJarEntry(ENTRY);
            if (e == null) return map;
            try (BufferedReader r = new BufferedReader(
                    new InputStreamReader(jf.getInputStream(e), StandardCharsets.UTF_8))) {
                String line;
                boolean started = false;
                while ((line = r.readLine()) != null) {
                    if (line.isBlank()) continue;
                    if (!started) { started = HEADER.equals(line.trim()); continue; }
                    int eq = line.indexOf('=');
                    if (eq <= 0) continue;
                    map.put(line.substring(0, eq), line.substring(eq + 1));
                }
            }
        } catch (Exception ignored) { }
        return map;
    }

    /** Compute current SHA-256 for every KryonAC class present in the JAR. */
    public static Map<String, String> computeCurrent(File jar) {
        Map<String, String> map = new LinkedHashMap<>();
        if (jar == null || !jar.exists()) return map;
        try (JarFile jf = new JarFile(jar)) {
            MessageDigest sha = MessageDigest.getInstance("SHA-256");
            Enumeration<JarEntry> en = jf.entries();
            while (en.hasMoreElements()) {
                JarEntry e = en.nextElement();
                String name = e.getName();
                if (!name.endsWith(".class") || !name.startsWith(PACKAGE)) continue;
                try (InputStream is = jf.getInputStream(e)) {
                    map.put(name, hex(sha.digest(is.readAllBytes())));
                }
            }
        } catch (Exception ignored) { }
        return map;
    }

    /** Stable digest over the whole manifest. */
    public static String digestOf(Map<String, String> manifest) {
        try {
            MessageDigest sha = MessageDigest.getInstance("SHA-256");
            manifest.keySet().stream().sorted().forEach(k ->
                    sha.update((k + "=" + manifest.get(k) + "\n").getBytes(StandardCharsets.UTF_8)));
            return hex(sha.digest());
        } catch (Exception e) {
            return "";
        }
    }

    /**
     * One-shot snapshot of a JAR: reads the embedded manifest AND hashes every
     * KryonAC class in a single {@link JarFile} pass, so the expected and
     * current data always come from the exact same file view. This eliminates
     * the false "class_modified" bricks that could occur when a hot-reload tool
     * (e.g. PlugMan) rewrites/renames the JAR between two separate reads.
     */
    public static final class Snapshot {
        public boolean manifestPresent = false;
        public final Map<String, String> expected = new LinkedHashMap<>();
        public final Map<String, String> current = new LinkedHashMap<>();
    }

    public static Snapshot snapshot(File jar) {
        Snapshot snap = new Snapshot();
        if (jar == null || !jar.exists()) return snap;
        try (JarFile jf = new JarFile(jar)) {
            JarEntry me = jf.getJarEntry(ENTRY);
            if (me != null) {
                snap.manifestPresent = true;
                try (BufferedReader r = new BufferedReader(
                        new InputStreamReader(jf.getInputStream(me), StandardCharsets.UTF_8))) {
                    String line;
                    boolean started = false;
                    while ((line = r.readLine()) != null) {
                        if (line.isBlank()) continue;
                        if (!started) { started = HEADER.equals(line.trim()); continue; }
                        int eq = line.indexOf('=');
                        if (eq <= 0) continue;
                        snap.expected.put(line.substring(0, eq), line.substring(eq + 1));
                    }
                }
            }
            MessageDigest sha = MessageDigest.getInstance("SHA-256");
            Enumeration<JarEntry> en = jf.entries();
            while (en.hasMoreElements()) {
                JarEntry e = en.nextElement();
                String name = e.getName();
                if (!name.endsWith(".class") || !name.startsWith(PACKAGE)) continue;
                try (InputStream is = jf.getInputStream(e)) {
                    snap.current.put(name, hex(sha.digest(is.readAllBytes())));
                }
            }
        } catch (Exception ignored) { }
        return snap;
    }

    private static String hex(byte[] b) {
        StringBuilder sb = new StringBuilder(b.length * 2);
        for (byte x : b) sb.append(String.format("%02x", x));
        return sb.toString();
    }
}
