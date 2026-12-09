package com.studio.jmeter.compare;

import java.io.File;
import java.io.InputStream;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import javax.xml.XMLConstants;
import javax.xml.parsers.DocumentBuilder;
import javax.xml.parsers.DocumentBuilderFactory;
import org.apache.jmeter.config.Arguments;
import org.apache.jmeter.gui.GuiPackage;
import org.apache.jmeter.gui.tree.JMeterTreeNode;
import org.apache.jmeter.samplers.Sampler;
import org.apache.jmeter.testelement.TestElement;
import org.apache.jmeter.testelement.property.JMeterProperty;
import org.apache.jmeter.testelement.property.MultiProperty;
import org.apache.jmeter.testelement.property.PropertyIterator;
import org.apache.jmeter.testelement.property.TestElementProperty;
import org.w3c.dom.Document;
import org.w3c.dom.Element;
import org.w3c.dom.Node;
import org.w3c.dom.NodeList;

/**
 * Normalized snapshot of HTTP samplers, Thread Groups, Transaction Controllers,
 * headers and user-defined variables loaded either from the open JMeter plan
 * or from a .jmx file on disk.
 */
public final class JmxScript {

    public static final class Param {
        public final String name;
        public final String value;
        public final boolean fromPath;

        public Param(String name, String value, boolean fromPath) {
            this.name = name == null ? "" : name;
            this.value = value == null ? "" : value;
            this.fromPath = fromPath;
        }
    }

    public static final class SamplerDef {
        public final int orderIndex;
        public final String name;
        public final String threadGroup;
        public final String transaction;
        public final boolean hasExplicitTransaction;
        public final String treePath;
        public final boolean enabled;
        public final String method;
        public final String protocol;
        public final String domain;
        public final String port;
        public final String rawPath;
        public final String basePath;
        public final boolean postBodyRaw;
        public final String bodyRaw;
        public final List<Param> params;
        public final Map<String, String> headers;
        public final JMeterTreeNode treeNode;

        SamplerDef(int orderIndex, String name, String threadGroup, String transaction,
                boolean hasExplicitTransaction, String treePath, boolean enabled,
                String method, String protocol, String domain, String port,
                String rawPath, boolean postBodyRaw, String bodyRaw,
                List<Param> params, Map<String, String> headers, JMeterTreeNode treeNode) {
            this.orderIndex = orderIndex;
            this.name = nn(name);
            this.threadGroup = nn(threadGroup).isEmpty() ? "(Test Plan)" : threadGroup.trim();
            this.transaction = nn(transaction).isEmpty() ? "(No Transaction)" : transaction.trim();
            this.hasExplicitTransaction = hasExplicitTransaction;
            this.treePath = nn(treePath);
            this.enabled = enabled;
            this.method = method == null || method.trim().isEmpty() ? "GET" : method.trim().toUpperCase();
            this.rawPath = nn(rawPath).trim();

            String[] urlParts = splitUrl(nn(protocol).trim(), nn(domain).trim(), nn(port).trim(), this.rawPath);
            this.protocol = urlParts[0];
            this.domain = urlParts[1];
            this.port = urlParts[2];
            this.basePath = stripQuery(urlParts[3]);
            this.postBodyRaw = postBodyRaw;
            this.bodyRaw = nn(bodyRaw);
            this.params = Collections.unmodifiableList(params);
            this.headers = Collections.unmodifiableMap(headers);
            this.treeNode = treeNode;
        }

        public String displayEndpoint() {
            return method + " " + (rawPath.isEmpty() ? "/" : rawPath);
        }

        public String displayBaseEndpoint() {
            return method + " " + (basePath.isEmpty() ? "/" : basePath);
        }
    }

    public final String label;
    public final List<SamplerDef> samplers;
    public final Map<String, String> udv;
    public final List<String> threadGroups;
    public final List<String> transactions;

    private JmxScript(String label, List<SamplerDef> samplers, Map<String, String> udv) {
        this.label = label;
        this.samplers = Collections.unmodifiableList(samplers);
        this.udv = Collections.unmodifiableMap(udv);
        Set<String> tgs = new LinkedHashSet<String>();
        Set<String> txs = new LinkedHashSet<String>();
        for (SamplerDef s : samplers) {
            tgs.add(s.threadGroup);
            txs.add(s.transaction);
        }
        this.threadGroups = Collections.unmodifiableList(new ArrayList<String>(tgs));
        this.transactions = Collections.unmodifiableList(new ArrayList<String>(txs));
    }

