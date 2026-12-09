package com.studio.jmeter.compare;

import com.studio.jmeter.beautify.FormatException;
import com.studio.jmeter.beautify.Json;
import com.studio.jmeter.compare.JmxCompare.ChangeDetail;
import com.studio.jmeter.compare.JmxCompare.ChangeKind;
import com.studio.jmeter.compare.JmxCompare.CompareResult;
import com.studio.jmeter.compare.JmxCompare.SamplerDiff;
import com.studio.jmeter.compare.JmxCompare.Status;
import com.studio.jmeter.compare.JmxScript.Param;
import com.studio.jmeter.compare.JmxScript.SamplerDef;
import com.studio.jmeter.ui.Gui;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.apache.jmeter.config.Argument;
import org.apache.jmeter.config.Arguments;
import org.apache.jmeter.gui.GuiPackage;
import org.apache.jmeter.gui.tree.JMeterTreeNode;
import org.apache.jmeter.testelement.TestElement;
import org.apache.jmeter.testelement.property.CollectionProperty;
import org.apache.jmeter.testelement.property.JMeterProperty;
import org.apache.jmeter.testelement.property.PropertyIterator;
import org.apache.jmeter.testelement.property.TestElementProperty;

/**
 * Merges newly added APIs and newly added path/query/body/header items from a comparison
 * into the currently open JMeter test plan while automatically substituting known
 * correlations and UDVs learned from the enhanced script.
 */
public final class JmxMerger {
    private static final Pattern JMETER_EXPR = Pattern.compile("\\$\\{[^{}]*(?:\\{[^{}]*\\}[^{}]*)*\\}");

    private JmxMerger() { }

    public static final class CorrelationDictionary {
        private final List<String[]> entries; // [literal, expr] sorted longest literal first

        private CorrelationDictionary(List<String[]> entries) {
            this.entries = entries;
        }

        public static CorrelationDictionary build(CompareResult result, JmxScript enhanced) {
            Map<String, String> literalToExpr = new LinkedHashMap<String, String>();
            if (result != null) {
                for (SamplerDiff sd : result.diffs) {
                    for (ChangeDetail cd : sd.skippedCorrelations) {
                        addMapping(literalToExpr, cd.recordedValue, cd.enhancedValue);
                    }
                }
            }
            if (enhanced != null) {
                for (Map.Entry<String, String> e : enhanced.udv.entrySet()) {
                    String val = e.getValue() == null ? "" : e.getValue().trim();
                    if (isSafeUdvLiteral(val)) {
                        addMapping(literalToExpr, val, "${" + e.getKey() + "}");
                    }
                }
            }
            List<String[]> list = new ArrayList<String[]>();
            for (Map.Entry<String, String> e : literalToExpr.entrySet()) {
                list.add(new String[]{e.getKey(), e.getValue()});
            }
            Collections.sort(list, new Comparator<String[]>() {
                @Override public int compare(String[] a, String[] b) {
                    return Integer.compare(b[0].length(), a[0].length());
                }
            });
            return new CorrelationDictionary(list);
        }

        private static void addMapping(Map<String, String> map, String literal, String expr) {
            if (literal == null || expr == null) return;
            String lit = literal.trim();
            String ex = expr.trim();
            if (lit.isEmpty() || ex.isEmpty() || lit.equals(ex)) return;
            if (JmxCompare.containsExpr(lit)) return;
            if (!map.containsKey(lit)) map.put(lit, ex);
        }

        private static boolean isSafeUdvLiteral(String v) {
            if (v.length() < 3) return false;
            String l = v.toLowerCase();
            return !("true".equals(l) || "false".equals(l) || "null".equals(l) || "get".equals(l) || "post".equals(l));
        }

        public int size() { return entries.size(); }

        /** Replaces known literal values outside existing ${...} expressions using token boundaries. */
        public String apply(String input, List<String> appliedLog) {
            if (input == null || input.isEmpty() || entries.isEmpty()) return input;
            String trimmed = input.trim();
            for (String[] pair : entries) {
                if (trimmed.equals(pair[0])) {
                    if (appliedLog != null) appliedLog.add(pair[0] + " -> " + pair[1]);
                    return pair[1];
                }
            }
            StringBuilder out = new StringBuilder();
            Matcher em = JMETER_EXPR.matcher(input);
            int pos = 0;
            while (em.find()) {
                if (em.start() > pos) {
                    out.append(replaceChunk(input.substring(pos, em.start()), appliedLog));
                }
                out.append(em.group());
                pos = em.end();
            }
            if (pos < input.length()) {
                out.append(replaceChunk(input.substring(pos), appliedLog));
            }
            return out.toString();
        }

