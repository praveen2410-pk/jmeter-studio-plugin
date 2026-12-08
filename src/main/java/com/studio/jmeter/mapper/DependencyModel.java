package com.studio.jmeter.mapper;

import com.studio.jmeter.ui.Gui;
import com.studio.jmeter.vars.PropertyWalker;
import com.studio.jmeter.vars.VariableIndex;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.apache.jmeter.config.ConfigElement;
import org.apache.jmeter.gui.tree.JMeterTreeNode;
import org.apache.jmeter.samplers.Sampler;
import org.apache.jmeter.testelement.TestElement;

/** Request/response dependencies between samplers: which sampler produces a variable and which ones consume it. */
public final class DependencyModel {
    static final class SNode {
        JMeterTreeNode node; String name, request; int layer;
        final Set<String> produces = new LinkedHashSet<String>(), consumes = new LinkedHashSet<String>();
    }
    static final class Edge { SNode from, to; String var; }
    public static final class Suggestion {
        public final String text; public final JMeterTreeNode node;
        public Suggestion(String t, JMeterTreeNode n) { text = t; node = n; }
        @Override public String toString() { return text; }
    }

    final List<SNode> samplers = new ArrayList<SNode>();
    final List<Edge> edges = new ArrayList<Edge>();
    public final List<Suggestion> suggestions = new ArrayList<Suggestion>();

    private static final Pattern SUFFIX = Pattern.compile("^(.*?)(?:_g\\d*|_\\d+(?:_g\\d+)?|_matchNr|_ALL)$");
    private static final Pattern JWT = Pattern.compile("eyJ[A-Za-z0-9_\\-]{8,}\\.[A-Za-z0-9_\\-]{8,}\\.[A-Za-z0-9_\\-]*");
    private static final Pattern BEARER = Pattern.compile("(?i)bearer\\s+[A-Za-z0-9._~+/\\-]{16,}");
    private static final Pattern UUID = Pattern.compile("\\b[0-9a-fA-F]{8}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{12}\\b");
    private static final Pattern NUMID = Pattern.compile("/(\\d{4,})(?=/|\\?|$)");
    private static final Pattern PRODUCER = Pattern.compile("(?i)login|logon|auth|token|sign.?in|session|oauth|register|create|add");

    static boolean isToken(String v) { return v.toLowerCase().matches(".*(token|auth|jwt|session|csrf|bearer|cookie|sid|secret).*"); }
    static boolean isId(String v) { return v.toLowerCase().matches(".*(^id$|_id$|id$|uuid|guid|key|ref).*"); }