    // ------------------------------------------------------------- open plan
    public static JmxScript fromOpenPlan() {
        GuiPackage gp = GuiPackage.getInstance();
        if (gp == null || gp.getTreeModel() == null) {
            return new JmxScript("(No open test plan)", Collections.<SamplerDef>emptyList(), Collections.<String, String>emptyMap());
        }
        try { gp.updateCurrentGui(); } catch (Exception ignore) { }
        String label = gp.getTestPlanFile() != null ? new File(gp.getTestPlanFile()).getName() : "Current Test Plan";
        JMeterTreeNode root = (JMeterTreeNode) gp.getTreeModel().getRoot();
        List<SamplerDef> out = new ArrayList<SamplerDef>();
        Map<String, String> udv = new LinkedHashMap<String, String>();
        walkTreeNode(root, "", "", "", false, new ScopeDefaults(), out, udv);
        return new JmxScript(label, out, udv);
    }

    private static final class ScopeDefaults {
        String protocol = "";
        String domain = "";
        String port = "";
        final Map<String, String> headers = new LinkedHashMap<String, String>();

        ScopeDefaults copy() {
            ScopeDefaults c = new ScopeDefaults();
            c.protocol = protocol;
            c.domain = domain;
            c.port = port;
            c.headers.putAll(headers);
            return c;
        }
    }

    private static void walkTreeNode(JMeterTreeNode node, String prefix, String tgName, String txName,
            boolean hasExplicitTx, ScopeDefaults parentScope, List<SamplerDef> out, Map<String, String> udv) {
        if (node == null) return;
        TestElement te = node.getTestElement();
        String name = te != null ? nn(te.getName()) : "";
        String path = (te == null || "Root".equalsIgnoreCase(name))
                ? prefix
                : (prefix.isEmpty() ? name : prefix + " > " + name);

        String nextTg = tgName;
        String nextTx = txName;
        boolean nextExplicitTx = hasExplicitTx;

        if (te != null) {
            collectUdv(te, udv);
            String tc = nn(te.getPropertyAsString(TestElement.TEST_CLASS));
            if (isThreadGroupClass(tc)) {
                nextTg = name;
            } else if (isTransactionClass(tc)) {
                nextTx = name;
                nextExplicitTx = true;
            } else if (!nextExplicitTx && isLogicControllerClass(tc)) {
                nextTx = name;
            }
        }

        ScopeDefaults scope = parentScope.copy();
        for (int i = 0; i < node.getChildCount(); i++) {
            JMeterTreeNode ch = (JMeterTreeNode) node.getChildAt(i);
            TestElement cte = ch.getTestElement();
            if (cte == null || !cte.isEnabled()) continue;
            applyConfig(cte, scope);
        }

        if (te instanceof Sampler && isHttpSampler(te)) {
            ScopeDefaults samplerScope = scope.copy();
            for (int i = 0; i < node.getChildCount(); i++) {
                JMeterTreeNode ch = (JMeterTreeNode) node.getChildAt(i);
                TestElement cte = ch.getTestElement();
                if (cte != null && cte.isEnabled()) applyConfig(cte, samplerScope);
            }
            out.add(buildSamplerFromElement(out.size(), te, nextTg, nextTx, nextExplicitTx, path, samplerScope, node));
            return;
        }

        for (int i = 0; i < node.getChildCount(); i++) {
            walkTreeNode((JMeterTreeNode) node.getChildAt(i), path, nextTg, nextTx, nextExplicitTx, scope, out, udv);
        }
    }

    private static boolean isThreadGroupClass(String tc) {
        return tc.endsWith("ThreadGroup") || tc.contains(".ThreadGroup");
    }

    private static boolean isTransactionClass(String tc) {
        return tc.endsWith("TransactionController");
    }

    private static boolean isLogicControllerClass(String tc) {
        return tc.contains("Controller") && !tc.endsWith("LoopController") && !tc.endsWith("RecordController");
    }