        private String replaceChunk(String chunk, List<String> appliedLog) {
            String cur = chunk;
            for (String[] pair : entries) {
                String lit = pair[0];
                String expr = pair[1];
                if (!cur.contains(lit)) continue;
                Pattern p = Pattern.compile("(?<![A-Za-z0-9_])" + Pattern.quote(lit) + "(?![A-Za-z0-9_])");
                Matcher m = p.matcher(cur);
                if (m.find()) {
                    cur = m.replaceAll(Matcher.quoteReplacement(expr));
                    if (appliedLog != null) appliedLog.add(lit + " -> " + expr);
                }
            }
            return cur;
        }
    }

    public static final class MergeReport {
        public int apisAdded;
        public int fieldsMerged;
        public final List<String> correlationsApplied = new ArrayList<String>();
        public final List<String> notes = new ArrayList<String>();

        public String summary() {
            return String.format(
                    "Imported %d new API(s), merged %d field/param addition(s), and auto-correlated %d value(s).",
                    apisAdded, fieldsMerged, correlationsApplied.size());
        }
    }

    /**
     * Merges the selected SamplerDiff entries into the currently open JMeter test plan.
     * ADDED samplers are inserted under targetParent; MODIFIED samplers update their matched node in-place.
     */
    public static MergeReport mergeIntoOpenPlan(List<SamplerDiff> selected, JMeterTreeNode targetParent,
            CorrelationDictionary dict) throws Exception {
        GuiPackage gp = GuiPackage.getInstance();
        if (gp == null || gp.getTreeModel() == null) {
            throw new IllegalStateException("No open JMeter test plan found.");
        }
        MergeReport report = new MergeReport();
        JMeterTreeNode fallbackParent = targetParent != null ? targetParent : Gui.target();
        JMeterTreeNode lastSelected = null;

        for (SamplerDiff sd : selected) {
            if (sd.status == Status.ADDED && sd.recorded != null) {
                JMeterTreeNode created = importNewSampler(sd.recorded, fallbackParent, dict, report);
                lastSelected = created;
                report.apisAdded++;
            } else if (sd.status == Status.MODIFIED && sd.enhanced != null && sd.enhanced.treeNode != null) {
                int merged = mergeAdditionsIntoSampler(sd, dict, report);
                if (merged > 0) {
                    report.fieldsMerged += merged;
                    lastSelected = sd.enhanced.treeNode;
                }
            } else if (sd.status == Status.MODIFIED && (sd.enhanced == null || sd.enhanced.treeNode == null)) {
                report.notes.add("Skipped '" + sd.displayName() + "': baseline was loaded from file instead of the open JMeter plan.");
            }
        }

        Gui.refreshAfterModel();
        if (lastSelected != null) Gui.select(lastSelected);
        return report;
    }

    private static JMeterTreeNode importNewSampler(SamplerDef rec, JMeterTreeNode parent,
            CorrelationDictionary dict, MergeReport report) throws Exception {
        TestElement el = Gui.create(
                "org.apache.jmeter.protocol.http.sampler.HTTPSamplerProxy",
                "org.apache.jmeter.protocol.http.control.gui.HttpTestSampleGui",
                rec.name.isEmpty() ? rec.displayBaseEndpoint() : rec.name);

        String protocol = dict.apply(rec.protocol, report.correlationsApplied);
        String domain = dict.apply(rec.domain, report.correlationsApplied);
        String port = dict.apply(rec.port, report.correlationsApplied);
        String rawPath = dict.apply(rec.rawPath, report.correlationsApplied);

        el.setProperty("HTTPSampler.protocol", protocol);
        el.setProperty("HTTPSampler.domain", domain);
        if (!port.isEmpty()) el.setProperty("HTTPSampler.port", port);
        el.setProperty("HTTPSampler.path", rawPath);
        el.setProperty("HTTPSampler.method", rec.method);
        el.setProperty("HTTPSampler.postBodyRaw", rec.postBodyRaw);
        el.setProperty("HTTPSampler.follow_redirects", true);
        el.setProperty("HTTPSampler.use_keepalive", true);

        Arguments args = new Arguments();
        args.setProperty(TestElement.TEST_CLASS, Arguments.class.getName());
        args.setProperty(TestElement.GUI_CLASS, "org.apache.jmeter.protocol.http.gui.HTTPArgumentsPanel");

        if (rec.postBodyRaw) {
            String body = dict.apply(rec.bodyRaw, report.correlationsApplied);
            args.addArgument(newHttpArg("", body));
        } else {
            for (Param p : rec.params) {
                if (p.fromPath) continue; // already preserved in rawPath
                String val = dict.apply(p.value, report.correlationsApplied);
                args.addArgument(newHttpArg(p.name, val));
            }
        }
        el.setProperty(new TestElementProperty("HTTPsampler.Arguments", args));

        JMeterTreeNode samplerNode = Gui.add(el, parent);

        if (!rec.headers.isEmpty()) {
            TestElement hm = Gui.create(
                    "org.apache.jmeter.protocol.http.control.HeaderManager",
                    "org.apache.jmeter.protocol.http.gui.HeaderPanel",
                    "HTTP Header Manager");
            CollectionProperty col = new CollectionProperty("HeaderManager.headers", new ArrayList<JMeterProperty>());
            for (Map.Entry<String, String> h : rec.headers.entrySet()) {
                String hv = dict.apply(h.getValue(), report.correlationsApplied);
                col.addProperty(new TestElementProperty("", newHeader(h.getKey(), hv)));
            }
            hm.setProperty(col);
            Gui.add(hm, samplerNode);
        }
        return samplerNode;
    }

