package com.studio.jmeter.ui;

import com.studio.jmeter.compare.JmxScript;
import com.studio.jmeter.vars.PropertyWalker;
import java.awt.Component;
import java.awt.Container;
import java.awt.Window;
import java.lang.reflect.Method;
import java.net.URL;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Enumeration;
import java.util.IdentityHashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import javax.swing.JTabbedPane;
import javax.swing.JTree;
import javax.swing.SwingUtilities;
import javax.swing.text.JTextComponent;
import javax.swing.tree.DefaultMutableTreeNode;
import javax.swing.tree.TreeModel;
import javax.swing.tree.TreePath;
import org.apache.jmeter.gui.GuiPackage;
import org.apache.jmeter.gui.JMeterGUIComponent;
import org.apache.jmeter.gui.tree.JMeterTreeNode;
import org.apache.jmeter.processor.PostProcessor;
import org.apache.jmeter.reporters.ResultCollector;
import org.apache.jmeter.samplers.SampleResult;
import org.apache.jmeter.samplers.Sampler;
import org.apache.jmeter.testelement.TestElement;
import org.apache.jmeter.testelement.property.JMeterProperty;
import org.apache.jmeter.testelement.property.MultiProperty;
import org.apache.jmeter.testelement.property.PropertyIterator;
import org.apache.jmeter.testelement.property.TestElementProperty;

/**
 * Helpers for smart sampler matching (by name, endpoint, payload, and headers)
 * and searching loaded View Results Tree responses for dynamic values.
 */
final class CorrelationSupport {

    private static final Pattern VAR_PATTERN = Pattern.compile("\\$\\{[^}]+\\}");
    private static final Pattern HTTP_LINE_PATTERN = Pattern.compile("^(GET|POST|PUT|DELETE|PATCH|HEAD|OPTIONS)\\s+\\S+", Pattern.CASE_INSENSITIVE);

    private CorrelationSupport() { }

    static final class SamplerMatch {
        final JMeterTreeNode node;
        final String name;
        final String reason;

        SamplerMatch(JMeterTreeNode node, String name, String reason) {
            this.node = node;
            this.name = name;
            this.reason = reason;
        }
    }

    static final class ResponseHit {
        final SampleResult sampleResult;
        final String responseText;
        final int start;
        final int end;
        final boolean inHeaders;
        final JMeterTreeNode listenerNode;
        final JTree viewTree;
        final DefaultMutableTreeNode resultTreeNode;

        ResponseHit(SampleResult sampleResult, String responseText, int start, int end, boolean inHeaders,
                JMeterTreeNode listenerNode, JTree viewTree, DefaultMutableTreeNode resultTreeNode) {
            this.sampleResult = sampleResult;
            this.responseText = responseText;
            this.start = start;
            this.end = end;
            this.inHeaders = inHeaders;
            this.listenerNode = listenerNode;
            this.viewTree = viewTree;
            this.resultTreeNode = resultTreeNode;
        }
    }

    static final class Occurrence {
        final JMeterTreeNode node;
        final String elementName;
        final String fieldName;
        final TestElement ownerElement;
        final JMeterProperty property;

        Occurrence(JMeterTreeNode node, String elementName, String fieldName, TestElement ownerElement, JMeterProperty property) {
            this.node = node;
            this.elementName = elementName;
            this.fieldName = fieldName;
            this.ownerElement = ownerElement;
            this.property = property;
        }

        String currentValue() {
            String propName = property.getName();
            if (ownerElement != null && propName != null && !propName.isEmpty()) {
                JMeterProperty live = ownerElement.getProperty(propName);
                if (live != null) {
                    String v = live.getStringValue();
                    if (v != null && !v.isEmpty()) return v;
                }
            }
            String v = property.getStringValue();
            return v == null ? "" : v;
        }
    }

    /** Finds the SampleResult currently selected in a View Results Tree (if any) for the given text component. */
    static SampleResult findSelectedSampleResult(JTextComponent c) {
        Window w = SwingUtilities.getWindowAncestor(c);
        if (w == null) return null;
        GuiPackage gp = GuiPackage.getInstance();
        JTree main = gp != null && gp.getMainFrame() != null ? gp.getMainFrame().getTree() : null;
        List<JTree> trees = new ArrayList<JTree>();
        collectTrees(w, trees);
        for (JTree t : trees) {
            if (t == main) continue;
            TreePath tp = t.getSelectionPath();
            if (tp == null) continue;
            Object last = tp.getLastPathComponent();
            Object uo = last instanceof DefaultMutableTreeNode ? ((DefaultMutableTreeNode) last).getUserObject() : null;
            if (uo instanceof SampleResult) return (SampleResult) uo;
        }
        return null;
    }