    private static boolean isHttpSampler(TestElement te) {
        String tc = nn(te.getPropertyAsString(TestElement.TEST_CLASS));
        if (tc.contains("HTTPSampler")) return true;
        return !nn(te.getPropertyAsString("HTTPSampler.path")).isEmpty()
                || !nn(te.getPropertyAsString("HTTPSampler.domain")).isEmpty()
                || !nn(te.getPropertyAsString("HTTPSampler.method")).isEmpty();
    }

    private static void applyConfig(TestElement te, ScopeDefaults scope) {
        String tc = nn(te.getPropertyAsString(TestElement.TEST_CLASS));
        if (tc.endsWith("HeaderManager") || !isEmptyProp(te.getProperty("HeaderManager.headers"))) {
            JMeterProperty hp = te.getProperty("HeaderManager.headers");
            if (hp instanceof MultiProperty) {
                PropertyIterator it = ((MultiProperty) hp).iterator();
                while (it.hasNext()) {
                    JMeterProperty item = it.next();
                    if (item instanceof TestElementProperty) {
                        TestElement h = ((TestElementProperty) item).getElement();
                        if (h != null) {
                            String hn = nn(h.getPropertyAsString("Header.name"));
                            String hv = nn(h.getPropertyAsString("Header.value"));
                            if (!hn.isEmpty()) scope.headers.put(hn, hv);
                        }
                    }
                }
            }
        }
        if (tc.endsWith("ConfigTestElement")) {
            String d = nn(te.getPropertyAsString("HTTPSampler.domain"));
            String p = nn(te.getPropertyAsString("HTTPSampler.protocol"));
            String pt = nn(te.getPropertyAsString("HTTPSampler.port"));
            if (!d.isEmpty()) scope.domain = d;
            if (!p.isEmpty()) scope.protocol = p;
            if (!pt.isEmpty()) scope.port = pt;
        }
    }

    private static void collectUdv(TestElement te, Map<String, String> udv) {
        if (te instanceof Arguments) {
            extractArguments((Arguments) te, udv);
        }
        JMeterProperty p = te.getProperty("TestPlan.user_defined_variables");
        if (p instanceof TestElementProperty && ((TestElementProperty) p).getElement() instanceof Arguments) {
            extractArguments((Arguments) ((TestElementProperty) p).getElement(), udv);
        }
    }

    private static void extractArguments(Arguments args, Map<String, String> udv) {
        PropertyIterator it = args.iterator();
        while (it.hasNext()) {
            JMeterProperty p = it.next();
            if (p instanceof TestElementProperty) {
                TestElement el = ((TestElementProperty) p).getElement();
                if (el != null) {
                    String k = nn(el.getPropertyAsString("Argument.name")).trim();
                    String v = nn(el.getPropertyAsString("Argument.value"));
                    if (!k.isEmpty()) udv.put(k, v);
                }
            }
        }
    }

    private static SamplerDef buildSamplerFromElement(int idx, TestElement te, String tgName, String txName,
            boolean hasExplicitTx, String path, ScopeDefaults scope, JMeterTreeNode node) {
        String protocol = firstNonEmpty(te.getPropertyAsString("HTTPSampler.protocol"), scope.protocol);
        String domain = firstNonEmpty(te.getPropertyAsString("HTTPSampler.domain"), scope.domain);
        String port = firstNonEmpty(te.getPropertyAsString("HTTPSampler.port"), scope.port);
        String method = te.getPropertyAsString("HTTPSampler.method");
        String rawPath = te.getPropertyAsString("HTTPSampler.path");
        boolean postBodyRaw = te.getPropertyAsBoolean("HTTPSampler.postBodyRaw");

        List<Param> params = new ArrayList<Param>();
        parsePathQuery(rawPath, params);

        String bodyRaw = "";
        JMeterProperty argsProp = te.getProperty("HTTPsampler.Arguments");
        if (argsProp instanceof TestElementProperty && ((TestElementProperty) argsProp).getElement() instanceof Arguments) {
            Arguments args = (Arguments) ((TestElementProperty) argsProp).getElement();
            PropertyIterator it = args.iterator();
            while (it.hasNext()) {
                JMeterProperty item = it.next();
                if (item instanceof TestElementProperty) {
                    TestElement arg = ((TestElementProperty) item).getElement();
                    if (arg == null) continue;
                    String an = nn(arg.getPropertyAsString("Argument.name"));
                    String av = nn(arg.getPropertyAsString("Argument.value"));
                    if (postBodyRaw) {
                        bodyRaw = bodyRaw.isEmpty() ? av : bodyRaw + av;
                    } else if (!an.isEmpty() || !av.isEmpty()) {
                        params.add(new Param(an, av, false));
                    }
                }
            }
        }

        return new SamplerDef(idx, te.getName(), tgName, txName, hasExplicitTx, path, te.isEnabled(),
                method, protocol, domain, port, rawPath, postBodyRaw, bodyRaw, params, scope.headers, node);
    }

