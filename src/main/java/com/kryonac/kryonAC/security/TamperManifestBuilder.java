package com.kryonac.kryonAC.security;

import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.Enumeration;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.jar.JarEntry;
import java.util.jar.JarFile;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;
import java.util.zip.ZipOutputStream;

/**
 * Build-time tool: embeds the SHA-256 integrity manifest into the FINAL (already
 * shaded) JAR so checksums always match the exact deployed byte content.
 *
 * <p>Wired into the release pipeline via {@code build-release.bat}: after Maven
 * shades the JAR, the builder re-packs it with the manifest embedded. Run:
 * {@code java -cp <outputDirectory> com.kryonac.kryonAC.security.TamperManifestBuilder <final.jar>}
 */
public final class TamperManifestBuilder {

    private static final String ENTRY = "tamper/manifest.dat";
    private static final String HEADER = "KRYONAC_TAMPER_MANIFEST_V2";
    private static final String PACKAGE = "com/kryonac/kryonAC/";

    private TamperManifestBuilder() {}

    public static void main(String[] args) {
        if (args.length < 1) {
            System.err.println("Usage: TamperManifestBuilder <final.jar>");
            System.exit(2);
        }
        if (!build(new File(args[0]))) System.exit(1);
    }

    public static boolean build(File jar) {
        if (!jar.exists()) {
            System.err.println("[KryonAC-tamper] JAR not found: " + jar);
            return false;
        }
        try {
            Map<String, String> map = new LinkedHashMap<>();
            MessageDigest sha = MessageDigest.getInstance("SHA-256");
            try (JarFile jf = new JarFile(jar)) {
                Enumeration<JarEntry> en = jf.entries();
                while (en.hasMoreElements()) {
                    JarEntry e = en.nextElement();
                    String n = e.getName();
                    if (!n.endsWith(".class") || !n.startsWith(PACKAGE)) continue;
                    try (InputStream is = jf.getInputStream(e)) {
                        map.put(n, hex(sha.digest(is.readAllBytes())));
                    }
                }
            }

            StringBuilder sb = new StringBuilder(HEADER).append('\n');
            map.forEach((k, v) -> sb.append(k).append('=').append(v).append('\n'));
            byte[] manifest = sb.toString().getBytes(StandardCharsets.UTF_8);

            File tmp = new File(jar.getParentFile(), jar.getName() + ".tamper-tmp");
            try (ZipInputStream zin = new ZipInputStream(new FileInputStream(jar));
                 ZipOutputStream zout = new ZipOutputStream(new FileOutputStream(tmp))) {
                ZipEntry me = new ZipEntry(ENTRY);
                zout.putNextEntry(me);
                zout.write(manifest);
                zout.closeEntry();
                ZipEntry in;
                while ((in = zin.getNextEntry()) != null) {
                    if (in.getName().equals(ENTRY)) {
                        zin.closeEntry();
                        continue;
                    }
                    ZipEntry out = new ZipEntry(in.getName());
                    zout.putNextEntry(out);
                    zin.transferTo(zout);
                    zout.closeEntry();
                }
            }

            if (jar.exists() && !jar.delete()) throw new IOException("Cannot delete " + jar);
            if (!tmp.renameTo(jar)) throw new IOException("Cannot replace " + jar);
            System.out.println("[KryonAC-tamper] Embedded manifest for "
                    + map.size() + " classes into " + jar.getName());
            return true;
        } catch (Exception e) {
            System.err.println("[KryonAC-tamper] FAILED: " + e.getMessage());
            return false;
        }
    }

    private static String hex(byte[] b) {
        StringBuilder sb = new StringBuilder(b.length * 2);
        for (byte x : b) sb.append(String.format("%02x", x));
        return sb.toString();
    }
}
