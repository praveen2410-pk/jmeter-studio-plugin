package com.studio.jmeter.vars;

import java.io.File;
import java.io.IOException;
import java.net.InetAddress;
import java.nio.file.Path;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.Comparator;
import java.util.Date;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ThreadLocalRandom;
import java.util.prefs.Preferences;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.apache.jmeter.gui.GuiPackage;
import org.apache.jmeter.gui.tree.JMeterTreeNode;
import org.apache.jmeter.services.FileServer;
import org.apache.jmeter.testelement.TestElement;
import org.apache.jmeter.testelement.property.JMeterProperty;
import org.apache.jmeter.testelement.property.PropertyIterator;

/**
 * Discovers script/CSV path variables and supplies built-in JMeter function variables
 * (timestamps, formatted dates, 12-digit random numbers, UUIDs, counters, etc.)
 * for the Variable Inspector "Function Variables" section.
 */
public final class FunctionVariables {
    private static final int MAX_CSV_FILES = 15;
    private static final int MAX_FOLDER_DEPTH = 2;
    private static final String ALPHANUM = "ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz0123456789";

    private static final Set<String> EXACT_DATA_DIRS = new LinkedHashSet<String>(Arrays.asList(
            "data", "testdata", "test_data", "test-data", "test data",
            "csv", "csvdata", "csv_data", "csv-data", "csv data",
            "dataset", "datasets", "input", "inputs", "packdata", "pack_data", "setup_data"
    ));

    private FunctionVariables() { }

    public static final class Entry {
        public final String defaultKey;
        public final String name;
        public final String expression;
        public final String value;
        public final String sourceLabel;
        public final String description;

        public Entry(String name, String expression, String value, String sourceLabel, String description) {
            this(name, name, expression, value, sourceLabel, description);
        }

        public Entry(String defaultKey, String name, String expression, String value, String sourceLabel, String description) {
            this.defaultKey = defaultKey;
            this.name = name;
            this.expression = expression;
            this.value = value == null ? "" : value;
            this.sourceLabel = sourceLabel;
            this.description = description == null ? "" : description;
        }
    }

    public static final class CustomOverride {
        public final String name;
        public final String expression;
        public CustomOverride(String name, String expression) {
            this.name = name;
            this.expression = expression;
        }
    }

    private static final String PREF_NAME_PREFIX = "fn.name.";
    private static final String PREF_EXPR_PREFIX = "fn.expr.";

    public static Map<String, CustomOverride> loadOverrides() {
        Map<String, CustomOverride> out = new LinkedHashMap<String, CustomOverride>();
        try {
            Preferences prefs = Preferences.userNodeForPackage(FunctionVariables.class);
            for (String k : prefs.keys()) {
                if (k.startsWith(PREF_NAME_PREFIX)) {
                    String key = k.substring(PREF_NAME_PREFIX.length());
                    String name = prefs.get(k, null);
                    String expr = prefs.get(PREF_EXPR_PREFIX + key, null);
                    if (name != null || expr != null) {
                        out.put(key, new CustomOverride(name, expr));
                    }
                } else if (k.startsWith(PREF_EXPR_PREFIX)) {
                    String key = k.substring(PREF_EXPR_PREFIX.length());
                    if (!out.containsKey(key)) {
                        String name = prefs.get(PREF_NAME_PREFIX + key, null);
                        String expr = prefs.get(k, null);
                        if (name != null || expr != null) {
                            out.put(key, new CustomOverride(name, expr));
                        }
                    }
                }
            }
        } catch (Exception ignore) { }
        return out;
    }

    public static void saveOverride(String defaultKey, String newName, String newExpression) {
        if (defaultKey == null || defaultKey.trim().isEmpty()) return;
        try {
            Preferences prefs = Preferences.userNodeForPackage(FunctionVariables.class);
            if (newName != null && !newName.trim().isEmpty()) {
                prefs.put(PREF_NAME_PREFIX + defaultKey, newName.trim());
            }
            if (newExpression != null && !newExpression.trim().isEmpty()) {
                prefs.put(PREF_EXPR_PREFIX + defaultKey, newExpression.trim());
            }
            prefs.flush();
        } catch (Exception ignore) { }
    }