    private static int mergeAdditionsIntoSampler(SamplerDiff sd, CorrelationDictionary dict, MergeReport report) throws Exception {
        JMeterTreeNode node = sd.enhanced.treeNode;
        TestElement te = node.getTestElement();
        int count = 0;

        for (ChangeDetail cd : sd.additions) {
            String val = dict.apply(cd.recordedValue, report.correlationsApplied);
            switch (cd.kind) {
                case ADDED_PATH_PARAM: {
                    String cur = te.getPropertyAsString("HTTPSampler.path");
                    te.setProperty("HTTPSampler.path", appendQueryParam(cur, cd.location, val));
                    count++;
                    break;
                }
                case ADDED_QUERY_PARAM: {
                    if (te.getPropertyAsBoolean("HTTPSampler.postBodyRaw")) {
                        String cur = te.getPropertyAsString("HTTPSampler.path");
                        te.setProperty("HTTPSampler.path", appendQueryParam(cur, cd.location, val));
                    } else {
                        Arguments args = ensureSamplerArgs(te);
                        args.addArgument(newHttpArg(cd.location, val));
                    }
                    count++;
                    break;
                }
                case ADDED_BODY_FIELD: {
                    if (te.getPropertyAsBoolean("HTTPSampler.postBodyRaw")) {
                        Arguments args = ensureSamplerArgs(te);
                        if (args.getArgumentCount() > 0) {
                            Argument a0 = args.getArgument(0);
                            String updated = insertJsonField(a0.getValue(), cd.location, val);
                            if (updated != null) {
                                a0.setValue(updated);
                                count++;
                            } else {
                                report.notes.add("Could not auto-insert '" + cd.location + "' into non-JSON body of " + te.getName());
                            }
                        } else {
                            args.addArgument(newHttpArg("", val));
                            count++;
                        }
                    }
                    break;
                }
                case ADDED_HEADER: {
                    TestElement hm = findChildHeaderManager(node);
                    if (hm == null) {
                        hm = Gui.create(
                                "org.apache.jmeter.protocol.http.control.HeaderManager",
                                "org.apache.jmeter.protocol.http.gui.HeaderPanel",
                                "HTTP Header Manager");
                        hm.setProperty(new CollectionProperty("HeaderManager.headers", new ArrayList<JMeterProperty>()));
                        Gui.add(hm, node);
                    }
                    JMeterProperty hp = hm.getProperty("HeaderManager.headers");
                    if (hp instanceof CollectionProperty) {
                        ((CollectionProperty) hp).addProperty(new TestElementProperty("", newHeader(cd.location, val)));
                        count++;
                    }
                    break;
                }
                default:
                    break;
            }
        }
        return count;
    }

    // ------------------------------------------------------------- pure helpers (unit-tested)
    static String appendQueryParam(String path, String name, String value) {
        String p = path == null ? "" : path;
        String sep = p.contains("?") ? (p.endsWith("?") || p.endsWith("&") ? "" : "&") : "?";
        return p + sep + name + "=" + (value == null ? "" : value);
    }

    /**
     * Inserts a new JSON property at the given JSONPath (e.g. "$.promoCode" or "$.user.tier")
     * while preserving all existing formatting and ${...} expressions.
     */
    static String insertJsonField(String jsonText, String jsonPath, String rawOrStringValue) {
        if (jsonText == null || jsonPath == null || !jsonPath.startsWith("$.")) return null;
        int lastDot = jsonPath.lastIndexOf('.');
        String parentPath = lastDot <= 1 ? "$" : jsonPath.substring(0, lastDot);
        String key = jsonPath.substring(lastDot + 1);
        if (key.isEmpty()) return null;

        try {
            Json.Node root = Json.parse(jsonText);
            Json.Node target = findJsonNode(root, parentPath);
            if (target == null || target.type != Json.Type.OBJECT) return null;

            int insertAt = target.end - 1;
            boolean pretty = jsonText.indexOf('\n') >= 0;
            String formattedVal = formatJsonLiteral(rawOrStringValue);
            String member = "\"" + escapeJson(key) + "\":" + (pretty ? " " : "") + formattedVal;
            String prefix;
            if (target.children.isEmpty()) {
                prefix = "";
            } else if (pretty) {
                prefix = ",\n" + detectIndent(jsonText, target.children.get(0));
            } else {
                prefix = ",";
            }
            return jsonText.substring(0, insertAt) + prefix + member + jsonText.substring(insertAt);
        } catch (FormatException ex) {
            return null;
        }
    }