    /**
     * Auto-detects the target sampler in the open test plan for a given SampleResult.
     * Matches strictly by URL/API endpoint, payload/body data, and headers (not sampler name).
     * Prefers enabled samplers; on ties, always picks the first occurrence in design order.
     */
    static SamplerMatch matchSampler(SampleResult sr, JMeterTreeNode fallbackNode) {
        List<JMeterTreeNode> allSamplers = Gui.samplers();
        JMeterTreeNode firstEnabled = null;
        for (JMeterTreeNode n : allSamplers) {
            if (n.isEnabled()) { firstEnabled = n; break; }
        }
        JMeterTreeNode safeFallback = (fallbackNode != null && fallbackNode.getTestElement() instanceof Sampler && fallbackNode.isEnabled())
                ? fallbackNode
                : (firstEnabled != null ? firstEnabled : (allSamplers.isEmpty() ? null : allSamplers.get(0)));

        if (allSamplers.isEmpty()) {
            return new SamplerMatch(null, "(No samplers in test plan)", "");
        }
        if (sr == null) {
            return new SamplerMatch(safeFallback, safeFallback.getName(), "Current sampler");
        }

        JmxScript script = JmxScript.fromOpenPlan();
        Map<JMeterTreeNode, JmxScript.SamplerDef> httpByNode = new IdentityHashMap<JMeterTreeNode, JmxScript.SamplerDef>();
        for (JmxScript.SamplerDef sd : script.samplers) {
            if (sd.treeNode != null) httpByNode.put(sd.treeNode, sd);
        }

        SampleInfo info = SampleInfo.from(sr);
        String srResp = sr.getResponseDataAsString();

        // Pass 1: enabled samplers in design order (strict '>' keeps FIRST occurrence on ties)
        SamplerMatch found = findBestSampler(allSamplers, httpByNode, info, srResp, true);
        if (found != null) return found;

        // Pass 2: disabled samplers if no enabled sampler matched
        found = findBestSampler(allSamplers, httpByNode, info, srResp, false);
        if (found != null) return found;

        // Pass 3: last-resort name match only if URL/body/response had zero match
        if (!info.label.isEmpty()) {
            for (JMeterTreeNode node : allSamplers) {
                if (node.isEnabled() && info.label.equalsIgnoreCase(node.getName())) {
                    return new SamplerMatch(node, node.getName(), "Matched by sampler name");
                }
            }
        }
        return new SamplerMatch(safeFallback, safeFallback.getName(), "Fallback (first sampler)");
    }

    private static SamplerMatch findBestSampler(List<JMeterTreeNode> allSamplers,
            Map<JMeterTreeNode, JmxScript.SamplerDef> httpByNode, SampleInfo info, String srResp, boolean enabledOnly) {
        JMeterTreeNode bestNode = null;
        String bestReason = "";
        int bestScore = Integer.MIN_VALUE;

        for (JMeterTreeNode node : allSamplers) {
            if (enabledOnly && !node.isEnabled()) continue;
            if (!enabledOnly && node.isEnabled()) continue;
            JmxScript.SamplerDef sd = httpByNode.get(node);
            int score;
            String reason;
            if (sd != null) {
                score = scoreSampler(info, sd);
                reason = bestReason(info, sd);
            } else {
                score = scoreGenericSampler(node, info, srResp);
                reason = bestGenericReason(node, info, srResp);
            }
            if (score > bestScore) {
                bestScore = score;
                bestNode = node;
                bestReason = reason;
            }
        }
        return (bestNode != null && bestScore > 0)
                ? new SamplerMatch(bestNode, bestNode.getName(), bestReason)
                : null;
    }

    private static int scoreGenericSampler(JMeterTreeNode node, SampleInfo info, String srResp) {
        TestElement te = node.getTestElement();
        if (te == null) return 0;
        int score = 0;

        String urlProp = te.getPropertyAsString("URL");
        if (urlProp != null && !urlProp.trim().isEmpty()) {
            score += matchUrlString(info, urlProp.trim());
        }

        String reqProp = te.getPropertyAsString("REQUEST_DATA");
        String sampleReq = !info.body.isEmpty() ? info.body : info.rawSamplerData;
        if (reqProp != null && !reqProp.trim().isEmpty() && !sampleReq.isEmpty()) {
            score += bodyScore(sampleReq, reqProp);
        }

        String respProp = te.getPropertyAsString("RESPONSE_DATA");
        if (srResp != null && !srResp.isEmpty() && respProp != null && !respProp.trim().isEmpty()) {
            score += bodyScore(srResp, respProp);
        }
        return score;
    }