    /** Discovers default Function Variables using the currently open JMeter GUI / FileServer state. */
    public static List<Entry> discoverFromOpenPlan() {
        GuiPackage gp = GuiPackage.getInstance();
        String testPlanFile = gp != null ? gp.getTestPlanFile() : null;
        String baseDir = null;
        try {
            baseDir = FileServer.getFileServer().getBaseDir();
        } catch (Exception ignore) { }

        final List<String> configuredCsvs = new ArrayList<String>();
        if (gp != null) {
            PropertyWalker.forEachNode(new PropertyWalker.NodeVisitor() {
                @Override public void visit(JMeterTreeNode node, TestElement el) {
                    if (el.getClass().getName().endsWith("CSVDataSet")) {
                        String fn = el.getPropertyAsString("filename", "").trim();
                        if (!fn.isEmpty()) configuredCsvs.add(fn);
                    }
                }
            });
        }
        return discover(testPlanFile, baseDir, configuredCsvs, loadOverrides());
    }

    /** Counts how many times each built-in function expression (or ${name}) appears across the open plan. */
    public static Map<String, Integer> countExpressionUsages(final List<Entry> entries) {
        final Map<String, Integer> counts = new LinkedHashMap<String, Integer>();
        for (Entry e : entries) counts.put(e.name, 0);
        if (GuiPackage.getInstance() == null || entries.isEmpty()) return counts;

        PropertyWalker.forEachNode(new PropertyWalker.NodeVisitor() {
            @Override public void visit(JMeterTreeNode node, TestElement el) {
                PropertyIterator it = el.propertyIterator();
                while (it.hasNext()) {
                    JMeterProperty p = it.next();
                    String s = p.getStringValue();
                    if (s == null || s.isEmpty() || !s.contains("${")) continue;
                    for (Entry e : entries) {
                        int n = countOccurrences(s, e.expression);
                        if (n > 0) {
                            counts.put(e.name, counts.get(e.name) + n);
                        }
                    }
                }
            }
        });
        return counts;
    }

    private static int countOccurrences(String haystack, String needle) {
        if (needle == null || needle.isEmpty()) return 0;
        int count = 0, idx = 0;
        while ((idx = haystack.indexOf(needle, idx)) >= 0) {
            count++;
            idx += needle.length();
        }
        return count;
    }

    /**
     * Builds the default Function Variables list given an optional .jmx path, FileServer baseDir,
     * and any CSV filenames configured on CSVDataSet elements in the script.
     */
    public static List<Entry> discover(String testPlanFile, String fileServerBaseDir, List<String> configuredCsvFilenames) {
        return discover(testPlanFile, fileServerBaseDir, configuredCsvFilenames, Collections.<String, CustomOverride>emptyMap());
    }