    private static boolean isEmptyProp(JMeterProperty p) {
        return p == null || p instanceof org.apache.jmeter.testelement.property.NullProperty;
    }

    // ------------------------------------------------------------- .jmx XML file
    public static JmxScript fromFile(File file) throws Exception {
        DocumentBuilderFactory dbf = DocumentBuilderFactory.newInstance();
        dbf.setFeature(XMLConstants.FEATURE_SECURE_PROCESSING, true);
        dbf.setFeature("http://apache.org/xml/features/disallow-doctype-decl", true);
        dbf.setIgnoringComments(true);
        DocumentBuilder db = dbf.newDocumentBuilder();
        Document doc;
        try (InputStream in = Files.newInputStream(file.toPath())) {
            doc = db.parse(in);
        }
        Element root = doc.getDocumentElement();
        List<SamplerDef> out = new ArrayList<SamplerDef>();
        Map<String, String> udv = new LinkedHashMap<String, String>();
        Element topHashTree = firstChildElement(root, "hashTree");
        if (topHashTree != null) {
            walkHashTree(topHashTree, "", "", "", false, new ScopeDefaults(), out, udv);
        }
        return new JmxScript(file.getName(), out, udv);
    }

    private static void walkHashTree(Element hashTree, String prefix, String tgName, String txName,
            boolean hasExplicitTx, ScopeDefaults parentScope, List<SamplerDef> out, Map<String, String> udv) {
        List<Element> children = childElements(hashTree);
        ScopeDefaults scope = parentScope.copy();

        for (int i = 0; i < children.size(); i++) {
            Element el = children.get(i);
            if ("hashTree".equals(el.getTagName())) continue;
            String tc = el.getAttribute("testclass");
            boolean enabled = !"false".equalsIgnoreCase(el.getAttribute("enabled"));
            collectUdvFromXml(el, udv);
            if (enabled) applyConfigFromXml(el, tc, scope);
        }

        for (int i = 0; i < children.size(); i++) {
            Element el = children.get(i);
            if ("hashTree".equals(el.getTagName())) continue;
            Element subTree = (i + 1 < children.size() && "hashTree".equals(children.get(i + 1).getTagName()))
                    ? children.get(i + 1) : null;
            if (subTree != null) i++;

            String tag = el.getTagName();
            String tc = el.getAttribute("testclass");
            String name = el.getAttribute("testname");
            String path = prefix.isEmpty() ? name : (name.isEmpty() ? prefix : prefix + " > " + name);

            if ("HTTPSamplerProxy".equals(tag) || "HTTPSampler".equals(tag) || tc.contains("HTTPSampler")) {
                ScopeDefaults samplerScope = scope.copy();
                if (subTree != null) {
                    for (Element ch : childElements(subTree)) {
                        if (!"hashTree".equals(ch.getTagName()) && !"false".equalsIgnoreCase(ch.getAttribute("enabled"))) {
                            applyConfigFromXml(ch, ch.getAttribute("testclass"), samplerScope);
                        }
                    }
                }
                out.add(buildSamplerFromXml(out.size(), el, tgName, txName, hasExplicitTx, path, samplerScope));
            } else if (subTree != null) {
                String nextTg = tgName;
                String nextTx = txName;
                boolean nextExplicitTx = hasExplicitTx;
                if ("ThreadGroup".equals(tag) || "SetupThreadGroup".equals(tag) || "PostThreadGroup".equals(tag)
                        || isThreadGroupClass(tc)) {
                    nextTg = name;
                } else if ("TransactionController".equals(tag) || isTransactionClass(tc)) {
                    nextTx = name;
                    nextExplicitTx = true;
                } else if (!nextExplicitTx && ("GenericController".equals(tag) || isLogicControllerClass(tc))
                        && !"RecordingController".equals(tag) && !"LoopController".equals(tag)) {
                    nextTx = name;
                }
                walkHashTree(subTree, path, nextTg, nextTx, nextExplicitTx, scope, out, udv);
            }
        }
    }