    private static Json.Node findJsonNode(Json.Node cur, String path) {
        if (path.equals(cur.path)) return cur;
        for (Json.Node ch : cur.children) {
            Json.Node hit = findJsonNode(ch, path);
            if (hit != null) return hit;
        }
        return null;
    }

    private static String detectIndent(String s, Json.Node sibling) {
        int lineStart = s.lastIndexOf('\n', sibling.keyStart >= 0 ? sibling.keyStart : sibling.start);
        if (lineStart < 0) return "  ";
        int i = lineStart + 1;
        StringBuilder b = new StringBuilder();
        while (i < s.length() && (s.charAt(i) == ' ' || s.charAt(i) == '\t')) {
            b.append(s.charAt(i));
            i++;
        }
        return b.toString();
    }

    private static String formatJsonLiteral(String val) {
        if (val == null) return "null";
        String t = val.trim();
        if ("true".equals(t) || "false".equals(t) || "null".equals(t)) return t;
        if (t.matches("-?(0|[1-9]\\d*)(\\.\\d+)?([eE][+-]?\\d+)?")) return t;
        if ((t.startsWith("{") && t.endsWith("}")) || (t.startsWith("[") && t.endsWith("]"))) return t;
        return "\"" + escapeJson(val) + "\"";
    }

    private static String escapeJson(String s) {
        return s.replace("\\", "\\\\").replace("\"", "\\\"").replace("\n", "\\n").replace("\r", "\\r").replace("\t", "\\t");
    }

    // ------------------------------------------------------------- JMeter reflective builders
    private static Arguments ensureSamplerArgs(TestElement te) {
        JMeterProperty prop = te.getProperty("HTTPsampler.Arguments");
        if (prop instanceof TestElementProperty && ((TestElementProperty) prop).getElement() instanceof Arguments) {
            return (Arguments) ((TestElementProperty) prop).getElement();
        }
        Arguments args = new Arguments();
        args.setProperty(TestElement.TEST_CLASS, Arguments.class.getName());
        args.setProperty(TestElement.GUI_CLASS, "org.apache.jmeter.protocol.http.gui.HTTPArgumentsPanel");
        te.setProperty(new TestElementProperty("HTTPsampler.Arguments", args));
        return args;
    }

    private static TestElement findChildHeaderManager(JMeterTreeNode samplerNode) {
        for (int i = 0; i < samplerNode.getChildCount(); i++) {
            JMeterTreeNode ch = (JMeterTreeNode) samplerNode.getChildAt(i);
            TestElement cte = ch.getTestElement();
            if (cte == null) continue;
            String tc = cte.getPropertyAsString(TestElement.TEST_CLASS);
            if (tc.endsWith("HeaderManager")) return cte;
        }
        return null;
    }

    private static Argument newHttpArg(String name, String value) throws Exception {
        Argument arg = (Argument) Class.forName("org.apache.jmeter.protocol.http.util.HTTPArgument")
                .getDeclaredConstructor().newInstance();
        arg.setName(name == null ? "" : name);
        arg.setValue(value == null ? "" : value);
        arg.setMetaData("=");
        arg.setProperty("HTTPArgument.always_encode", false);
        return arg;
    }

    private static TestElement newHeader(String name, String value) throws Exception {
        return (TestElement) Class.forName("org.apache.jmeter.protocol.http.control.Header")
                .getDeclaredConstructor(String.class, String.class)
                .newInstance(name, value);
    }

    /** Lists valid container nodes (Thread Groups & Controllers) in the open JMeter plan for target selection. */
    public static List<JMeterTreeNode> containerTargets() {
        List<JMeterTreeNode> out = new ArrayList<JMeterTreeNode>();
        GuiPackage gp = GuiPackage.getInstance();
        if (gp == null || gp.getTreeModel() == null) return out;
        JMeterTreeNode root = (JMeterTreeNode) gp.getTreeModel().getRoot();
        collectContainers(root, out);
        return out;
    }

    private static void collectContainers(JMeterTreeNode node, List<JMeterTreeNode> out) {
        TestElement te = node.getTestElement();
        if (te != null) {
            String tc = te.getPropertyAsString(TestElement.TEST_CLASS);
            if (tc.endsWith("TestPlan") || tc.endsWith("ThreadGroup") || tc.contains("Controller")) {
                out.add(node);
            }
        }
        for (int i = 0; i < node.getChildCount(); i++) {
            collectContainers((JMeterTreeNode) node.getChildAt(i), out);
        }
    }
}