    public static List<Entry> discover(String testPlanFile, String fileServerBaseDir,
                                       List<String> configuredCsvFilenames, Map<String, CustomOverride> overrides) {
        List<Entry> out = new ArrayList<Entry>();

        File jmxFile = null;
        if (testPlanFile != null && !testPlanFile.trim().isEmpty()) {
            jmxFile = canonicalFile(new File(testPlanFile.trim()));
        }

        File scriptDir = jmxFile != null ? jmxFile.getParentFile() : null;
        if (scriptDir == null && fileServerBaseDir != null && !fileServerBaseDir.trim().isEmpty()) {
            File bd = canonicalFile(new File(fileServerBaseDir.trim()));
            if (bd.isDirectory()) scriptDir = bd;
        }

        // 1. Script JMX path and folder location
        String jmxPathExpr = "${__groovy(org.apache.jmeter.gui.GuiPackage.getInstance()?.getTestPlanFile()"
                + " ?: (org.apache.jmeter.services.FileServer.getFileServer().getBaseDir() + java.io.File.separator"
                + " + (org.apache.jmeter.services.FileServer.getFileServer().getScriptName() ?: '')))}";
        String jmxPathVal = jmxFile != null
                ? jmxFile.getPath()
                : (scriptDir != null
                        ? "(Unsaved script - folder: " + scriptDir.getPath() + ")"
                        : "(Save or load a .jmx script to detect path)");
        out.add(new Entry("scriptJmxPath", jmxPathExpr, jmxPathVal, "Script JMX Path",
                "Path where the active .jmx script is saved or loaded"));

        String scriptDirExpr = "${__groovy(org.apache.jmeter.services.FileServer.getFileServer().getBaseDir())}";
        String scriptDirVal = scriptDir != null ? scriptDir.getPath() : "(Save or load a .jmx script to detect folder)";
        out.add(new Entry("scriptDir", scriptDirExpr, scriptDirVal, "Script Folder Path",
                "Directory containing the .jmx script"));

        // 2. CSV data folder & CSV file discovery (script CSVDataSets, near script, or 1 step back)
        CsvDiscovery csv = discoverCsvLocations(scriptDir, configuredCsvFilenames);
        if (!csv.folders.isEmpty()) {
            File primaryFolder = csv.folders.get(0);
            out.add(new Entry("csvDataFolder",
                    buildPathExpression(scriptDir, primaryFolder),
                    primaryFolder.getPath(),
                    "CSV Data Folder",
                    "Detected data folder near script or one level up"));
        } else {
            out.add(new Entry("csvDataFolder",
                    "${__groovy(new java.io.File(org.apache.jmeter.services.FileServer.getFileServer().getBaseDir(), \"data\").getCanonicalPath())}",
                    "(No data folder found near script)",
                    "CSV Data Folder",
                    "Searches data/Testdata folders near script and one level up"));
        }

        if (!csv.files.isEmpty()) {
            Set<String> usedNames = new LinkedHashSet<String>();
            for (int i = 0; i < csv.files.size() && i < MAX_CSV_FILES; i++) {
                File f = csv.files.get(i);
                String varName = i == 0 ? "csvDataPath" : uniqueCsvVarName(f, usedNames);
                usedNames.add(varName.toLowerCase(Locale.ROOT));
                out.add(new Entry(varName,
                        buildPathExpression(scriptDir, f),
                        f.getPath(),
                        "CSV Data File",
                        "Detected CSV file path"));
            }
        } else {
            out.add(new Entry("csvDataPath",
                    "${__groovy(new java.io.File(org.apache.jmeter.services.FileServer.getFileServer().getBaseDir(), \"data/testdata.csv\").getCanonicalPath())}",
                    "(No .csv file found in script or data folders)",
                    "CSV Data File",
                    "Detected CSV file path in script, script folder, or parent data folder"));
        }

        // 3. Date & Time functions
        Date now = new Date();
        out.add(new Entry("timestamp",
                "${__time(,)}",
                String.valueOf(now.getTime()),
                "Function (__time)",
                "Current Unix epoch timestamp in milliseconds"));

        out.add(new Entry("timeHHmmss",
                "${__time(HH:mm:ss,)}",
                formatDate("HH:mm:ss", now),
                "Function (__time)",
                "Current time formatted as HH:mm:ss (hh:mm:ss)"));

        out.add(new Entry("dateDDMMYYYY",
                "${__time(dd-MM-yyyy,)}",
                formatDate("dd-MM-yyyy", now),
                "Function (__time)",
                "Current date formatted as DD-MM-YYYY (dd-MM-yyyy)"));

        out.add(new Entry("dateTimeDDMMYYYY",
                "${__time(dd-MM-yyyy HH:mm:ss.SSS,)}",
                formatDate("dd-MM-yyyy HH:mm:ss.SSS", now),
                "Function (__time)",
                "Current date and time formatted as dd-MM-yyyy HH:mm:ss.SSS"));

        // 4. Random 12-digit function
        out.add(new Entry("random12Digit",
                "${__Random(100000000000,999999999999,)}",
                random12Digits(),
                "Function (__Random)",
                "Random 12-digit integer between 100000000000 and 999999999999"));

        // 5. Additional essential JMeter functions
        out.add(new Entry("epochSeconds",
                "${__time(/1000,)}",
                String.valueOf(now.getTime() / 1000L),
                "Function (__time)",
                "Current Unix timestamp in seconds"));

        out.add(new Entry("isoDateTime",
                "${__time(yyyy-MM-dd'T'HH:mm:ss.SSS'Z',)}",
                formatDate("yyyy-MM-dd'T'HH:mm:ss.SSS'Z'", now),
                "Function (__time)",
                "Current timestamp in ISO-8601 format"));

        out.add(new Entry("timeShift",
                "${__timeShift(dd-MM-yyyy,,P1D,,)}",
                formatDate("dd-MM-yyyy", new Date(now.getTime() + 86400000L)),
                "Function (__timeShift)",
                "Date shifted forward by 1 day (P1D); supports P-1D, PT2H, etc."));

        out.add(new Entry("uuid",
                "${__UUID()}",
                UUID.randomUUID().toString(),
                "Function (__UUID)",
                "Unique UUID v4 identifier per call"));

        out.add(new Entry("randomString",
                "${__RandomString(12," + ALPHANUM + ",)}",
                randomAlphaNum(12),
                "Function (__RandomString)",
                "Random 12-character alphanumeric string"));

        out.add(new Entry("counter",
                "${__counter(FALSE,)}",
                "1 (increments per call/thread)",
                "Function (__counter)",
                "Auto-incrementing per-user counter (TRUE for global shared)"));

        out.add(new Entry("threadNum",
                "${__threadNum}",
                "1 (current VU thread number)",
                "Function (__threadNum)",
                "Current virtual user thread number"));

        out.add(new Entry("iterationNum",
                "${__groovy(vars.getIteration())}",
                "1 (current loop iteration)",
                "Function (__groovy)",
                "Current Thread Group loop iteration number"));

        out.add(new Entry("threadGroupName",
                "${__threadGroupName}",
                "Thread Group name",
                "Function (__threadGroupName)",
                "Name of the executing Thread Group"));

        out.add(new Entry("samplerName",
                "${__samplerName()}",
                "Current sampler name",
                "Function (__samplerName)",
                "Name of the active Sampler"));

        out.add(new Entry("machineIP",
                "${__machineIP()}",
                localIpAddress(),
                "Function (__machineIP)",
                "Local load generator IPv4 address"));

        if (overrides == null || overrides.isEmpty()) return out;
        List<Entry> applied = new ArrayList<Entry>(out.size());
        for (Entry e : out) {
            CustomOverride ov = overrides.get(e.defaultKey);
            if (ov != null) {
                String n = (ov.name != null && !ov.name.trim().isEmpty()) ? ov.name.trim() : e.name;
                String ex = (ov.expression != null && !ov.expression.trim().isEmpty()) ? ov.expression.trim() : e.expression;
                applied.add(new Entry(e.defaultKey, n, ex, e.value, e.sourceLabel, e.description));
            } else {
                applied.add(e);
            }
        }
        return applied;
    }

