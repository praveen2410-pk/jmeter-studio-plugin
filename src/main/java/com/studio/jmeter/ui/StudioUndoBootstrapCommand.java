package com.studio.jmeter.ui;

import java.awt.GraphicsEnvironment;
import java.awt.event.ActionEvent;
import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.prefs.Preferences;
import org.apache.jmeter.gui.action.Command;
import org.apache.jmeter.util.JMeterUtils;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Early JMeter Command discovered during {@code ActionRouter.populateCommandMap()}
 * before {@code UndoHistory} and {@code JMeterToolBar} initialize.
 * Ensures {@code undo.history.size} defaults to 5 on first launch while always
 * respecting any manual configuration (including 0) by the user.
 */
public final class StudioUndoBootstrapCommand implements Command {
    private static final Logger log = LoggerFactory.getLogger(StudioUndoBootstrapCommand.class);

    public static final String PROP_UNDO_SIZE = "undo.history.size";
    public static final int DEFAULT_UNDO_SIZE = 5;
    static final String PREF_BOOTSTRAPPED_BINS = "studio.undoHistory.bootstrappedBins";
    private static final String HEADER_COMMENT =
            "# Enabled by Studio plugin (edit or set to 0 to customize/disable)";

    private static volatile boolean bootstrappedInJvm;

    public interface PropertyApplier {
        void apply(String key, String value);
    }

    public StudioUndoBootstrapCommand() {
        ensureBootstrapped();
    }

    @Override
    public void doAction(ActionEvent e) {
        // Bootstrap runs once during Command discovery; no interactive action needed.
    }

    @Override
    public Set<String> getActionNames() {
        return Collections.emptySet();
    }

    public static void ensureBootstrapped() {
        if (bootstrappedInJvm || GraphicsEnvironment.isHeadless()) return;
        if (JMeterUtils.getJMeterProperties() == null) return;
        bootstrappedInJvm = true;
        try {
            String current = JMeterUtils.getProperty(PROP_UNDO_SIZE);
            String binDir = JMeterUtils.getJMeterBinDir();
            File userProps = (binDir == null || binDir.trim().isEmpty())
                    ? null
                    : new File(binDir, "user.properties");
            Preferences prefs = Preferences.userNodeForPackage(StudioUndoBootstrapCommand.class);
            bootstrap(current, userProps, prefs, new PropertyApplier() {
                @Override public void apply(String key, String value) {
                    JMeterUtils.setProperty(key, value);
                }
            });
        } catch (Throwable t) {
            log.debug("Could not bootstrap {}: {}", PROP_UNDO_SIZE, t.getMessage());
        }
    }

    /**
     * Applies default {@code undo.history.size=5} once per JMeter bin folder if the user has not
     * already configured a positive size or explicitly set/removed it in {@code user.properties}.
     */
    public static int bootstrap(
            String currentPropValue,
            File userPropsFile,
            Preferences prefs,
            PropertyApplier applier) {
        int configured = parseIntOrZero(currentPropValue);
        String binKey = binKeyFor(userPropsFile);

        if (configured > 0) {
            markBootstrapped(prefs, binKey);
            return configured;
        }

        List<String> lines = readLinesQuietly(userPropsFile);
        if (hasExplicitProperty(lines, PROP_UNDO_SIZE)) {
            markBootstrapped(prefs, binKey);
            return configured;
        }

        if (isAlreadyBootstrapped(prefs, binKey)) {
            return configured;
        }

        if (applier != null) {
            applier.apply(PROP_UNDO_SIZE, String.valueOf(DEFAULT_UNDO_SIZE));
        }
        persistDefaultToUserProps(userPropsFile, lines);
        markBootstrapped(prefs, binKey);
        return DEFAULT_UNDO_SIZE;
    }

    static boolean hasExplicitProperty(List<String> lines, String key) {
        if (lines == null) return false;
        for (String raw : lines) {
            String trimmed = raw.trim();
            if (trimmed.isEmpty() || trimmed.startsWith("#") || trimmed.startsWith("!")) continue;
            if (trimmed.startsWith(key)) {
                String rest = trimmed.substring(key.length()).trim();
                if (rest.startsWith("=") || rest.startsWith(":")) return true;
            }
        }
        return false;
    }

    private static void persistDefaultToUserProps(File userPropsFile, List<String> existingLines) {
        if (userPropsFile == null) return;
        try {
            File parent = userPropsFile.getParentFile();
            if (parent != null && !parent.exists()) parent.mkdirs();
            List<String> out = new ArrayList<String>(existingLines);
            if (!out.isEmpty() && !out.get(out.size() - 1).trim().isEmpty()) {
                out.add("");
            }
            out.add(HEADER_COMMENT);
            out.add(PROP_UNDO_SIZE + "=" + DEFAULT_UNDO_SIZE);
            Files.write(userPropsFile.toPath(), out, StandardCharsets.UTF_8);
        } catch (IOException ex) {
            log.debug("Could not write {} to {}: {}", PROP_UNDO_SIZE, userPropsFile, ex.getMessage());
        }
    }

    private static List<String> readLinesQuietly(File file) {
        if (file == null || !file.isFile()) return Collections.emptyList();
        try {
            return Files.readAllLines(file.toPath(), StandardCharsets.UTF_8);
        } catch (IOException ex) {
            return Collections.emptyList();
        }
    }

    private static int parseIntOrZero(String raw) {
        if (raw == null) return 0;
        String s = raw.trim();
        if (s.isEmpty()) return 0;
        try {
            return Integer.parseInt(s);
        } catch (NumberFormatException ex) {
            return 0;
        }
    }

    private static String binKeyFor(File userPropsFile) {
        if (userPropsFile == null) return "<default>";
        try {
            return userPropsFile.getCanonicalPath();
        } catch (IOException ex) {
            return userPropsFile.getAbsolutePath();
        }
    }

    private static boolean isAlreadyBootstrapped(Preferences prefs, String binKey) {
        if (prefs == null) return false;
        String raw = prefs.get(PREF_BOOTSTRAPPED_BINS, "");
        if (raw.isEmpty()) return false;
        for (String entry : raw.split("\\|")) {
            if (binKey.equals(entry)) return true;
        }
        return false;
    }

    private static void markBootstrapped(Preferences prefs, String binKey) {
        if (prefs == null || binKey == null || binKey.isEmpty()) return;
        String raw = prefs.get(PREF_BOOTSTRAPPED_BINS, "");
        Set<String> set = new LinkedHashSet<String>();
        if (!raw.isEmpty()) {
            for (String entry : raw.split("\\|")) {
                if (!entry.isEmpty()) set.add(entry);
            }
        }
        if (set.add(binKey)) {
            StringBuilder sb = new StringBuilder();
            for (String entry : set) {
                if (sb.length() > 0) sb.append('|');
                sb.append(entry);
            }
            prefs.put(PREF_BOOTSTRAPPED_BINS, sb.toString());
        }
    }
}