    private static void collectUdvFromXml(Element el, Map<String, String> udv) {
        String tag = el.getTagName();
        String tc = el.getAttribute("testclass");
        if ("Arguments".equals(tag) || "Arguments".equals(tc)) {
            extractArgumentsFromXml(el, udv);
        }
        for (Element ch : childElements(el)) {
            if ("elementProp".equals(ch.getTagName()) && "TestPlan.user_defined_variables".equals(ch.getAttribute("name"))) {
                extractArgumentsFromXml(ch, udv);
            }
        }
    }

    private static void extractArgumentsFromXml(Element container, Map<String, String> udv) {
        Element coll = findCollectionProp(container, "Arguments.arguments");
        if (coll == null) return;
        for (Element arg : childElements(coll)) {
            String k = prop(arg, "Argument.name").trim();
            String v = prop(arg, "Argument.value");
            if (!k.isEmpty()) udv.put(k, v);
        }
    }

    private static void applyConfigFromXml(Element el, String tc, ScopeDefaults scope) {
        String tag = el.getTagName();
        if ("HeaderManager".equals(tag) || "HeaderManager".equals(tc)) {
            Element coll = findCollectionProp(el, "HeaderManager.headers");
            if (coll != null) {
                for (Element h : childElements(coll)) {
                    String hn = prop(h, "Header.name");
                    String hv = prop(h, "Header.value");
                    if (!hn.isEmpty()) scope.headers.put(hn, hv);
                }
            }
        } else if ("ConfigTestElement".equals(tag) || "ConfigTestElement".equals(tc)) {
            String d = prop(el, "HTTPSampler.domain");
            String p = prop(el, "HTTPSampler.protocol");
            String pt = prop(el, "HTTPSampler.port");
            if (!d.isEmpty()) scope.domain = d;
            if (!p.isEmpty()) scope.protocol = p;
            if (!pt.isEmpty()) scope.port = pt;
        }
    }

    private static SamplerDef buildSamplerFromXml(int idx, Element el, String tgName, String txName,
            boolean hasExplicitTx, String path, ScopeDefaults scope) {
        String name = el.getAttribute("testname");
        boolean enabled = !"false".equalsIgnoreCase(el.getAttribute("enabled"));
        String protocol = firstNonEmpty(prop(el, "HTTPSampler.protocol"), scope.protocol);
        String domain = firstNonEmpty(prop(el, "HTTPSampler.domain"), scope.domain);
        String port = firstNonEmpty(prop(el, "HTTPSampler.port"), scope.port);
        String method = prop(el, "HTTPSampler.method");
        String rawPath = prop(el, "HTTPSampler.path");
        boolean postBodyRaw = "true".equalsIgnoreCase(prop(el, "HTTPSampler.postBodyRaw"));

        List<Param> params = new ArrayList<Param>();
        parsePathQuery(rawPath, params);

        String bodyRaw = "";
        Element argsEl = findElementProp(el, "HTTPsampler.Arguments");
        if (argsEl != null) {
            Element coll = findCollectionProp(argsEl, "Arguments.arguments");
            if (coll != null) {
                for (Element arg : childElements(coll)) {
                    String an = prop(arg, "Argument.name");
                    String av = prop(arg, "Argument.value");
                    if (postBodyRaw) {
                        bodyRaw = bodyRaw.isEmpty() ? av : bodyRaw + av;
                    } else if (!an.isEmpty() || !av.isEmpty()) {
                        params.add(new Param(an, av, false));
                    }
                }
            }
        }

        return new SamplerDef(idx, name, tgName, txName, hasExplicitTx, path, enabled,
                method, protocol, domain, port, rawPath, postBodyRaw, bodyRaw, params, scope.headers, null);
    }