    private static String bestGenericReason(JMeterTreeNode node, SampleInfo info, String srResp) {
        TestElement te = node.getTestElement();
        if (te == null) return "";
        List<String> parts = new ArrayList<String>();
        String urlProp = te.getPropertyAsString("URL");
        if (urlProp != null && !urlProp.trim().isEmpty() && matchUrlString(info, urlProp.trim()) > 0) parts.add("URL");
        String reqProp = te.getPropertyAsString("REQUEST_DATA");
        String sampleReq = !info.body.isEmpty() ? info.body : info.rawSamplerData;
        if (reqProp != null && !reqProp.trim().isEmpty() && bodyScore(sampleReq, reqProp) > 0) parts.add("body data");
        String respProp = te.getPropertyAsString("RESPONSE_DATA");
        if (srResp != null && respProp != null && bodyScore(srResp, respProp) > 0) parts.add("response data");
        return parts.isEmpty() ? "Matched by design data" : "Matched by " + join(parts, " + ");
    }

    private static int matchUrlString(SampleInfo info, String samplerUrl) {
        if (!info.url.isEmpty() && samplerUrl.equals(info.url)) return 60;
        if (samplerUrl.contains("${")) {
            String regex = buildParameterizedRegex(samplerUrl);
            if (regex != null && !info.url.isEmpty() && info.url.matches(regex)) return 52;
        }
        String samplePath = normPath(info.path);
        String targetPath = extractPathFromUrlOrPath(samplerUrl);
        return pathMatches(samplePath, targetPath);
    }

    private static String extractPathFromUrlOrPath(String s) {
        try {
            if (s.startsWith("http://") || s.startsWith("https://")) {
                return new URL(s).getPath();
            }
        } catch (Exception ignore) { }
        return s;
    }

    /** Package-private for unit testing. Iterates in design order; strict '>' picks first occurrence on ties. */
    static JmxScript.SamplerDef matchSamplerDef(SampleInfo info, List<JmxScript.SamplerDef> samplers) {
        JmxScript.SamplerDef best = null;
        int bestScore = Integer.MIN_VALUE;
        for (JmxScript.SamplerDef sd : samplers) {
            if (!sd.enabled) continue;
            int score = scoreSampler(info, sd);
            if (score > bestScore) {
                bestScore = score;
                best = sd;
            }
        }
        if (best != null && bestScore > 0) return best;
        for (JmxScript.SamplerDef sd : samplers) {
            if (sd.enabled) continue;
            int score = scoreSampler(info, sd);
            if (score > bestScore) {
                bestScore = score;
                best = sd;
            }
        }
        return bestScore > 0 ? best : null;
    }

    private static String bestReason(SampleInfo info, JmxScript.SamplerDef sd) {
        List<String> parts = new ArrayList<String>();
        if (pathMatches(info.path, sd.basePath) > 0) parts.add("URL");
        String sampleReq = !info.body.isEmpty() ? info.body : info.rawSamplerData;
        if (bodyScore(sampleReq, sd.bodyRaw) > 0 || paramScore(info, sd) > 0) parts.add("body data");
        if (headerScore(info.headers, sd.headers) > 0) parts.add("headers");
        return parts.isEmpty() ? "best match" : "Matched by " + join(parts, " + ");
    }

    static int scoreSampler(SampleInfo info, JmxScript.SamplerDef sd) {
        int score = 0;

        // 1. HTTP Method
        if (!info.method.isEmpty() && !sd.method.isEmpty()) {
            if (info.method.equalsIgnoreCase(sd.method)) score += 25;
            else score -= 40;
        }

        // 2. Endpoint / URL Path + Domain (no sampler name bias)
        int pathPts = pathMatches(info.path, sd.basePath);
        score += pathPts;
        if (pathPts == 0 && !info.url.isEmpty() && !sd.rawPath.isEmpty()) {
            score += matchUrlString(info, sd.rawPath);
        }
        if (!info.host.isEmpty() && !sd.domain.isEmpty()) {
            if (sd.domain.contains("${")) score += 5;
            else if (info.host.equalsIgnoreCase(sd.domain)) score += 15;
            else score -= 15;
        }

        // 3. Payload / Body Data & Query/Form Parameters
        String sampleReq = !info.body.isEmpty() ? info.body : info.rawSamplerData;
        score += bodyScore(sampleReq, sd.bodyRaw);
        score += paramScore(info, sd);

        // 4. Request Headers
        score += headerScore(info.headers, sd.headers);

        return score;
    }

