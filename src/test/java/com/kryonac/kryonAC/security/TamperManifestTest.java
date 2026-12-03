package com.kryonac.kryonAC.security;

import org.junit.jupiter.api.Test;

import java.io.File;
import java.io.FileOutputStream;
import java.nio.charset.StandardCharsets;
import java.util.Map;
import java.util.jar.JarEntry;
import java.util.jar.JarOutputStream;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Verifies the embedded-manifest anti-tamper core:
 *  - the shipped release JAR is self-consistent (its embedded manifest matches
 *    the exact class bytes it contains),
 *  - a modified class, missing class, or injected class is detected,
 *  - the manifest digest is stable across identical content.
 */
class TamperManifestTest {

    private static final String HEADER = "KRYONAC_TAMPER_MANIFEST_V2";

    private byte[] classBytes(String marker) {
        return ("com/kryonac/kryonAC/check/Fake " + marker).getBytes(StandardCharsets.ISO_8859_1);
    }

    /** Writes all entries (classes + optional manifest) in a single JAR stream. */
    private File writeJar(String[] classNames, byte[][] contents, byte[] manifest) throws Exception {
        File jar = File.createTempFile("tamper-test", ".jar");
        jar.deleteOnExit();
        try (JarOutputStream out = new JarOutputStream(new FileOutputStream(jar))) {
            for (int i = 0; i < classNames.length; i++) {
                out.putNextEntry(new JarEntry(classNames[i]));
                out.write(contents[i]);
                out.closeEntry();
            }
            if (manifest != null) {
                out.putNextEntry(new JarEntry(TamperManifest.ENTRY));
                out.write(manifest);
                out.closeEntry();
            }
        }
        return jar;
    }

    /** Mirror of the builder's manifest format (header + name=hex lines). */
    private byte[] manifestFor(Map<String, String> hashes) {
        StringBuilder sb = new StringBuilder(HEADER).append('\n');
        for (Map.Entry<String, String> e : hashes.entrySet()) {
            sb.append(e.getKey()).append('=').append(e.getValue()).append('\n');
        }
        return sb.toString().getBytes(StandardCharsets.UTF_8);
    }

    private static final String[] A_AND_B = {
            "com/kryonac/kryonAC/check/A.class",
            "com/kryonac/kryonAC/check/B.class"};

    @Test
    void shippedReleaseJarIsSelfConsistent() throws Exception {
        File jar = new File("target/KryonAC-pre-release-3.5.jar");
        if (!jar.exists()) return; // build not present in this environment

        Map<String, String> expected = TamperManifest.loadExpected(jar);
        assertFalse(expected.isEmpty(), "release JAR must carry an embedded manifest");

        Map<String, String> current = TamperManifest.computeCurrent(jar);
        for (Map.Entry<String, String> e : expected.entrySet()) {
            assertEquals(e.getValue(), current.get(e.getKey()),
                    "class differs from embedded manifest: " + e.getKey());
        }
        for (String name : current.keySet()) {
            assertTrue(expected.containsKey(name), "unexpected injected class: " + name);
        }
    }

    @Test
    void detectsModifiedAndMissingAndInjectedClasses() throws Exception {
        byte[] a = classBytes("A-v1");
        byte[] b = classBytes("B-v1");

        File base = writeJar(A_AND_B, new byte[][]{a, b}, null);
        Map<String, String> hashes = TamperManifest.computeCurrent(base);
        assertEquals(2, hashes.size(), "base JAR must contain exactly 2 classes");
        byte[] manifest = manifestFor(hashes);

        // clean JAR: manifest matches classes 1:1
        File clean = writeJar(A_AND_B, new byte[][]{a, b}, manifest);
        Map<String, String> expected = TamperManifest.loadExpected(clean);
        assertEquals(2, expected.size(), "manifest must list both classes");
        assertEquals(hashes, TamperManifest.computeCurrent(clean));

        // modified class -> different hash
        File mod = writeJar(A_AND_B, new byte[][]{classBytes("A-v2"), b}, manifest);
        Map<String, String> cur = TamperManifest.computeCurrent(mod);
        assertFalse(cur.get("com/kryonac/kryonAC/check/A.class")
                .equals(expected.get("com/kryonac/kryonAC/check/A.class")),
                "modified class must produce a different hash");

        // missing class -> absent from computed hashes
        File missing = writeJar(new String[]{"com/kryonac/kryonAC/check/B.class"}, new byte[][]{b}, manifest);
        assertFalse(TamperManifest.computeCurrent(missing).containsKey("com/kryonac/kryonAC/check/A.class"),
                "removed class must disappear from computed hashes");

        // injected class -> present in computed, absent in manifest
        File injected = writeJar(new String[]{"com/kryonac/kryonAC/check/A.class",
                "com/kryonac/kryonAC/check/B.class",
                "com/kryonac/kryonAC/check/HACK.class"}, new byte[][]{a, b, classBytes("hack")}, manifest);
        Map<String, String> curInj = TamperManifest.computeCurrent(injected);
        assertTrue(curInj.containsKey("com/kryonac/kryonAC/check/HACK.class"),
                "injected class must appear in computed hashes");
        assertFalse(expected.containsKey("com/kryonac/kryonAC/check/HACK.class"),
                "injected class must NOT appear in the embedded manifest");
    }

    @Test
    void singlePassSnapshotIsSelfConsistent() throws Exception {
        byte[] a = classBytes("A");
        byte[] b = classBytes("B");
        File base = writeJar(A_AND_B, new byte[][]{a, b}, null);
        byte[] manifest = manifestFor(TamperManifest.computeCurrent(base));

        File clean = writeJar(A_AND_B, new byte[][]{a, b}, manifest);
        TamperManifest.Snapshot snap = TamperManifest.snapshot(clean);
        assertTrue(snap.manifestPresent, "manifest must be present");
        assertEquals(snap.expected, snap.current, "expected and current must match in one pass");

        File mod = writeJar(A_AND_B, new byte[][]{classBytes("A-v2"), b}, manifest);
        TamperManifest.Snapshot snap2 = TamperManifest.snapshot(mod);
        assertNotEquals(snap2.expected.get("com/kryonac/kryonAC/check/A.class"),
                snap2.current.get("com/kryonac/kryonAC/check/A.class"),
                "modified class must differ even in the single-pass snapshot");
    }

    @Test
    void digestIsStableForIdenticalContent() throws Exception {
        byte[] a = classBytes("A");
        byte[] b = classBytes("B");
        File j1 = writeJar(new String[]{"com/kryonac/kryonAC/A.class", "com/kryonac/kryonAC/B.class"}, new byte[][]{a, b}, null);
        File j2 = writeJar(new String[]{"com/kryonac/kryonAC/A.class", "com/kryonac/kryonAC/B.class"}, new byte[][]{a, b}, null);

        assertEquals(TamperManifest.digestOf(TamperManifest.computeCurrent(j1)),
                     TamperManifest.digestOf(TamperManifest.computeCurrent(j2)),
                     "identical JARs must produce identical manifests");
        assertFalse(TamperManifest.digestOf(TamperManifest.computeCurrent(j1)).isEmpty());
    }
}
