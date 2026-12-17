package com.studio.jmeter.vars;

import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeSet;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.apache.jmeter.config.Arguments;
import org.apache.jmeter.config.ConfigElement;
import org.apache.jmeter.gui.GuiPackage;
import org.apache.jmeter.gui.tree.JMeterTreeNode;
import org.apache.jmeter.processor.PostProcessor;
import org.apache.jmeter.processor.PreProcessor;
import org.apache.jmeter.samplers.Sampler;
import org.apache.jmeter.testelement.TestElement;
import org.apache.jmeter.testelement.TestPlan;
import org.apache.jmeter.testelement.property.CollectionProperty;
import org.apache.jmeter.testelement.property.JMeterProperty;
import org.apache.jmeter.testelement.property.PropertyIterator;

/**
 * Snapshot of every variable defined and referenced in the open test plan.
 * Strict JMeter expression recognition: only ${name} is a reference; "$ {name}", "${ name }" and "{{name}}"
 * are reported as possible typos instead of being silently accepted.
 */
public final class VariableIndex {
    public enum Source {
        USER_DEFINED("User Defined Variables"), CSV("CSV Data Set Config"), USER_PARAMETERS("User Parameters"),
        JSON("JSON Extractor"), REGEX("Regular Expression Extractor"), BOUNDARY("Boundary Extractor"), XPATH("XPath Extractor"),
        EXTRACTOR("Other extractor / JDBC result"), JSR223("Script vars.put()"), COUNTER("Counter"), FOREACH("ForEach Controller"),
        GENERATOR("Random Variable / config"), FUNCTION("Function (__counter, __Random ...)"), PROPERTY("JMeter property");
        public final String label;
        Source(String l) { label = l; }
    }

    public enum Kind { VALID, SCRIPT_USE, PROP_USE, TYPO_SPACE_AFTER_DOLLAR, TYPO_SPACE_INSIDE, TYPO_POSTMAN, TYPO_UNCLOSED }

    public static final class Def {
        public final String name, value, phase;
        public final Source source;
        public final JMeterTreeNode node;
        Def(String name, String value, Source source, JMeterTreeNode node, String phase) { this.name = name; this.value = value; this.source = source; this.node = node; this.phase = phase; }
        public String describe() { return source.label + " [" + phase + "]"; }
    }

    public static final class Ref {
        public final String name, raw, property;
        public final Kind kind;
        public final JMeterTreeNode node;
        Ref(String name, String raw, Kind kind, JMeterTreeNode node, String property) {
            this.name = name; this.raw = raw; this.kind = kind; this.node = node; this.property = property;
        }
        public boolean isTypo() { return kind != Kind.VALID && kind != Kind.SCRIPT_USE && kind != Kind.PROP_USE; }
        public String describe() {
            switch (kind) {
                case TYPO_SPACE_AFTER_DOLLAR: return "Space between $ and { - JMeter will NOT treat this as a variable";
                case TYPO_SPACE_INSIDE: return "Whitespace inside ${ } - looks up a variable name that contains spaces";
                case TYPO_POSTMAN: return "Postman-style {{var}} - JMeter needs ${var}";
                case TYPO_UNCLOSED: return "Unclosed ${ expression";
                default: return "";
            }
        }
    }

    static final Pattern VALID = Pattern.compile("\\$\\{([A-Za-z_0-9][A-Za-z_0-9.\\-]*)\\}");
    static final Pattern T_DOLLAR = Pattern.compile("\\$[ \\t]+\\{[^}\\r\\n]*\\}?");
    static final Pattern T_INSIDE = Pattern.compile("\\$\\{\\s+[A-Za-z_][\\w.\\-]*\\s*\\}|\\$\\{[A-Za-z_][\\w.\\-]*\\s+\\}");
    static final Pattern T_POSTMAN = Pattern.compile("(?<!\\$)\\{\\{\\s*[\\w.\\-]+\\s*\\}\\}");
    static final Pattern T_UNCLOSED = Pattern.compile("(?m)\\$\\{[^}\\r\\n]*$");
    static final Pattern VARS_PUT = Pattern.compile("vars\\.(?:put|putObject)\\(\\s*[\"']([^\"'\\\\]+)[\"']\\s*,\\s*([^;\\r\\n)]+)");
    static final Pattern VARS_GET = Pattern.compile("vars\\.(?:get|getObject)\\(\\s*[\"']([^\"'\\\\]+)[\"']");
    static final Pattern PROPS_PUT = Pattern.compile("props\\.(?:put|setProperty)\\(\\s*[\"']([^\"'\\\\]+)[\"']\\s*,\\s*([^;\\r\\n)]+)");
    static final Pattern PROPS_GET = Pattern.compile("props\\.(?:get|getProperty|remove)\\(\\s*[\"']([^\"'\\\\]+)[\"']");
    static final Pattern SUFFIX = Pattern.compile("^(.*?)(?:_g\\d*|_\\d+(?:_g\\d+)?|_matchNr|_ALL)$");
    static final Pattern NAME = Pattern.compile("[A-Za-z_0-9][A-Za-z_0-9.\\-]*");
    static final Pattern FUNC = Pattern.compile("\\$\\{__(P|property|counter|Random|RandomString|time|timeShift|intSum|longSum|javaScript|groovy|split|digest|regexFunction|setProperty)\\(");