    private static int pathMatches(String samplePath, String samplerPath) {
        String a = normPath(samplePath);
        String b = normPath(samplerPath);
        if (a.isEmpty() && b.isEmpty()) return 10;
        if (a.isEmpty() || b.isEmpty()) return 0;
        if (a.equals(b)) return 55;
        if (a.equalsIgnoreCase(b)) return 50;

        // Handle parameterized path segments in enhanced scripts, e.g. /api/orders/${orderId}
        if (b.contains("${")) {
            String regex = buildParameterizedRegex(b);
            if (regex != null && a.matches(regex)) return 48;
        }
        if (a.endsWith(b) || b.endsWith(a)) return 25;
        return 0;
    }

    private static int bodyScore(String sampleBody, String samplerBody) {
        String a = normWs(sampleBody);
        String b = normWs(samplerBody);
        if (a.isEmpty() && b.isEmpty()) return 0;
        if (a.isEmpty() || b.isEmpty()) return 0;
        if (a.equals(b)) return 40;
        if (b.contains("${")) {
            String regex = buildParameterizedRegex(b);
            if (regex != null && a.matches(regex)) return 35;
        }
        // Compare JSON/key tokens if both look structured
        Set<String> keysA = extractKeys(a);
        Set<String> keysB = extractKeys(b);
        if (!keysA.isEmpty() && !keysB.isEmpty()) {
            int common = 0;
            for (String k : keysB) {
                if (keysA.contains(k)) common++;
            }
            if (common > 0) {
                int max = Math.max(keysA.size(), keysB.size());
                return Math.max(10, (30 * common) / max);
            }
        }
        return 0;
    }

    private static int paramScore(SampleInfo info, JmxScript.SamplerDef sd) {
        if (sd.params.isEmpty() || info.paramNames.isEmpty()) return 0;
        int hits = 0;
        for (JmxScript.Param p : sd.params) {
            if (info.paramNames.contains(p.name.toLowerCase(Locale.ROOT))) hits++;
        }
        return Math.min(25, hits * 6);
    }

    private static int headerScore(Map<String, String> sampleHeaders, Map<String, String> samplerHeaders) {
        if (sampleHeaders.isEmpty() || samplerHeaders.isEmpty()) return 0;
        int score = 0;
        for (Map.Entry<String, String> en : samplerHeaders.entrySet()) {
            String k = en.getKey().toLowerCase(Locale.ROOT);
            String sv = sampleHeaders.get(k);
            if (sv == null) continue;
            String tv = en.getValue() == null ? "" : en.getValue().trim();
            if (!tv.isEmpty() && (tv.equalsIgnoreCase(sv) || tv.contains("${"))) {
                score += 5;
            } else {
                score += 2;
            }
        }
        return Math.min(20, score);
    }

    private static String buildParameterizedRegex(String template) {
        try {
            StringBuilder sb = new StringBuilder();
            Matcher m = VAR_PATTERN.matcher(template);
            int last = 0;
            while (m.find()) {
                sb.append(Pattern.quote(template.substring(last, m.start())));
                sb.append(".*?");
                last = m.end();
            }
            sb.append(Pattern.quote(template.substring(last)));
            return sb.toString();
        } catch (Exception ex) {
            return null;
        }
    }

    private static Set<String> extractKeys(String body) {
        Set<String> keys = Collections.newSetFromMap(new LinkedHashMap<String, Boolean>());
        Matcher m = Pattern.compile("\"([A-Za-z0-9_\\-]+)\"\\s*:").matcher(body);
        while (m.find()) keys.add(m.group(1));
        return keys;
    }

    private static String normPath(String p) {
        if (p == null) return "";
        String s = p.trim();
        int q = s.indexOf('?');
        if (q >= 0) s = s.substring(0, q);
        while (s.endsWith("/") && s.length() > 1) s = s.substring(0, s.length() - 1);
        if (!s.isEmpty() && !s.startsWith("/")) s = "/" + s;
        return s;
    }

    private static String normWs(String s) {
        return s == null ? "" : s.trim().replaceAll("\\s+", " ");
    }

    private static String join(List<String> items, String sep) {
        StringBuilder b = new StringBuilder();
        for (int i = 0; i < items.size(); i++) {
            if (i > 0) b.append(sep);
            b.append(items.get(i));
        }
        return b.toString();
    }

