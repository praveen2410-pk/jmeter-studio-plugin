package com.studio.jmeter.vars;

import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.Arrays;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import static org.junit.jupiter.api.Assertions.*;

class FunctionVariablesTest {

    private static Map<String, FunctionVariables.Entry> byName(List<FunctionVariables.Entry> list) {
        Map<String, FunctionVariables.Entry> m = new LinkedHashMap<String, FunctionVariables.Entry>();
        for (FunctionVariables.Entry e : list) m.put(e.name, e);
        return m;
    }

    @Test
    void discoversScriptJmxPathAndParentTestdataFolderCsvs(@TempDir File root) throws Exception {
        File project = new File(root, "perf_project");
        File scripts = new File(project, "scripts");
        File testdata = new File(project, "Testdata");
        File appData = new File(project, "AppData");
        assertTrue(scripts.mkdirs());
        assertTrue(testdata.mkdirs());
        assertTrue(appData.mkdirs());

        File jmx = new File(scripts, "checkout.jmx");
        File csv1 = new File(testdata, "users.csv");
        File csv2 = new File(testdata, "cards.csv");
        File ignoredCsv = new File(appData, "ignore.csv");
        Files.write(jmx.toPath(), "<jmeterTestPlan/>".getBytes(StandardCharsets.UTF_8));
        Files.write(csv1.toPath(), "u1\n".getBytes(StandardCharsets.UTF_8));
        Files.write(csv2.toPath(), "c1\n".getBytes(StandardCharsets.UTF_8));
        Files.write(ignoredCsv.toPath(), "x\n".getBytes(StandardCharsets.UTF_8));

        Map<String, FunctionVariables.Entry> entries = byName(
                FunctionVariables.discover(jmx.getAbsolutePath(), null, Collections.<String>emptyList()));

        assertEquals(jmx.getCanonicalPath(), entries.get("scriptJmxPath").value);
        assertEquals(scripts.getCanonicalPath(), entries.get("scriptDir").value);
        assertEquals(testdata.getCanonicalPath(), entries.get("csvDataFolder").value);
        assertTrue(entries.get("csvDataFolder").expression.contains("../Testdata"));

        // Alphabetical within Testdata: cards.csv then users.csv
        assertEquals(csv2.getCanonicalPath(), entries.get("csvDataPath").value);
        assertEquals(csv1.getCanonicalPath(), entries.get("csvDataPath_users").value);
        for (FunctionVariables.Entry e : entries.values()) {
            assertFalse(e.value.contains("ignore.csv"), "AppData folder must not be scanned as test data");
        }
    }

    @Test
    void discoversNearScriptDataFolderAndConfiguredCsvDataset(@TempDir File root) throws Exception {
        File scripts = new File(root, "suite");
        File data = new File(scripts, "data");
        assertTrue(data.mkdirs());

        File jmx = new File(scripts, "api.jmx");
        File localCsv = new File(data, "payloads.csv");
        File configuredCsv = new File(scripts, "custom_tokens.csv");
        Files.write(jmx.toPath(), "<jmeterTestPlan/>".getBytes(StandardCharsets.UTF_8));
        Files.write(localCsv.toPath(), "id\n1\n".getBytes(StandardCharsets.UTF_8));
        Files.write(configuredCsv.toPath(), "tok\nabc\n".getBytes(StandardCharsets.UTF_8));

        Map<String, FunctionVariables.Entry> entries = byName(
                FunctionVariables.discover(jmx.getAbsolutePath(), null, Arrays.asList("custom_tokens.csv")));

        assertEquals(configuredCsv.getCanonicalPath(), entries.get("csvDataPath").value);
        assertEquals(localCsv.getCanonicalPath(), entries.get("csvDataPath_payloads").value);
        assertEquals(data.getCanonicalPath(), entries.get("csvDataFolder").value);
    }

    @Test
    void loadsRequiredDateTimeRandomAndEssentialFunctionsByDefault() {
        Map<String, FunctionVariables.Entry> entries = byName(
                FunctionVariables.discover(null, null, Collections.<String>emptyList()));

        assertTrue(entries.containsKey("scriptJmxPath"));
        assertTrue(entries.containsKey("csvDataPath"));
        assertEquals("${__time(,)}", entries.get("timestamp").expression);
        assertTrue(entries.get("timestamp").value.matches("\\d{10,}"));

        assertEquals("${__time(HH:mm:ss,)}", entries.get("timeHHmmss").expression);
        assertTrue(entries.get("timeHHmmss").value.matches("\\d{2}:\\d{2}:\\d{2}"));

        assertEquals("${__time(dd-MM-yyyy,)}", entries.get("dateDDMMYYYY").expression);
        assertTrue(entries.get("dateDDMMYYYY").value.matches("\\d{2}-\\d{2}-\\d{4}"));

        assertEquals("${__time(dd-MM-yyyy HH:mm:ss.SSS,)}", entries.get("dateTimeDDMMYYYY").expression);
        assertTrue(entries.get("dateTimeDDMMYYYY").value.matches("\\d{2}-\\d{2}-\\d{4} \\d{2}:\\d{2}:\\d{2}\\.\\d{3}"));

        assertEquals("${__Random(100000000000,999999999999,)}", entries.get("random12Digit").expression);
        assertTrue(entries.get("random12Digit").value.matches("[1-9]\\d{11}"));

        assertEquals("${__UUID()}", entries.get("uuid").expression);
        assertEquals("${__counter(FALSE,)}", entries.get("counter").expression);
        assertEquals("${__threadNum}", entries.get("threadNum").expression);
        assertEquals("${__timeShift(dd-MM-yyyy,,P1D,,)}", entries.get("timeShift").expression);
        assertTrue(entries.containsKey("randomString"));
        assertTrue(entries.containsKey("epochSeconds"));
        assertTrue(entries.containsKey("isoDateTime"));
    }

    @Test
    void appliesCustomNameAndExpressionOverrides() {
        Map<String, FunctionVariables.CustomOverride> overrides = new LinkedHashMap<String, FunctionVariables.CustomOverride>();
        overrides.put("random12Digit", new FunctionVariables.CustomOverride("customRand", "${__Random(1000,9999,)}"));
        overrides.put("dateDDMMYYYY", new FunctionVariables.CustomOverride("todayDate", null));

        Map<String, FunctionVariables.Entry> entries = byName(
                FunctionVariables.discover(null, null, Collections.<String>emptyList(), overrides));

        assertFalse(entries.containsKey("random12Digit"));
        assertTrue(entries.containsKey("customRand"));
        assertEquals("${__Random(1000,9999,)}", entries.get("customRand").expression);
        assertEquals("random12Digit", entries.get("customRand").defaultKey);

        assertTrue(entries.containsKey("todayDate"));
        assertEquals("${__time(dd-MM-yyyy,)}", entries.get("todayDate").expression);
    }
}