    public final List<Def> defs = new ArrayList<Def>();
    public final List<Ref> refs = new ArrayList<Ref>();

    private VariableIndex() { }

    public static VariableIndex scan() {
        final VariableIndex ix = new VariableIndex();
        GuiPackage gp = GuiPackage.getInstance();
        if (gp == null) return ix;
        try { gp.updateCurrentGui(); } catch (Exception ignore) { }
        PropertyWalker.forEachNode(new PropertyWalker.NodeVisitor() {
            @Override public void visit(JMeterTreeNode node, TestElement el) { ix.scanElement(node, el); }
        });
        return ix;
    }

    // ------------------------------------------------------------- queries
    public Map<String, List<Def>> defsByName() {
        Map<String, List<Def>> m = new LinkedHashMap<String, List<Def>>();
        for (Def d : defs) { List<Def> l = m.get(d.name); if (l == null) m.put(d.name, l = new ArrayList<Def>()); l.add(d); }
        return m;
    }

    public Map<String, List<Ref>> refsByName() {
        Map<String, List<Ref>> m = new LinkedHashMap<String, List<Ref>>();
        for (Ref r : refs) {
            if (r.isTypo() || r.kind == Kind.PROP_USE) continue;
            List<Ref> l = m.get(r.name); if (l == null) m.put(r.name, l = new ArrayList<Ref>()); l.add(r);
        }
        return m;
    }

    public Map<String, List<Ref>> propRefsByName() {
        Map<String, List<Ref>> m = new LinkedHashMap<String, List<Ref>>();
        for (Ref r : refs) {
            if (r.kind != Kind.PROP_USE) continue;
            List<Ref> l = m.get(r.name); if (l == null) m.put(r.name, l = new ArrayList<Ref>()); l.add(r);
        }
        return m;
    }

    public List<Ref> typos() {
        List<Ref> t = new ArrayList<Ref>();
        for (Ref r : refs) if (r.isTypo()) t.add(r);
        return t;
    }

    /** Variable names (not properties) sorted case-insensitively. */
    public List<String> variableNames() {
        TreeSet<String> s = new TreeSet<String>(String.CASE_INSENSITIVE_ORDER);
        for (Def d : defs) if (d.source != Source.PROPERTY) s.add(d.name);
        return new ArrayList<String>(s);
    }

    public boolean isDefined(String name) {
        if (isBuiltIn(name)) return true;
        for (Def d : defs) if (d.source != Source.PROPERTY && d.name.equals(name)) return true;
        Matcher m = SUFFIX.matcher(name);
        if (m.matches()) {
            for (Def d : defs) if (d.source != Source.PROPERTY && d.name.equals(m.group(1))) return true;
        }
        return false;
    }

    public List<String> undefined() {
        List<String> out = new ArrayList<String>();
        for (String n : refsByName().keySet()) if (!isDefined(n)) out.add(n);
        Collections.sort(out, String.CASE_INSENSITIVE_ORDER);
        return out;
    }

    public List<String> unused() {
        Map<String, List<Ref>> r = refsByName();
        List<String> out = new ArrayList<String>();
        for (String n : variableNames()) {
            boolean used = r.containsKey(n);
            if (!used) for (String k : r.keySet()) { Matcher m = SUFFIX.matcher(k); if (m.matches() && m.group(1).equals(n)) { used = true; break; } }
            if (!used) out.add(n);
        }
        return out;
    }

    static boolean isBuiltIn(String n) {
        return n.startsWith("__") || n.startsWith("START.") || n.equals("TESTSTART.MS") || n.equals("JMeterThread.last_sample_ok")
                || n.startsWith("__jm__") || n.startsWith("__jmv_");
    }

    /** Names defined by one element (used by the dependency mapper). */
    public static List<String> definedBy(JMeterTreeNode node, TestElement el) {
        VariableIndex tmp = new VariableIndex();
        tmp.scanDefs(node, el);
        tmp.scanRefs(node, el);
        List<String> out = new ArrayList<String>();
        for (Def d : tmp.defs) if (d.source != Source.PROPERTY) out.add(d.name);
        return out;
    }

    /** Variable names referenced by one element. */
    public static List<String> referencedBy(JMeterTreeNode node, TestElement el) {
        final VariableIndex tmp = new VariableIndex();
        tmp.scanRefs(node, el);
        List<String> out = new ArrayList<String>();
        for (Ref r : tmp.refs) if (!r.isTypo()) out.add(r.name);
        return out;
    }

