package com.studio.jmeter.git;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.util.ArrayDeque;
import java.util.Arrays;
import java.util.Deque;
import java.util.HashMap;
import java.util.Map;

/**
 * 5-step Undo / Redo store for saved .jmx files.
 * Captures the baseline when a .jmx is opened, pushes previous saved states onto
 * the Undo stack (max 5) on each Save, and writes snapshots to .studio-backups/<script>/undo-redo/.
 */
public final class JmxUndoRedoStore {
    public static final int MAX_STEPS = 5;

    private static final class ScriptHistory {
        byte[] current;
        final Deque<byte[]> undo = new ArrayDeque<byte[]>();
        final Deque<byte[]> redo = new ArrayDeque<byte[]>();
    }

    private final Map<String, ScriptHistory> histories = new HashMap<String, ScriptHistory>();
    private final int maxSteps;

    public JmxUndoRedoStore() {
        this(MAX_STEPS);
    }

    public JmxUndoRedoStore(int maxSteps) {
        this.maxSteps = Math.max(1, maxSteps);
    }

    public synchronized void recordBaselineIfNeeded(File jmxFile) {
        if (!JmxBackupStore.isJmxFile(jmxFile)) return;
        String key = canonicalKey(jmxFile);
        ScriptHistory h = histories.get(key);
        if (h == null) {
            try {
                h = new ScriptHistory();
                h.current = readBytes(jmxFile);
                histories.put(key, h);
            } catch (IOException ignore) { }
        }
    }

    public synchronized boolean onSaved(File jmxFile) {
        if (!JmxBackupStore.isJmxFile(jmxFile)) return false;
        String key = canonicalKey(jmxFile);
        try {
            byte[] next = readBytes(jmxFile);
            ScriptHistory h = histories.get(key);
            if (h == null) {
                h = new ScriptHistory();
                h.current = next;
                histories.put(key, h);
                return false;
            }
            if (h.current != null && Arrays.equals(h.current, next)) {
                return false;
            }
            if (h.current != null) {
                pushBounded(h.undo, h.current);
            }
            h.redo.clear();
            h.current = next;
            persistUndoRedoFolder(jmxFile, h);
            return true;
        } catch (IOException e) {
            return false;
        }
    }

    public synchronized boolean canUndo(File jmxFile) {
        ScriptHistory h = get(jmxFile);
        return h != null && !h.undo.isEmpty();
    }

    public synchronized boolean canRedo(File jmxFile) {
        ScriptHistory h = get(jmxFile);
        return h != null && !h.redo.isEmpty();
    }

    public synchronized int undoCount(File jmxFile) {
        ScriptHistory h = get(jmxFile);
        return h == null ? 0 : h.undo.size();
    }

    public synchronized int redoCount(File jmxFile) {
        ScriptHistory h = get(jmxFile);
        return h == null ? 0 : h.redo.size();
    }

    public synchronized boolean undo(File jmxFile) throws IOException {
        if (!JmxBackupStore.isJmxFile(jmxFile)) return false;
        ScriptHistory h = get(jmxFile);
        if (h == null || h.undo.isEmpty()) return false;

        byte[] prev = h.undo.removeLast();
        byte[] now = readBytes(jmxFile);
        pushBounded(h.redo, now);
        writeBytes(jmxFile, prev);
        h.current = prev;
        persistUndoRedoFolder(jmxFile, h);
        return true;
    }

    public synchronized boolean redo(File jmxFile) throws IOException {
        if (!JmxBackupStore.isJmxFile(jmxFile)) return false;
        ScriptHistory h = get(jmxFile);
        if (h == null || h.redo.isEmpty()) return false;

        byte[] next = h.redo.removeLast();
        byte[] now = readBytes(jmxFile);
        pushBounded(h.undo, now);
        writeBytes(jmxFile, next);
        h.current = next;
        persistUndoRedoFolder(jmxFile, h);
        return true;
    }

    private ScriptHistory get(File jmxFile) {
        if (jmxFile == null) return null;
        return histories.get(canonicalKey(jmxFile));
    }

    private void pushBounded(Deque<byte[]> deque, byte[] item) {
        deque.addLast(item);
        while (deque.size() > maxSteps) {
            deque.removeFirst();
        }
    }

    private void persistUndoRedoFolder(File jmxFile, ScriptHistory h) {
        try {
            File base = new JmxBackupStore().backupFolderFor(jmxFile);
            if (base == null) return;
            File dir = new File(base, "undo-redo");
            if (!dir.exists() && !dir.mkdirs()) return;
            File[] old = dir.listFiles();
            if (old != null) {
                for (File f : old) f.delete();
            }
            int i = 1;
            for (byte[] b : h.undo) {
                writeBytes(new File(dir, "undo_" + (i++) + ".jmx"), b);
            }
            i = 1;
            for (byte[] b : h.redo) {
                writeBytes(new File(dir, "redo_" + (i++) + ".jmx"), b);
            }
        } catch (Exception ignore) { }
    }

    private static String canonicalKey(File f) {
        try {
            return f.getCanonicalPath();
        } catch (IOException e) {
            return f.getAbsolutePath();
        }
    }

    private static byte[] readBytes(File f) throws IOException {
        FileInputStream in = new FileInputStream(f);
        try {
            ByteArrayOutputStream out = new ByteArrayOutputStream();
            byte[] buf = new byte[8192];
            int n;
            while ((n = in.read(buf)) >= 0) out.write(buf, 0, n);
            return out.toByteArray();
        } finally {
            in.close();
        }
    }

    private static void writeBytes(File f, byte[] data) throws IOException {
        FileOutputStream out = new FileOutputStream(f);
        try {
            out.write(data);
        } finally {
            out.close();
        }
    }
}
