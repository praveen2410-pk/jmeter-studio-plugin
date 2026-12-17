package com.studio.jmeter.remote;

import java.io.File;
import java.net.ServerSocket;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.Arrays;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import static org.junit.jupiter.api.Assertions.*;

class RemoteHostStoreTest {

    @Test
    void parsesHostsAndOptionalPortsDeduplicated() {
        List<String> hosts = RemoteHostStore.parseHosts("10.156.215.11, 10.156.215.13:1199, 10.156.215.11, 10.156.215.14");
        assertEquals(Arrays.asList("10.156.215.11", "10.156.215.13:1199", "10.156.215.14"), hosts);

        RemoteHostStore.HostPort hp1 = RemoteHostStore.parseHostPort("10.156.215.11", 1099);
        assertEquals("10.156.215.11", hp1.host);
        assertEquals(1099, hp1.port);

        RemoteHostStore.HostPort hp2 = RemoteHostStore.parseHostPort("10.156.215.13:1199", 1099);
        assertEquals("10.156.215.13", hp2.host);
        assertEquals(1199, hp2.port);
    }

    @Test
    void updatesJmeterPropertiesPreservingComments(@TempDir File dir) throws Exception {
        File props = new File(dir, "jmeter.properties");
        String initial = "# JMeter config\n#remote_hosts=127.0.0.1\nremote_hosts=10.156.215.11,10.156.215.13\nserver_port=1099\n";
        Files.write(props.toPath(), initial.getBytes(StandardCharsets.UTF_8));

        RemoteHostStore.saveHostsToFile(props, Arrays.asList("10.156.215.11", "10.156.215.13", "10.156.215.14", "10.156.215.15"));

        List<String> loaded = RemoteHostStore.readHostsFromFile(props);
        assertEquals(Arrays.asList("10.156.215.11", "10.156.215.13", "10.156.215.14", "10.156.215.15"), loaded);
        String content = new String(Files.readAllBytes(props.toPath()), StandardCharsets.UTF_8);
        assertTrue(content.contains("# JMeter config"));
        assertTrue(content.contains("server_port=1099"));
    }

    @Test
    void checkReachableDetectsLivePortAndClosedPort() throws Exception {
        try (ServerSocket ss = new ServerSocket(0)) {
            int openPort = ss.getLocalPort();
            RemoteHostStore.HealthResult online = RemoteHostStore.checkReachable("127.0.0.1:" + openPort, 1000);
            assertTrue(online.online);
            assertTrue(online.message.startsWith("Online"));
        }
        // After socket closes, check should report offline cleanly
        RemoteHostStore.HealthResult offline = RemoteHostStore.checkReachable("127.0.0.1:1", 400);
        assertFalse(offline.online);
        assertTrue(offline.message.startsWith("Offline"));
    }

    @Test
    void validatesStrictIpv4AndRejectsLettersOrOutOfRange() {
        assertTrue(RemoteHostStore.isValidIpEntry("10.156.215.11"));
        assertTrue(RemoteHostStore.isValidIpEntry("10.156.215.13:1099"));
        assertTrue(RemoteHostStore.isValidIpEntry("192.168.0.255:65535"));

        assertFalse(RemoteHostStore.isValidIpEntry("10.156.215.1a"));
        assertFalse(RemoteHostStore.isValidIpEntry("myserver.local"));
        assertFalse(RemoteHostStore.isValidIpEntry("10.156.256.11"));
        assertFalse(RemoteHostStore.isValidIpEntry("10.156.215"));
        assertFalse(RemoteHostStore.isValidIpEntry("10.156.215.11:70000"));
        assertFalse(RemoteHostStore.isValidIpEntry("10.156.215.11:abc"));
    }

    @Test
    void savesAndLoadsCheckedAndUncheckedManagedHosts(@TempDir File dir) throws Exception {
        File props = new File(dir, "jmeter.properties");
        Files.write(props.toPath(), "remote_hosts=10.156.215.11\n".getBytes(StandardCharsets.UTF_8));

        RemoteHostStore.saveManagedHostsToFile(
                props,
                Arrays.asList("10.156.215.11", "10.156.215.15"),
                Arrays.asList("10.156.215.13", "10.156.215.14"));

        // Active remote_hosts contains only checked IPs
        assertEquals(Arrays.asList("10.156.215.11", "10.156.215.15"), RemoteHostStore.readHostsFromFile(props));

        // Managed list retains both checked and unchecked IPs
        List<RemoteHostStore.ManagedHost> managed = RemoteHostStore.loadManagedHostsFromFile(props);
        assertEquals(4, managed.size());
        assertTrue(managed.get(0).enabled);
        assertEquals("10.156.215.11", managed.get(0).entry);
        assertTrue(managed.get(1).enabled);
        assertEquals("10.156.215.15", managed.get(1).entry);
        assertFalse(managed.get(2).enabled);
        assertEquals("10.156.215.13", managed.get(2).entry);
        assertFalse(managed.get(3).enabled);
        assertEquals("10.156.215.14", managed.get(3).entry);
    }
}