    // ------------------------------------------------------------ scanning
    private void scanElement(JMeterTreeNode node, TestElement el) { scanDefs(node, el); scanRefs(node, el); }

    private static String phase(TestElement el) {
        if (el instanceof TestPlan) return "Test Plan";
        if (el instanceof PostProcessor) return "Post-processor";
        if (el instanceof PreProcessor) return "Pre-processor";
        if (el instanceof Sampler) return "Sampler";
        if (el instanceof ConfigElement) return "Config";
        return "Other";
    }

    private void def(String name, String value, Source s, JMeterTreeNode n) {
        name = name == null ? "" : name.trim();
        if (!name.isEmpty() && !name.contains("${")) defs.add(new Def(name, value, s, n, n.getTestElement() == null ? "Other" : phase(n.getTestElement())));
    }

    private void scanDefs(JMeterTreeNode node, TestElement el) {
        String cls = el.getClass().getName();
        if (el instanceof Arguments) {
            for (Map.Entry<String, String> e : ((Arguments) el).getArgumentsAsMap().entrySet()) def(e.getKey(), e.getValue(), Source.USER_DEFINED, node);
        }
        if (el instanceof TestPlan) {
            for (Map.Entry<String, String> e : ((TestPlan) el).getUserDefinedVariables().entrySet()) def(e.getKey(), e.getValue(), Source.USER_DEFINED, node);
        }
        JMeterProperty up = el.getProperty("UserParameters.names");
        if (up instanceof CollectionProperty) {
            PropertyIterator it = ((CollectionProperty) up).iterator();
            while (it.hasNext()) def(it.next().getStringValue(), null, Source.USER_PARAMETERS, node);
        }
        PropertyIterator it = el.propertyIterator();
        while (it.hasNext()) {
            JMeterProperty p = it.next();
            String k = p.getName(), kl = k.toLowerCase();
            if (p instanceof CollectionProperty) continue;
            String v = p.getStringValue();
            if (v == null || v.isEmpty()) continue;
            if (kl.endsWith("refname") || kl.endsWith("referencename") || kl.endsWith("referencenames") || kl.endsWith("refnames")) {
                String cl = cls.toLowerCase();
                Source s = cl.contains("json") ? Source.JSON : cl.contains("regex") ? Source.REGEX
                        : cl.contains("boundary") ? Source.BOUNDARY : cl.contains("xpath") ? Source.XPATH : Source.EXTRACTOR;
                String[] parts = v.split("[;,]");
                for (int idx = 0; idx < parts.length; idx++) {
                    def(parts[idx], extractorExpr(el, s, idx), s, node);
                }
            } else if (k.equals("variableNames") && cls.endsWith("CSVDataSet")) {
                String d = el.getPropertyAsString("delimiter", ",");
                if (d.equals("\\t")) d = "\t";
                if (d.isEmpty()) d = ",";
                String[] parts = v.split(Pattern.quote(d));
                for (int idx = 0; idx < parts.length; idx++) {
                    def(parts[idx], "Column " + (idx + 1), Source.CSV, node);
                }
            } else if (k.equals("variableNames") || k.equals("resultVariable")) {
                for (String n : v.split("[;,]")) def(n, null, Source.EXTRACTOR, node);
            } else if (k.equals("CounterConfig.name")) def(v, "Start: " + el.getPropertyAsString("CounterConfig.start", "1"), Source.COUNTER, node);
            else if (k.equals("ForeachController.returnVal")) def(v, "Input: " + el.getPropertyAsString("ForeachController.inputVal", ""), Source.FOREACH, node);
            else if (k.equals("variableName")) def(v, null, Source.GENERATOR, node);
            else if (isScriptKey(k)) {
                Matcher m = VARS_PUT.matcher(v);
                while (m.find()) def(m.group(1), cleanSnippet(m.group(2)), Source.JSR223, node);
                m = PROPS_PUT.matcher(v);
                while (m.find()) def(m.group(1), cleanSnippet(m.group(2)), Source.PROPERTY, node);
            }
        }
    }

    private static String extractorExpr(TestElement el, Source s, int idx) {
        switch (s) {
            case JSON: {
                String all = el.getPropertyAsString("JSONPostProcessor.jsonPathExprs");
                String[] parts = all.split(";");
                return idx < parts.length ? parts[idx].trim() : all;
            }
            case REGEX: return el.getPropertyAsString("RegexExtractor.regex");
            case BOUNDARY: {
                String l = el.getPropertyAsString("BoundaryExtractor.lboundary");
                String r = el.getPropertyAsString("BoundaryExtractor.rboundary");
                return l + " ... " + r;
            }
            case XPATH: return el.getPropertyAsString("XPathExtractor.xpathQuery");
            default: {
                String xp2 = el.getPropertyAsString("XPath2Extractor.xpathQuery");
                if (!xp2.isEmpty()) return xp2;
                String css = el.getPropertyAsString("HtmlExtractor.expr");
                if (!css.isEmpty()) return css;
                return el.getPropertyAsString("query");
            }
        }
    }

