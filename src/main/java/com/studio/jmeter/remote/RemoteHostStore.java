package com.studio.jmeter.remote;

import java.io.File;
import java.io.IOException;
import java.net.Inet4Address;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.NetworkInterface;
import java.net.Socket;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.Enumeration;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import org.apache.jmeter.util.JMeterUtils;

/**
 * Reads, updates, and health-checks JMeter's {@code remote_hosts} property
 * (persisting changes to {@code bin/jmeter.properties} and updating runtime {@code JMeterUtils}).
 */
public final class RemoteHostStore {
    public static final int DEFAULT_RMI_PORT = 1099;

    private RemoteHostStore() { }

    public static final class HostPort {
        public final String raw;
        public final String host;
        public final int port;

        HostPort(String raw, String host, int port) {
            this.raw = raw;
            this.host = host;
            this.port = port;
        }
    }

    public static final class HealthResult {
        public final boolean online;
        public final long latencyMs;
        public final String message;

        HealthResult(boolean online, long latencyMs, String message) {
            this.online = online;
            this.latencyMs = latencyMs;
            this.message = message;
        }
    }

    public static List<String> parseHosts(String raw) {
        Set<String> seen = new LinkedHashSet<String>();
        if (raw != null) {
            for (String part : raw.split(",")) {
                String t = part.trim();
                if (!t.isEmpty()) seen.add(t);
            }
        }
        return new ArrayList<String>(seen);
    }

    /** Returns all hosts configured in runtime JMeterUtils / jmeter.properties. */
    public static List<String> loadHosts() {
        String runtime = null;
        try {
            runtime = JMeterUtils.getProperty("remote_hosts");
        } catch (Exception ignore) { }
        if (runtime != null && !runtime.trim().isEmpty()) {
            return parseHosts(runtime);
        }
        File props = jmeterPropertiesFile();
        if (props != null && props.isFile()) {
            return readHostsFromFile(props);
        }
        return new ArrayList<String>();
    }

    /**
     * Returns configured distributed slave IPs (ignoring bare JMeter default {@code 127.0.0.1} / {@code localhost}
     * when it is the only entry).
     */
    public static List<String> configuredDistributedSlaves() {
        List<String> all = loadHosts();
        if (all.size() == 1) {
            HostPort hp = parseHostPort(all.get(0), DEFAULT_RMI_PORT);
            if ("127.0.0.1".equals(hp.host) || "localhost".equalsIgnoreCase(hp.host)) {
                return new ArrayList<String>();
            }
        }
        return all;
    }

    public static HostPort parseHostPort(String entry, int defaultPort) {
        String s = entry == null ? "" : entry.trim();
        int colon = s.lastIndexOf(':');
        if (colon > 0 && colon < s.length() - 1 && !s.contains("]")) {
            try {
                int p = Integer.parseInt(s.substring(colon + 1).trim());
                return new HostPort(s, s.substring(0, colon).trim(), p);
            } catch (NumberFormatException ignore) { }
        }
        return new HostPort(s, s, defaultPort);
    }

    public static int defaultRmiPort() {
        try {
            return JMeterUtils.getPropDefault("server_port", DEFAULT_RMI_PORT);
        } catch (Exception ignore) {
            return DEFAULT_RMI_PORT;
        }
    }

    /** Returns this Master machine's active IPv4 address (preferring the slave subnet if matched). */
    public static String localMasterIp() {
        List<String> slaves = loadHosts();
        String firstSlave = slaves.isEmpty() ? "" : parseHostPort(slaves.get(0), DEFAULT_RMI_PORT).host;
        int dot2 = firstSlave.indexOf('.', firstSlave.indexOf('.') + 1);
        String subnetPrefix = dot2 > 0 ? firstSlave.substring(0, dot2 + 1) : "";

        String firstNonLoopback = null;
        try {
            Enumeration<NetworkInterface> ifaces = NetworkInterface.getNetworkInterfaces();
            while (ifaces != null && ifaces.hasMoreElements()) {
                NetworkInterface nif = ifaces.nextElement();
                if (!nif.isUp() || nif.isLoopback() || nif.isVirtual()) continue;
                Enumeration<InetAddress> addrs = nif.getInetAddresses();
                while (addrs.hasMoreElements()) {
                    InetAddress a = addrs.nextElement();
                    if (a instanceof Inet4Address && !a.isLoopbackAddress()) {
                        String ip = a.getHostAddress();
                        if (!subnetPrefix.isEmpty() && ip.startsWith(subnetPrefix)) return ip;
                        if (firstNonLoopback == null) firstNonLoopback = ip;
                    }
                }
            }
        } catch (Exception ignore) { }
        if (firstNonLoopback != null) return firstNonLoopback;
        try {
            return InetAddress.getLocalHost().getHostAddress();
        } catch (Exception ex) {
            return "127.0.0.1";
        }
    }