    // ------------------------------------------------------------- helpers
    /** Splits full URL if placed directly inside HTTPSampler.path (e.g. http://${host}/api/v1/test). */
    static String[] splitUrl(String protocol, String domain, String port, String rawPath) {
        String p = nn(protocol);
        String d = nn(domain);
        String pt = nn(port);
        String rel = nn(rawPath);
        int schemeIdx = rel.indexOf("://");
        if (schemeIdx > 0 && schemeIdx < 24 && !rel.substring(0, schemeIdx).contains("/")) {
            String scheme = rel.substring(0, schemeIdx);
            String rest = rel.substring(schemeIdx + 3);
            int slash = rest.indexOf('/');
            int q = rest.indexOf('?');
            int cut = slash >= 0 && q >= 0 ? Math.min(slash, q) : (slash >= 0 ? slash : q);
            String authority = cut >= 0 ? rest.substring(0, cut) : rest;
            String tail = cut >= 0 ? rest.substring(cut) : "/";
            if (tail.startsWith("?")) tail = "/" + tail;

            String authHost = authority;
            String authPort = "";
            int colon = authority.lastIndexOf(':');
            if (colon > 0 && !authority.substring(colon + 1).contains("}")) {
                authHost = authority.substring(0, colon);
                authPort = authority.substring(colon + 1);
            }
            if (p.isEmpty()) p = scheme;
            if (d.isEmpty()) d = authHost;
            if (pt.isEmpty()) pt = authPort;
            rel = tail;
        }
        return new String[]{p, d, pt, rel};
    }

    static String stripQuery(String path) {
        if (path == null) return "";
        int q = path.indexOf('?');
        String base = q >= 0 ? path.substring(0, q) : path;
        int f = base.indexOf('#');
        return f >= 0 ? base.substring(0, f) : base;
    }

    static void parsePathQuery(String rawPath, List<Param> out) {
        if (rawPath == null) return;
        int q = rawPath.indexOf('?');
        if (q < 0 || q + 1 >= rawPath.length()) return;
        String qs = rawPath.substring(q + 1);
        int f = qs.indexOf('#');
        if (f >= 0) qs = qs.substring(0, f);
        for (String pair : qs.split("&")) {
            if (pair.isEmpty()) continue;
            int eq = pair.indexOf('=');
            String k = eq >= 0 ? pair.substring(0, eq) : pair;
            String v = eq >= 0 ? pair.substring(eq + 1) : "";
            out.add(new Param(k, v, true));
        }
    }

    private static String prop(Element parent, String propName) {
        for (Element ch : childElements(parent)) {
            if (propName.equals(ch.getAttribute("name")) && ch.getTagName().endsWith("Prop")) {
                return ch.getTextContent() == null ? "" : ch.getTextContent();
            }
        }
        return "";
    }

    private static Element findElementProp(Element parent, String propName) {
        for (Element ch : childElements(parent)) {
            if ("elementProp".equals(ch.getTagName()) && propName.equals(ch.getAttribute("name"))) return ch;
        }
        return null;
    }

    private static Element findCollectionProp(Element parent, String propName) {
        for (Element ch : childElements(parent)) {
            if ("collectionProp".equals(ch.getTagName()) && propName.equals(ch.getAttribute("name"))) return ch;
        }
        return null;
    }

    private static Element firstChildElement(Element parent, String tag) {
        NodeList nl = parent.getChildNodes();
        for (int i = 0; i < nl.getLength(); i++) {
            Node n = nl.item(i);
            if (n instanceof Element && tag.equals(((Element) n).getTagName())) return (Element) n;
        }
        return null;
    }

    private static List<Element> childElements(Element parent) {
        List<Element> list = new ArrayList<Element>();
        NodeList nl = parent.getChildNodes();
        for (int i = 0; i < nl.getLength(); i++) {
            Node n = nl.item(i);
            if (n instanceof Element) list.add((Element) n);
        }
        return list;
    }

    private static String nn(String s) { return s == null ? "" : s; }

    private static String firstNonEmpty(String a, String b) {
        return (a != null && !a.trim().isEmpty()) ? a.trim() : nn(b).trim();
    }
}