    private static String cleanSnippet(String raw) {
        if (raw == null) return null;
        String s = raw.trim();
        return s.length() > 60 ? s.substring(0, 57) + "..." : s;
    }

    static boolean isScriptKey(String k) {
        String l = k.toLowerCase();
        return l.equals("script") || l.endsWith(".script") || l.contains("beanshell") && l.endsWith("query");
    }

    private void scanRefs(final JMeterTreeNode node, TestElement el) {
        PropertyWalker.walk(node, el, new PropertyWalker.Visitor() {
            @Override public String visit(JMeterTreeNode n, TestElement e, String top, String path, String value) {
                if (isScriptKey(top)) {
                    Matcher m = VARS_GET.matcher(value);
                    while (m.find()) refs.add(new Ref(m.group(1), m.group(), Kind.SCRIPT_USE, n, path));
                    m = PROPS_GET.matcher(value);
                    while (m.find()) refs.add(new Ref(m.group(1), m.group(), Kind.PROP_USE, n, path));
                    // Also scan ${...} and ${__P(...)} inside scripts
                }
                Matcher m = VALID.matcher(value);
                while (m.find()) refs.add(new Ref(m.group(1), m.group(), Kind.VALID, n, path));
                typo(T_DOLLAR, Kind.TYPO_SPACE_AFTER_DOLLAR, value, n, path);
                typo(T_INSIDE, Kind.TYPO_SPACE_INSIDE, value, n, path);
                typo(T_POSTMAN, Kind.TYPO_POSTMAN, value, n, path);
                typo(T_UNCLOSED, Kind.TYPO_UNCLOSED, value, n, path);
                functionVars(value, n, path);
                return null;
            }
        });
    }

    private void typo(Pattern p, Kind k, String value, JMeterTreeNode n, String path) {
        Matcher m = p.matcher(value);
        while (m.find()) refs.add(new Ref("", m.group(), k, n, path));
    }

    /** Variables and properties created/read by functions such as ${__P(prop)}, ${__counter(FALSE,id)}, ${__Random(1,9,num)}. */
    private void functionVars(String value, JMeterTreeNode n, String path) {
        Matcher m = FUNC.matcher(value);
        while (m.find()) {
            int i = m.end(), depth = 1;
            List<String> args = new ArrayList<String>();
            StringBuilder cur = new StringBuilder();
            for (; i < value.length() && depth > 0; i++) {
                char c = value.charAt(i);
                if (c == '\\' && i + 1 < value.length()) { cur.append(value.charAt(++i)); continue; }
                if (c == '(' || c == '{') depth++;
                else if (c == ')' || c == '}') { depth--; if (depth == 0) break; }
                if (c == ',' && depth == 1) { args.add(cur.toString().trim()); cur.setLength(0); } else cur.append(c);
            }
            args.add(cur.toString().trim());
            int endIdx = (i < value.length() && value.charAt(i) == ')') ? i + 1 : i;
            if (endIdx < value.length() && value.charAt(endIdx) == '}') endIdx++;
            String fnCall = value.substring(m.start(), endIdx);
            String fn = m.group(1);
            if ((fn.equals("P") || fn.equals("property")) && !args.isEmpty()) {
                String pname = args.get(0);
                if (NAME.matcher(pname).matches()) {
                    refs.add(new Ref(pname, "${__" + fn + "(" + pname + ")}", Kind.PROP_USE, n, path));
                    if (fn.equals("property") && args.size() >= 2 && NAME.matcher(args.get(1)).matches()) {
                        def(args.get(1), args.size() >= 3 ? args.get(2) : null, Source.FUNCTION, n);
                    }
                }
                continue;
            }
            int idx = fn.equals("counter") || fn.equals("time") || fn.equals("javaScript") || fn.equals("groovy") || fn.equals("split") ? 1
                    : fn.equals("Random") || fn.equals("RandomString") ? 2 : fn.equals("timeShift") || fn.equals("digest") ? 3
                    : fn.equals("regexFunction") ? 5 : fn.equals("setProperty") ? 0 : args.size() >= 3 ? args.size() - 1 : -1;
            if (idx >= 0 && idx < args.size() && NAME.matcher(args.get(idx)).matches()) {
                String val = fn.equals("setProperty") && args.size() >= 2 ? args.get(1) : cleanSnippet(fnCall);
                def(args.get(idx), val, fn.equals("setProperty") ? Source.PROPERTY : Source.FUNCTION, n);
            }
        }
    }
}