    public static DependencyModel build() {
        final DependencyModel m = new DependencyModel();
        VariableIndex ix = VariableIndex.scan();
        Map<String, String> external = new LinkedHashMap<String, String>();
        for (VariableIndex.Def d : ix.defs) {
            if (d.source == VariableIndex.Source.USER_DEFINED || d.source == VariableIndex.Source.CSV || d.source == VariableIndex.Source.COUNTER
                    || d.source == VariableIndex.Source.GENERATOR) external.put(d.name, d.source.label);
        }
        for (JMeterTreeNode sn : Gui.samplers()) {
            TestElement te = sn.getTestElement();
            SNode s = new SNode();
            s.node = sn;
            s.name = sn.getName();
            String method = te.getPropertyAsString("HTTPSampler.method"), path = te.getPropertyAsString("HTTPSampler.path");
            s.request = (method.isEmpty() ? "" : method + " ") + path;
            s.produces.addAll(VariableIndex.definedBy(sn, te));
            s.consumes.addAll(VariableIndex.referencedBy(sn, te));
            for (int i = 0; i < sn.getChildCount(); i++) {
                JMeterTreeNode ch = (JMeterTreeNode) sn.getChildAt(i);
                if (ch.getTestElement() == null) continue;
                s.produces.addAll(VariableIndex.definedBy(ch, ch.getTestElement()));
                s.consumes.addAll(VariableIndex.referencedBy(ch, ch.getTestElement()));
            }
            for (javax.swing.tree.TreeNode t = sn.getParent(); t != null; t = t.getParent()) {   // inherited config (header managers, http defaults...)
                JMeterTreeNode a = (JMeterTreeNode) t;
                for (int i = 0; i < a.getChildCount(); i++) {
                    JMeterTreeNode ch = (JMeterTreeNode) a.getChildAt(i);
                    if (ch.getTestElement() instanceof ConfigElement && !(ch.getTestElement() instanceof Sampler))
                        s.consumes.addAll(VariableIndex.referencedBy(ch, ch.getTestElement()));
                }
            }
            s.consumes.removeAll(s.produces);
            m.samplers.add(s);
        }
        Set<String> consumedSomewhere = new LinkedHashSet<String>();
        for (int j = 0; j < m.samplers.size(); j++) {
            SNode to = m.samplers.get(j);
            for (String v : to.consumes) {
                consumedSomewhere.add(v);
                SNode from = null;
                for (int i = j - 1; i >= 0 && from == null; i--) if (produces(m.samplers.get(i), v)) from = m.samplers.get(i);
                if (from != null) {
                    Edge e = new Edge(); e.from = from; e.to = to; e.var = v;
                    m.edges.add(e);
                    to.layer = Math.max(to.layer, from.layer + 1);
                } else if (!external.containsKey(v) && !ix.isDefined(v)) {
                    m.suggestions.add(new Suggestion("Undefined ${" + v + "} used by '" + to.name + "' - no extractor, UDV, CSV or script defines it before this request.", to.node));
                }
            }
        }
        for (SNode s : m.samplers) {
            for (String v : s.produces) {
                boolean used = consumedSomewhere.contains(v);
                if (!used) for (String c : consumedSomewhere) { Matcher mm = SUFFIX.matcher(c); if (mm.matches() && mm.group(1).equals(v)) { used = true; break; } }
                if (!used) m.suggestions.add(new Suggestion("${" + v + "} is extracted in '" + s.name + "' but never used.", s.node));
            }
        }
        m.hardCoded();
        return m;
    }

    private static boolean produces(SNode s, String v) {
        if (s.produces.contains(v)) return true;
        Matcher mm = SUFFIX.matcher(v);
        return mm.matches() && s.produces.contains(mm.group(1));
    }

    /** Looks for literals that should have been correlated (tokens, UUIDs, numeric ids in the path). */
    private void hardCoded() {
        for (int j = 0; j < samplers.size(); j++) {
            final SNode s = samplers.get(j);
            final int idx = j;
            final List<JMeterTreeNode> scope = new ArrayList<JMeterTreeNode>();
            scope.add(s.node);
            for (int i = 0; i < s.node.getChildCount(); i++) scope.add((JMeterTreeNode) s.node.getChildAt(i));
            for (final JMeterTreeNode n : scope) {
                TestElement te = n.getTestElement();
                if (te == null || te instanceof org.apache.jmeter.processor.PostProcessor) continue;
                PropertyWalker.walk(n, te, new PropertyWalker.Visitor() {
                    @Override public String visit(JMeterTreeNode node, TestElement el, String top, String path, String value) {
                        if (value.contains("${")) return null;
                        String what = null, varGuess = null;
                        if (JWT.matcher(value).find()) { what = "JWT token"; varGuess = "access_token"; }
                        else if (BEARER.matcher(value).find()) { what = "bearer token"; varGuess = "access_token"; }
                        else if (UUID.matcher(value).find()) { what = "UUID"; varGuess = "id"; }
                        else if (top.toLowerCase().contains("path") && NUMID.matcher(value).find()) { what = "numeric id in the URL path"; varGuess = "id"; }
                        if (what != null) {
                            String producer = null;
                            for (int k = idx - 1; k >= 0 && producer == null; k--) if (PRODUCER.matcher(samplers.get(k).name + " " + samplers.get(k).request).find()) producer = samplers.get(k).name;
                            if (producer == null && idx > 0) producer = samplers.get(idx - 1).name;
                            suggestions.add(new Suggestion("Hard-coded " + what + " in '" + s.name + "' (" + path + "). Correlate it: add a JSON/Regex Extractor"
                                    + (producer == null ? "" : " on '" + producer + "'") + " (e.g. variable " + varGuess + ") and replace the literal with ${" + varGuess + "}.", s.node));
                        }
                        return null;
                    }
                });
            }
        }
    }
}