    // --------------------------------------------------------- SampleResult info
    static final class SampleInfo {
        final String label;
        final String method;
        final String url;
        final String host;
        final String path;
        final String body;
        final String rawSamplerData;
        final Set<String> paramNames;
        final Map<String, String> headers;

        SampleInfo(String label, String method, String url, String host, String path, String body,
                String rawSamplerData, Set<String> paramNames, Map<String, String> headers) {
            this.label = label == null ? "" : label.trim();
            this.method = method == null ? "" : method.trim().toUpperCase(Locale.ROOT);
            this.url = url == null ? "" : url.trim();
            this.host = host == null ? "" : host.trim();
            this.path = path == null ? "" : path.trim();
            this.body = body == null ? "" : body;
            this.rawSamplerData = rawSamplerData == null ? "" : rawSamplerData;
            this.paramNames = paramNames;
            this.headers = headers;
        }

        static SampleInfo from(SampleResult sr) {
            String label = sr.getSampleLabel();
            String urlStr = sr.getUrlAsString();
            String samplerData = sr.getSamplerData();
            String method = reflectHttpMethod(sr);

            if ((urlStr == null || urlStr.trim().isEmpty()) && samplerData != null) {
                Matcher m = HTTP_LINE_PATTERN.matcher(samplerData.trim());
                if (m.find()) {
                    if (method.isEmpty()) method = m.group(1).toUpperCase(Locale.ROOT);
                    String line = m.group(0);
                    int sp = line.indexOf(' ');
                    if (sp > 0) urlStr = line.substring(sp + 1).trim();
                }
            } else if (method.isEmpty() && samplerData != null) {
                Matcher m = HTTP_LINE_PATTERN.matcher(samplerData.trim());
                if (m.find()) method = m.group(1).toUpperCase(Locale.ROOT);
            }

            String host = "", path = "", query = "";
            try {
                URL u = sr.getURL();
                if (u != null) {
                    host = u.getHost();
                    path = u.getPath();
                    query = u.getQuery();
                    if (urlStr == null || urlStr.isEmpty()) urlStr = u.toString();
                } else if (urlStr != null && !urlStr.isEmpty()) {
                    URL parsed = new URL(urlStr);
                    host = parsed.getHost();
                    path = parsed.getPath();
                    query = parsed.getQuery();
                }
            } catch (Exception ignore) { }

            String body = extractBody(samplerData);

            Set<String> paramNames = Collections.newSetFromMap(new LinkedHashMap<String, Boolean>());
            collectParamNames(query, paramNames);
            if (!body.isEmpty() && !body.trim().startsWith("{") && !body.trim().startsWith("<") && body.contains("=")) {
                collectParamNames(body, paramNames);
            }

            Map<String, String> headers = parseHeaders(sr.getRequestHeaders());
            return new SampleInfo(label, method, urlStr, host, path, body, samplerData, paramNames, headers);
        }

        private static String reflectHttpMethod(SampleResult sr) {
            try {
                Method m = sr.getClass().getMethod("getHTTPMethod");
                Object r = m.invoke(sr);
                return r == null ? "" : r.toString().trim().toUpperCase(Locale.ROOT);
            } catch (Exception ignore) {
                return "";
            }
        }

        private static String extractBody(String samplerData) {
            if (samplerData == null || samplerData.isEmpty()) return "";
            String[] markers = {"POST data:\n", "POST data:\r\n", "PUT data:\n", "PUT data:\r\n", "PATCH data:\n", "PATCH data:\r\n"};
            int idx = -1;
            int len = 0;
            for (String mk : markers) {
                int p = samplerData.indexOf(mk);
                if (p >= 0) {
                    idx = p;
                    len = mk.length();
                    break;
                }
            }
            if (idx < 0) return "";
            String rest = samplerData.substring(idx + len);
            int end = rest.length();
            for (String stop : new String[]{"\n[no cookies]", "\r\n[no cookies]", "\nCookie Data:", "\r\nCookie Data:", "\nRequest Headers:", "\r\nRequest Headers:"}) {
                int sp = rest.indexOf(stop);
                if (sp >= 0 && sp < end) end = sp;
            }
            return rest.substring(0, end).trim();
        }

        private static void collectParamNames(String qs, Set<String> out) {
            if (qs == null || qs.isEmpty()) return;
            for (String pair : qs.split("&")) {
                int eq = pair.indexOf('=');
                String k = eq >= 0 ? pair.substring(0, eq) : pair;
                if (!k.trim().isEmpty()) out.add(k.trim().toLowerCase(Locale.ROOT));
            }
        }

