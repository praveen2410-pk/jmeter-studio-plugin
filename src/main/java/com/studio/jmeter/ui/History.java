package com.studio.jmeter.ui;

import java.awt.Component;
import java.awt.Container;
import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.security.MessageDigest;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.Comparator;
import java.util.List;
import javax.swing.SwingUtilities;
import javax.swing.text.JTextComponent;
import org.apache.jmeter.gui.GuiPackage;

/**
 * On-disk payload history: a snapshot of the editor text is stored before every Studio change
 * (beautify, compact, fixes, parameterize). It survives restarts, so a payload can be restored after a test run.
 * Location: ~/.jmeter-studio/history/&lt;hash of element path&gt;/&lt;millis&gt;.txt
 */
final class History {
    static final class Entry {
        File file; long time; String label = "", path = ""; int ordinal; int size;
        String text() {
            try {
                String all = new String(Files.readAllBytes(file.toPath()), StandardCharsets.UTF_8);
                int nl = all.indexOf('\n');
                return nl < 0 ? "" : all.substring(nl + 1);
            } catch (IOException e) { return ""; }
        }
    }

    private static final int MAX = 100;

    private History() { }

    static String nodePath() {
        GuiPackage gp = GuiPackage.getInstance();
        return gp == null || gp.getCurrentNode() == null ? "(no element)" : Gui.path(gp.getCurrentNode());
    }

    static int ordinal(JTextComponent c) {
        java.awt.Window w = SwingUtilities.getWindowAncestor(c);
        if (w == null) return 0;
        List<JTextComponent> all = new ArrayList<JTextComponent>();
        collect(w, all);
        return Math.max(0, all.indexOf(c));
    }

    private static void collect(Container p, List<JTextComponent> out) {
        for (Component ch : p.getComponents()) {
            if (ch instanceof JTextComponent && ch.isShowing()) out.add((JTextComponent) ch);
            if (ch instanceof Container) collect((Container) ch, out);
        }
    }

    private static File dir(String path) {
        try {
            byte[] h = MessageDigest.getInstance("SHA-1").digest(path.getBytes(StandardCharsets.UTF_8));
            StringBuilder b = new StringBuilder();
            for (int i = 0; i < 8; i++) b.append(String.format("%02x", h[i]));
            File d = new File(System.getProperty("user.home"), ".jmeter-studio/history/" + b);
            d.mkdirs();
            return d;
        } catch (Exception e) { return new File(System.getProperty("java.io.tmpdir")); }
    }

    static void save(JTextComponent c, String label, String text) {
        if (text == null || text.trim().isEmpty()) return;
        try {
            String path = nodePath();
            int ord = ordinal(c);
            List<Entry> existing = list(path, ord);
            if (!existing.isEmpty() && existing.get(0).text().equals(text)) return;
            File f = new File(dir(path), System.currentTimeMillis() + ".txt");
            String head = "#studio-history\t" + label.replace('\t', ' ') + "\t" + ord + "\t" + path.replace('\t', ' ').replace('\n', ' ') + "\n";
            Files.write(f.toPath(), (head + text).getBytes(StandardCharsets.UTF_8));
            File[] files = f.getParentFile().listFiles();
            if (files != null && files.length > MAX) {
                Arrays.sort(files);
                for (int i = 0; i < files.length - MAX; i++) files[i].delete();
            }
        } catch (IOException ignore) { }
    }

    /** Newest first. ordinal &lt; 0 = every field of the element. */
    static List<Entry> list(String path, int ordinal) {
        List<Entry> out = new ArrayList<Entry>();
        File[] files = dir(path).listFiles();
        if (files == null) return out;
        for (File f : files) {
            if (!f.getName().endsWith(".txt")) continue;
            try {
                List<String> lines = Files.readAllLines(f.toPath(), StandardCharsets.UTF_8);
                if (lines.isEmpty() || !lines.get(0).startsWith("#studio-history")) continue;
                String[] h = lines.get(0).split("\t", 4);
                Entry e = new Entry();
                e.file = f;
                e.time = Long.parseLong(f.getName().replace(".txt", ""));
                e.label = h.length > 1 ? h[1] : "";
                e.ordinal = h.length > 2 ? Integer.parseInt(h[2]) : 0;
                e.path = h.length > 3 ? h[3] : "";
                e.size = (int) Math.max(0, f.length() - lines.get(0).length() - 1);
                if (ordinal < 0 || e.ordinal == ordinal) out.add(e);
            } catch (Exception ignore) { }
        }
        Collections.sort(out, new Comparator<Entry>() { public int compare(Entry a, Entry b) { return Long.compare(b.time, a.time); } });
        return out;
    }
}