    public static HealthResult checkReachable(String hostEntry, int timeoutMs) {
        HostPort hp = parseHostPort(hostEntry, defaultRmiPort());
        if (hp.host.isEmpty()) return new HealthResult(false, 0L, "Empty host");
        long t0 = System.currentTimeMillis();
        try (Socket sock = new Socket()) {
            sock.connect(new InetSocketAddress(hp.host, hp.port), Math.max(300, timeoutMs));
            long ms = Math.max(1L, System.currentTimeMillis() - t0);
            return new HealthResult(true, ms, "Online (" + ms + " ms)");
        } catch (IOException ex) {
            String msg = ex.getMessage() == null ? "Unreachable" : ex.getMessage();
            if (msg.length() > 40) msg = msg.substring(0, 37) + "...";
            return new HealthResult(false, 0L, "Offline (" + msg + ")");
        }
    }

    public static File jmeterPropertiesFile() {
        try {
            String binDir = JMeterUtils.getJMeterBinDir();
            if (binDir != null && !binDir.trim().isEmpty()) {
                return new File(binDir, "jmeter.properties");
            }
        } catch (Exception ignore) { }
        return null;
    }

    public static void saveHosts(List<String> hosts) throws IOException {
        List<String> clean = new ArrayList<String>(new LinkedHashSet<String>());
        for (String h : hosts) {
            if (h != null && !h.trim().isEmpty()) clean.add(h.trim());
        }
        String joined = join(clean);
        try {
            JMeterUtils.setProperty("remote_hosts", joined);
        } catch (Exception ignore) { }

        File props = jmeterPropertiesFile();
        if (props != null && props.isFile()) {
            saveHostsToFile(props, clean);
        }
    }

    static List<String> readHostsFromFile(File file) {
        try {
            List<String> lines = Files.readAllLines(file.toPath(), StandardCharsets.UTF_8);
            for (String line : lines) {
                String t = line.trim();
                if (t.startsWith("#")) continue;
                if (t.startsWith("remote_hosts=") || t.startsWith("remote_hosts =")) {
                    int eq = t.indexOf('=');
                    return parseHosts(t.substring(eq + 1));
                }
            }
        } catch (IOException ignore) { }
        return new ArrayList<String>();
    }

    public static void saveHostsToFile(File file, List<String> hosts) throws IOException {
        List<String> lines = file.exists()
                ? new ArrayList<String>(Files.readAllLines(file.toPath(), StandardCharsets.UTF_8))
                : new ArrayList<String>();
        String newLine = "remote_hosts=" + join(hosts);

        int activeIdx = -1;
        int commentedIdx = -1;
        for (int i = 0; i < lines.size(); i++) {
            String t = lines.get(i).trim();
            if (t.startsWith("remote_hosts=") || t.startsWith("remote_hosts =")) {
                activeIdx = i;
                break;
            }
            if (commentedIdx < 0 && (t.startsWith("#remote_hosts=") || t.startsWith("# remote_hosts="))) {
                commentedIdx = i;
            }
        }

        if (activeIdx >= 0) {
            lines.set(activeIdx, newLine);
        } else if (commentedIdx >= 0) {
            lines.add(commentedIdx + 1, newLine);
        } else {
            lines.add(newLine);
        }
        Files.write(file.toPath(), lines, StandardCharsets.UTF_8);
    }

    public static final class ManagedHost {
        public final String entry;
        public final boolean enabled;

        public ManagedHost(String entry, boolean enabled) {
            this.entry = entry;
            this.enabled = enabled;
        }
    }

    private static final String DISABLED_KEY = "#studio.disabled_remote_hosts=";

    /** Strict IPv4 validation (4 numeric octets 0..255, optional :port 1..65535; rejects letters). */
    public static boolean isValidIpEntry(String raw) {
        if (raw == null) return false;
        String s = raw.trim();
        if (s.isEmpty()) return false;
        String ip = s;
        int colon = s.indexOf(':');
        if (colon >= 0) {
            if (colon == 0 || colon == s.length() - 1 || s.indexOf(':', colon + 1) >= 0) return false;
            ip = s.substring(0, colon).trim();
            String portStr = s.substring(colon + 1).trim();
            if (!portStr.matches("\\d{1,5}")) return false;
            try {
                int p = Integer.parseInt(portStr);
                if (p < 1 || p > 65535) return false;
            } catch (NumberFormatException ex) {
                return false;
            }
        }
        return isValidIpv4(ip);
    }