        private static Map<String, String> parseHeaders(String raw) {
            Map<String, String> map = new LinkedHashMap<String, String>();
            if (raw == null || raw.isEmpty()) return map;
            for (String line : raw.split("\\r?\\n")) {
                int col = line.indexOf(':');
                if (col > 0) {
                    String k = line.substring(0, col).trim().toLowerCase(Locale.ROOT);
                    String v = line.substring(col + 1).trim();
                    map.put(k, v);
                }
            }
            return map;
        }
    }

    // --------------------------------------------------- View Results Tree search
    private static final class ResultEntry {
        final SampleResult sampleResult;
        final JMeterTreeNode listenerNode;
        final JTree viewTree;
        final DefaultMutableTreeNode resultTreeNode;

        ResultEntry(SampleResult sampleResult, JMeterTreeNode listenerNode, JTree viewTree, DefaultMutableTreeNode resultTreeNode) {
            this.sampleResult = sampleResult;
            this.listenerNode = listenerNode;
            this.viewTree = viewTree;
            this.resultTreeNode = resultTreeNode;
        }
    }

    /**
     * Searches all loaded View Results Tree results in order for the first occurrence of {@code value}.
     */
    static ResponseHit findFirstInLoadedResults(String value) {
        if (value == null || value.isEmpty()) return null;
        List<ResultEntry> results = collectLoadedSampleResults();
        for (ResultEntry re : results) {
            String body = re.sampleResult.getResponseDataAsString();
            if (body != null && !body.isEmpty()) {
                int idx = body.indexOf(value);
                if (idx >= 0) {
                    return new ResponseHit(re.sampleResult, body, idx, idx + value.length(), false,
                            re.listenerNode, re.viewTree, re.resultTreeNode);
                }
            }
        }
        // Fallback: check response headers if not found in any response body
        for (ResultEntry re : results) {
            String hdr = re.sampleResult.getResponseHeaders();
            if (hdr != null && !hdr.isEmpty()) {
                int idx = hdr.indexOf(value);
                if (idx >= 0) {
                    return new ResponseHit(re.sampleResult, hdr, idx, idx + value.length(), true,
                            re.listenerNode, re.viewTree, re.resultTreeNode);
                }
            }
        }
        return null;
    }

    static List<ResultEntry> collectLoadedSampleResults() {
        final List<ResultEntry> out = new ArrayList<ResultEntry>();
        final Set<SampleResult> seen = Collections.newSetFromMap(new IdentityHashMap<SampleResult, Boolean>());
        final GuiPackage gp = GuiPackage.getInstance();
        if (gp == null) return out;

        // 1. Check all ResultCollector / listener nodes in the Test Plan (works even when user is editing a sampler)
        PropertyWalker.forEachNode(new PropertyWalker.NodeVisitor() {
            @Override public void visit(JMeterTreeNode node, TestElement el) {
                if (el instanceof ResultCollector) {
                    try {
                        JMeterGUIComponent gui = gp.getGui(el);
                        if (gui instanceof Container) {
                            List<JTree> trees = new ArrayList<JTree>();
                            collectTrees((Container) gui, trees);
                            for (JTree t : trees) collectFromTree(t, node, out, seen);
                        }
                    } catch (Exception ignore) { }
                }
            }
        });

        // 2. Also check any JTree in the main frame (other than the test-plan tree)
        if (gp.getMainFrame() != null) {
            JTree mainTree = gp.getMainFrame().getTree();
            List<JTree> trees = new ArrayList<JTree>();
            collectTrees(gp.getMainFrame(), trees);
            for (JTree t : trees) {
                if (t != mainTree) collectFromTree(t, null, out, seen);
            }
        }
        return out;
    }

    private static void collectFromTree(JTree tree, JMeterTreeNode listenerNode, List<ResultEntry> out, Set<SampleResult> seen) {
        TreeModel model = tree.getModel();
        if (model == null || model.getRoot() == null) return;
        collectFromNode(model, model.getRoot(), listenerNode, tree, out, seen);
    }

    private static void collectFromNode(TreeModel model, Object node, JMeterTreeNode listenerNode, JTree tree,
            List<ResultEntry> out, Set<SampleResult> seen) {
        if (node instanceof DefaultMutableTreeNode) {
            DefaultMutableTreeNode dmt = (DefaultMutableTreeNode) node;
            Object uo = dmt.getUserObject();
            if (uo instanceof SampleResult) {
                addSampleAndSubs((SampleResult) uo, listenerNode, tree, dmt, out, seen);
            }
        }
        int count = model.getChildCount(node);
        for (int i = 0; i < count; i++) {
            collectFromNode(model, model.getChild(node, i), listenerNode, tree, out, seen);
        }
    }