    static final class CsvDiscovery {
        final List<File> folders = new ArrayList<File>();
        final List<File> files = new ArrayList<File>();
    }

    static CsvDiscovery discoverCsvLocations(File scriptDir, List<String> configuredCsvFilenames) {
        CsvDiscovery res = new CsvDiscovery();
        Set<File> folderSet = new LinkedHashSet<File>();
        Set<File> fallbackFolderSet = new LinkedHashSet<File>();
        Set<File> fileSet = new LinkedHashSet<File>();

        // 1. Check CSVDataSet filenames already configured in the test plan
        if (configuredCsvFilenames != null) {
            for (String raw : configuredCsvFilenames) {
                if (raw == null) continue;
                String fn = raw.trim();
                if (fn.isEmpty() || fn.contains("${")) continue;
                File f = new File(fn);
                if (!f.isAbsolute()) {
                    if (scriptDir == null) continue;
                    f = new File(scriptDir, fn);
                }
                f = canonicalFile(f);
                fileSet.add(f);
                File pf = f.getParentFile();
                if (pf != null && pf.isDirectory()) {
                    File cp = canonicalFile(pf);
                    if (isDataFolderName(cp.getName())) folderSet.add(cp);
                    else fallbackFolderSet.add(cp);
                }
            }
        }

        if (scriptDir != null && scriptDir.isDirectory()) {
            // 2. Data subfolders inside scriptDir (near script)
            List<File> nearDataDirs = findDataSubdirs(scriptDir);
            for (File d : nearDataDirs) {
                folderSet.add(d);
                collectCsvFiles(d, fileSet, MAX_FOLDER_DEPTH);
            }

            // 3. Direct .csv files sitting in scriptDir
            List<File> directScriptCsvs = directCsvFiles(scriptDir);
            if (!directScriptCsvs.isEmpty()) {
                fallbackFolderSet.add(canonicalFile(scriptDir));
                fileSet.addAll(directScriptCsvs);
            }

            // 4. One step back (parentDir): data / Testdata folders and direct CSVs
            File parentDir = scriptDir.getParentFile();
            if (isSafeParentDir(parentDir)) {
                List<File> parentDataDirs = findDataSubdirs(parentDir);
                for (File d : parentDataDirs) {
                    folderSet.add(d);
                    collectCsvFiles(d, fileSet, MAX_FOLDER_DEPTH);
                }
                List<File> parentDirectCsvs = directCsvFiles(parentDir);
                if (!parentDirectCsvs.isEmpty()) {
                    fallbackFolderSet.add(canonicalFile(parentDir));
                    fileSet.addAll(parentDirectCsvs);
                }
            }
        }

        folderSet.addAll(fallbackFolderSet);
        res.folders.addAll(folderSet);
        res.files.addAll(fileSet);
        return res;
    }

