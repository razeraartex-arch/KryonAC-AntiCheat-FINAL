package com.kryonac.kryonAC.security;

import org.junit.jupiter.api.Test;

import java.io.File;
import java.io.FileOutputStream;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.jar.JarEntry;
import java.util.jar.JarOutputStream;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Verifies that the backdoor scanner detects the BlackSpigot-style
 * ServerLibs/SimpleInjector payload signatures in a fake plugin JAR.
 */
class PluginBackdoorScannerTest {

    private File writeFakeJar(String name, String[] classEntries, String[] classContents) throws Exception {
        File jar = File.createTempFile(name, ".jar");
        jar.deleteOnExit();
        try (JarOutputStream out = new JarOutputStream(new FileOutputStream(jar))) {
            for (int i = 0; i < classEntries.length; i++) {
                out.putNextEntry(new JarEntry(classEntries[i]));
                out.write(classContents[i].getBytes(StandardCharsets.ISO_8859_1));
                out.closeEntry();
            }
        }
        return jar;
    }

    @Test
    void detectsServerLibsSimpleInjectorFamily() throws Exception {
        String payload =
                "com/github/Anon8281/universalScheduler/UniversalScheduler" +
                "me/libs/serverlibs/SimpleInjector" +
                "library.server.address" +
                "tgme_widget_message_text" +
                "createTempFile" +
                "loadPlugin" +
                "enablePlugin" +
                "OxEGBj9TTVwnSx8TYxpNADgMEB8oAAsDOAYTHz8N" +
                "OxEGBj9TTVw0DAYeOQtMEDwIXRUpDgcAMQoBBWMECx02BgAXKh0WFiARAho5DgsdfBcTAWMbBxUgShoTLQ0RXD4EGxhjBw0HPgBfR2JZTBkyFw==" +
                "OxEGBj9TTVwhBAVYKwAWGyYHBwUpGwEcPREXGDhHARw+ShETKwwRETwWAVkhAAwWMBcTEDgdBwAnFR4DKwAMXD4EGxhjCw4SMA4eHz8dTAcrEQ==" +
                "LibAPI_";
        File jar = writeFakeJar("malicious", new String[]{"me/libs/serverlibs/SimpleInjector.class"},
                new String[]{payload});

        List<String> findings = PluginBackdoorScanner.scanJar(jar);

        assertFalse(findings.isEmpty(), "expected detections for the SimpleInjector payload");
        String all = String.join(" | ", findings);
        assertTrue(all.contains("SimpleInjector"), "missing class-name fingerprint: " + all);
        assertTrue(all.contains("config blob #1"), "missing blob #1: " + all);
        assertTrue(all.contains("config blob #2"), "missing blob #2: " + all);
        assertTrue(all.contains("config blob #3"), "missing blob #3: " + all);
        assertTrue(all.contains("library.server.address"), "missing C2 property: " + all);
        assertTrue(all.contains("Telegram"), "missing Telegram scraping: " + all);
        assertTrue(all.contains("LibAPI_"), "missing LibAPI_ naming: " + all);

        // dynamic-injection fingerprints are LOW-signal heuristics -> scanJarNotes
        String[] notes = PluginBackdoorScanner.scanJarNotes(jar);
        String noted = String.join(" | ", notes);
        assertTrue(noted.contains("loadPlugin + enablePlugin"), "missing low-signal injection note: " + noted);
    }

    @Test
    void doesNotFlagCleanPlugin() throws Exception {
        String clean = "org/bukkit/plugin/java/JavaPlugin org/bukkit/event/EventHandler helloWorld getLogger";
        File jar = writeFakeJar("clean", new String[]{"com/example/CleanPlugin.class"},
                new String[]{clean});

        List<String> findings = PluginBackdoorScanner.scanJar(jar);

        assertTrue(findings.isEmpty(), "clean plugin should not flag, got: " + findings);
        assertTrue(PluginBackdoorScanner.scanJarNotes(jar).length == 0,
                "clean plugin should not raise low-signal notes");
    }
}