    private static void addSampleAndSubs(SampleResult sr, JMeterTreeNode listenerNode, JTree tree,
            DefaultMutableTreeNode treeNode, List<ResultEntry> out, Set<SampleResult> seen) {
        if (sr == null) return;
        if (seen.add(sr)) out.add(new ResultEntry(sr, listenerNode, tree, treeNode));
        SampleResult[] subs = sr.getSubResults();
        if (subs != null) {
            for (SampleResult sub : subs) addSampleAndSubs(sub, listenerNode, tree, treeNode, out, seen);
        }
    }

    /** Finds all replaceable property occurrences across enabled elements of the open test plan. */
    static List<Occurrence> findOccurrencesInPlan(final String value) {
        final List<Occurrence> out = new ArrayList<Occurrence>();
        if (value == null || value.isEmpty()) return out;
        PropertyWalker.forEachNode(new PropertyWalker.NodeVisitor() {
            @Override public void visit(JMeterTreeNode node, TestElement el) {
                if (!node.isEnabled()) return;
                if (el instanceof ResultCollector || el instanceof PostProcessor) return;
                PropertyIterator it = el.propertyIterator();
                while (it.hasNext()) {
                    JMeterProperty p = it.next();
                    String k = p.getName();
                    if (isIgnoredProperty(k)) continue;
                    collectPropOccurrences(node, el, p, k, k, value, out);
                }
            }
        });
        return out;
    }

    private static boolean isIgnoredProperty(String key) {
        return TestElement.GUI_CLASS.equals(key)
                || TestElement.TEST_CLASS.equals(key)
                || TestElement.NAME.equals(key)
                || "TestPlan.comments".equals(key)
                || "RESPONSE_DATA".equals(key);
    }

    private static void collectPropOccurrences(JMeterTreeNode node, TestElement owner, JMeterProperty p, String top, String path,
            String value, List<Occurrence> out) {
        if (p instanceof MultiProperty) {
            int i = 0;
            PropertyIterator it = ((MultiProperty) p).iterator();
            while (it.hasNext()) {
                collectPropOccurrences(node, owner, it.next(), top, path + "[" + i + "]", value, out);
                i++;
            }
        } else if (p instanceof TestElementProperty) {
            TestElement el = ((TestElementProperty) p).getElement();
            if (el != null) {
                PropertyIterator it = el.propertyIterator();
                while (it.hasNext()) {
                    JMeterProperty sp = it.next();
                    if (isIgnoredProperty(sp.getName())) continue;
                    collectPropOccurrences(node, el, sp, top, path + "/" + sp.getName(), value, out);
                }
            }
        } else {
            String val = p.getStringValue();
            if (val != null && val.contains(value)) {
                out.add(new Occurrence(node, node.getName(), friendlyFieldName(top, path), owner, p));
            }
        }
    }

    private static String friendlyFieldName(String top, String path) {
        if (top.contains("Arguments")) return "Body / Parameters";
        if (top.contains("HeaderManager")) return "Headers";
        if (top.endsWith(".path")) return "Path";
        if (top.endsWith(".domain")) return "Server / Domain";
        return top;
    }

    static boolean replaceOccurrence(Occurrence occ, String find, String varRef) {
        if (occ == null || find == null || find.isEmpty()) return false;
        String val = occ.currentValue();
        if (val == null || !val.contains(find)) return false;
        String updated = val.replace(find, varRef);
        String propName = occ.property.getName();
        if (occ.ownerElement != null && propName != null && !propName.isEmpty()
                && occ.ownerElement.getProperty(propName) == occ.property) {
            occ.ownerElement.setProperty(propName, updated);
        } else {
            occ.property.setObjectValue(updated);
        }
        return true;
    }

    private static void collectTrees(Container c, List<JTree> out) {
        for (Component ch : c.getComponents()) {
            if (ch instanceof JTree) out.add((JTree) ch);
            if (ch instanceof Container) collectTrees((Container) ch, out);
        }
    }