    private static boolean isSafeParentDir(File dir) {
        if (dir == null || !dir.isDirectory()) return false;
        // Avoid scanning filesystem root (C:\ or /) or Users home container directly as a project parent
        return dir.getParentFile() != null;
    }

    private static List<File> findDataSubdirs(File parent) {
        File[] children = parent.listFiles();
        if (children == null) return Collections.emptyList();
        List<File> dirs = new ArrayList<File>();
        for (File ch : children) {
            if (ch.isDirectory() && isDataFolderName(ch.getName())) {
                dirs.add(canonicalFile(ch));
            }
        }
        Collections.sort(dirs, FILE_NAME_ORDER);
        return dirs;
    }

    static boolean isDataFolderName(String name) {
        if (name == null) return false;
        String lower = name.trim().toLowerCase(Locale.ROOT);
        if (lower.isEmpty() || lower.startsWith(".")) return false;
        if (lower.equals("appdata") || lower.equals("programdata")) return false;
        if (EXACT_DATA_DIRS.contains(lower)) return true;
        if (lower.contains("testdata") || lower.contains("csvdata")) return true;
        return Pattern.compile("(^|[ _\\-])data($|[ _\\-s])").matcher(lower).find()
                || Pattern.compile("(^|[ _\\-])csv($|[ _\\-])").matcher(lower).find();
    }

    private static List<File> directCsvFiles(File dir) {
        File[] children = dir.listFiles();
        if (children == null) return Collections.emptyList();
        List<File> out = new ArrayList<File>();
        for (File ch : children) {
            if (ch.isFile() && ch.getName().toLowerCase(Locale.ROOT).endsWith(".csv")) {
                out.add(canonicalFile(ch));
            }
        }
        Collections.sort(out, FILE_NAME_ORDER);
        return out;
    }

