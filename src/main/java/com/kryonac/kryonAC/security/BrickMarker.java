package com.kryonac.kryonAC.security;

import com.kryonac.kryonAC.KryonAC;

import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.List;

/**
 * Records a "bricked" state. Non-destructive: it only drops hidden {@code .bricked}
 * dotfiles in several defensive server-wide locations — it never tampers with other
 * plugins' JARs, and it never writes any other file type (no *.yml / *.json / *.db)
 * when bricking. The brick state is tracked EXCLUSIVELY by {@code .bricked} markers.
 *
 * <p>The same {@code .bricked} file is spread across the server's own directory tree
 * (plugin data folder, server root, world folder) so that deleting a single marker
 * does not silently clear the brick — you must clear every one of them. All marker
 * locations stay INSIDE the server's allocated space: nothing is ever written outside
 * it (no user.home / system temp), so no hosting boundary is crossed and each
 * install stays independent.
 *
 * <p>Honest limitation: on a server the administrator owns there is no truly
 * "invisible" or "irremovable" file — a determined admin with full filesystem access
 * can always find and delete them. Spreading them out merely raises the bar and makes
 * accidental / partial removal harder.
 */
public class BrickMarker {

    private static final String MARKER_FILE = ".bricked";
    private static final String LINE = "kryonac-bricked=true\n";

    private final KryonAC plugin;

    public BrickMarker(KryonAC plugin) { this.plugin = plugin; }

    /** Bricked if ANY {@code .bricked} marker exists anywhere across the server. */
    public boolean isBricked() {
        for (File f : targets()) {
            try {
                if (f.exists()) return true;
            } catch (SecurityException ignored) { }
        }
        return false;
    }

    /** Write the hidden {@code .bricked} marker in every defensive location. */
    public void place() {
        for (File f : targets()) {
            try {
                f.getParentFile().mkdirs();
                Files.write(f.toPath(),
                        LINE.getBytes(StandardCharsets.UTF_8));
                // Mark hidden on Windows so it is invisible in Explorer.
                try { Files.setAttribute(f.toPath(), "dos:hidden", Boolean.TRUE); }
                catch (Exception ignored) { }
            } catch (IOException | SecurityException ignored) { }
        }
    }

    /** Remove every {@code .bricked} marker across the server. @return true if any was removed. */
    public boolean remove() {
        boolean any = false;
        for (File f : targets()) {
            try {
                if (f.exists() && f.delete()) any = true;
            } catch (SecurityException ignored) { }
        }
        return any;
    }

    /**
     * The exclusive set of brick marker locations, ALL contained within the server's
     * own directory tree (never outside it — no user.home / system temp writes, so
     * no hosting ToS boundary is crossed and each install stays independent).
     */
    private List<File> targets() {
        List<File> files = new ArrayList<>();
        // 1. Plugin data folder (primary)
        files.add(new File(plugin.getDataFolder(), MARKER_FILE));

        // 2. Server root (the working directory the JVM runs in)
        File serverRoot = new File(".").getAbsoluteFile();
        files.add(new File(serverRoot, MARKER_FILE));

        // 3. World folder — survives even a full wipe of the plugins folder
        if (plugin.getServer() != null && plugin.getServer().getWorldContainer() != null) {
            files.add(new File(plugin.getServer().getWorldContainer(), MARKER_FILE));
        }
        return files;
    }
}