    public static boolean isValidIpv4(String ip) {
        if (ip == null) return false;
        String s = ip.trim();
        String[] parts = s.split("\\.", -1);
        if (parts.length != 4) return false;
        for (String p : parts) {
            if (p.isEmpty() || p.length() > 3 || !p.matches("\\d+")) return false;
            int val = Integer.parseInt(p);
            if (val < 0 || val > 255) return false;
        }
        return true;
    }

    public static List<ManagedHost> loadManagedHosts() {
        File props = jmeterPropertiesFile();
        if (props != null && props.isFile()) {
            return loadManagedHostsFromFile(props);
        }
        List<ManagedHost> out = new ArrayList<ManagedHost>();
        for (String h : loadHosts()) out.add(new ManagedHost(h, true));
        return out;
    }

    static List<ManagedHost> loadManagedHostsFromFile(File file) {
        List<String> enabled = new ArrayList<String>();
        List<String> disabled = new ArrayList<String>();
        try {
            List<String> lines = Files.readAllLines(file.toPath(), StandardCharsets.UTF_8);
            for (String line : lines) {
                String t = line.trim();
                if (t.startsWith(DISABLED_KEY)) {
                    disabled.addAll(parseHosts(t.substring(DISABLED_KEY.length())));
                } else if (!t.startsWith("#") && (t.startsWith("remote_hosts=") || t.startsWith("remote_hosts ="))) {
                    int eq = t.indexOf('=');
                    enabled.addAll(parseHosts(t.substring(eq + 1)));
                }
            }
        } catch (IOException ignore) { }
        if (enabled.isEmpty() && disabled.isEmpty()) {
            for (String h : loadHosts()) enabled.add(h);
        }
        Set<String> seen = new LinkedHashSet<String>();
        List<ManagedHost> out = new ArrayList<ManagedHost>();
        for (String h : enabled) {
            if (seen.add(h)) out.add(new ManagedHost(h, true));
        }
        for (String h : disabled) {
            if (seen.add(h)) out.add(new ManagedHost(h, false));
        }
        return out;
    }

    public static List<String> saveManagedHosts(List<ManagedHost> managed) throws IOException {
        List<String> enabled = new ArrayList<String>();
        List<String> disabled = new ArrayList<String>();
        Set<String> seen = new LinkedHashSet<String>();
        for (ManagedHost mh : managed) {
            if (mh == null || mh.entry == null || mh.entry.trim().isEmpty()) continue;
            String e = mh.entry.trim();
            if (!seen.add(e)) continue;
            if (mh.enabled) enabled.add(e);
            else disabled.add(e);
        }
        try {
            JMeterUtils.setProperty("remote_hosts", join(enabled));
        } catch (Exception ignore) { }

        File props = jmeterPropertiesFile();
        if (props != null && props.isFile()) {
            saveManagedHostsToFile(props, enabled, disabled);
        }
        return enabled;
    }

    static void saveManagedHostsToFile(File file, List<String> enabled, List<String> disabled) throws IOException {
        saveHostsToFile(file, enabled);
        List<String> lines = new ArrayList<String>(Files.readAllLines(file.toPath(), StandardCharsets.UTF_8));
        for (int i = lines.size() - 1; i >= 0; i--) {
            if (lines.get(i).trim().startsWith(DISABLED_KEY)) {
                lines.remove(i);
            }
        }
        if (!disabled.isEmpty()) {
            String disabledLine = DISABLED_KEY + join(disabled);
            int insertAt = lines.size();
            for (int i = 0; i < lines.size(); i++) {
                String t = lines.get(i).trim();
                if (t.startsWith("remote_hosts=") || t.startsWith("remote_hosts =")) {
                    insertAt = i + 1;
                    break;
                }
            }
            lines.add(insertAt, disabledLine);
        }
        Files.write(file.toPath(), lines, StandardCharsets.UTF_8);
    }

    private static String join(List<String> hosts) {
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < hosts.size(); i++) {
            if (i > 0) sb.append(',');
            sb.append(hosts.get(i));
        }
        return sb.toString();
    }
}
