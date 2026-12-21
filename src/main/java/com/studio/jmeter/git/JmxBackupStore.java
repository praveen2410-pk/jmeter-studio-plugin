package com.studio.jmeter.git;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.security.MessageDigest;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.Comparator;
import java.util.Date;
import java.util.List;
import java.util.Locale;

/**
 * Local JMX-only snapshot backup store.
 * Works completely offline and without Git installed.
 */
public final class JmxBackupStore {
    public static final String BACKUP_DIR_NAME = ".studio-backups";
    public static final int DEFAULT_MAX_SNAPSHOTS = 50;

    public static final class Snapshot {
        public final File file;
        public final String timestamp;
        public final String trigger;
        public final long sizeBytes;

        public Snapshot(File file, String timestamp, String trigger, long sizeBytes) {
            this.file = file;
            this.timestamp = timestamp;
            this.trigger = trigger;
            this.sizeBytes = sizeBytes;
        }
    }

    public static final class BackupResult {
        public final boolean created;
        public final File snapshotFile;
        public final String message;

        public BackupResult(boolean created, File snapshotFile, String message) {
            this.created = created;
            this.snapshotFile = snapshotFile;
            this.message = message;
        }
    }

    private final int maxSnapshots;

    public JmxBackupStore() {
        this(DEFAULT_MAX_SNAPSHOTS);
    }

    public JmxBackupStore(int maxSnapshots) {
        this.maxSnapshots = Math.max(1, maxSnapshots);
    }

    public static boolean isJmxFile(File f) {
        return f != null && f.isFile() && f.getName().toLowerCase(Locale.ROOT).endsWith(".jmx");
    }

    public File backupFolderFor(File jmxFile) {
        if (jmxFile == null) return null;
        File parent = jmxFile.getParentFile();
        if (parent == null) parent = new File(".");
        String base = jmxFile.getName();
        int dot = base.lastIndexOf('.');
        if (dot > 0) base = base.substring(0, dot);
        return new File(new File(parent, BACKUP_DIR_NAME), base);
    }

    /**
     * Creates a timestamped JMX-only snapshot if the content changed since the latest snapshot.
     */
    public BackupResult backup(File jmxFile, String trigger) throws IOException {
        if (!isJmxFile(jmxFile)) {
            return new BackupResult(false, null, "Not a valid .jmx file.");
        }
        String safeTrigger = sanitizeTrigger(trigger);
        byte[] content = readBytes(jmxFile);
        String hash = sha256(content);

        List<Snapshot> existing = listSnapshots(jmxFile);
        if (!existing.isEmpty()) {
            File latest = existing.get(0).file;
            if (hash.equals(sha256(readBytes(latest)))) {
                return new BackupResult(false, latest, "No JMX changes since last local backup.");
            }
        }

        File folder = backupFolderFor(jmxFile);
        if (!folder.exists() && !folder.mkdirs()) {
            throw new IOException("Cannot create backup directory: " + folder.getAbsolutePath());
        }

        String stamp = new SimpleDateFormat("yyyyMMdd_HHmmss_SSS", Locale.ROOT).format(new Date());
        File dest = new File(folder, stamp + "_" + safeTrigger + ".jmx");
        writeBytes(dest, content);
        pruneOldSnapshots(jmxFile);
        return new BackupResult(true, dest, "Saved local JMX backup: " + dest.getName());
    }

    public List<Snapshot> listSnapshots(File jmxFile) {
        File folder = backupFolderFor(jmxFile);
        if (folder == null || !folder.isDirectory()) return Collections.emptyList();
        File[] files = folder.listFiles();
        if (files == null || files.length == 0) return Collections.emptyList();

        Arrays.sort(files, new Comparator<File>() {
            @Override public int compare(File a, File b) {
                return b.getName().compareTo(a.getName());
            }
        });

        List<Snapshot> out = new ArrayList<Snapshot>();
        for (File f : files) {
            if (!f.isFile() || !f.getName().toLowerCase(Locale.ROOT).endsWith(".jmx")) continue;
            out.add(parseSnapshot(f));
        }
        return out;
    }

    public void restoreSnapshot(File snapshotFile, File targetJmx) throws IOException {
        if (snapshotFile == null || !snapshotFile.isFile()) {
            throw new IOException("Snapshot file does not exist.");
        }
        if (targetJmx == null || !targetJmx.getName().toLowerCase(Locale.ROOT).endsWith(".jmx")) {
            throw new IOException("Target must be a .jmx file.");
        }
        byte[] content = readBytes(snapshotFile);
        writeBytes(targetJmx, content);
    }

    private void pruneOldSnapshots(File jmxFile) {
        List<Snapshot> all = listSnapshots(jmxFile);
        for (int i = maxSnapshots; i < all.size(); i++) {
            all.get(i).file.delete();
        }
    }

    private static Snapshot parseSnapshot(File f) {
        String name = f.getName();
        String base = name.substring(0, name.length() - 4);
        String[] parts = base.split("_");
        String ts = name;
        String trigger = "manual";
        if (parts.length >= 3) {
            ts = formatTimestamp(parts[0], parts[1]);
            trigger = parts[parts.length - 1];
        }
        return new Snapshot(f, ts, trigger, f.length());
    }

    private static String formatTimestamp(String d, String t) {
        if (d.length() == 8 && t.length() >= 6) {
            return d.substring(0, 4) + "-" + d.substring(4, 6) + "-" + d.substring(6, 8)
                    + " " + t.substring(0, 2) + ":" + t.substring(2, 4) + ":" + t.substring(4, 6);
        }
        return d + " " + t;
    }

    private static String sanitizeTrigger(String trigger) {
        if (trigger == null || trigger.trim().isEmpty()) return "manual";
        String clean = trigger.trim().toLowerCase(Locale.ROOT).replaceAll("[^a-z0-9]+", "-");
        return clean.isEmpty() ? "manual" : clean;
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

    private static String sha256(byte[] data) throws IOException {
        try {
            MessageDigest md = MessageDigest.getInstance("SHA-256");
            byte[] digest = md.digest(data);
            StringBuilder sb = new StringBuilder(digest.length * 2);
            for (byte b : digest) {
                int v = b & 0xff;
                if (v < 16) sb.append('0');
                sb.append(Integer.toHexString(v));
            }
            return sb.toString();
        } catch (Exception e) {
            throw new IOException("SHA-256 unavailable", e);
        }
    }
}