    private static void collectCsvFiles(File dir, Set<File> out, int remainingDepth) {
        if (remainingDepth <= 0 || out.size() >= MAX_CSV_FILES) return;
        File[] children = dir.listFiles();
        if (children == null) return;
        Arrays.sort(children, FILE_NAME_ORDER);
        List<File> subDirs = new ArrayList<File>();
        for (File ch : children) {
            if (ch.isFile() && ch.getName().toLowerCase(Locale.ROOT).endsWith(".csv")) {
                out.add(canonicalFile(ch));
                if (out.size() >= MAX_CSV_FILES) return;
            } else if (ch.isDirectory() && !ch.getName().startsWith(".")) {
                subDirs.add(ch);
            }
        }
        for (File sub : subDirs) {
            collectCsvFiles(sub, out, remainingDepth - 1);
            if (out.size() >= MAX_CSV_FILES) return;
        }
    }

    static String buildPathExpression(File scriptDir, File target) {
        File cleanTarget = canonicalFile(target);
        if (scriptDir != null) {
            String rel = relativizeUnix(canonicalFile(scriptDir), cleanTarget);
            if (rel != null) {
                return "${__groovy(new java.io.File(org.apache.jmeter.services.FileServer.getFileServer().getBaseDir(), \""
                        + escapeGroovyString(rel) + "\").getCanonicalPath())}";
            }
        }
        return escapeGroovyExpressionLiteral(cleanTarget.getPath().replace('\\', '/'));
    }

    private static String escapeGroovyExpressionLiteral(String path) {
        return "${__groovy(\"" + escapeGroovyString(path) + "\")}";
    }

    private static String relativizeUnix(File baseDir, File target) {
        try {
            Path pBase = baseDir.toPath().toAbsolutePath().normalize();
            Path pTarget = target.toPath().toAbsolutePath().normalize();
            String rel = pBase.relativize(pTarget).toString().replace('\\', '/');
            return rel.isEmpty() ? "." : rel;
        } catch (IllegalArgumentException differentRoots) {
            return null;
        }
    }

    private static String escapeGroovyString(String s) {
        return s.replace("\\", "\\\\").replace("\"", "\\\"");
    }

    private static String uniqueCsvVarName(File f, Set<String> usedLower) {
        String name = f.getName();
        int dot = name.lastIndexOf('.');
        String stem = (dot > 0 ? name.substring(0, dot) : name)
                .replaceAll("[^A-Za-z0-9_]+", "_")
                .replaceAll("^_+|_+$", "");
        if (stem.isEmpty()) stem = "file";
        String candidate = "csvDataPath_" + stem;
        int n = 2;
        while (usedLower.contains(candidate.toLowerCase(Locale.ROOT))) {
            candidate = "csvDataPath_" + stem + "_" + n++;
        }
        return candidate;
    }

    private static File canonicalFile(File f) {
        try {
            return f.getCanonicalFile();
        } catch (IOException ex) {
            return f.getAbsoluteFile();
        }
    }

    private static String formatDate(String pattern, Date d) {
        return new SimpleDateFormat(pattern, Locale.ENGLISH).format(d);
    }

    private static String random12Digits() {
        long val = 100000000000L + ThreadLocalRandom.current().nextLong(900000000000L);
        return String.valueOf(val);
    }

    private static String randomAlphaNum(int len) {
        StringBuilder sb = new StringBuilder(len);
        ThreadLocalRandom r = ThreadLocalRandom.current();
        for (int i = 0; i < len; i++) {
            sb.append(ALPHANUM.charAt(r.nextInt(ALPHANUM.length())));
        }
        return sb.toString();
    }

    private static String localIpAddress() {
        try {
            return InetAddress.getLocalHost().getHostAddress();
        } catch (Exception ex) {
            return "127.0.0.1";
        }
    }

    private static final Comparator<File> FILE_NAME_ORDER = new Comparator<File>() {
        @Override public int compare(File a, File b) {
            return a.getName().compareToIgnoreCase(b.getName());
        }
    };
}