    /** Entry point from editable request body: navigates to VRT Response data tab, highlights value, and opens ExtractorDialog. */
    static void findAndCreateCorrelation(JTextComponent origin, int s, int e, final String selText) {
        if (selText == null || selText.isEmpty()) {
            Gui.info(origin, "Select a value in the request body first.");
            return;
        }
        final ResponseHit hit = findFirstInLoadedResults(selText);
        if (hit == null) {
            Gui.info(origin, "Value \"" + shorten(selText, 50) + "\" was not found in any loaded View Results Tree response.\n"
                    + "Load a .jtl file or run the test in View Results Tree first.");
            return;
        }
        GuiPackage gp = GuiPackage.getInstance();
        JMeterTreeNode originNode = gp != null ? gp.getCurrentNode() : null;
        if (originNode != null) {
            try { gp.updateCurrentGui(); } catch (Exception ignore) { }
        }
        // Navigate to View Results Tree, select the matched SampleResult, switch to Response data tab, and highlight the value
        if (hit.listenerNode != null) {
            Gui.selectNow(hit.listenerNode);
        }
        if (hit.viewTree != null && hit.resultTreeNode != null) {
            TreePath tp = new TreePath(hit.resultTreeNode.getPath());
            hit.viewTree.setSelectionPath(tp);
            hit.viewTree.scrollPathToVisible(tp);
        }
        final Container listenerGui = (gp != null && hit.listenerNode != null && hit.listenerNode.getTestElement() != null)
                ? (gp.getGui(hit.listenerNode.getTestElement()) instanceof Container
                        ? (Container) gp.getGui(hit.listenerNode.getTestElement()) : null)
                : null;
        if (listenerGui != null) {
            selectResponseDataAndHighlight(listenerGui, selText, hit.inHeaders);
            SwingUtilities.invokeLater(new Runnable() {
                @Override public void run() { selectResponseDataAndHighlight(listenerGui, selText, hit.inHeaders); }
            });
        }
        ExtractorDialog.openFromBodySearch(origin, originNode, s, e, selText, hit);
    }

    private static void selectResponseDataAndHighlight(Container root, String value, boolean inHeaders) {
        JTabbedPane mainTabs = findTabPaneWithTitle(root, "Response data");
        if (mainTabs == null) return;
        int respIdx = findTabIndex(mainTabs, "Response data");
        if (respIdx < 0) return;
        mainTabs.setSelectedIndex(respIdx);
        Component respComp = mainTabs.getComponentAt(respIdx);
        if (!(respComp instanceof Container)) return;

        Container searchArea = (Container) respComp;
        JTabbedPane subTabs = findTabPaneWithTitle(searchArea, inHeaders ? "Response headers" : "Response Body");
        if (subTabs != null) {
            int subIdx = findTabIndex(subTabs, inHeaders ? "Response headers" : "Response Body");
            if (subIdx >= 0) {
                subTabs.setSelectedIndex(subIdx);
                Component sc = subTabs.getComponentAt(subIdx);
                if (sc instanceof Container) searchArea = (Container) sc;
            }
        }

        List<JTextComponent> editors = new ArrayList<JTextComponent>();
        collectTextComponents(searchArea, editors);
        for (JTextComponent tc : editors) {
            String txt = tc.getText();
            if (txt != null) {
                int idx = txt.indexOf(value);
                if (idx >= 0) {
                    tc.setCaretPosition(idx);
                    tc.select(idx, idx + value.length());
                    tc.getCaret().setSelectionVisible(true);
                    tc.requestFocusInWindow();
                    break;
                }
            }
        }
    }

    private static JTabbedPane findTabPaneWithTitle(Container c, String titlePart) {
        for (Component ch : c.getComponents()) {
            if (ch instanceof JTabbedPane) {
                JTabbedPane tp = (JTabbedPane) ch;
                if (findTabIndex(tp, titlePart) >= 0) return tp;
            }
            if (ch instanceof Container) {
                JTabbedPane found = findTabPaneWithTitle((Container) ch, titlePart);
                if (found != null) return found;
            }
        }
        return null;
    }

    private static int findTabIndex(JTabbedPane tp, String titlePart) {
        String needle = titlePart.toLowerCase(Locale.ROOT);
        for (int i = 0; i < tp.getTabCount(); i++) {
            String t = tp.getTitleAt(i);
            if (t != null && t.toLowerCase(Locale.ROOT).contains(needle)) return i;
        }
        return -1;
    }

    private static void collectTextComponents(Container c, List<JTextComponent> out) {
        for (Component ch : c.getComponents()) {
            if (ch instanceof JTextComponent) out.add((JTextComponent) ch);
            if (ch instanceof Container) collectTextComponents((Container) ch, out);
        }
    }

    private static String shorten(String s, int max) {
        return s.length() > max ? s.substring(0, max - 3) + "..." : s;
    }
}
